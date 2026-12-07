package dev.minesource.sourcechat;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/** Carga y migración segura de YAML. Los mapas configurables se migran completos, nunca clave por clave. */
final class Cfg {
    static final int VERSION = 14;
    private static final Set<String> USER_MAPS = Set.of(
            "channels.list", "custom-placeholders", "emojis", "games.trivia", "chat.formats",
            "world-chat.groups", "joinquit.profiles", "motd.profiles");

    private Cfg() {}

    static YamlConfiguration load(SourceChat plugin, String rel) {
        File file = new File(plugin.getDataFolder(), rel);
        if (!file.exists() && plugin.getResource(rel) != null) {
            File parent = file.getParentFile();
            if (parent != null) parent.mkdirs();
            plugin.saveResource(rel, false);
        }
        if (file.exists()) {
            YamlConfiguration yaml = new YamlConfiguration();
            try {
                yaml.load(file);
                return yaml;
            } catch (IOException | InvalidConfigurationException ex) {
                plugin.getLogger().log(Level.SEVERE, "YAML inválido en " + rel + ": " + ex.getMessage());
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

    static void warnUnknown(SourceChat plugin, String rel, YamlConfiguration yaml) {
        YamlConfiguration defaults = defaults(plugin, rel);
        if (defaults.getKeys(false).isEmpty()) return;
        for (String key : yaml.getKeys(false)) {
            if (!defaults.contains(key)) plugin.getLogger().warning(rel + ": clave desconocida '" + key + "' (se ignora).");
        }
    }

    /** Añade valores nuevos sin pisar ajustes existentes y migra los perfiles antiguos al único config.yml. */
    static YamlConfiguration loadMainConfig(File source) throws IOException, InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(source);
        return yaml;
    }

    static void migrate(SourceChat plugin) {
        File mainConfig = new File(plugin.getDataFolder(), "config.yml");
        try {
            loadMainConfig(mainConfig);
        } catch (IOException | InvalidConfigurationException ex) {
            plugin.getLogger().severe("config.yml está dañado o no se puede leer; se conserva sin sobrescribir y se cancela el arranque: " + ex.getMessage());
            throw new IllegalStateException("No se pudo cargar config.yml de forma segura.", ex);
        }
        FileConfiguration config = plugin.getConfig();
        int current = config.getInt("config-version", 0);
        if (current >= VERSION) return;

        // Antes, modules.motd controlaba tanto los anuncios públicos como la bienvenida privada.
        if (!config.contains("modules.joinquit")) {
            config.set("modules.joinquit", config.getBoolean("modules.motd", true));
        }
        if (!config.contains("modules.motd")) config.set("modules.motd", true);

        if (config.contains("motd.log-to-console") && !config.contains("joinquit.log-to-console")) {
            config.set("joinquit.log-to-console", config.getBoolean("motd.log-to-console", true));
        }
        config.set("motd.log-to-console", null);

        YamlConfiguration defaults = defaults(plugin, "config.yml");
        // Los mapas configurables se copian como una unidad; evita que solo se añada su primera entrada.
        for (String map : USER_MAPS) {
            ConfigurationSection section = defaults.getConfigurationSection(map);
            if (!config.contains(map) && section != null) copySection(section, config, map);
        }
        for (String key : defaults.getKeys(true)) {
            if (defaults.isConfigurationSection(key) || config.contains(key)) continue;
            boolean mapKey = false;
            for (String map : USER_MAPS) {
                if (key.startsWith(map + ".")) { mapKey = true; break; }
            }
            if (!mapKey) config.set(key, defaults.get(key));
        }

        // SourceCosmetics ahora renderiza el tag después del nombre. Migra los formatos
        // predeterminados/anteriores que tenían el tag delante y añade el tag al formato TAB.
        String tabFormat = config.getString("namesync.tab-format", "");
        if ("<prefix><name>".equals(tabFormat)) config.set("namesync.tab-format", "<prefix><name> <tag>");
        List<Map<?, ?>> chatFormats = config.getMapList("chat.formats");
        for (int i = 0; i < chatFormats.size(); i++) {
            Object raw = chatFormats.get(i).get("format");
            if (raw instanceof String format) {
                String migrated = tagAfterName(format);
                if (!migrated.equals(format)) config.set("chat.formats." + i + ".format", migrated);
            }
        }

        importLegacyProfiles(plugin, config, "joinquit");
        importLegacyProfiles(plugin, config, "motd");

        config.set("config-version", VERSION);
        plugin.saveConfig();
        plugin.getLogger().info("config.yml actualizado a la versión " + VERSION
                + "; los perfiles Join/Quit y MOTD antiguos se copiaron al archivo principal. Las carpetas anteriores se conservaron como respaldo.");
    }

    /** Reordena solo formatos que usan el contrato antiguo prefix + tag + nombre. */
    static String tagAfterName(String format) {
        if (format == null || !format.contains("<prefix><tag>")) return format == null ? "" : format;
        String migrated = format.replace("<prefix><tag>", "<prefix>");
        String[] separators = {
                "</click></hover> <dark_gray>›",
                "</hover> <dark_gray>›",
                "</hover> <gray>›",
                " <dark_gray>›",
                " <gray>›"
        };
        for (String separator : separators) {
            if (migrated.contains(separator)) {
                return migrated.replace(separator, separator.replace(" <dark_gray>›", " <tag><dark_gray>›").replace(" <gray>›", " <tag><gray>›"));
            }
        }
        // No se reconoce un separador seguro: conserva el formato original en lugar de perder el tag.
        return format;
    }


    private static void importLegacyProfiles(SourceChat plugin, FileConfiguration config, String directory) {
        File folder = new File(plugin.getDataFolder(), directory);
        File[] files = folder.listFiles((dir, name) -> name.toLowerCase(java.util.Locale.ROOT).endsWith(".yml"));
        if (files == null) return;
        for (File file : files) {
            String id = file.getName().substring(0, file.getName().length() - 4);
            if (!id.matches("[a-zA-Z0-9_-]{1,32}")) {
                plugin.getLogger().warning("Se omite el perfil antiguo con nombre inválido: " + file.getName());
                continue;
            }
            YamlConfiguration old = new YamlConfiguration();
            try {
                old.load(file);
            } catch (IOException | InvalidConfigurationException ex) {
                plugin.getLogger().warning("No se pudo migrar " + directory + "/" + file.getName()
                        + " porque su YAML está dañado. El archivo original se conserva: " + ex.getMessage());
                continue;
            }
            String joinBase = "joinquit.profiles." + id;
            String motdBase = "motd.profiles." + id;

            String permission = old.getString("permission", "");
            String joinPermission = permission.replace("sourcechat.motd.vip", "sourcechat.joinquit.vip")
                    .replace("sourcechat.motd.staff", "sourcechat.joinquit.staff");
            config.set(joinBase + ".priority", old.getInt("priority", 0));
            config.set(joinBase + ".permission", joinPermission);
            config.set(joinBase + ".join.messages", old.getStringList("join.messages"));
            config.set(joinBase + ".join.first-messages", old.getStringList("join.first-messages"));
            copy(old, config, "join.players", joinBase + ".join.players");
            config.set(joinBase + ".quit.messages", old.getStringList("quit.messages"));
            copy(old, config, "quit.players", joinBase + ".quit.players");

            config.set(motdBase + ".priority", old.getInt("priority", 0));
            config.set(motdBase + ".permission", permission);
            config.set(motdBase + ".messages", old.getStringList("join.private"));
            copy(old, config, "join.title", motdBase + ".title");
            config.set(motdBase + ".actionbar", old.getString("join.actionbar", ""));
            copy(old, config, "join.bossbar", motdBase + ".bossbar");
            config.set(motdBase + ".sound", old.getString("join.sound", ""));
            config.set(motdBase + ".commands", old.getStringList("join.commands"));
            copy(old, config, "join.toast", motdBase + ".toast");
            ConfigurationSection image = old.getConfigurationSection("join.image");
            if (image == null) image = old.getConfigurationSection("join.avatar");
            if (image != null) {
                copySection(image, config, motdBase + ".image");
                config.set(motdBase + ".image.show-to", "self"); // MOTD is always private.
            }

            plugin.getLogger().info("Perfil migrado a config.yml: " + directory + "/" + file.getName());
        }
    }

    private static void copy(YamlConfiguration source, FileConfiguration target, String from, String to) {
        ConfigurationSection section = source.getConfigurationSection(from);
        if (section != null) copySection(section, target, to);
    }

    private static void copySection(ConfigurationSection source, FileConfiguration target, String destination) {
        for (String key : source.getKeys(false)) {
            ConfigurationSection child = source.getConfigurationSection(key);
            if (child != null) copySection(child, target, destination + "." + key);
            else target.set(destination + "." + key, source.get(key));
        }
    }
}
