package pl.logowanie.premium;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.login.client.WrapperLoginClientEncryptionResponse;
import com.github.retrooper.packetevents.wrapper.login.client.WrapperLoginClientLoginStart;
import com.github.retrooper.packetevents.wrapper.login.server.WrapperLoginServerDisconnect;
import com.github.retrooper.packetevents.wrapper.login.server.WrapperLoginServerEncryptionRequest;
import io.netty.channel.Channel;
import pl.logowanie.LogowaniePlugin;
import pl.logowanie.storage.Account;
import pl.logowanie.storage.AccountStore;

import javax.crypto.Cipher;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public final class PremiumListener extends PacketListenerAbstract {
    private record Handshake(String name, UUID expected, byte[] token, ClientVersion version) {}

    private final LogowaniePlugin plugin;
    private final AccountStore store;
    private final MojangClient mojang;
    private final KeyPair keys;
    private final SecureRandom random = new SecureRandom();
    private final Map<Channel, Handshake> handshakes = new ConcurrentHashMap<>();
    private final Set<InetSocketAddress> verified = ConcurrentHashMap.newKeySet();

    public PremiumListener(LogowaniePlugin plugin, AccountStore store, MojangClient mojang) {
        super(PacketListenerPriority.LOWEST);
        this.plugin = plugin;
        this.store = store;
        this.mojang = mojang;
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(1024); // rozmiar używany przez protokół Minecrafta
            keys = generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Jednorazowo: czy to połączenie przeszło weryfikację Mojang. */
    public boolean consumeVerified(InetSocketAddress address) {
        return address != null && verified.remove(address);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        boolean start = event.getPacketType() == PacketType.Login.Client.LOGIN_START;
        boolean response = event.getPacketType() == PacketType.Login.Client.ENCRYPTION_RESPONSE;
        if (!start && !response) return;
        if (plugin.getServer().getOnlineMode()) return;

        User user = event.getUser();
        Channel channel = (Channel) event.getChannel();
        try {
            if (start) onLoginStart(event, user, channel);
            else onEncryptionResponse(event, user, channel);
        } catch (Exception e) {
            // W razie błędu nigdy nie przepuszczamy połączenia.
            event.setCancelled(true);
            plugin.getLogger().log(Level.WARNING, "Błąd weryfikacji logowania", e);
            disconnect(user, "blad");
        }
    }

    private void onLoginStart(PacketReceiveEvent event, User user, Channel channel) {
        WrapperLoginClientLoginStart packet = new WrapperLoginClientLoginStart(event);
        String name = packet.getUsername();
        if (!store.isReady() || !name.matches("[A-Za-z0-9_]{3,16}")) {
            event.setCancelled(true);
            disconnect(user, store.isReady() ? "kick-nick" : "kick-ladowanie");
            return;
        }
        Account account = store.get(name);
        if (account == null || !account.premium()) return;

        event.setCancelled(true);
        // Szybkie odrzucenie większości pirackich launcherów (żeby zobaczyły nasz komunikat).
        // To NIE jest zabezpieczenie: UUID można podrobić, dlatego dalej jest pełna weryfikacja.
        UUID claimed = packet.getPlayerUUID().orElse(null);
        if (claimed != null && !claimed.equals(account.premiumUuid())) {
            disconnect(user, "kick-premium");
            return;
        }
        byte[] token = new byte[4];
        random.nextBytes(token);
        handshakes.put(channel, new Handshake(name, account.premiumUuid(), token, user.getClientVersion()));
        channel.closeFuture().addListener(f -> handshakes.remove(channel));
        user.sendPacket(new WrapperLoginServerEncryptionRequest("", keys.getPublic().getEncoded(), token, true));
    }

    private void onEncryptionResponse(PacketReceiveEvent event, User user, Channel channel)
            throws GeneralSecurityException {
        Handshake handshake = handshakes.remove(channel);
        if (handshake == null) return;
        event.setCancelled(true);

        WrapperLoginClientEncryptionResponse packet = new WrapperLoginClientEncryptionResponse(event);
        byte[] token = decrypt(packet.getEncryptedVerifyToken().orElseThrow(GeneralSecurityException::new));
        if (!MessageDigest.isEqual(token, handshake.token())) {
            disconnect(user, "kick-premium");
            return;
        }
        byte[] secret = decrypt(packet.getEncryptedSharedSecret());
        if (secret.length != 16) throw new GeneralSecurityException("Zły klucz sesji");
        Encryption.enable(channel, secret); // klient od tej chwili szyfruje

        MessageDigest sha = MessageDigest.getInstance("SHA-1");
        sha.update("".getBytes(StandardCharsets.ISO_8859_1));
        sha.update(secret);
        sha.update(keys.getPublic().getEncoded());
        String hash = new BigInteger(sha.digest()).toString(16);

        mojang.hasJoined(handshake.name(), hash).whenComplete((profile, error) -> channel.eventLoop().execute(() -> {
            if (!channel.isActive()) return;
            if (error != null) {
                plugin.getLogger().warning("Sesja Mojang niedostępna: " + error.getMessage());
                disconnect(user, "blad");
            } else if (profile.isEmpty() || !profile.get().uuid().equals(handshake.expected())) {
                disconnect(user, "kick-premium");
            } else {
                InetSocketAddress address = (InetSocketAddress) channel.remoteAddress();
                verified.add(address);
                channel.closeFuture().addListener(f -> verified.remove(address));
                // Oddajemy serwerowi wstrzymany Login Start.
                PacketEvents.getAPI().getProtocolManager().receivePacketSilently(channel,
                        new WrapperLoginClientLoginStart(handshake.version(), handshake.name(), null, handshake.expected()));
            }
        }));
    }

    private byte[] decrypt(byte[] data) throws GeneralSecurityException {
        Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsa.init(Cipher.DECRYPT_MODE, keys.getPrivate());
        return rsa.doFinal(data);
    }

    private void disconnect(User user, String messageKey) {
        user.sendPacket(new WrapperLoginServerDisconnect(plugin.settings().message(messageKey)));
        user.closeConnection();
    }
}
