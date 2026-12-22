package pl.logowanie.auth;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.*;
import pl.logowanie.LogowaniePlugin;
import pl.logowanie.storage.Account;
import pl.logowanie.storage.AccountStore;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class ProtectionListener implements Listener {
    private static final Set<String> ALLOWED = Set.of("login", "l", "zaloguj", "register", "reg", "zarejestruj");

    private final LogowaniePlugin plugin;
    private final AuthService auth;
    private final AccountStore store;
    private final Set<String> online = ConcurrentHashMap.newKeySet();

    public ProtectionListener(LogowaniePlugin plugin, AuthService auth, AccountStore store) {
        this.plugin = plugin;
        this.auth = auth;
        this.store = store;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        Account account = store.get(e.getName());
        if (!store.isReady()) {
            deny(e, "kick-ladowanie", "");
        } else if (online.contains(e.getName().toLowerCase(Locale.ROOT))) {
            deny(e, "kick-online", ""); // inaczej obcy mógłby wyrzucić zalogowanego gracza
        } else if (account != null && !account.name().equals(e.getName())) {
            deny(e, "kick-wielkosc-liter", account.name());
        }
    }

    private void deny(AsyncPlayerPreLoginEvent e, String key, String nick) {
        e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, plugin.settings().message(key, "nick", nick));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        online.add(e.getPlayer().getName().toLowerCase(Locale.ROOT));
        auth.join(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        online.remove(e.getPlayer().getName().toLowerCase(Locale.ROOT));
        if (auth.isLocked(e.getPlayer())) auth.unlock(e.getPlayer());
    }

    private void block(Entity entity, Cancellable event) {
        if (entity instanceof Player player && auth.isLocked(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMove(PlayerMoveEvent e) {
        if (!auth.isLocked(e.getPlayer())) return;
        Location from = e.getFrom();
        Location to = e.getTo();
        // Obrót głową i opadanie (grawitacja) są dozwolone.
        if (from.getX() == to.getX() && from.getZ() == to.getZ() && to.getY() <= from.getY()) return;
        Location back = from.clone();
        back.setYaw(to.getYaw());
        back.setPitch(to.getPitch());
        e.setTo(back);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (!auth.isLocked(e.getPlayer())) return;
        String label = e.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT)
                .replaceFirst("^logowanie:", "");
        if (ALLOWED.contains(label)) return;
        e.setCancelled(true);
        e.getPlayer().sendMessage(plugin.settings().message("najpierw-zaloguj"));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) { block(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent e) { block(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickup(EntityPickupItemEvent e) { block(e.getEntity(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onOpen(InventoryOpenEvent e) { block(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) { block(e.getWhoClicked(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent e) { block(e.getWhoClicked(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwap(PlayerSwapHandItemsEvent e) { block(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreak(BlockBreakEvent e) { block(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent e) { block(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) { block(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntity(PlayerInteractEntityEvent e) { block(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractAt(PlayerInteractAtEntityEvent e) { block(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) { block(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBucketFill(PlayerBucketFillEvent e) { block(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) { block(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onConsume(PlayerItemConsumeEvent e) { block(e.getPlayer(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent e) { block(e.getEntity(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAttack(EntityDamageByEntityEvent e) {
        block(e.getDamager(), e);
        if (e.getDamager() instanceof Projectile p && p.getShooter() instanceof Player shooter) block(shooter, e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFood(FoodLevelChangeEvent e) { block(e.getEntity(), e); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTarget(EntityTargetEvent e) { block(e.getTarget(), e); }
}
