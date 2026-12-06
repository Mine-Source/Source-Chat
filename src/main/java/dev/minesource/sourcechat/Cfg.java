package dev.minesource.sourcechat;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.logging.Level;

/**
 * Carga segura de YAML: crea solo los archivos que faltan (nunca pisa los del usuario), valida la sintaxis,
 * avisa de errores y usa la copia del .jar si el archivo está roto. También migra config.yml entre versiones.
 */
final class Cfg {

    static final int VERSION = 10;

    /** Secciones donde las claves las define el usuario: no se rellenan con valores por defecto. */
    private static final Set<String> USER_MAPS = Set.of("channels.list", "custom-placeholders", "emojis", "games.trivia", "chat.formats", "world-chat.groups");

    private Cfg() {
    }

    static YamlConfiguration load(SourceChat plugin, String rel) {
        File f = new File(plugin.getDataFolder(), rel);
        if (!f.exists() && plugin.getResource(rel) != null) {
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            plugin.saveResource(rel, false);
        }
        if (f.exists()) {
            YamlConfiguration y = new YamlConfiguration();
            try {
                y.load(f);
                return y;
            } catch (IOException | InvalidConfigurationException ex) {
                plugin.getLogger().log(Level.SEVERE, "YAML inválido en " + rel + " (se usan los valores por defecto hasta que lo corrijas): "
                        + ex.getMessage());
            }
        }
        return defaults(plugin, rel);
    }

    static YamlConfiguration defaults(SourceChat plugin, String rel) {
        try (InputStream in = plugin.getResource(rel)) {
            if (in == null) return new YamlConfiguration();
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException ex) {
            return new YamlConfiguration();
        }
    }

    /** Avisa de claves de primer nivel que no existen en la plantilla del .jar. */
    static void warnUnknown(SourceChat plugin, String rel, YamlConfiguration y) {
        YamlConfiguration d = defaults(plugin, rel);
        if (d.getKeys(false).isEmpty()) return;
        for (String k : y.getKeys(false)) {
            if (!d.contains(k)) plugin.getLogger().warning(rel + ": clave desconocida '" + k + "' (se ignora).");
        }
    }

    /** Añade a config.yml las claves nuevas de esta versión sin tocar nada de lo que el usuario ya tiene. */
    static void migrate(SourceChat plugin) {
        FileConfiguration c = plugin.getConfig();
        int current = c.getInt("config-version", 0);
        if (current >= VERSION) return;
        // Rename the old join/quit module and settings to the player MOTD module.
        if (c.contains("modules.joinquit") && !c.contains("modules.motd")) {
            c.set("modules.motd", c.getBoolean("modules.joinquit"));
        }
        c.set("modules.joinquit", null);
        if (c.contains("joinquit.log-to-console") && !c.contains("motd.log-to-console")) {
            c.set("motd.log-to-console", c.get("joinquit.log-to-console"));
        }
        c.set("joinquit", null);
        c.set("welcome", null);
        YamlConfiguration d = defaults(plugin, "config.yml");
        int added = 0;
        for (String key : d.getKeys(true)) {
            if (d.isConfigurationSection(key) || c.contains(key)) continue;
            boolean skip = false;
            for (String um : USER_MAPS) {
                if (key.startsWith(um + ".") && c.contains(um)) {
                    skip = true;
                    break;
                }
            }
            if (skip) continue;
            c.set(key, d.get(key));
            added++;
        }
        c.set("config-version", VERSION);
        plugin.saveConfig();
        plugin.getLogger().info("config.yml actualizado a la versión " + VERSION + " (" + added + " claves nuevas; tus valores no se tocaron).");
    }
}
