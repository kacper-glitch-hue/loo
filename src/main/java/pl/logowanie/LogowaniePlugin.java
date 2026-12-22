package pl.logowanie;

import com.github.retrooper.packetevents.PacketEvents;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Logger;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import pl.logowanie.auth.*;
import pl.logowanie.premium.MojangClient;
import pl.logowanie.premium.PremiumListener;
import pl.logowanie.storage.AccountStore;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;

public final class LogowaniePlugin extends JavaPlugin {
    private Settings settings;
    private AccountStore store;
    private AuthService auth;
    private PremiumListener premium;
    private PasswordLogFilter logFilter;
    private final ExecutorService hasher = Executors.newFixedThreadPool(2);

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = new Settings(this);
        logFilter = new PasswordLogFilter();
        logFilter.start();
        ((Logger) LogManager.getRootLogger()).get().addFilter(logFilter);

        getDataFolder().mkdirs();
        store = new AccountStore(getDataFolder().toPath().resolve("users.db"));
        store.load().whenComplete((ok, error) -> {
            if (error != null) getLogger().log(Level.SEVERE, "Błąd bazy danych! Nikt nie zostanie wpuszczony.", error);
        });

        MojangClient mojang = new MojangClient();
        premium = new PremiumListener(this, store, mojang);
        PacketEvents.getAPI().getEventManager().registerListener(premium);
        auth = new AuthService(this, store, premium);
        getServer().getPluginManager().registerEvents(new ProtectionListener(this, auth, store), this);

        Commands commands = new Commands(this, auth, store, mojang);
        for (String name : getDescription().getCommands().keySet()) {
            PluginCommand command = getCommand(name);
            if (command != null) command.setExecutor(commands);
        }
        if (getServer().getOnlineMode()) {
            getLogger().warning("online-mode=true: tryb /premium jest wyłączony. Ustaw online-mode=false.");
        }
        // Po przeładowaniu serwera nie wiemy, kto był zalogowany.
        for (Player p : getServer().getOnlinePlayers()) p.kick(settings.message("kick-restart"));
    }

    @Override
    public void onDisable() {
        if (auth != null) auth.shutdown();
        if (premium != null) PacketEvents.getAPI().getEventManager().unregisterListener(premium);
        hasher.shutdown();
        if (store != null) store.close();
        if (logFilter != null) ((Logger) LogManager.getRootLogger()).get().removeFilter(logFilter);
    }

    /** Powrót na główny wątek serwera. */
    public void sync(Runnable task) {
        if (isEnabled()) getServer().getScheduler().runTask(this, task);
    }

    public Settings settings() { return settings; }
    public ExecutorService hasher() { return hasher; }
}
