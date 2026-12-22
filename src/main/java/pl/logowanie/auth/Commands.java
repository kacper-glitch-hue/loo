package pl.logowanie.auth;

import at.favre.lib.crypto.bcrypt.BCrypt;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import pl.logowanie.LogowaniePlugin;
import pl.logowanie.premium.MojangClient;
import pl.logowanie.storage.Account;
import pl.logowanie.storage.AccountStore;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;

public final class Commands implements CommandExecutor {
    private final LogowaniePlugin plugin;
    private final AuthService auth;
    private final AccountStore store;
    private final MojangClient mojang;

    public Commands(LogowaniePlugin plugin, AuthService auth, AccountStore store, MojangClient mojang) {
        this.plugin = plugin;
        this.auth = auth;
        this.store = store;
        this.mojang = mojang;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName();
        if (!store.isReady()) {
            send(sender, "blad");
        } else if (name.equals("zmienhaslo")) {
            changePassword(sender, command, args);
        } else if (name.equals("logowanie")) {
            admin(sender, command, args);
        } else if (!(sender instanceof Player player)) {
            send(sender, "tylko-gracz");
        } else {
            switch (name) {
                case "register" -> register(player, command, args);
                case "login" -> login(player, command, args);
                case "premium" -> premium(player, args);
                case "cracked" -> cracked(player);
                default -> { return false; }
            }
        }
        return true;
    }

    private void register(Player player, Command command, String[] args) {
        AuthService.Session session = auth.session(player);
        if (session == null) { send(player, "juz-zalogowany"); return; }
        if (store.get(player.getName()) != null) { send(player, "juz-zarejestrowany"); return; }
        if (args.length != 2) { usage(player, command); return; }
        if (!args[0].equals(args[1])) { send(player, "hasla-rozne"); return; }
        if (!validPassword(args[0], player.getName())) { send(player, "zle-dlugosc"); return; }
        if (session.busy) { send(player, "poczekaj"); return; }
        session.busy = true;

        CompletableFuture<Boolean> result = hash(args[0]).thenCompose(hash -> store.create(
                new Account(player.getName(), player.getUniqueId(), hash, false, null)));
        finish(player, session, result, created -> {
            if (!created) { send(player, "juz-zarejestrowany"); return; }
            auth.unlock(player);
            send(player, "zarejestrowano");
        });
    }

    private void login(Player player, Command command, String[] args) {
        AuthService.Session session = auth.session(player);
        if (session == null) { send(player, "juz-zalogowany"); return; }
        Account account = store.get(player.getName());
        if (account == null) { send(player, "niezarejestrowany"); return; }
        if (args.length != 1) { usage(player, command); return; }
        if (session.busy) { send(player, "poczekaj"); return; }
        session.busy = true;

        String password = args[0];
        CompletableFuture<Boolean> result = CompletableFuture.supplyAsync(() ->
                BCrypt.verifyer().verify(password.toCharArray(), account.passwordHash()).verified, plugin.hasher());
        finish(player, session, result, correct -> {
            if (correct) {
                auth.unlock(player);
                send(player, "zalogowano");
            } else if (++session.failures >= plugin.settings().maxFailures()) {
                player.kick(plugin.settings().message("za-duzo-prob"));
            } else {
                send(player, "zle-haslo");
            }
        });
    }

    /** Wykonuje ciąg dalszy na głównym wątku, o ile to nadal ta sama sesja. */
    private <T> void finish(Player player, AuthService.Session session, CompletableFuture<T> future, Consumer<T> then) {
        future.whenComplete((value, error) -> plugin.sync(() -> {
            session.busy = false;
            if (!player.isOnline() || auth.session(player) != session) return;
            if (error != null) fail(player, error);
            else then.accept(value);
        }));
    }

    private void premium(Player player, String[] args) {
        if (auth.isLocked(player)) { send(player, "najpierw-zaloguj"); return; }
        Account account = store.get(player.getName());
        if (account == null) { send(player, "niezarejestrowany"); return; }
        if (account.premium()) { send(player, "premium-juz"); return; }
        if (plugin.getServer().getOnlineMode()) { send(player, "premium-niedostepne"); return; }
        boolean confirmed = args.length == 1 && args[0].equalsIgnoreCase("potwierdz");
        send(player, "poczekaj");

        mojang.lookup(player.getName()).whenComplete((profile, error) -> plugin.sync(() -> {
            if (!player.isOnline() || auth.isLocked(player)) return;
            if (error != null) fail(player, error);
            else if (profile.isEmpty() || !profile.get().name().equals(player.getName())) send(player, "premium-brak");
            else if (!confirmed) send(player, "premium-potwierdz");
            else reply(player, store.update(player.getName(), a -> a.withPremium(profile.get().uuid())),
                    "premium-wlaczone");
        }));
    }

    private void cracked(Player player) {
        if (auth.isLocked(player)) { send(player, "najpierw-zaloguj"); return; }
        Account account = store.get(player.getName());
        if (account == null || !account.premium()) { send(player, "cracked-nie-premium"); return; }
        reply(player, store.update(player.getName(), a -> a.withPremium(null)), "cracked-wylaczone");
    }

    private void changePassword(CommandSender sender, Command command, String[] args) {
        if (!sender.hasPermission("logowanie.admin")) return;
        if (args.length != 2) { usage(sender, command); return; }
        String nick = args[0];
        if (store.get(nick) == null) { send(sender, "brak-konta", "nick", nick); return; }
        if (!validPassword(args[1], nick)) { send(sender, "zle-dlugosc"); return; }
        reply(sender, hash(args[1]).thenCompose(h -> store.update(nick, a -> a.withPassword(h))),
                "haslo-zmienione", "nick", nick);
    }

    private void admin(CommandSender sender, Command command, String[] args) {
        if (!sender.hasPermission("logowanie.admin")) return;
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            plugin.settings().load();
            auth.refreshBlackout();
            send(sender, "przeladowano");
        } else if (args.length == 2 && args[0].equalsIgnoreCase("cracked")) {
            String nick = args[1];
            if (store.get(nick) == null) send(sender, "brak-konta", "nick", nick);
            else reply(sender, store.update(nick, a -> a.withPremium(null)), "admin-cracked", "nick", nick);
        } else {
            usage(sender, command);
        }
    }

    private boolean validPassword(String password, String nick) {
        return password.length() >= plugin.settings().minPassword()
                && password.getBytes(StandardCharsets.UTF_8).length <= 72 // limit BCrypt
                && !password.equalsIgnoreCase(nick);
    }

    private CompletableFuture<String> hash(String password) {
        return CompletableFuture.supplyAsync(
                () -> BCrypt.withDefaults().hashToString(12, password.toCharArray()), plugin.hasher());
    }

    private void reply(CommandSender sender, CompletableFuture<Boolean> future, String key, String... replacements) {
        future.whenComplete((ok, error) -> plugin.sync(() -> {
            if (error != null) fail(sender, error);
            else if (ok) send(sender, key, replacements);
            else send(sender, "blad");
        }));
    }

    private void fail(CommandSender sender, Throwable error) {
        plugin.getLogger().log(Level.WARNING, "Błąd operacji", error);
        send(sender, "blad");
    }

    private void send(CommandSender sender, String key, String... replacements) {
        sender.sendMessage(plugin.settings().message(key, replacements));
    }

    private void usage(CommandSender sender, Command command) {
        send(sender, "uzycie", "uzycie", command.getUsage());
    }
}
