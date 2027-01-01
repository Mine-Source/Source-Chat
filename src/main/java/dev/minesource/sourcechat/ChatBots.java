package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import org.bukkit.configuration.InvalidConfigurationException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Respuestas automáticas y ligeras para preguntas frecuentes.
 * Las coincidencias siguen siendo literales para evitar regex costosas o ReDoS.
 * Los botones solo ejecutan comandos al hacer clic y pasan por una allowlist explícita.
 */
final class ChatBots {
    private static final int MAX_TRIGGERS = 200;
    private static final int MAX_MATCHES_PER_TRIGGER = 20;
    private static final int MAX_COOLDOWN_ENTRIES = 8192;
    private static final Set<String> NEVER_ALLOWED = Set.of(
            "op", "deop", "stop", "restart", "reload", "rl", "minecraft", "paper", "bukkit", "spigot", "purpur",
            "execute", "function", "schedule", "permission", "permissions", "perms", "lp", "luckperms", "plugman", "papi",
            "ban", "ban-ip", "pardon", "pardon-ip", "kick", "mute", "unmute", "tempban", "tempipban", "warn", "unban",
            "gamemode", "gm", "gms", "gmc", "gma", "gmsp", "tp", "teleport", "tphere", "tpo", "tpohere", "tppos",
            "give", "item", "clear", "effect", "enchant", "xp", "experience", "attribute", "damage", "kill", "summon",
            "setblock", "fill", "clone", "place", "loot", "advancement", "scoreboard", "team", "bossbar", "particle",
            "playsound", "stopsound", "title", "tellraw", "say", "broadcast", "broadcastworld", "sudo", "console",
            "server", "whitelist", "save-all", "save-off", "save-on", "debug", "datapack", "worldborder", "forceload",
            "difficulty", "time", "weather", "setworldspawn", "spawnpoint", "gamerule", "recipe", "msg", "m", "w",
            "tell", "whisper", "reply", "r", "helpop", "staffchat", "sc", "schat", "sourceadmin", "sourcecore", "multiverse",
            "mv", "worldedit", "we", "fawe", "worldguard", "wg");
    private static final Set<String> NEVER_ALLOWED_COMMANDS = Set.of(
            "sourcechat reload", "sourcechat modules", "sourcechat module", "sourcechat admin",
            "sourcechat filter", "sourcechat logs", "sourcechat actions", "sourcechat delmsg",
            "chatgame start", "chatgame stop", "chatgame restart");
    private final SourceChat plugin;
    private final File file;
    private final ChatBotFlows flows;
    private final ConcurrentMap<String, Long> cooldowns = new ConcurrentHashMap<>();
    private volatile YamlConfiguration config = new YamlConfiguration();
    private volatile List<String> triggerIds = List.of();
    private volatile java.util.Map<String, List<java.util.regex.Pattern>> triggerPatterns = java.util.Map.of();
    private final Set<String> warnedRegex = ConcurrentHashMap.newKeySet();

    ChatBots(SourceChat plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "chat-bots.yml");
        this.flows = new ChatBotFlows(plugin);
    }

    void load() {
        flows.load();
        if (!file.exists()) {
            try {
                plugin.saveResource("chat-bots.yml", false);
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("No se encontró el recurso chat-bots.yml; los ChatBots permanecerán desactivados hasta configurarlo.");
            }
        }
        YamlConfiguration next = new YamlConfiguration();
        try {
            if (file.isFile()) next.load(file);
            else {
                try (InputStream resource = plugin.getResource("chat-bots.yml")) {
                    if (resource != null) next.load(new InputStreamReader(resource, StandardCharsets.UTF_8));
                }
            }
        } catch (IOException | InvalidConfigurationException ex) {
            plugin.getLogger().severe("chat-bots.yml está dañado o no se puede leer; se conserva intacto y se desactivan los ChatBots: " + ex.getMessage());
            config = new YamlConfiguration();
            triggerIds = List.of();
            triggerPatterns = java.util.Map.of();
            return;
        }
        applyBundledDefaults(next);
        ConfigurationSection triggers = next.getConfigurationSection("triggers");
        triggerIds = triggers == null ? List.of() : triggers.getKeys(false).stream()
                .filter(id -> id != null && id.length() <= 64).limit(MAX_TRIGGERS).toList();
        java.util.Map<String, List<java.util.regex.Pattern>> compiledPatterns = new java.util.HashMap<>();
        if (triggers != null) {
            if (triggers.getKeys(false).size() > MAX_TRIGGERS) {
                plugin.getLogger().warning("chat-bots.yml: máximo " + MAX_TRIGGERS + " reglas; las restantes se ignoran.");
            }
            for (String id : triggerIds) {
                if (id == null || id.length() > 64) {
                    plugin.getLogger().warning("chat-bots.yml: se ignora una regla con identificador demasiado largo.");
                    continue;
                }
                ConfigurationSection bot = triggers.getConfigurationSection(id);
                if (bot == null) continue;
                String mode = java.util.Objects.requireNonNullElse(bot.getString("mode", "contains"), "contains").toLowerCase(Locale.ROOT);
                if (!mode.equals("exact") && !mode.equals("starts-with") && !mode.equals("contains") && !mode.equals("regex")) {
                    plugin.getLogger().warning("chat-bots.yml: modo inválido para '" + id + "'; se usa contains.");
                    bot.set("mode", "contains");
                    mode = "contains";
                }
                if (mode.equals("regex")) {
                    List<java.util.regex.Pattern> patterns = new java.util.ArrayList<>();
                    for (String expression : bot.getStringList("match").stream().limit(MAX_MATCHES_PER_TRIGGER).toList()) {
                        if (expression == null || expression.isBlank() || expression.length() > 128) continue;
                        java.util.regex.Pattern pattern = Filters.Rx.compile(expression, true,
                                why -> plugin.getLogger().warning("chat-bots.yml: Regex inválida en '" + id + "': " + why));
                        if (pattern != null) patterns.add(pattern);
                    }
                    compiledPatterns.put(id, List.copyOf(patterns));
                }
                if (bot.getStringList("match").isEmpty() || bot.getStringList("response").isEmpty()) {
                    plugin.getLogger().warning("chat-bots.yml: '" + id + "' no tiene match o response; se ignora.");
                }
                if (bot.getStringList("match").size() > MAX_MATCHES_PER_TRIGGER) {
                    plugin.getLogger().warning("chat-bots.yml: '" + id + "' supera el máximo de " + MAX_MATCHES_PER_TRIGGER + " frases; las restantes se ignoran.");
                }
                if (bot.getMapList("buttons").size() > 5) {
                    plugin.getLogger().warning("chat-bots.yml: '" + id + "' supera el máximo de 5 botones; solo se mostrarán los primeros 5.");
                }
            }
        }
        config = next;
        triggerPatterns = java.util.Map.copyOf(compiledPatterns);
        // Retain active cooldowns across /sourcechat reload; only plugin shutdown clears them.
    }

    /**
     * Añade claves nuevas del recurso sin sobrescribir las personalizaciones existentes.
     * Se hace en memoria: una configuración antigua o malformada nunca se reemplaza en disco.
     */
    private void applyBundledDefaults(YamlConfiguration target) {
        try (InputStream resource = plugin.getResource("chat-bots.yml")) {
            if (resource == null) return;
            YamlConfiguration defaults = new YamlConfiguration();
            try (Reader reader = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
                defaults.load(reader);
            }
            target.setDefaults(defaults);
            target.options().copyDefaults(true);
        } catch (IOException | InvalidConfigurationException ex) {
            plugin.getLogger().warning("chat-bots.yml: no se pudieron cargar los valores predeterminados: " + ex.getMessage());
        }
    }

    /** Devuelve true cuando el mensaje se consume y se responde de forma privada al jugador. */
    boolean respond(Player player, String message) {
        if (player == null || message == null || message.isBlank()) return false;
        // Active multi-step conversations must remain private even if the FAQ file is
        // malformed or the ChatBots module is disabled during a reload.
        if (flows.hasActiveSession(player)) return flows.respond(player, message);
        if (!plugin.settings().module("chatbots") || !config.getBoolean("enabled", false)) return false;
        if (flows.respond(player, message)) return true;
        ConfigurationSection triggers = config.getConfigurationSection("triggers");
        if (triggers == null) return false;
        String input = message.strip().toLowerCase(Locale.ROOT);
        long now = System.nanoTime();
        for (String id : triggerIds) {
            ConfigurationSection bot = triggers.getConfigurationSection(id);
            if (bot == null || !bot.getBoolean("enabled", true)
                    || bot.getStringList("match").isEmpty() || bot.getStringList("response").isEmpty()) continue;
            String permission = bot.getString("permission", "");
            if (permission.length() > 128 || (!permission.isBlank() && !player.hasPermission(permission))) continue;
            boolean match = false;
            String mode = java.util.Objects.requireNonNullElse(bot.getString("mode", "contains"), "contains").toLowerCase(Locale.ROOT);
            if (mode.equals("regex")) {
                for (java.util.regex.Pattern pattern : triggerPatterns.getOrDefault(id, List.of())) {
                    int[] budget = {50_000 + Math.min(input.length(), 4096) * 200};
                    try {
                        if (pattern.matcher(new Filters.Guard(input, budget)).find()) {
                            match = true;
                            break;
                        }
                    } catch (IllegalStateException | StackOverflowError ex) {
                        if (warnedRegex.add(id)) plugin.getLogger().warning("chat-bots.yml: Regex de '" + id + "' agotó su presupuesto; se ignora la coincidencia.");
                    }
                }
            } else {
                for (String candidate : bot.getStringList("match").stream().limit(MAX_MATCHES_PER_TRIGGER).toList()) {
                    if (candidate == null || candidate.length() > 128) continue;
                    String needle = candidate.strip().toLowerCase(Locale.ROOT);
                    if (needle.isEmpty()) continue;
                    if ((mode.equals("exact") && input.equals(needle))
                            || (mode.equals("starts-with") && input.startsWith(needle))
                            || (mode.equals("contains") && input.contains(needle))) {
                        match = true;
                        break;
                    }
                }
            }
            if (!match) continue;
            long wait = java.util.concurrent.TimeUnit.SECONDS.toNanos(Math.max(0, Math.min(3600, bot.getLong("cooldown-seconds", 5))));
            String key = player.getUniqueId() + ":" + id.toLowerCase(Locale.ROOT);
            if (wait > 0L) {
                synchronized (cooldowns) {
                    Long previous = cooldowns.get(key);
                    if (previous != null && now - previous < wait) return true;
                    if (previous == null && cooldowns.size() >= MAX_COOLDOWN_ENTRIES) {
                        long retention = java.util.concurrent.TimeUnit.HOURS.toNanos(1);
                        cooldowns.entrySet().removeIf(entry -> now - entry.getValue() >= retention);
                        if (cooldowns.size() >= MAX_COOLDOWN_ENTRIES) {
                            // Fail open to ordinary chat rather than growing an unbounded per-player map.
                            return false;
                        }
                    }
                    cooldowns.put(key, now);
                }
            }

            List<String> response = bot.getStringList("response");
            int sent = 0;
            for (String line : response) {
                if (sent++ >= 10) break;
                sendLine(player, id, line);
            }
            sendButtons(player, id, bot);
            return true;
        }
        return false;
    }

    private void sendLine(Player player, String id, String line) {
        String safeLine = line.length() > 1000 ? line.substring(0, 1000) : line;
        try {
            Component component = Text.MM.deserialize(safeLine, Placeholder.unparsed("player", player.getName()));
            player.sendMessage(component);
        } catch (RuntimeException ex) {
            player.sendMessage(Component.text(safeLine.replaceAll("<[^>]*>", "")));
            plugin.getLogger().warning("chat-bots.yml: no se pudo interpretar una respuesta del bot '" + id + "'.");
        }
    }

    private void sendButtons(Player player, String id, ConfigurationSection bot) {
        List<java.util.Map<?, ?>> buttons = bot.getMapList("buttons");
        if (buttons.isEmpty()) return;
        int sent = 0;
        for (java.util.Map<?, ?> button : buttons) {
            if (sent++ >= 5) break;
            Object rawLabel = button.get("label");
            Object rawCommand = button.get("command");
            Object rawSuggestion = button.get("suggest-command");
            boolean suggest = rawCommand == null && rawSuggestion != null;
            Object rawAction = suggest ? rawSuggestion : rawCommand;
            if (rawLabel == null || rawAction == null) continue;
            String label = String.valueOf(rawLabel);
            String command = normalizeClickCommand(String.valueOf(rawAction));
            Set<String> allowed = config.getStringList(suggest ? "allowed-suggest-commands" : "allowed-click-commands").stream().limit(100)
                    .map(ChatBots::normalizeClickCommand)
                    .filter(s -> !s.isEmpty() && !NEVER_ALLOWED.contains(s.split(" ", 2)[0]))
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
            if (label.isBlank() || label.length() > 80 || !isSafeClickCommand(command, allowed)) {
                plugin.getLogger().warning("chat-bots.yml: botón inválido o comando no permitido en '" + id + "'.");
                continue;
            }
            Object rawHover = button.get("hover");
            String hover = rawHover == null ? "Haz clic para ejecutar o sugerir el comando." : String.valueOf(rawHover);
            if (hover.length() > 160) hover = hover.substring(0, 160);
            try {
                Component component = Text.MM.deserialize(label,
                        Placeholder.unparsed("player", player.getName()));
                ClickEvent click = suggest ? ClickEvent.suggestCommand("/" + command) : ClickEvent.runCommand("/" + command);
                component = component.clickEvent(click)
                        .hoverEvent(HoverEvent.showText(Text.MM.deserialize(hover)));
                player.sendMessage(component);
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("chat-bots.yml: no se pudo interpretar un botón del bot '" + id + "'.");
            }
        }
    }

    static boolean isSafeClickCommand(String command, Set<String> allowedCommands) {
        String normalized = normalizeClickCommand(command);
        if (normalized.isEmpty() || normalized.length() > 120 || allowedCommands == null) return false;
        String root = normalized.split(" ", 2)[0];
        return !NEVER_ALLOWED.contains(root) && !NEVER_ALLOWED_COMMANDS.contains(normalized)
                && !(root.equals("sourcechat") && !normalized.equals("sourcechat"))
                && !(root.equals("chatgame") && !normalized.equals("chatgame stats"))
                && !(Set.of("mail", "correo", "mailbox").contains(root)
                && !Set.of("mail inbox", "correo inbox", "mailbox inbox").contains(normalized))
                && allowedCommands.contains(normalized);
    }

    static String normalizeClickCommand(String command) {
        if (command == null || command.isBlank() || command.length() > 120
                || !command.matches("[A-Za-z0-9_ -]+")) return "";
        return command.strip().toLowerCase(Locale.ROOT).replaceAll(" +", " ");
    }

    boolean hasActiveSession(Player player) {
        return flows.hasActiveSession(player);
    }

    void forget(UUID playerId) {
        flows.forget(playerId);
        String prefix = playerId + ":";
        cooldowns.keySet().removeIf(key -> key.startsWith(prefix));
    }

    void stop() {
        cooldowns.clear();
        triggerIds = List.of();
        triggerPatterns = java.util.Map.of();
        flows.stop();
    }
}
