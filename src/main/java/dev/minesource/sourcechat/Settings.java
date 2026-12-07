package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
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

    /** Placeholder personalizado: texto del chat que se convierte en un componente interactivo. */
    record Custom(String trigger, Component component, String permission) {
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
    private volatile TextColor mentionColor = NamedTextColor.AQUA;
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
        for (Map<?, ?> m : c.getMapList("chat.formats")) {
            Object perm = m.get("permission");
            Object fmt = m.get("format");
            if (fmt != null) fs.add(new Format(perm == null ? "" : String.valueOf(perm), String.valueOf(fmt), List.of(), 0));
        }
        fs.addAll(loadFormatFiles());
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
            for (String key : es.getKeys(false)) {
                String val = es.getString(key);
                if (val != null && !key.isEmpty()) em.put(key, val);
            }
        }
        emojis = Map.copyOf(em);

        TextColor col = TextColor.fromHexString(c.getString("mentions.color", "#22D3EE"));
        mentionColor = col != null ? col : NamedTextColor.AQUA;
        mentionSound = c.getString("mentions.sound", "block.note_block.bell");

        snapshotMs = Math.max(1, c.getLong("tokens.snapshot-minutes", 10)) * 60_000L;
        discordChannels = Set.copyOf(c.getStringList("discord.channels"));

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

    private static Channel channelOf(String key, ConfigurationSection x) {
        return new Channel(key,
                x.getString("display", ""),
                x.getString("permission", ""),
                x.getInt("radius", -1),
                x.getBoolean("world-only", false),
                x.getString("shortcut", ""),
                x.getString("format", ""),
                List.copyOf(x.getStringList("worlds")),
                Math.max(0, x.getInt("cooldown", 0)));
    }

    /** Staff-only channels are owned by SourceAdmin; ignore stale config/files left by older SourceChat versions. */
    static boolean isReservedStaffChannel(String id) {
        return id != null && (id.equalsIgnoreCase("admin") || id.equalsIgnoreCase("staff"));
    }

    private void loadChannels(FileConfiguration c) {
        Map<String, Channel> map = new LinkedHashMap<>();
        ConfigurationSection cs = c.getConfigurationSection("channels.list");
        if (cs != null) {
            for (String id : cs.getKeys(false)) {
                ConfigurationSection x = cs.getConfigurationSection(id);
                if (x == null) continue;
                String key = id.toLowerCase(Locale.ROOT);
                if (isReservedStaffChannel(key)) {
                    plugin.getLogger().warning("Ignoring legacy staff channel '" + key
                            + "' from config.yml; staff communication is now managed by SourceAdmin.");
                    continue;
                }
                map.put(key, channelOf(key, x));
            }
        }
        // channels/*.yml: un archivo por canal (el nombre del archivo es el id); añade o reemplaza los de config.yml.
        File[] files = folder("channels", DEFAULT_CHANNELS).listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files != null) {
            java.util.Arrays.sort(files);
            for (File f : files) {
                String key = f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT);
                if (isReservedStaffChannel(key)) {
                    plugin.getLogger().warning("Ignoring legacy staff channel file channels/" + f.getName()
                            + "; the file is preserved, but staff communication is now managed by SourceAdmin.");
                    continue;
                }
                if (!key.matches("[a-z0-9_-]{1,24}")) {
                    plugin.getLogger().warning("channels/" + f.getName() + ": el id del canal solo puede tener letras, números, - y _.");
                    continue;
                }
                map.put(key, channelOf(key, Cfg.load(plugin, "channels/" + f.getName())));
            }
        }
        if (map.isEmpty()) map.put("global", new Channel("global", "", "", -1, false, "", "", List.of(), 0));
        String def = c.getString("channels.default", "global").toLowerCase(Locale.ROOT);
        defaultChannel = map.containsKey(def) ? def : map.keySet().iterator().next();
        channels = Collections.unmodifiableMap(map);
    }

    /** formats/*.yml: cada archivo es un formato (format, permission, worlds, priority). */
    private List<Format> loadFormatFiles() {
        List<Format> out = new ArrayList<>();
        File[] files = folder("formats", DEFAULT_FORMATS).listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files == null) return out;
        java.util.Arrays.sort(files);
        for (File f : files) {
            var y = Cfg.load(plugin, "formats/" + f.getName());
            String fmt = y.getString("format", "");
            String migratedFormat = Cfg.tagAfterName(fmt);
            if (!migratedFormat.equals(fmt)) {
                y.set("format", migratedFormat);
                try { y.save(f); }
                catch (java.io.IOException ex) { plugin.getLogger().warning("No se pudo migrar el formato " + f.getName() + ": " + ex.getMessage()); }
            }
            fmt = migratedFormat;
            if (fmt.isBlank()) {
                plugin.getLogger().warning("formats/" + f.getName() + ": falta la clave 'format'.");
                continue;
            }
            out.add(new Format(y.getString("permission", ""), fmt, List.copyOf(y.getStringList("worlds")), y.getInt("priority", 10)));
        }
        return out;
    }

    private void loadCustoms(FileConfiguration c) {
        List<Custom> list = new ArrayList<>();
        ConfigurationSection ps = c.getConfigurationSection("custom-placeholders");
        if (ps != null) {
            for (String key : ps.getKeys(false)) {
                ConfigurationSection x = ps.getConfigurationSection(key);
                if (x == null) continue;
                String trigger = x.getString("trigger", "");
                if (trigger.isEmpty()) continue;
                Component comp = Text.MM.deserialize(x.getString("text", trigger));
                String hover = x.getString("hover", "");
                if (!hover.isEmpty()) comp = comp.hoverEvent(HoverEvent.showText(Text.MM.deserialize(hover)));
                ClickEvent click = click(x.getString("click.action"), x.getString("click.value"));
                if (click != null) comp = comp.clickEvent(click);
                list.add(new Custom(trigger, comp, x.getString("permission", "")));
            }
        }
        customs = List.copyOf(list);
    }

    private ClickEvent click(String action, String value) {
        if (action == null || value == null || value.isEmpty()) return null;
        try {
            return switch (action.toLowerCase(Locale.ROOT)) {
                case "open_url" -> ClickEvent.openUrl(value);
                case "run_command" -> ClickEvent.runCommand(value);
                case "suggest_command" -> ClickEvent.suggestCommand(value);
                case "copy_to_clipboard", "copy" -> ClickEvent.copyToClipboard(value);
                default -> null;
            };
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().warning("Acción click inválida en custom-placeholders: " + action + " " + value);
            return null;
        }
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

    /** Mensaje sin prefijo. */
    Component fmt(String key, TagResolver... resolvers) {
        return Text.MM.deserialize(raw(key), TagResolver.resolver(resolvers));
    }

    Component fmt(CommandSender who, String key, TagResolver... resolvers) {
        return Text.MM.deserialize(raw(who, key), TagResolver.resolver(resolvers));
    }

    /** Texto de varias líneas (separadas por \n) como lista de componentes. */
    List<Component> lines(CommandSender who, String key, TagResolver... resolvers) {
        List<Component> out = new ArrayList<>();
        TagResolver r = TagResolver.resolver(resolvers);
        for (String line : raw(who, key).split("\n")) out.add(Text.MM.deserialize(line, r));
        return out;
    }

    /** Mensaje con prefijo (&lt;prefix&gt;). */
    Component msg(String key, TagResolver... resolvers) {
        return prefixed(raw(key), resolvers);
    }

    Component msg(CommandSender who, String key, TagResolver... resolvers) {
        return prefixed(raw(who, key), resolvers);
    }

    private Component prefixed(String raw, TagResolver... resolvers) {
        TagResolver[] all = new TagResolver[resolvers.length + 1];
        all[0] = Placeholder.parsed("prefix", plugin.getConfig().getString("prefix", ""));
        System.arraycopy(resolvers, 0, all, 1, resolvers.length);
        return Text.MM.deserialize("<prefix>" + raw, TagResolver.resolver(all));
    }

    /** Mensaje de "estás silenciado" con tiempo restante y razón. */
    Component muted(CommandSender who, Profile pr) {
        String time = pr.muteUntil == Long.MAX_VALUE
                ? raw(who, "time-permanent")
                : Durations.format(pr.muteUntil - System.currentTimeMillis());
        return msg(who, "muted", Placeholder.parsed("time", time), Placeholder.unparsed("reason", pr.muteReason));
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
    TextColor mentionColor() { return mentionColor; }
    String mentionSound() { return mentionSound; }
    long snapshotMs() { return snapshotMs; }
    Set<String> discordChannels() { return discordChannels; }
}
