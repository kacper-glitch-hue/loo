package pl.logowanie.auth;

import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import pl.logowanie.LogowaniePlugin;
import pl.logowanie.premium.PremiumListener;
import pl.logowanie.storage.Account;
import pl.logowanie.storage.AccountStore;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Stan niezalogowanych graczy. Modyfikowany tylko na głównym wątku. */
public final class AuthService {
    public static final class Session {
        boolean busy;
        int failures;
        private BukkitTask timeout;
    }

    private final LogowaniePlugin plugin;
    private final AccountStore store;
    private final PremiumListener premium;
    private final Map<UUID, Session> pending = new ConcurrentHashMap<>();

    public AuthService(LogowaniePlugin plugin, AccountStore store, PremiumListener premium) {
        this.plugin = plugin;
        this.store = store;
        this.premium = premium;
    }

    public boolean isLocked(Player player) { return pending.containsKey(player.getUniqueId()); }

    public Session session(Player player) { return pending.get(player.getUniqueId()); }

    public void join(Player player) {
        boolean verified = premium.consumeVerified(player.getAddress());
        Account account = store.get(player.getName());
        if (account != null && account.premium()) {
            if (verified) {
                removeBlackout(player);
                player.sendMessage(plugin.settings().message("auto-premium"));
            } else {
                lock(player); // gdyby kick został anulowany, gracz i tak jest zablokowany
                player.kick(plugin.settings().message("kick-premium"));
            }
            return;
        }
        lock(player);
        player.sendMessage(plugin.settings().message(account == null ? "rejestracja" : "logowanie"));
    }

    private void lock(Player player) {
        Session session = new Session();
        pending.put(player.getUniqueId(), session);
        player.leaveVehicle();
        player.closeInventory();
        applyBlackout(player);
        session.timeout = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (pending.get(player.getUniqueId()) == session) {
                player.kick(plugin.settings().message("czas-minal"));
            }
        }, plugin.settings().timeout() * 20L);
    }

    public void unlock(Player player) {
        Session session = pending.remove(player.getUniqueId());
        if (session != null && session.timeout != null) session.timeout.cancel();
        removeBlackout(player);
    }

    private void applyBlackout(Player player) {
        if (!plugin.settings().blackout()) return;
        player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS,
                PotionEffect.INFINITE_DURATION, 0, false, false, false));
    }

    private void removeBlackout(Player player) {
        PotionEffect effect = player.getPotionEffect(PotionEffectType.BLINDNESS);
        if (effect != null && effect.isInfinite()) player.removePotionEffect(PotionEffectType.BLINDNESS);
    }

    /** Po /logowanie reload. */
    public void refreshBlackout() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (!isLocked(player)) continue;
            removeBlackout(player);
            applyBlackout(player);
        }
    }

    public void shutdown() {
        for (UUID id : List.copyOf(pending.keySet())) {
            Player player = plugin.getServer().getPlayer(id);
            if (player == null) continue;
            unlock(player);
            player.kick(plugin.settings().message("kick-restart"));
        }
    }
}
