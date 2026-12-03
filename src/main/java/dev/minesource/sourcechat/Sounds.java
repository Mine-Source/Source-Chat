package dev.minesource.sourcechat;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Sonidos configurables (sounds.yml): "clave volumen tono". Vacío o "none" = sin sonido. */
final class Sounds {

    private record S(String key, float vol, float pitch) {
    }

    private final SourceChat plugin;
    private volatile Map<String, S> map = Map.of();
    private volatile boolean enabled = true;

    Sounds(SourceChat plugin) {
        this.plugin = plugin;
    }

    void load() {
        YamlConfiguration y = Cfg.load(plugin, "sounds.yml");
        enabled = y.getBoolean("enabled", true);
        Map<String, S> m = new HashMap<>();
        var sec = y.getConfigurationSection("sounds");
        if (sec != null) {
            for (String id : sec.getKeys(false)) {
                String v = sec.getString(id, "").trim();
                if (v.isEmpty() || v.equalsIgnoreCase("none")) continue;
                String[] p = v.split("\\s+");
                try {
                    float vol = p.length > 1 ? Float.parseFloat(p[1]) : 1f;
                    float pitch = p.length > 2 ? Float.parseFloat(p[2]) : 1f;
                    m.put(id.toLowerCase(Locale.ROOT), new S(p[0].toLowerCase(Locale.ROOT), vol, pitch));
                } catch (NumberFormatException ex) {
                    plugin.getLogger().warning("sounds.yml: valor inválido en '" + id + "': " + v);
                }
            }
        }
        map = m;
    }

    /** Reproduce un sonido por id (respeta la preferencia de sonidos del jugador). */
    void play(Player p, String id) {
        if (!enabled || p == null) return;
        S s = map.get(id);
        if (s == null) return;
        Profile pr = plugin.profiles().of(p);
        if (!pr.sounds) return;
        p.playSound(p.getLocation(), s.key(), s.vol(), s.pitch());
    }

    /** Igual que play() pero seguro desde cualquier hilo. */
    void playAsync(Player p, String id) {
        if (!plugin.isEnabled()) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) play(p, id);
        });
    }

    /** Sonido crudo "clave vol pitch" (para anuncios y bienvenidas). */
    static void raw(Player p, String spec) {
        if (spec == null || spec.isBlank() || spec.equalsIgnoreCase("none")) return;
        String[] a = spec.trim().split("\\s+");
        try {
            p.playSound(p.getLocation(), a[0].toLowerCase(Locale.ROOT), a.length > 1 ? Float.parseFloat(a[1]) : 1f,
                    a.length > 2 ? Float.parseFloat(a[2]) : 1f);
        } catch (NumberFormatException ignored) {
            // formato inválido: se ignora
        }
    }
}
