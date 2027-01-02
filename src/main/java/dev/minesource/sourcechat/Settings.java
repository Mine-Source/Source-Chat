package dev.minesource.sourcechat;

import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Valores de config cacheados (lectura rápida y segura desde el hilo asíncrono del chat) + textos traducidos. */
final class Settings {

    record Format(String permission, String format, List<String> worlds, int priority) {
    }

    /** Placeholder personalizado: configuración neutral de texto y acciones. */
    record Custom(String trigger, String text, String hover, String clickAction, String clickValue, String permission) {
    }

    private static final Pattern SAFE_LINK_FALLBACK = Pattern.compile(
            "(?:https?://|www\\.)\\S+|\\b[a-z0-9-]{2,}\\.(?:com|net|org|gg|io|xyz|es|mx|ar|co|tk|ml)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern SAFE_UNICODE_FALLBACK = Pattern.compile(
            "[\\p{L}\\p{M}\\p{N}\\p{P}\\p{Z}\\p{Sc}\\p{Sm}]",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    static Pattern linkPatternOrFallback(Pattern configured) {
        return configured == null ? SAFE_LINK_FALLBACK : configured;
    }

    static Pattern unicodePatternOrFallback(Pattern configured) {
        return configured == null ? SAFE_UNICODE_FALLBACK : configured;
    }

    private static final Format FALLBACK = new Format("",
            "<channel><prefix><tag><gray><player></gray> <dark_gray>›</dark_gray> <white><message>", List.of(), 0);

    private final SourceChat plugin;

    private volatile Set<String> modules = Set.of();
    private volatile List<Format> formats = List.of();
    private volatile List<Pattern> blocked = List.of();
    private volatile Map<String, Channel> channels = Map.of();
    private volatile String defaultChannel = "global";
    private volatile List<Custom> customs = List.of();
    private volatile Map<String, String> emojis = Map.of();
    private volatile boolean chatEnabled;
    private volatile boolean blockDupes;
    private volatile long cooldownMs;
    private volatile int capsMin;
    private volatile int capsPercent;
    private volatile boolean antiLink;
    private volatile Pattern linkPattern = Pattern.compile("a^");
    private volatile List<String> linkWhitelist = List.of();
    private volatile Pattern floodPattern;
    private volatile String floodReplacement = "";
    private volatile String mentionColor = "#55FFFF";
    private volatile String mentionSound = "block.note_block.bell";
    private volatile long snapshotMs;
    private volatile Set<String> discordChannels = Set.of();
    private volatile boolean worldChat;
    private volatile Set<String> worldChatApply = Set.of();
    private volatile Map<String, String> worldGroups = Map.of();
    private volatile boolean worldUnlistedShared;
    private volatile Pattern unicodeAllowed;
    private volatile boolean unicodeBlock;
    private volatile boolean grammarCap;
    private volatile boolean grammarDot;
    private volatile int grammarMin = 12;
    private volatile Set<String> mentionEveryone = Set.of();
    private volatile boolean mentionPartial = true;

    Settings(SourceChat plugin) {
        this.plugin = plugin;
        reload();
    }

    void reload() {
        FileConfiguration c = plugin.getConfig();

        Set<String> mods = new HashSet<>();
        ConfigurationSection ms = c.getConfigurationSection("modules");
        if (ms != null) {
            for (String k : ms.getKeys(false)) if (ms.getBoolean(k)) mods.add(k.toLowerCase(Locale.ROOT));
        }
        modules = Set.copyOf(mods);

        chatEnabled = c.getBoolean("chat.enabled", true);
        cooldownMs = Math.max(0, c.getLong("chat.cooldown-ms", 1200));
        blockDupes = c.getBoolean("chat.block-duplicates", true);
        capsMin = c.getInt("chat.caps.min-letters", 8);
        capsPercent = c.getInt("chat.caps.percent", 70);

        List<Format> fs = new ArrayList<>();
        List<Map<?, ?>> configuredFormats = c.getMapList("chat.formats");
        if (configuredFormats.size() > MAX_FORMATS) {
            plugin.getLogger().warning("chat.formats: máximo " + MAX_FORMATS + " formatos; los restantes se ignoran.");
        }
        for (Map<?, ?> m : configuredFormats.stream().limit(MAX_FORMATS).toList()) {
            Object perm = m.get("permission");
            Object fmt = m.get("format");
            if (fmt != null) {
                Format safe = safeFormat(perm == null ? "" : String.valueOf(perm),
                        String.valueOf(fmt), List.of(), 0, "chat.formats");
                if (safe != null) fs.add(safe);
            }
        }
        List<Format> fileFormats = loadFormatFiles();
        int remainingFormats = Math.max(0, MAX_FORMATS - fs.size());
        if (fileFormats.size() > remainingFormats) {
            plugin.getLogger().warning("Formatos totales: máximo " + MAX_FORMATS + "; se ignoran los restantes.");
        }
        fs.addAll(fileFormats.stream().limit(remainingFormats).toList());
        // Mayor prioridad primero; a igual prioridad se conserva el orden (config.yml antes que formats/).
        fs.sort((a, b) -> Integer.compare(b.priority(), a.priority()));
        formats = List.copyOf(fs);

        List<Pattern> ps = new ArrayList<>();
        List<String> blockedWords = c.getStringList("chat.blocked-words");
        if (blockedWords.size() > 100) plugin.getLogger().warning("chat.blocked-words: máximo 100 expresiones; las restantes se ignoran.");
        for (String expression : blockedWords.stream().limit(100).toList()) {
            Pattern pt = compile(expression, "chat.blocked-words");
            if (pt != null) ps.add(pt);
        }
        blocked = List.copyOf(ps);

        antiLink = c.getBoolean("chat.anti-link.enabled", true);
        Pattern link = compile(c.getString("chat.anti-link.regex", SAFE_LINK_FALLBACK.pattern()), "chat.anti-link.regex");
        linkPattern = linkPatternOrFallback(link);
        List<String> wl = new ArrayList<>();
        for (String w : c.getStringList("chat.anti-link.whitelist")) wl.add(w.toLowerCase(Locale.ROOT));
        linkWhitelist = List.copyOf(wl);

        int repeat = c.getInt("chat.anti-flood.max-repeat", 4);
        if (repeat > 0) {
            floodPattern = Pattern.compile("(.)\\1{" + repeat + ",}");
            floodReplacement = "$1".repeat(repeat);
        } else {
            floodPattern = null;
        }

        loadChannels(c);
        loadCustoms(c);

        Map<String, String> em = new LinkedHashMap<>();
        ConfigurationSection es = c.getConfigurationSection("emojis");
        if (es != null) {
            List<String> keys = es.getKeys(false).stream().sorted().limit(MAX_EMOJIS).toList();
            if (es.getKeys(false).size() > MAX_EMOJIS) {
                plugin.getLogger().warning("emojis: máximo " + MAX_EMOJIS + " entradas; las restantes se ignoran.");
            }
            for (String key : keys) {
                String val = es.getString(key);
                if (key == null || key.isBlank() || key.length() > 32
                        || val == null || val.isBlank() || val.length() > 64) {
                    plugin.getLogger().warning("emojis." + key + ": clave/valor vacío o fuera de límites; se ignora.");
                    continue;
                }
                em.put(key, val);
            }
        }
        emojis = Map.copyOf(em);

        String configuredMentionColor = c.getString("mentions.color", "#22D3EE");
        mentionColor = configuredMentionColor == null || configuredMentionColor.isBlank()
                ? "#22D3EE" : configuredMentionColor;
        mentionSound = c.getString("mentions.sound", "block.note_block.bell");

        snapshotMs = Math.max(1, c.getLong("tokens.snapshot-minutes", 10)) * 60_000L;
        discordChannels = Set.copyOf(c.getStringList("discord.channels").stream().limit(100).filter(s -> s != null && !s.isBlank()).map(s -> s.toLowerCase(Locale.ROOT)).toList());

        // Chat por mundo: grupos de mundos que se escuchan entre sí.
        worldChat = c.getBoolean("world-chat.enabled", false);
        Set<String> apply = new HashSet<>();
        for (String a : c.getStringList("world-chat.apply-to")) apply.add(a.toLowerCase(Locale.ROOT));
        if (apply.isEmpty()) apply.add("global");
        worldChatApply = Set.copyOf(apply);
        worldUnlistedShared = c.getString("world-chat.unlisted", "own").equalsIgnoreCase("shared");
        Map<String, String> wg = new java.util.HashMap<>();
        ConfigurationSection gs = c.getConfigurationSection("world-chat.groups");
        if (gs != null) {
            for (String g : gs.getKeys(false)) {
                for (String w : gs.getStringList(g)) wg.put(w, g.toLowerCase(Locale.ROOT));
            }
        }
        worldGroups = Map.copyOf(wg);

        // Anti-unicode y gramática.
        unicodeAllowed = null;
        if (c.getBoolean("chat.anti-unicode.enabled", false)) {
            Pattern up = compile(c.getString("chat.anti-unicode.allowed",
                    "[\\p{L}\\p{M}\\p{N}\\p{P}\\p{Z}\\p{Sc}\\p{Sm}]"), "chat.anti-unicode.allowed");
            unicodeAllowed = unicodePatternOrFallback(up);
        }
        unicodeBlock = c.getString("chat.anti-unicode.action", "remove").equalsIgnoreCase("block");
        grammarCap = c.getBoolean("chat.grammar.capitalize", false);
        grammarDot = c.getBoolean("chat.grammar.final-dot", false);
        grammarMin = Math.max(1, c.getInt("chat.grammar.min-length", 12));

        Set<String> ev = new HashSet<>();
        for (String k : c.getStringList("mentions.everyone-keywords")) ev.add(k.toLowerCase(Locale.ROOT));
        mentionEveryone = Set.copyOf(ev);
        mentionPartial = c.getBoolean("mentions.partial", true);
    }

    /** Grupo de chat de un mundo (null = sin grupo cuando world-chat está apagado). */
    String worldGroup(String world) {
        String g = worldGroups.get(world);
        if (g != null) return g;
        return worldUnlistedShared ? "(sin-grupo)" : "world:" + world;
    }

    boolean worldChatFor(String channelId) {
        return worldChat && worldChatApply.contains(channelId);
    }
    Pattern unicodeAllowed() { return unicodeAllowed; }
    boolean unicodeBlock() { return unicodeBlock; }
    boolean grammarCap() { return grammarCap; }
    boolean grammarDot() { return grammarDot; }
    int grammarMin() { return grammarMin; }
    Set<String> mentionEveryone() { return mentionEveryone; }
    boolean mentionPartial() { return mentionPartial; }

    private Pattern compile(String regex, String where) {
        return Filters.Rx.compile(regex, true, why ->
                plugin.getLogger().warning("Regex inválido o inseguro en " + where + ": " + why));
    }

    /** Returns null when the shared character-access budget is exhausted; callers must fail closed. */
    static List<String> findAllWithinBudget(Pattern pattern, String input, int[] budget) {
        if (pattern == null || input == null || budget == null) return List.of();
        List<String> matches = new ArrayList<>();
        try {
            Matcher matcher = pattern.matcher(new Filters.Guard(input, budget));
            while (matcher.find()) {
                if (matcher.end() <= matcher.start()) continue;
                if (matches.size() >= 16) return null;
                matches.add(matcher.group());
            }
            return List.copyOf(matches);
        } catch (IllegalStateException | StackOverflowError ex) {
            return null;
        }
    }

    /** Returns null when the shared character-access budget is exhausted; callers must fail closed. */
    static Boolean matchesWithinBudget(Pattern pattern, String input, int[] budget) {
        if (pattern == null || input == null || budget == null) return false;
        try {
            return pattern.matcher(new Filters.Guard(input, budget)).matches();
        } catch (IllegalStateException | StackOverflowError ex) {
            return null;
        }
    }

    private static final int MAX_CHANNELS = 128;
    private static final int MAX_FORMATS = 128;
    private static final int MAX_CUSTOM_PLACEHOLDERS = 128;
    private static final int MAX_EMOJIS = 256;
    private static final int MAX_CHANNEL_FORMAT_LENGTH = 4096;
    private static final int MAX_CHANNEL_WORLD_ENTRIES = 128;
    private static final String INVALID_CHANNEL_PERMISSION = "sourcechat.invalid.config";
    private static final String INVALID_CHANNEL_WORLD = "__sourcechat_invalid_world__";

    private static final List<String> DEFAULT_CHANNELS = List.of("trade", "help");
    private static final List<String> DEFAULT_FORMATS = List.of("vip", "nether");

    /** Crea la carpeta con los ejemplos solo si no existe (nunca pisa archivos del administrador). */
    private File folder(String name, List<String> defaults) {
        File dir = new File(plugin.getDataFolder(), name);
        if (!dir.exists()) {
            if (!dir.mkdirs()) {
                plugin.getLogger().warning("No se pudo crear la carpeta " + name + "/");
                return dir;
            }
            for (String d : defaults) {
                String res = name + "/" + d + ".yml";
                if (plugin.getResource(res) != null) plugin.saveResource(res, false);
            }
        }
        return dir;
    }

    static boolean isValidChannelId(String id) {
        return id != null && id.toLowerCase(Locale.ROOT).matches("[a-z0-9_-]{1,24}");
    }

    static boolean isValidChannelShortcut(String shortcut) {
        return shortcut != null && (shortcut.isEmpty()
                || (shortcut.length() <= 8 && shortcut.codePoints().noneMatch(Character::isWhitespace)
                && shortcut.codePoints().noneMatch(Character::isISOControl)
                && !shortcut.startsWith("/")));
    }

    static int boundedChannelRadius(int radius) {
        return radius == -1 ? -1 : Math.max(0, Math.min(radius, 100_000));
    }

    static int boundedChannelCooldown(int cooldown) {
        return Math.max(0, Math.min(cooldown, 86_400));
    }

    static int boundedFormatPriority(int priority) {
        return Math.max(-10_000, Math.min(priority, 10_000));
    }

    static String safeChannelPermission(String permission) {
        return permission == null || permission.length() > 128 ? INVALID_CHANNEL_PERMISSION : permission;
    }

    static List<String> safeChannelWorlds(List<String> configuredWorlds) {
        if (configuredWorlds == null || configuredWorlds.isEmpty()) return List.of();
        List<String> valid = configuredWorlds.stream()
                .filter(w -> w != null && !w.isBlank() && w.length() <= 128)
                .distinct().limit(MAX_CHANNEL_WORLD_ENTRIES).toList();
        return valid.isEmpty() ? List.of(INVALID_CHANNEL_WORLD) : valid;
    }

    private Format safeFormat(String permission, String format, List<String> worlds, int priority, String where) {
        if (format == null || format.isBlank() || format.length() > MAX_CHANNEL_FORMAT_LENGTH) {
            plugin.getLogger().warning(where + ": formato vacío o superior a " + MAX_CHANNEL_FORMAT_LENGTH + " caracteres; se ignora.");
            return null;
        }
        String safePermission = permission == null ? "" : permission.trim();
        if (safePermission.length() > 128) {
            plugin.getLogger().warning(where + ": permiso demasiado largo; se ignora.");
            return null;
        }
        List<String> safeWorlds = worlds == null ? List.of() : worlds.stream()
                .filter(w -> w != null && !w.isBlank() && w.length() <= 128)
                .distinct().limit(MAX_CHANNEL_WORLD_ENTRIES).toList();
        return new Format(safePermission, format, safeWorlds, boundedFormatPriority(priority));
    }

    private Channel channelOf(String key, ConfigurationSection x) {
        String display = x.getString("display", "");
        String permission = x.getString("permission", "");
        String shortcut = x.getString("shortcut", "");
        String format = x.getString("format", "");
        if (display == null || display.length() > 1024) {
            plugin.getLogger().warning("Canal " + key + ": display supera 1024 caracteres; se vacía.");
            display = "";
        }
        if (permission == null || permission.length() > 128) {
            plugin.getLogger().warning("Canal " + key + ": permiso inválido o demasiado largo; se bloquea el acceso por seguridad.");
            permission = safeChannelPermission(permission);
        }
        if (!isValidChannelShortcut(shortcut)) {
            plugin.getLogger().warning("Canal " + key + ": atajo inválido (máximo 8 caracteres, sin espacios, controles ni '/'); se desactiva.");
            shortcut = "";
        }
        if (format == null || format.length() > MAX_CHANNEL_FORMAT_LENGTH) {
            plugin.getLogger().warning("Canal " + key + ": formato supera " + MAX_CHANNEL_FORMAT_LENGTH + " caracteres; se usa el formato general.");
            format = "";
        }
        List<String> worlds = safeChannelWorlds(x.getStringList("worlds"));
        int radius = x.getInt("radius", -1);
        int cooldown = x.getInt("cooldown", 0);
        if (radius < -1 || radius > 100_000) {
            plugin.getLogger().warning("Canal " + key + ": radio fuera de rango; se limita a -1 o 100000.");
        }
        if (cooldown < 0 || cooldown > 86_400) {
            plugin.getLogger().warning("Canal " + key + ": cooldown fuera de rango; se limita a 0–86400 segundos.");
        }
        return new Channel(key, display, permission, boundedChannelRadius(radius),
                x.getBoolean("world-only", false), shortcut, format, worlds, boundedChannelCooldown(cooldown));
    }

    private void loadChannels(FileConfiguration c) {
        Map<String, Channel> map = new LinkedHashMap<>();
        ConfigurationSection cs = c.getConfigurationSection("channels.list");
        if (cs != null) {
            List<String> configuredIds = cs.getKeys(false).stream().limit(MAX_CHANNELS).toList();
            if (cs.getKeys(false).size() > MAX_CHANNELS) {
                plugin.getLogger().warning("channels.list: máximo " + MAX_CHANNELS + " canales; los restantes se ignoran.");
            }
            for (String id : configuredIds) {
                ConfigurationSection x = cs.getConfigurationSection(id);
                if (x == null) continue;
                String key = id.toLowerCase(Locale.ROOT);
                if (!isValidChannelId(key)) {
                    plugin.getLogger().warning("channels.list." + id + ": id inválido; se ignora.");
                    continue;
                }
                map.put(key, channelOf(key, x));
            }
        }
        // channels/*.yml: un archivo por canal (el nombre del archivo es el id); añade o reemplaza los de config.yml.
        File[] files = folder("channels", DEFAULT_CHANNELS).listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files != null) {
            java.util.Arrays.sort(files);
            int scannedFiles = 0;
            for (File f : files) {
                if (scannedFiles++ >= MAX_CHANNELS) {
                    plugin.getLogger().warning("channels/: máximo " + MAX_CHANNELS + " archivos de canal inspeccionados; se ignoran los restantes.");
                    break;
                }
                String key = f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT);
                if (!isValidChannelId(key)) {
                    plugin.getLogger().warning("channels/" + f.getName() + ": el id del canal solo puede tener letras, números, - y _.");
                    continue;
                }
                if (!map.containsKey(key) && map.size() >= MAX_CHANNELS) {
                    plugin.getLogger().warning("channels/" + f.getName() + ": se alcanzó el máximo de " + MAX_CHANNELS + " canales.");
                    continue;
                }
                map.put(key, channelOf(key, Cfg.load(plugin, "channels/" + f.getName())));
            }
        }
        Set<String> shortcuts = new HashSet<>();
        for (Map.Entry<String, Channel> entry : new ArrayList<>(map.entrySet())) {
            Channel channel = entry.getValue();
            String shortcut = channel.shortcut();
            if (!shortcut.isEmpty() && !shortcuts.add(shortcut.toLowerCase(Locale.ROOT))) {
                plugin.getLogger().warning("Canal " + channel.id() + ": el atajo '" + shortcut
                        + "' ya pertenece a otro canal; se desactiva el duplicado.");
                map.put(entry.getKey(), new Channel(channel.id(), channel.display(), channel.permission(),
                        channel.radius(), channel.worldOnly(), "", channel.format(), channel.worlds(), channel.cooldown()));
            }
        }
        if (map.isEmpty()) map.put("global", new Channel("global", "", "", -1, false, "", "", List.of(), 0));
        String configuredDefault = c.getString("channels.default", "global");
        String def = configuredDefault == null ? "global" : configuredDefault.toLowerCase(Locale.ROOT);
        defaultChannel = map.containsKey(def) ? def : map.keySet().iterator().next();
        channels = Collections.unmodifiableMap(map);
    }

    /** formats/*.yml: cada archivo es un formato (format, permission, worlds, priority). */
    private List<Format> loadFormatFiles() {
        List<Format> out = new ArrayList<>();
        File[] files = folder("formats", DEFAULT_FORMATS).listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files == null) return out;
        java.util.Arrays.sort(files);
        if (files.length > MAX_FORMATS) {
            plugin.getLogger().warning("formats/: máximo " + MAX_FORMATS + " archivos; los restantes se ignoran.");
        }
        for (File f : java.util.Arrays.copyOf(files, Math.min(files.length, MAX_FORMATS))) {
            var y = Cfg.load(plugin, "formats/" + f.getName());
            String fmt = y.getString("format", "");
            String migratedFormat = Cfg.tagAfterName(fmt);
            if (!migratedFormat.equals(fmt)) {
                y.set("format", migratedFormat);
                try { y.save(f); }
                catch (java.io.IOException ex) { plugin.getLogger().warning("No se pudo migrar el formato " + f.getName() + ": " + ex.getMessage()); }
            }
            Format safe = safeFormat(y.getString("permission", ""), migratedFormat,
                    y.getStringList("worlds"), y.getInt("priority", 10), "formats/" + f.getName());
            if (safe != null) out.add(safe);
        }
        return out;
    }

    private void loadCustoms(FileConfiguration c) {
        List<Custom> list = new ArrayList<>();
        ConfigurationSection ps = c.getConfigurationSection("custom-placeholders");
        if (ps != null) {
            List<String> keys = ps.getKeys(false).stream().sorted().limit(MAX_CUSTOM_PLACEHOLDERS).toList();
            if (ps.getKeys(false).size() > MAX_CUSTOM_PLACEHOLDERS) {
                plugin.getLogger().warning("custom-placeholders: máximo " + MAX_CUSTOM_PLACEHOLDERS
                        + " entradas; las restantes se ignoran.");
            }
            for (String key : keys) {
                ConfigurationSection x = ps.getConfigurationSection(key);
                if (x == null) continue;
                String trigger = x.getString("trigger", "");
                String text = x.getString("text", trigger);
                String hover = x.getString("hover", "");
                String clickAction = x.getString("click.action", "");
                String clickValue = x.getString("click.value", "");
                String permission = x.getString("permission", "");
                if (trigger == null || trigger.isBlank() || trigger.length() > 64
                        || text == null || text.length() > 1024
                        || hover == null || hover.length() > 1024
                        || clickAction == null || clickAction.length() > 32
                        || clickValue == null || clickValue.length() > 2048
                        || permission == null || permission.length() > 128) {
                    plugin.getLogger().warning("custom-placeholders." + key
                            + ": trigger, texto, hover, acción, valor o permiso fuera de límites; se ignora.");
                    continue;
                }
                list.add(new Custom(trigger, text, hover, clickAction, clickValue, permission));
            }
        }
        customs = List.copyOf(list);
    }

    Format formatFor(Player p) {
        String world = p.getWorld().getName();
        for (Format f : formats) {
            if (!f.permission().isEmpty() && !p.hasPermission(f.permission())) continue;
            if (!f.worlds().isEmpty() && !f.worlds().contains(world)) continue;
            return f;
        }
        return FALLBACK;
    }

    /** Canal por id; si no existe, el canal por defecto. */
    Channel channel(String id) {
        Map<String, Channel> m = channels;
        Channel ch = id == null ? null : m.get(id);
        if (ch == null) ch = m.get(defaultChannel);
        return ch != null ? ch : m.values().iterator().next();
    }

    // ------------------------------------------------------------ textos traducidos

    /** Texto crudo (MiniMessage) en el idioma del servidor. */
    String raw(String key) {
        return plugin.lang().get(plugin.lang().def(), key);
    }

    /** Texto crudo en el idioma de quien lo recibe. */
    String raw(CommandSender who, String key) {
        return plugin.lang().get(plugin.lang().of(who), key);
    }

    boolean module(String name) {
        return modules.contains(name);
    }

    boolean chatEnabled() { return chatEnabled; }
    boolean blockDupes() { return blockDupes; }
    long cooldownMs() { return cooldownMs; }
    int capsMin() { return capsMin; }
    int capsPercent() { return capsPercent; }
    List<Pattern> blocked() { return blocked; }
    boolean antiLink() { return antiLink; }
    Pattern linkPattern() { return linkPattern; }
    List<String> linkWhitelist() { return linkWhitelist; }
    Pattern floodPattern() { return floodPattern; }
    String floodReplacement() { return floodReplacement; }
    Map<String, Channel> channels() { return channels; }
    String defaultChannel() { return defaultChannel; }
    List<Custom> customs() { return customs; }
    Map<String, String> emojis() { return emojis; }
    String mentionColor() { return mentionColor; }
    String mentionSound() { return mentionSound; }
    long snapshotMs() { return snapshotMs; }
    Set<String> discordChannels() { return discordChannels; }
}
