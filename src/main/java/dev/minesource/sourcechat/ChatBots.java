package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.HashMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Respuestas automáticas y ligeras para preguntas frecuentes.
 * Usa coincidencias literales (no regex) para evitar patrones costosos o ReDoS.
 */
final class ChatBots {
    private final SourceChat plugin;
    private final File file;
    private final Map<String, Long> cooldowns = new HashMap<>();
    private volatile YamlConfiguration config = new YamlConfiguration();

    ChatBots(SourceChat plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "chat-bots.yml");
    }

    void load() {
        if (!file.exists() && plugin.getResource("chat-bots.yml") != null) {
            plugin.saveResource("chat-bots.yml", false);
        }
        YamlConfiguration next = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection triggers = next.getConfigurationSection("triggers");
        if (triggers != null) {
            for (String id : triggers.getKeys(false)) {
                ConfigurationSection bot = triggers.getConfigurationSection(id);
                if (bot == null) continue;
                String mode = bot.getString("mode", "contains").toLowerCase(Locale.ROOT);
                if (!mode.equals("exact") && !mode.equals("starts-with") && !mode.equals("contains")) {
                    plugin.getLogger().warning("chat-bots.yml: modo inválido para '" + id + "'; se usa contains.");
                    bot.set("mode", "contains");
                }
                if (bot.getStringList("match").isEmpty() || bot.getStringList("response").isEmpty()) {
                    plugin.getLogger().warning("chat-bots.yml: '" + id + "' no tiene match o response; se ignora.");
                }
            }
        }
        config = next;
        cooldowns.clear();
    }

    /** Devuelve true cuando el mensaje se consume y se responde de forma privada al jugador. */
    boolean respond(Player player, String message) {
        if (!plugin.settings().module("chatbots") || !config.getBoolean("enabled", false) || message == null || message.isBlank()) return false;
        ConfigurationSection triggers = config.getConfigurationSection("triggers");
        if (triggers == null) return false;
        String input = message.strip().toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        for (String id : triggers.getKeys(false)) {
            ConfigurationSection bot = triggers.getConfigurationSection(id);
            if (bot == null || !bot.getBoolean("enabled", true)
                    || bot.getStringList("match").isEmpty() || bot.getStringList("response").isEmpty()) continue;
            String permission = bot.getString("permission", "");
            if (!permission.isBlank() && !player.hasPermission(permission)) continue;
            boolean match = false;
            for (String candidate : bot.getStringList("match")) {
                String needle = candidate.strip().toLowerCase(Locale.ROOT);
                if (needle.isEmpty()) continue;
                String mode = bot.getString("mode", "contains").toLowerCase(Locale.ROOT);
                if ((mode.equals("exact") && input.equals(needle))
                        || (mode.equals("starts-with") && input.startsWith(needle))
                        || (mode.equals("contains") && input.contains(needle))) {
                    match = true;
                    break;
                }
            }
            if (!match) continue;
            long wait = Math.max(0, Math.min(3600, bot.getLong("cooldown-seconds", 5))) * 1000L;
            String key = player.getUniqueId() + ":" + id.toLowerCase(Locale.ROOT);
            Long previous = cooldowns.get(key);
            if (previous != null && now - previous < wait) return true;
            cooldowns.put(key, now);
            List<String> response = bot.getStringList("response");
            int sent = 0;
            for (String line : response) {
                if (sent++ >= 10) break;
                String safeLine = line.length() > 1000 ? line.substring(0, 1000) : line;
                try {
                    Component component = Text.MM.deserialize(safeLine, Placeholder.unparsed("player", player.getName()));
                    player.sendMessage(component);
                } catch (RuntimeException ex) {
                    player.sendMessage(Component.text(safeLine.replaceAll("<[^>]*>", "")));
                    plugin.getLogger().warning("chat-bots.yml: no se pudo interpretar una respuesta del bot '" + id + "'.");
                }
            }
            return true;
        }
        return false;
    }

    void forget(UUID playerId) {
        String prefix = playerId + ":";
        cooldowns.keySet().removeIf(key -> key.startsWith(prefix));
    }

    void stop() {
        cooldowns.clear();
    }
}
