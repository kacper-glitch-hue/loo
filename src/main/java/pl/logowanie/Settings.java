package pl.logowanie;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.configuration.ConfigurationSection;

import java.util.HashMap;
import java.util.Map;

/** Niezmienna kopia konfiguracji, bezpieczna do czytania z wątków sieciowych. */
public final class Settings {
    private record Snapshot(int timeout, boolean blackout, int minPassword, int maxFailures,
                            Map<String, String> messages) {}

    private final LogowaniePlugin plugin;
    private volatile Snapshot data;

    public Settings(LogowaniePlugin plugin) {
        this.plugin = plugin;
        load();
    }

    public void load() {
        plugin.reloadConfig();
        var config = plugin.getConfig();
        Map<String, String> messages = new HashMap<>();
        ConfigurationSection section = config.getConfigurationSection("wiadomosci");
        if (section != null) {
            for (String key : section.getKeys(false)) messages.put(key, section.getString(key, key));
        }
        data = new Snapshot(Math.max(5, config.getInt("czas-na-logowanie", 60)),
                config.getBoolean("blackout", true),
                Math.max(1, config.getInt("min-dlugosc-hasla", 5)),
                Math.max(1, config.getInt("max-nieudanych-prob", 5)),
                Map.copyOf(messages));
    }

    public int timeout() { return data.timeout(); }
    public boolean blackout() { return data.blackout(); }
    public int minPassword() { return data.minPassword(); }
    public int maxFailures() { return data.maxFailures(); }

    /** @param replacements pary: klucz, wartość */
    public Component message(String key, String... replacements) {
        String text = data.messages().getOrDefault(key, key);
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            text = text.replace("{" + replacements[i] + "}", replacements[i + 1]);
        }
        return LegacyComponentSerializer.legacyAmpersand().deserialize(text);
    }
}
