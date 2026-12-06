package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Protección del chat por módulos (filters/*.yml): security, client, advertisement, offense y user.
 * Reglas YAML con regex validadas (anti-ReDoS), puntos de infracción con escalado, alertas a staff e historial.
 * Todo el análisis es CPU puro y seguro desde el hilo asíncrono del chat; los efectos (alertas, comandos,
 * castigos) se ejecutan siempre en el hilo principal.
 */
final class Filters {

    static final List<String> MODULES = List.of("security", "client", "advertisement", "offense", "user");

    enum Act { BLOCK, REPLACE, WARN }

    enum View { RAW, FOLD, LEET, ADS }

    record Rule(String module, String file, String id, Pattern pattern, View view, Act act, String replace,
                double points, String message, boolean alert, List<String> commands, Set<String> worlds,
                String exceptPerm, List<String> allow, boolean host) {
    }

    record Verdict(boolean blocked, String text, Component message) {
    }

    record Inf(long time, UUID id, String player, String module, String rule, String file, String content,
               String action, double points) {
    }

    private record Threshold(double points, List<String> actions) {
    }

    record CommandGroup(String id, String permission, int priority, String inherits, String mode,
                                Set<String> blocked, Set<String> unblocked, Set<String> allowed, Set<String> denied,
                                Set<String> hidden, Set<String> unhidden, Boolean hideBlocked, String message, double points, List<String> commands, Boolean alert) {
    }

    private record CommandPolicy(String mode, Set<String> blocked, Set<String> allowed, Set<String> hidden,
                                 boolean hideBlocked, String message, double points, List<String> commands, boolean alert) {
    }

    private static final class PState {
        double points;
        long last;
        int level;
    }

    private record Sent(long time, String norm) {
    }

    private record Sequence(long time, String norm) {
    }

    private static final class Rate {
        final ArrayDeque<Long> times = new ArrayDeque<>();
        final ArrayDeque<Sent> recent = new ArrayDeque<>();
        final ArrayDeque<Sequence> sequence = new ArrayDeque<>();
        final ArrayDeque<Long> cmds = new ArrayDeque<>();
    }

    // ------------------------------------------------------------ estado

    private final SourceChat plugin;
    private final File logFile;
    private final File histFile;
    private final Map<String, YamlConfiguration> ymls = new ConcurrentHashMap<>();
    private volatile Map<String, Boolean> on = Map.of();
    private volatile Map<String, List<Rule>> rules = Map.of();
    private volatile List<Threshold> thresholds = List.of();
    private volatile Set<String> blockedCommands = Set.of();
    private volatile Set<String> allowedCommands = Set.of();
    private volatile Set<String> hiddenTabCommands = Set.of();
    private volatile Map<String, CommandGroup> commandGroups = Map.of();
    private volatile String commandMode = "blocklist";
    private volatile boolean hideBlockedTab = true;
    private volatile Set<String> spyIgnore = Set.of();
    private volatile boolean contentSpyEnabled;
    private volatile String contentSpyIgnorePermission = "sourcechat.spy.content.bypass";
    private volatile double decay = 1.0;
    private volatile boolean notifyReplace = true;
    private volatile boolean logToFile = true;
    private volatile int maxLen = 256;
    private volatile int symMin = 8;
    private volatile int symPercent = 60;
    private volatile double simThreshold = 0.85;
    private volatile long simWindowMs = 30_000;
    private volatile int simKeep = 4;
    private volatile int simMinLen = 5;
    private volatile boolean alternatingEnabled = true;
    private volatile int alternatingMinCycles = 2;
    private volatile int alternatingMaxPatternLength = 3;
    private volatile int regexBudgetBase = 100_000;
    private volatile int regexBudgetPerChar = 1_000;
    private volatile int rateMax = 6;
    private volatile long rateWindowMs = 8_000;
    private volatile int cmdMax = 8;
    private volatile long cmdWindowMs = 5_000;
    private volatile double userPts = 1;
    private volatile Map<String, Double> userRulePoints = Map.of();
    private volatile boolean userAlerts = false;
    private volatile int historyMax = 100;
    private volatile int historyRetentionDays = 90;

    private final Map<UUID, PState> points = new ConcurrentHashMap<>();
    private final Map<UUID, Rate> rates = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Inf>> history = new ConcurrentHashMap<>();
    private final Deque<Inf> recent = new ConcurrentLinkedDeque<>();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private final Map<UUID, String> lastAnvilSpy = new ConcurrentHashMap<>();
    private final Object historyWriteLock = new Object();
    private BukkitTask cleaner;
    private FilterListener listener;

    Filters(SourceChat plugin) {
        this.plugin = plugin;
        this.logFile = new File(plugin.getDataFolder(), "logs/filters.log");
        this.histFile = new File(plugin.getDataFolder(), "infractions.yml");
    }

    void start() {
        load();
        loadHistory();
        listener = new FilterListener(plugin, this);
        plugin.getServer().getPluginManager().registerEvents(listener, plugin);
        cleaner = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::cleanup, 6000L, 6000L);
    }

    void stop() {
        if (cleaner != null) cleaner.cancel();
        cleaner = null;
        if (listener != null) org.bukkit.event.HandlerList.unregisterAll(listener);
        listener = null;
        saveHistory();
        points.clear();
        rates.clear();
        lastAnvilSpy.clear();
    }

    private void cleanup() {
        long now = System.currentTimeMillis();
        points.forEach((id, state) -> points.computeIfPresent(id, (key, currentState) -> {
            if (currentState != state) return currentState;
            synchronized (currentState) {
                return current(currentState, now) <= 0.01 ? null : currentState;
            }
        }));
        rates.entrySet().removeIf(e -> {
            Rate r = e.getValue();
            synchronized (r) {
                return (r.times.isEmpty() || now - r.times.peekLast() > 120_000)
                        && (r.cmds.isEmpty() || now - r.cmds.peekLast() > 120_000)
                        && (r.recent.isEmpty() || now - r.recent.peekLast().time() > Math.max(120_000L, simWindowMs));
            }
        });
        pruneHistory(System.currentTimeMillis());
        saveHistory();
    }

    // ------------------------------------------------------------ carga

    void load() {
        Map<String, Boolean> en = new HashMap<>();
        Map<String, List<Rule>> rl = new HashMap<>();
        for (String m : MODULES) {
            String rel = "filters/" + m + ".yml";
            YamlConfiguration y = Cfg.load(plugin, rel);
            Cfg.warnUnknown(plugin, rel, y);
            ymls.put(m, y);
            en.put(m, y.getBoolean("enabled", true));
            rl.put(m, buildRules(m, rel, y));
        }
        YamlConfiguration sec = ymls.get("security");
        blockedCommands = lower(sec.getStringList("blocked-commands"));
        allowedCommands = lower(sec.getStringList("allowed-commands"));
        hiddenTabCommands = lower(sec.getStringList("hide-tab-commands"));
        Map<String, CommandGroup> groups = new HashMap<>();
        ConfigurationSection groupSection = sec.getConfigurationSection("command-groups");
        if (groupSection != null) {
            for (String rawId : groupSection.getKeys(false)) {
                ConfigurationSection group = groupSection.getConfigurationSection(rawId);
                if (group == null) continue;
                String id = rawId.toLowerCase(Locale.ROOT);
                String mode = java.util.Objects.requireNonNullElse(group.getString("mode", ""), "").trim().toLowerCase(Locale.ROOT);
                if (!mode.isEmpty() && !mode.equals("blocklist") && !mode.equals("allowlist")) {
                    plugin.getLogger().warning("filters/security.yml · grupo '" + id + "': mode inválido; se hereda el modo padre.");
                    mode = "";
                }
                Boolean hide = group.contains("hide-blocked-tab-completions")
                        ? group.getBoolean("hide-blocked-tab-completions") : null;
                groups.put(id, new CommandGroup(id,
                        java.util.Objects.requireNonNullElse(group.getString("permission", ""), "").trim(),
                        boundedInt(group.getInt("priority", 0), -10_000, 10_000),
                        java.util.Objects.requireNonNullElse(group.getString("inherits", "default"), "default").toLowerCase(Locale.ROOT),
                        mode, lower(group.getStringList("blocked-commands")),
                        lower(group.getStringList("unblocked-commands")),
                        lower(group.getStringList("allowed-commands")),
                        lower(group.getStringList("denied-commands")),
                        lower(group.getStringList("hide-tab-commands")), lower(group.getStringList("show-tab-commands")), hide,
                        java.util.Objects.requireNonNullElse(group.getString("message", ""), ""),
                        group.contains("points") ? boundedDouble(group.getDouble("points", 5.0), 5.0, 0.0, 100.0) : -1.0,
                        safeStrings(group.getStringList("commands")), group.contains("alert") ? group.getBoolean("alert") : null));
            }
        }
        commandGroups = Map.copyOf(groups);
        commandMode = sec.getString("command-mode", "blocklist").equalsIgnoreCase("allowlist") ? "allowlist" : "blocklist";
        hideBlockedTab = sec.getBoolean("hide-blocked-tab-completions", true);
        spyIgnore = lower(sec.getStringList("command-spy.ignore"));
        contentSpyEnabled = sec.getBoolean("content-spy.enabled", false);
        contentSpyIgnorePermission = java.util.Objects.requireNonNullElse(sec.getString("content-spy.ignore-permission", "sourcechat.spy.content.bypass"), "sourcechat.spy.content.bypass");
        regexBudgetBase = boundedInt(sec.getInt("regex-budget.base-operations", 100_000), 10_000, 1_000_000);
        regexBudgetPerChar = boundedInt(sec.getInt("regex-budget.per-character", 1_000), 100, 10_000);
        YamlConfiguration u = ymls.get("user");
        maxLen = boundedInt(u.getInt("max-length", 256), 16, 512);
        symMin = boundedInt(u.getInt("symbols.min-length", 8), 1, 512);
        symPercent = boundedInt(u.getInt("symbols.percent", 60), 0, 100);
        simThreshold = boundedDouble(u.getDouble("similarity.threshold", 0.85), 0.85, 0.0, 1.0);
        simWindowMs = boundedInt(u.getInt("similarity.window-seconds", 30), 1, 3600) * 1000L;
        simKeep = boundedInt(u.getInt("similarity.keep", 4), 1, 20);
        simMinLen = boundedInt(u.getInt("similarity.min-length", 5), 1, 512);
        alternatingEnabled = u.getBoolean("alternating.enabled", true);
        alternatingMinCycles = boundedInt(u.getInt("alternating.min-cycles", 2), 2, 4);
        alternatingMaxPatternLength = boundedInt(u.getInt("alternating.max-pattern-length", 3), 2, 3);
        rateMax = boundedInt(u.getInt("rate.max-messages", 6), 1, 30);
        rateWindowMs = boundedInt(u.getInt("rate.interval-seconds", 8), 1, 300) * 1000L;
        cmdMax = boundedInt(u.getInt("commands.max", 8), 1, 30);
        cmdWindowMs = boundedInt(u.getInt("commands.interval-seconds", 5), 1, 300) * 1000L;
        userPts = boundedDouble(u.getDouble("points", 1), 1.0, 0.0, 100.0);
        Map<String, Double> pointWeights = new HashMap<>();
        ConfigurationSection pointSection = u.getConfigurationSection("points-by-rule");
        if (pointSection != null) {
            for (String id : pointSection.getKeys(false)) {
                pointWeights.put(id.toLowerCase(Locale.ROOT),
                        boundedDouble(pointSection.getDouble(id, userPts), userPts, 0.0, 100.0));
            }
        }
        userRulePoints = Map.copyOf(pointWeights);
        userAlerts = u.getBoolean("alerts", false);
        notifyReplace = ymls.get("offense").getBoolean("notify-replace", true);

        YamlConfiguration p = Cfg.load(plugin, "filters/punishments.yml");
        ymls.put("punishments", p);
        decay = boundedDouble(p.getDouble("decay-per-minute", 1.0), 1.0, 0.0, 1000.0);
        logToFile = p.getBoolean("log-to-file", true);
        historyMax = Math.max(10, Math.min(500, p.getInt("history-size", 100)));
        historyRetentionDays = Math.max(0, Math.min(3650, p.getInt("history-retention-days", 90)));
        List<Threshold> th = new ArrayList<>();
        for (Map<?, ?> mp : p.getMapList("thresholds")) {
            Object pts = mp.get("points");
            Object acts = mp.get("actions");
            if (!(pts instanceof Number n) || !(acts instanceof List<?> l)) continue;
            double threshold = n.doubleValue();
            if (!Double.isFinite(threshold) || threshold <= 0.0) continue;
            List<String> as = new ArrayList<>();
            for (Object o : l) if (o != null && !String.valueOf(o).isBlank()) as.add(String.valueOf(o));
            if (!as.isEmpty()) th.add(new Threshold(threshold, List.copyOf(as)));
        }
        th.sort((a, b) -> Double.compare(a.points(), b.points()));
        thresholds = List.copyOf(th);
        on = Map.copyOf(en);
        rules = Map.copyOf(rl);
        warned.clear();
    }

    private static int boundedInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double boundedDouble(double value, double fallback, double min, double max) {
        return Double.isFinite(value) ? Math.max(min, Math.min(max, value)) : fallback;
    }

    private static Set<String> lower(List<String> l) {
        Set<String> s = new HashSet<>();
        for (String x : l) if (x != null && !x.isBlank()) s.add(x.toLowerCase(Locale.ROOT).replaceFirst("^/", ""));
        return Set.copyOf(s);
    }

    private static List<String> safeStrings(List<String> values) {
        if (values == null || values.isEmpty()) return List.of();
        return values.stream().filter(v -> v != null && !v.isBlank()).toList();
    }

    private List<Rule> buildRules(String mod, String file, YamlConfiguration y) {
        List<Rule> out = new ArrayList<>();
        switch (mod) {
            case "security" -> {
                add(out, builtin(y, mod, file, "lookup", "(?:\\$|%24|&#0*36;)\\s*(?:\\{|%7b|&#0*123;)", View.RAW, Act.BLOCK, 10, false));
                add(out, builtin(y, mod, file, "jndi", "jndi\\s*[:/]|(?:ldaps?|rmi|iiop)://", View.RAW, Act.BLOCK, 10, false));
                add(out, builtin(y, mod, file, "control-chars", "[\\p{Cc}\\u202A-\\u202E\\u2066-\\u2069\\u200B-\\u200F\\uFEFF]", View.RAW, Act.REPLACE, 0, false));
                add(out, builtin(y, mod, file, "minimessage-tags", "<\\s*/?\\s*(?:click|hover|insert|font|selector|score|nbt|key|lang|translate|tr)\\b[^>]{0,200}>", View.RAW, Act.REPLACE, 1, false));
                add(out, builtin(y, mod, file, "placeholders", "%[A-Za-z0-9_]{2,40}(?:[:_][^%\\s]{0,60})?%", View.RAW, Act.REPLACE, 0, false));
            }
            case "client" -> {
                add(out, builtin(y, mod, file, "client-ad", "\\b(?:meteor|rusherhack|wurst|aristois|liquidbounce|vape|future|impact|sigma|inertia)\\b\\s+(?:client|hack|hacks|cheat|cheats|v?\\d+)\\b", View.FOLD, Act.BLOCK, 3, false));
                add(out, builtin(y, mod, file, "client-spam", "\\b(?:meteor|rusherhack|wurst|aristois|liquidbounce)\\b.{0,15}\\b(?:download|free|cracked|best|discord)\\b", View.FOLD, Act.BLOCK, 3, false));
                add(out, builtin(y, mod, file, "buy-hacks", "\\b(?:get|buy|download|use)\\s+(?:\\w+\\s+){0,2}(?:hacks?|hacked|cheats?)\\s+client\\b", View.FOLD, Act.BLOCK, 3, false));
                add(out, builtin(y, mod, file, "long-token", "\\S{40,}", View.RAW, Act.BLOCK, 2, false));
            }
            case "advertisement" -> {
                add(out, builtin(y, mod, file, "ip", "(?<![0-9])\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d{1,5})?(?![0-9])", View.ADS, Act.BLOCK, 4, true));
                StringBuilder tlds = new StringBuilder();
                for (String t : y.getStringList("tlds")) {
                    if (!t.matches("[a-zA-Z]{2,12}")) continue;
                    if (tlds.length() > 0) tlds.append('|');
                    tlds.append(t.toLowerCase(Locale.ROOT));
                }
                if (tlds.length() > 0) {
                    add(out, builtin(y, mod, file, "domain", "(?<![a-z0-9-])(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+(?:" + tlds + ")(?![a-z0-9])(?:/\\S*)?", View.ADS, Act.BLOCK, 4, true));
                }
            }
            case "offense" -> {
                Set<String> offensiveWords = new LinkedHashSet<>();
                List<String> selectedLanguages = y.contains("languages") ? y.getStringList("languages") : List.of("es", "en");
                for (String language : safeStrings(selectedLanguages)) {
                    String code = language.toLowerCase(Locale.ROOT);
                    if (!code.matches("[a-z]{2}")) {
                        plugin.getLogger().warning(file + " · código de idioma inválido: " + language);
                        continue;
                    }
                    String packPath = "filters/languages/" + code + ".yml";
                    YamlConfiguration pack = Cfg.load(plugin, packPath);
                    List<String> packWords = safeStrings(pack.getStringList("words"));
                    if (packWords.isEmpty()) {
                        plugin.getLogger().warning(file + " · paquete de idioma vacío o inexistente '" + code + "'; se ignora.");
                        continue;
                    }
                    offensiveWords.addAll(packWords);
                }
                offensiveWords.addAll(safeStrings(y.getStringList("words")));
                StringBuilder alt = new StringBuilder();
                for (String w : offensiveWords) {
                    String rx = wordRegex(w);
                    if (rx == null) continue;
                    if (alt.length() > 0) alt.append('|');
                    alt.append(rx);
                }
                if (alt.length() > 0) {
                    String full = "(?<![\\p{L}\\p{N}])(?:" + alt + ")(?:e?s)?(?![\\p{L}\\p{N}])";
                    Rule r = builtin(y, mod, file, "word", full, View.LEET, Act.REPLACE, 1, false);
                    if (r != null) {
                        List<String> allow = new ArrayList<>();
                        for (String w : y.getStringList("word-whitelist")) allow.add(w.toLowerCase(Locale.ROOT));
                        out.add(new Rule(r.module(), r.file(), r.id(), r.pattern(), r.view(), r.act(), r.replace(), r.points(),
                                r.message(), r.alert(), r.commands(), r.worlds(), r.exceptPerm(), List.copyOf(allow), false));
                    }
                }
            }
            default -> {
            }
        }
        ConfigurationSection sec = y.getConfigurationSection("rules");
        if (sec != null) {
            for (String id : sec.getKeys(false)) {
                ConfigurationSection x = sec.getConfigurationSection(id);
                if (x == null || !x.getBoolean("enabled", true)) continue;
                String rx = x.getString("regex", "");
                if (rx == null || rx.isBlank()) continue;
                Pattern pt = Rx.compile(rx, x.getBoolean("ignore-case", true), why ->
                        plugin.getLogger().warning(file + " · regla '" + id + "' descartada: " + why));
                if (pt == null) continue;
                Set<String> worlds = new HashSet<>(safeStrings(x.getStringList("worlds")));
                List<String> allow = new ArrayList<>();
                for (String w : safeStrings(x.getStringList("whitelist"))) allow.add(w.toLowerCase(Locale.ROOT));
                out.add(new Rule(mod, file, id.toLowerCase(Locale.ROOT), pt, parseView(x.getString("view", mod.equals("offense") ? "leet" : "raw")),
                        parseAct(x.getString("action", "block")), java.util.Objects.requireNonNullElse(x.getString("replace", ""), ""),
                        boundedDouble(x.getDouble("points", 1), 1.0, 0.0, 1000.0),
                        java.util.Objects.requireNonNullElse(x.getString("message", ""), ""), x.getBoolean("alert", true),
                        safeStrings(x.getStringList("commands")), Set.copyOf(worlds),
                        java.util.Objects.requireNonNullElse(x.getString("except-permission", ""), ""), List.copyOf(allow), false));
            }
        }
        return List.copyOf(out);
    }

    private static void add(List<Rule> l, Rule r) {
        if (r != null) l.add(r);
    }

    private Rule builtin(YamlConfiguration y, String mod, String file, String id, String regex, View view, Act act,
                         double pts, boolean host) {
        String b = "builtin." + id + ".";
        if (!y.getBoolean(b + "enabled", true)) return null;
        Pattern p = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        List<String> allow = new ArrayList<>();
        for (String w : safeStrings(y.getStringList("whitelist"))) allow.add(w.toLowerCase(Locale.ROOT));
        return new Rule(mod, file, id, p, view, parseAct(y.getString(b + "action", act.name())),
                java.util.Objects.requireNonNullElse(y.getString(b + "replace", ""), ""),
                boundedDouble(y.getDouble(b + "points", pts), pts, 0.0, 1000.0),
                java.util.Objects.requireNonNullElse(y.getString(b + "message", ""), ""), y.getBoolean(b + "alert", true),
                safeStrings(y.getStringList(b + "commands")), Set.of(), "", host ? List.copyOf(allow) : List.of(), host);
    }

    private static Act parseAct(String s) {
        try {
            return Act.valueOf(s == null ? "BLOCK" : s.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return Act.BLOCK;
        }
    }

    private static View parseView(String s) {
        try {
            return View.valueOf(s == null ? "RAW" : s.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return View.RAW;
        }
    }

    /** "idiota" -> i+[\W_]*d+[\W_]*i+... (tolera símbolos entre letras y letras repetidas). */
    static String wordRegex(String w) {
        if (w == null) return null;
        String f = fold(w.toLowerCase(Locale.ROOT), false).replaceAll("[^\\p{L}\\p{N}]", "");
        if (f.length() < 3 || f.length() > 30) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < f.length(); i++) {
            if (i > 0) sb.append("[^\\p{L}\\p{N}]{0,3}");
            sb.append(f.charAt(i)).append('+');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ normalización (1:1 salvo ADS)

    private static final Map<Character, Character> LEET = Map.ofEntries(
            Map.entry('0', 'o'), Map.entry('1', 'i'), Map.entry('3', 'e'), Map.entry('4', 'a'), Map.entry('5', 's'),
            Map.entry('7', 't'), Map.entry('2', 'z'), Map.entry('6', 'g'), Map.entry('8', 'b'), Map.entry('9', 'g'),
            Map.entry('@', 'a'), Map.entry('
    private static final Map<Character, Character> HOMOGLYPH = Map.ofEntries(
            Map.entry('а', 'a'), Map.entry('е', 'e'), Map.entry('о', 'o'), Map.entry('р', 'p'), Map.entry('с', 'c'),
            Map.entry('х', 'x'), Map.entry('у', 'y'), Map.entry('і', 'i'), Map.entry('ѕ', 's'),
            Map.entry('в', 'b'), Map.entry('м', 'm'), Map.entry('т', 't'), Map.entry('к', 'k'), Map.entry('н', 'h'),
            Map.entry('α', 'a'), Map.entry('β', 'b'), Map.entry('ε', 'e'), Map.entry('ι', 'i'), Map.entry('κ', 'k'),
            Map.entry('μ', 'm'), Map.entry('ν', 'v'), Map.entry('ο', 'o'), Map.entry('ρ', 'p'), Map.entry('τ', 't'),
            Map.entry('υ', 'y'), Map.entry('χ', 'x'));

    private static char fold1(char c, boolean leet) {
        char r;
        if (c >= 'a' && c <= 'z') r = c;
        else if (c >= 'A' && c <= 'Z') r = (char) (c + 32);
        else if (c < 128) r = c;
        else if ((c >= '​' && c <= '‏') || c == '⁠' || c == '﻿' || (c >= '‪' && c <= '‮')) r = '\u0000';
        else {
            String d = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFKD);
            r = d.isEmpty() ? c : Character.toLowerCase(d.charAt(0));
            Character h = HOMOGLYPH.get(r);
            if (h != null) r = h;
        }
        if (leet) {
            Character l = LEET.get(r);
            if (l != null) r = l;
        }
        return r;
    }

    static String fold(String s, boolean leet) {
        char[] c = s.toCharArray();
        for (int i = 0; i < c.length; i++) c[i] = fold1(c[i], leet);
        return new String(c);
    }

    private static final Pattern DOT_BRACKET = Pattern.compile("[(\\[{]\\s*(?:dot|punto)\\s*[)\\]}]");
    private static final Pattern DOT_WORD = Pattern.compile(
            "(?<=[a-z0-9])\\s+(?:dot|punto)\\s+(?=[a-z]{2,12}\\b)");
    /** Espacios a ambos lados del punto, o solo antes ("a . com", "a .com"); nunca solo después (frases normales). */
    private static final Pattern DOT_SPACES = Pattern.compile("\\s+\\.\\s+|\\s+\\.(?=\\S)");

    /** Vista para publicidad: sin acentos/ceros anchos, "(dot)" -> ".", espacios alrededor de puntos eliminados. */
    private static String ads(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = fold1(s.charAt(i), false);
            if (c != '\u0000') sb.append(c);
        }
        String t = DOT_BRACKET.matcher(sb).replaceAll(".");
        t = DOT_WORD.matcher(t).replaceAll(".");
        return DOT_SPACES.matcher(t).replaceAll(".");
    }

    private static String view(String s, View v) {
        return switch (v) {
            case RAW -> s;
            case FOLD -> fold(s, false);
            case LEET -> fold(s, true);
            case ADS -> ads(s);
        };
    }

    // ------------------------------------------------------------ regex seguras

    /** CharSequence con presupuesto: si una regex consume demasiado, se aborta (defensa contra ReDoS). */
    static final class Guard implements CharSequence {
        private final CharSequence s;
        private final int[] budget;
        private final int from;
        private final int to;

        Guard(CharSequence s) {
            this(s, new int[]{50_000 + s.length() * 200});
        }

        Guard(CharSequence s, int[] budget) {
            this(s, budget, 0, s.length());
        }

        private Guard(CharSequence s, int[] budget, int from, int to) {
            this.s = s;
            this.budget = budget;
            this.from = from;
            this.to = to;
        }

        @Override
        public int length() {
            return to - from;
        }

        @Override
        public char charAt(int i) {
            if (--budget[0] < 0) throw new IllegalStateException("regex budget exceeded");
            return s.charAt(from + i);
        }

        @Override
        public CharSequence subSequence(int a, int b) {
            return new Guard(s, budget, from + a, from + b);
        }

        @Override
        public String toString() {
            return s.subSequence(from, to).toString();
        }
    }

    static final class Rx {
        private static final Pattern NESTED = Pattern.compile("\\((?:[^()\\\\]|\\\\.)*[+*}](?:[^()\\\\]|\\\\.)*\\)[+*{]|\\((?:[^()\\\\]|\\\\.)*\\|(?:[^()\\\\]|\\\\.)*\\)[+*{]");

        private Rx() {
        }

        static Pattern compile(String rx, boolean ci, java.util.function.Consumer<String> warn) {
            if (rx == null || rx.isBlank()) {
                warn.accept("expresión vacía");
                return null;
            }
            if (rx.length() > 300) {
                warn.accept("expresión demasiado larga (máx. 300)");
                return null;
            }
            if (NESTED.matcher(rx).find()) {
                warn.accept("cuantificadores anidados (riesgo de ReDoS)");
                return null;
            }
            try {
                Pattern p = Pattern.compile(rx, ci ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0);
                try {
                    p.matcher(new Guard("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa!")).find();
                } catch (IllegalStateException | StackOverflowError ex) {
                    warn.accept("consume demasiados recursos en la prueba de rendimiento");
                    return null;
                }
                return p;
            } catch (PatternSyntaxException ex) {
                warn.accept("sintaxis inválida: " + ex.getDescription());
                return null;
            }
        }
    }

    private List<int[]> find(Rule r, String text, int[] budget) {
        List<int[]> out = new ArrayList<>();
        try {
            Matcher m = r.pattern().matcher(new Guard(text, budget));
            while (m.find() && out.size() < 16) {
                if (m.end() > m.start()) out.add(new int[]{m.start(), m.end()});
            }
        } catch (IllegalStateException | StackOverflowError ex) {
            if (warned.add(r.module() + "/" + r.id())) {
                plugin.getLogger().warning("La regla " + r.module() + "/" + r.id() + " superó su presupuesto de CPU; el mensaje se bloqueó por seguridad.");
            }
            return null; // A rule that exceeds its CPU budget must fail closed, never silently allow the input.
        }
        return out;
    }

    static boolean validIpv4Endpoint(String value) {
        if (value == null || value.isBlank()) return false;
        String[] endpoint = value.split(":", -1);
        if (endpoint.length > 2) return false;
        String[] octets = endpoint[0].split("\\.", -1);
        if (octets.length != 4) return false;
        for (String octet : octets) {
            if (octet.isEmpty() || octet.length() > 3 || !octet.chars().allMatch(Character::isDigit)) return false;
            try {
                int number = Integer.parseInt(octet);
                if (number < 0 || number > 255) return false;
            } catch (NumberFormatException ex) {
                return false;
            }
        }
        if (endpoint.length == 2) {
            if (endpoint[1].isEmpty() || endpoint[1].length() > 5 || !endpoint[1].chars().allMatch(Character::isDigit)) return false;
            try {
                int port = Integer.parseInt(endpoint[1]);
                if (port < 1 || port > 65535) return false;
            } catch (NumberFormatException ex) {
                return false;
            }
        }
        return true;
    }

    private static boolean allowed(Rule r, String matched) {
        if (r.allow().isEmpty()) return false;
        String m = matched.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        for (String w : r.allow()) {
            if (r.host()) {
                String h = m.replaceFirst("^[a-z]+://", "").replaceFirst("^www\\.", "");
                int slash = h.indexOf('/');
                if (slash >= 0) h = h.substring(0, slash);
                if (h.equals(w) || h.endsWith("." + w)) return true;
            } else if (m.contains(w)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------ API pública

    boolean enabled(String module) {
        return Boolean.TRUE.equals(on.get(module));
    }

    /** Analiza un mensaje de chat (todos los módulos activos). Hilo asíncrono permitido. */
    Verdict checkChat(Player p, String text) {
        return evaluate(p, text, MODULES, false, null);
    }

    /** Textos que no son chat (carteles, libros, yunque, apodos): sin el módulo "user". */
    Verdict checkContent(Player p, String text) {
        return evaluate(p, text, List.of("security", "client", "advertisement", "offense"), false, null);
    }

    /** true si el texto (p. ej. un apodo) no activa ninguna regla. Sin efectos secundarios. */
    boolean clean(Player p, String text) {
        List<String> trace = new ArrayList<>();
        Verdict v = evaluate(p, text, List.of("security", "advertisement", "offense"), true, trace);
        return !v.blocked() && v.text().equals(text) && trace.isEmpty();
    }

    /** Prueba en seco para /sourcechat filter test. */
    List<String> test(Player p, String text) {
        List<String> trace = new ArrayList<>();
        Verdict v = evaluate(p, text, MODULES, true, trace);
        trace.add((v.blocked() ? "BLOQUEADO" : "PERMITIDO") + " → " + Styler.plain(v.text(), 120));
        return trace;
    }

    private Verdict evaluate(Player p, String text, List<String> mods, boolean dry, List<String> trace) {
        String cur = text;
        EnumMap<View, String> normalizedViews = new EnumMap<>(View.class);
        int[] regexBudget = {regexBudgetBase + Math.min(text.length(), 512) * regexBudgetPerChar};
        for (String mod : mods) {
            if (!enabled(mod)) continue;
            if (!dry && p.hasPermission("sourcechat.bypass.filter." + mod)) continue;
            if (mod.equals("user")) {
                Verdict v = user(p, cur, dry, trace);
                if (v != null) return v;
                continue;
            }
            for (Rule r : rules.getOrDefault(mod, List.of())) {
                if (!r.worlds().isEmpty() && !r.worlds().contains(p.getWorld().getName())) continue;
                if (!r.exceptPerm().isEmpty() && !dry && p.hasPermission(r.exceptPerm())) continue;
                String currentText = cur;
                String v = normalizedViews.computeIfAbsent(r.view(), key -> view(currentText, key));
                List<int[]> spans = find(r, v, regexBudget);
                if (spans == null) {
                    Rule budgetRule = synthetic(mod, "regex-budget-" + r.id(), 10, true);
                    hit(p, budgetRule, cur, "block", dry, trace);
                    if (dry && trace != null) trace.add("Regla omitida por presupuesto de CPU: " + r.id());
                    return new Verdict(true, cur, plugin.settings().msg(p, "filter-regex-budget"));
                }
                spans.removeIf(sp -> {
                    String matched = v.substring(sp[0], sp[1]);
                    return allowed(r, matched)
                            || (r.module().equals("advertisement") && r.id().equals("ip") && !validIpv4Endpoint(matched));
                });
                if (spans.isEmpty()) continue;
                String content = v.substring(spans.get(0)[0], spans.get(0)[1]);
                Act act = r.act() == Act.REPLACE && r.view() == View.ADS ? Act.BLOCK : r.act();
                switch (act) {
                    case WARN -> hit(p, r, content, "warn", dry, trace);
                    case BLOCK -> {
                        hit(p, r, content, "block", dry, trace);
                        return new Verdict(true, cur, blockMessage(p, r));
                    }
                    case REPLACE -> {
                        StringBuilder sb = new StringBuilder(cur);
                        for (int i = spans.size() - 1; i >= 0; i--) {
                            int[] sp = spans.get(i);
                            String rep = r.replace().isEmpty() && !r.module().equals("security") ? "*".repeat(sp[1] - sp[0]) : r.replace();
                            sb.replace(sp[0], sp[1], rep);
                        }
                        cur = sb.toString();
                        normalizedViews.clear();
                        hit(p, r, content, "replace", dry, trace);
                        if (notifyReplace && !dry && r.module().equals("offense")) {
                            p.sendActionBar(plugin.settings().fmt(p, "filter-censored"));
                        }
                    }
                }
            }
        }
        return new Verdict(false, cur, null);
    }

    private Component blockMessage(Player p, Rule r) {
        if (!r.message().isEmpty()) return Text.MM.deserialize(r.message());
        return plugin.settings().msg(p, "filter-" + r.module());
    }

    // ------------------------------------------------------------ módulo user (comportamiento)

    private double userPoints(String rule) {
        return userRulePoints.getOrDefault(rule, userPts);
    }

    private Verdict user(Player p, String text, boolean dry, List<String> trace) {
        long now = System.currentTimeMillis();
        Rate rt = rates.computeIfAbsent(p.getUniqueId(), k -> new Rate());
        String rule = null;
        String norm = fold(text, false).replaceAll("[^\\p{L}\\p{N}]", "");
        if (text.length() > maxLen) {
            rule = "length";
        } else {
            synchronized (rt) {
                while (!rt.times.isEmpty() && now - rt.times.peekFirst() > rateWindowMs) rt.times.pollFirst();
                while (!rt.recent.isEmpty() && now - rt.recent.peekFirst().time() > simWindowMs) rt.recent.pollFirst();
                while (!rt.sequence.isEmpty() && now - rt.sequence.peekFirst().time() > simWindowMs) rt.sequence.pollFirst();
                if (rt.times.size() >= rateMax) {
                    rule = "rate";
                } else if (text.length() >= symMin && symbolPercent(text) >= symPercent) {
                    rule = "symbols";
                } else if (norm.length() >= simMinLen) {
                    for (Sent s : rt.recent) {
                        if (similarity(norm, s.norm()) >= simThreshold) {
                            rule = "similar";
                            break;
                        }
                    }
                }
                if (rule == null && alternatingEnabled && norm.length() >= simMinLen) {
                    List<String> sequence = new ArrayList<>(rt.sequence.size());
                    for (Sequence sent : rt.sequence) sequence.add(sent.norm());
                    if (alternatingSpam(sequence, norm, alternatingMaxPatternLength, alternatingMinCycles)) {
                        rule = "alternating";
                    }
                }
                if (rule == null && !dry) {
                    rt.times.addLast(now);
                    rt.recent.addLast(new Sent(now, norm));
                    while (rt.recent.size() > simKeep) rt.recent.pollFirst();
                    rt.sequence.addLast(new Sequence(now, norm));
                    while (rt.sequence.size() > 8) rt.sequence.pollFirst();
                }
            }
        }
        if (rule == null) return null;
        Rule r = new Rule("user", "filters/user.yml", rule, null, View.RAW, Act.BLOCK, "", userPoints(rule), "", userAlerts,
                List.of(), Set.of(), "", List.of(), false);
        hit(p, r, text, "block", dry, trace);
        return new Verdict(true, text, plugin.settings().msg(p, "filter-user-" + rule));
    }

    /**
     * Detects repeated short cycles such as A-B-A-B or A-B-C-A-B-C.
     * The current candidate is evaluated without mutating the caller's history.
     */
    static boolean alternatingSpam(List<String> previous, String current, int maxPatternLength, int minCycles) {
        if (previous == null || current == null || current.isEmpty()) return false;
        int maxPeriod = Math.max(2, Math.min(3, maxPatternLength));
        int cycles = Math.max(2, Math.min(4, minCycles));
        for (int period = 2; period <= maxPeriod; period++) {
            int required = period * cycles;
            if (previous.size() + 1 < required) continue;
            int start = previous.size() + 1 - required;
            List<String> sample = new ArrayList<>(required);
            for (int i = start; i < previous.size(); i++) sample.add(previous.get(i));
            sample.add(current);
            boolean matches = true;
            for (int i = period; i < sample.size(); i++) {
                if (!sample.get(i).equals(sample.get(i % period))) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                Set<String> cycle = new HashSet<>();
                for (int i = 0; i < period; i++) cycle.add(sample.get(i));
                if (cycle.size() == period) return true;
            }
        }
        return false;
    }

    private static int symbolPercent(String s) {
        int sym = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isLetterOrDigit(c) && !Character.isWhitespace(c)) sym++;
        }
        return s.isEmpty() ? 0 : sym * 100 / s.length();
    }

    /** Coeficiente de Dice sobre bigramas (0..1). */
    static double similarity(String a, String b) {
        if (a.equals(b)) return 1;
        if (a.length() < 2 || b.length() < 2) return 0;
        Map<String, Integer> m = new HashMap<>();
        for (int i = 0; i < a.length() - 1; i++) m.merge(a.substring(i, i + 2), 1, Integer::sum);
        int inter = 0;
        for (int i = 0; i < b.length() - 1; i++) {
            String g = b.substring(i, i + 2);
            Integer c = m.get(g);
            if (c != null && c > 0) {
                inter++;
                m.put(g, c - 1);
            }
        }
        return 2.0 * inter / (a.length() + b.length() - 2);
    }

    // ------------------------------------------------------------ comandos (spam, restringidos)

    /** @return null si el comando puede ejecutarse; si no, el mensaje a mostrar. */
    Component checkCommand(Player p, String message) {
        String bare = commandRoot(message);
        if (enabled("security")) {
            CommandPolicy policy = commandPolicy(p);
            if (commandDenied(policy, bare) && !p.hasPermission("sourcechat.bypass.commands")) {
                Rule r = new Rule("security", "filters/security.yml", "blocked-command", null, View.RAW,
                        Act.BLOCK, "", policy.points(), policy.message(), policy.alert(), policy.commands(),
                        Set.of(), "", List.of(), false);
                hit(p, r, "/" + bare, "block", false, null);
                return policy.message().isBlank() ? plugin.settings().msg(p, "filter-cmd-blocked")
                        : Text.MM.deserialize(policy.message());
            }
            if (!p.hasPermission("sourcechat.bypass.filter")) {
                Verdict v = evaluate(p, message, List.of("security"), false, null);
                if (v.blocked()) return v.message();
            }
        }
        if (enabled("user") && !p.hasPermission("sourcechat.bypass.filter.user") && !p.hasPermission("sourcechat.bypass.filter")) {
            long now = System.currentTimeMillis();
            Rate rt = rates.computeIfAbsent(p.getUniqueId(), k -> new Rate());
            boolean spam;
            synchronized (rt) {
                while (!rt.cmds.isEmpty() && now - rt.cmds.peekFirst() > cmdWindowMs) rt.cmds.pollFirst();
                spam = rt.cmds.size() >= cmdMax;
                if (!spam) rt.cmds.addLast(now);
            }
            if (spam) {
                hit(p, synthetic("user", "command-spam", userPoints("command-spam"), userAlerts), "/" + bare, "block", false, null);
                return plugin.settings().msg(p, "filter-user-command");
            }
        }
        return null;
    }

    void clearContentSpyCache(UUID playerId) {
        lastAnvilSpy.remove(playerId);
    }

    boolean contentSpyEnabled() {
        return contentSpyEnabled;
    }

    void spyContent(String type, Player source, String content) {
        if (!contentSpyEnabled || source == null || !plugin.isEnabled()) return;
        if (!contentSpyIgnorePermission.isBlank() && source.hasPermission(contentSpyIgnorePermission)) return;
        String safe = content == null ? "" : content.replaceAll("[\\r\\n]+", " ");
        if (safe.length() > 120) safe = safe.substring(0, 120) + "…";
        if ("anvil".equals(type)) {
            String previous = lastAnvilSpy.put(source.getUniqueId(), safe);
            if (safe.equals(previous)) return; // PrepareAnvilEvent fires repeatedly while the rename preview is refreshed.
        }
        Settings settings = plugin.settings();
        for (UUID id : plugin.state().contentSpies) {
            Player staff = Bukkit.getPlayer(id);
            if (staff == null || !staff.isOnline() || staff.equals(source)
                    || !staff.hasPermission("sourcechat.spy.content")) continue;
            staff.sendMessage(settings.fmt(staff, "spy-content",
                    Placeholder.unparsed("type", type),
                    Placeholder.unparsed("player", source.getName()),
                    Placeholder.unparsed("content", safe)));
        }
    }

    boolean spyIgnored(String message) {
        return spyIgnore.contains(commandRoot(message));
    }

    static String commandRoot(String message) {
        if (message == null || message.isBlank()) return "";
        String command = message.stripLeading();
        while (command.startsWith("/")) command = command.substring(1);
        int end = 0;
        while (end < command.length() && !Character.isWhitespace(command.charAt(end))) end++;
        String root = command.substring(0, end).toLowerCase(Locale.ROOT);
        int namespace = root.lastIndexOf(':');
        return namespace >= 0 ? root.substring(namespace + 1) : root;
    }

    boolean dangerousBuffer(String buffer) {
        String b = buffer.toLowerCase(Locale.ROOT);
        return b.contains("${") || b.contains("%24%7b") || b.contains("jndi:");
    }

    boolean hideTabCommandName(Player player, String buffer) {
        String bare = commandRoot(buffer);
        CommandPolicy policy = commandPolicy(player);
        return shouldHideTab(policy.hideBlocked(), commandDenied(policy, bare), policy.hidden(), bare);
    }

    private CommandPolicy commandPolicy(Player player) {
        Set<String> blocked = new HashSet<>(blockedCommands);
        Set<String> allowed = new HashSet<>(allowedCommands);
        Set<String> hidden = new HashSet<>(hiddenTabCommands);
        String mode = commandMode;
        boolean hide = hideBlockedTab;
        String message = "";
        double pointsValue = 5.0;
        List<String> commands = List.of();
        boolean alert = true;

        CommandGroup selected = commandGroups.get("default");
        for (CommandGroup candidate : commandGroups.values()) {
            if (candidate.id().equals("default") || candidate.permission().isBlank()
                    || !player.hasPermission(candidate.permission())) continue;
            if (selected == null || candidate.priority() > selected.priority()
                    || (candidate.priority() == selected.priority() && candidate.id().compareTo(selected.id()) < 0)) {
                selected = candidate;
            }
        }

        List<CommandGroup> chain = commandGroupChain(commandGroups, selected == null ? null : selected.id());
        if (chain == null) {
            if (warned.add("command-group-invalid-chain")) {
                plugin.getLogger().warning("filters/security.yml · herencia de command-groups inválida; se usa la política global.");
            }
            return new CommandPolicy(commandMode, Set.copyOf(blockedCommands), Set.copyOf(allowedCommands),
                    Set.copyOf(hiddenTabCommands), hideBlockedTab, "", 5.0, List.of(), true);
        }

        for (int i = chain.size() - 1; i >= 0; i--) {
            CommandGroup group = chain.get(i);
            if (!group.mode().isBlank()) mode = group.mode();
            blocked.addAll(group.blocked());
            blocked.removeAll(group.unblocked());
            allowed.addAll(group.allowed());
            allowed.removeAll(group.denied());
            hidden.addAll(group.hidden());
            hidden.removeAll(group.unhidden());
            if (group.hideBlocked() != null) hide = group.hideBlocked();
            if (!group.message().isBlank()) message = group.message();
            if (group.points() >= 0.0) pointsValue = group.points();
            if (!group.commands().isEmpty()) commands = group.commands();
            if (group.alert() != null) alert = group.alert();
        }
        return new CommandPolicy(mode, Set.copyOf(blocked), Set.copyOf(allowed), Set.copyOf(hidden),
                hide, message, pointsValue, commands, alert);
    }

    static List<CommandGroup> commandGroupChain(Map<String, CommandGroup> groups, String selectedId) {
        if (selectedId == null || selectedId.isBlank()) return List.of();
        List<CommandGroup> chain = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        String id = selectedId.toLowerCase(Locale.ROOT);
        for (int depth = 0; depth < 16; depth++) {
            CommandGroup group = groups.get(id);
            if (group == null || !visited.add(id)) return null;
            chain.add(group);
            String parent = group.inherits();
            if (parent == null) return List.copyOf(chain);
            if (parent.equalsIgnoreCase("default")) {
                if (group.id().equals("default") || !groups.containsKey("default")) return List.copyOf(chain);
                id = "default";
            } else {
                id = parent.toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    private static boolean commandDenied(CommandPolicy policy, String root) {
        return isCommandDenied(policy.mode(), policy.blocked(), policy.allowed(), root);
    }

    static boolean isCommandDenied(String mode, Set<String> blocked, Set<String> allowed, String root) {
        if (root == null || root.isBlank()) return false;
        String name = root.toLowerCase(Locale.ROOT);
        return "allowlist".equals(mode) ? !allowed.contains(name) : blocked.contains(name);
    }

    static boolean shouldHideTab(boolean hideBlocked, boolean blocked, Set<String> hidden, String root) {
        return root != null && !root.isBlank()
                && ((hideBlocked && blocked) || (hidden != null && hidden.contains(root.toLowerCase(Locale.ROOT))));
    }

    private static Rule synthetic(String module, String id, double pts, boolean alert) {
        return new Rule(module, "filters/" + module + ".yml", id, null, View.RAW, Act.BLOCK, "", pts, "", alert,
                List.of(), Set.of(), "", List.of(), false);
    }

    // ------------------------------------------------------------ infracciones

    private void hit(Player p, Rule r, String content, String action, boolean dry, List<String> trace) {
        if (dry) {
            if (trace != null) trace.add(r.module() + "/" + r.id() + " → " + action + " (" + Styler.plain(content, 40) + ")");
            return;
        }
        Inf inf = new Inf(System.currentTimeMillis(), p.getUniqueId(), p.getName(), r.module(), r.id(), r.file(),
                content.length() > 120 ? content.substring(0, 120) : content, action, r.points());
        record(inf);
        List<String> acts = r.points() > 0 ? addPoints(p.getUniqueId(), r.points()) : null;
        if (!plugin.isEnabled()) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (r.alert()) alert(inf);
            if (action.equals("block")) plugin.sounds().play(p, "warn");
            for (String cmd : r.commands()) runCommand(p, cmd);
            if (acts != null && p.isOnline()) runActions(p, acts);
        });
    }

    private void record(Inf inf) {
        Deque<Inf> h = history.computeIfAbsent(inf.id(), k -> new ConcurrentLinkedDeque<>());
        h.addLast(inf);
        while (h.size() > historyMax) h.pollFirst();
        recent.addLast(inf);
        while (recent.size() > 500) recent.pollFirst();
        if (logToFile && plugin.isEnabled()) {
            String line = String.format(Locale.ROOT, "%tF %<tT | %s | %s/%s | %s | pts=%.1f | %s%n", inf.time(), inf.player(),
                    inf.module(), inf.rule(), inf.action(), inf.points(), inf.content().replaceAll("[\\r\\n]+", " "));
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    Files.createDirectories(logFile.toPath().getParent());
                    Files.writeString(logFile.toPath(), line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                } catch (IOException ignored) {
                    // el registro en archivo es opcional
                }
            });
        }
    }

    private double current(PState s, long now) {
        synchronized (s) {
            return Math.max(0, s.points - (now - s.last) / 60_000.0 * decay);
        }
    }

    /** Suma puntos y devuelve las acciones del umbral recién alcanzado (o null). */
    private List<String> addPoints(UUID id, double add) {
        AtomicReference<List<String>> actions = new AtomicReference<>();
        points.compute(id, (key, existing) -> {
            PState state = existing == null ? new PState() : existing;
            synchronized (state) {
                long now = System.currentTimeMillis();
                state.points = current(state, now) + add;
                state.last = now;
                int level = 0;
                for (int i = 0; i < thresholds.size(); i++) {
                    if (state.points >= thresholds.get(i).points()) level = i + 1;
                }
                if (level > state.level) actions.set(thresholds.get(level - 1).actions());
                state.level = level;
            }
            return state;
        });
        return actions.get();
    }

    private void runActions(Player p, List<String> acts) {
        Settings st = plugin.settings();
        PState ps = points.get(p.getUniqueId());
        String pts = String.format(Locale.ROOT, "%.0f", ps == null ? 0 : current(ps, System.currentTimeMillis()));
        for (String a : acts) {
            String low = a.toLowerCase(Locale.ROOT);
            if (low.equals("warn")) {
                p.sendMessage(st.msg(p, "filter-points-warn", Placeholder.unparsed("points", pts)));
                plugin.sounds().play(p, "warn");
            } else if (low.startsWith("mute:")) {
                long ms = Durations.parse(a.substring(5).trim());
                if (ms < 0) continue;
                Profile pr = plugin.profiles().of(p);
                pr.muteUntil = ms == 0 ? Long.MAX_VALUE : System.currentTimeMillis() + ms;
                pr.muteReason = st.raw(p, "filter-mute-reason");
                p.sendMessage(st.muted(p, pr));
            } else if (low.equals("kick")) {
                p.kick(st.msg(p, "filter-kick"));
            } else if (low.startsWith("command:")) {
                runCommand(p, a.substring(8).trim());
            }
        }
    }

    /** Solo texto de la configuración (admin). %player% es el nombre validado por el servidor. */
    private void runCommand(Player p, String cmd) {
        if (cmd.isBlank()) return;
        String c = cmd.replace("%player%", p.getName());
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.startsWith("/") ? c.substring(1) : c);
    }

    private void alert(Inf i) {
        Settings st = plugin.settings();
        for (Player s : Bukkit.getOnlinePlayers()) {
            if (!s.hasPermission("sourcechat.alerts")) continue;
            s.sendMessage(st.fmt(s, "filter-alert", Placeholder.unparsed("player", i.player()),
                    Placeholder.unparsed("module", i.module()), Placeholder.unparsed("rule", i.rule()),
                    Placeholder.unparsed("file", i.file()), Placeholder.unparsed("content", i.content()),
                    Placeholder.unparsed("action", i.action())));
        }
        plugin.getLogger().info("[Filtro] " + i.player() + " · " + i.module() + "/" + i.rule() + " (" + i.file() + ") → " + i.action());
        Discord d = plugin.discord();
        if (d != null) d.alert("Filtro · " + i.module(), "**" + i.player() + "** · `" + i.rule() + "` → " + i.action() + "\n`" + i.content().replace('`', '\'') + "`");
    }

    // ------------------------------------------------------------ persistencia del historial

    private void loadHistory() {
        if (!histFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(histFile);
        ConfigurationSection s = y.getConfigurationSection("players");
        if (s == null) return;
        for (String k : s.getKeys(false)) {
            UUID id;
            try {
                id = UUID.fromString(k);
            } catch (IllegalArgumentException ex) {
                continue;
            }
            Deque<Inf> d = new ConcurrentLinkedDeque<>();
            for (Map<?, ?> m : s.getMapList(k)) {
                try {
                    long time = ((Number) m.get("t")).longValue();
                    double infractionPoints = ((Number) m.get("x")).doubleValue();
                    if (time <= 0 || !Double.isFinite(infractionPoints) || infractionPoints < 0.0) continue;
                    d.addLast(new Inf(time, id, String.valueOf(m.get("p")), String.valueOf(m.get("m")), String.valueOf(m.get("r")),
                            String.valueOf(m.get("f")), String.valueOf(m.get("c")), String.valueOf(m.get("a")), infractionPoints));
                } catch (RuntimeException ignored) {
                    // entrada corrupta: se omite
                }
            }
            while (d.size() > historyMax) d.pollFirst();
            if (!d.isEmpty()) history.put(id, d);
        }
        long now = System.currentTimeMillis();
        pruneHistory(now);
        for (Map.Entry<UUID, Deque<Inf>> entry : history.entrySet()) {
            List<Long> times = new ArrayList<>();
            List<Double> values = new ArrayList<>();
            for (Inf infraction : entry.getValue()) {
                if (infraction.points() > 0.0) {
                    times.add(infraction.time());
                    values.add(infraction.points());
                }
            }
            double total = rebuildPoints(times, values, now, decay);
            if (total <= 0.01) continue;
            PState state = new PState();
            state.points = total;
            state.last = now;
            for (int i = 0; i < thresholds.size(); i++) {
                if (total >= thresholds.get(i).points()) state.level = i + 1;
            }
            points.put(entry.getKey(), state);
        }
    }

    static double rebuildPoints(List<Long> eventTimes, List<Double> additions, long now, double decayPerMinute) {
        if (eventTimes == null || additions == null || eventTimes.size() != additions.size()
                || !Double.isFinite(decayPerMinute) || decayPerMinute < 0.0) return 0.0;
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < eventTimes.size(); i++) order.add(i);
        order.sort((a, b) -> Long.compare(eventTimes.get(a), eventTimes.get(b)));
        double total = 0.0;
        long last = 0L;
        for (int index : order) {
            long time = eventTimes.get(index);
            double points = additions.get(index);
            if (time <= 0L || !Double.isFinite(points) || points <= 0.0) continue;
            if (last > 0L) {
                long elapsed = Math.max(0L, time - last);
                total = Math.max(0.0, total - elapsed / 60_000.0 * decayPerMinute);
            }
            total += points;
            last = Math.max(last, time);
        }
        if (last > 0L) {
            long elapsed = Math.max(0L, now - last);
            total = Math.max(0.0, total - elapsed / 60_000.0 * decayPerMinute);
        }
        return total;
    }

    /** El historial conserva un máximo por jugador y descarta entradas antiguas para no crecer indefinidamente. */
    private void pruneHistory(long now) {
        long retention = historyRetentionDays <= 0 ? 0L : historyRetentionDays * 86_400_000L;
        history.entrySet().removeIf(entry -> {
            Deque<Inf> entries = entry.getValue();
            if (retention > 0) entries.removeIf(inf -> now - inf.time() > retention);
            while (entries.size() > historyMax) entries.pollFirst();
            return entries.isEmpty();
        });
    }

    private void saveHistory() {
        synchronized (historyWriteLock) {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<UUID, Deque<Inf>> e : history.entrySet()) {
            List<Map<String, Object>> l = new ArrayList<>();
            for (Inf i : e.getValue()) {
                Map<String, Object> m = new HashMap<>();
                m.put("t", i.time());
                m.put("p", i.player());
                m.put("m", i.module());
                m.put("r", i.rule());
                m.put("f", i.file());
                m.put("c", i.content());
                m.put("a", i.action());
                m.put("x", i.points());
                l.add(m);
            }
            if (!l.isEmpty()) y.set("players." + e.getKey(), l);
        }
        Runnable w = () -> {
            try {
                File tmp = new File(histFile.getParentFile(), "infractions.yml.tmp");
                y.save(tmp);
                try {
                    Files.move(tmp.toPath(), histFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                    Files.move(tmp.toPath(), histFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException ex) {
                plugin.getLogger().warning("No se pudo guardar infractions.yml: " + ex.getMessage());
            }
        };
        w.run();
        }
    }

    // ------------------------------------------------------------ comandos de staff

    /** /sourcechat filter list | toggle &lt;mod&gt; | reload | log [jugador] | points &lt;jugador&gt; | clear &lt;jugador&gt; | test &lt;texto&gt; */
    void command(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        String sub = a.length == 0 ? "list" : a[0].toLowerCase(Locale.ROOT);
        String perm = "sourcechat.filter." + switch (sub) {
            case "log", "points", "clear", "test", "toggle", "reload" -> sub;
            default -> "list";
        };
        if (!s.hasPermission(perm) && !s.hasPermission("sourcechat.admin")) {
            s.sendMessage(st.msg(s, "no-permission"));
            return;
        }
        switch (sub) {
            case "toggle" -> {
                if (a.length < 2 || !MODULES.contains(a[1].toLowerCase(Locale.ROOT))) {
                    s.sendMessage(st.fmt(s, "filter-usage"));
                    return;
                }
                String m = a[1].toLowerCase(Locale.ROOT);
                YamlConfiguration y = ymls.get(m);
                boolean now = !y.getBoolean("enabled", true);
                y.set("enabled", now);
                try {
                    y.save(new File(plugin.getDataFolder(), "filters/" + m + ".yml"));
                } catch (IOException ex) {
                    plugin.getLogger().warning("No se pudo guardar filters/" + m + ".yml: " + ex.getMessage());
                }
                load();
                s.sendMessage(st.msg(s, "filter-toggled", Placeholder.unparsed("module", m),
                        Placeholder.parsed("state", st.raw(s, now ? "state-on" : "state-off"))));
            }
            case "reload" -> {
                load();
                s.sendMessage(st.msg(s, "filter-reloaded"));
            }
            case "log" -> {
                List<Inf> list = new ArrayList<>();
                if (a.length > 1) {
                    var t = plugin.profiles().target(a[1]);
                    if (t != null) {
                        Deque<Inf> d = history.get(t.id());
                        if (d != null) list.addAll(d);
                    }
                } else {
                    list.addAll(recent);
                }
                if (list.isEmpty()) {
                    s.sendMessage(st.msg(s, "filter-history-empty"));
                    return;
                }
                s.sendMessage(st.fmt(s, "filter-log-header", Placeholder.unparsed("count", String.valueOf(list.size()))));
                for (int i = Math.max(0, list.size() - 10); i < list.size(); i++) {
                    Inf n = list.get(i);
                    s.sendMessage(st.fmt(s, "filter-log-line",
                            Placeholder.unparsed("time", String.format(Locale.ROOT, "%tF %<tR", n.time())),
                            Placeholder.unparsed("player", n.player()), Placeholder.unparsed("module", n.module()),
                            Placeholder.unparsed("rule", n.rule()), Placeholder.unparsed("action", n.action()),
                            Placeholder.unparsed("content", n.content())));
                }
            }
            case "points" -> {
                var t = a.length > 1 ? plugin.profiles().target(a[1]) : null;
                if (t == null) {
                    s.sendMessage(st.msg(s, "player-not-found"));
                    return;
                }
                PState ps = points.get(t.id());
                double v = ps == null ? 0 : current(ps, System.currentTimeMillis());
                s.sendMessage(st.msg(s, "filter-points", Placeholder.unparsed("player", t.name()),
                        Placeholder.unparsed("points", String.format(Locale.ROOT, "%.1f", v))));
            }
            case "clear" -> {
                var t = a.length > 1 ? plugin.profiles().target(a[1]) : null;
                if (t == null) {
                    s.sendMessage(st.msg(s, "player-not-found"));
                    return;
                }
                points.remove(t.id());
                history.remove(t.id());
                s.sendMessage(st.msg(s, "filter-cleared", Placeholder.unparsed("player", t.name())));
            }
            case "test" -> {
                if (!(s instanceof Player p) || a.length < 2) {
                    s.sendMessage(st.fmt(s, "filter-usage"));
                    return;
                }
                String text = String.join(" ", java.util.Arrays.copyOfRange(a, 1, a.length));
                for (String line : test(p, text)) s.sendMessage(Component.text("  " + line, net.kyori.adventure.text.format.NamedTextColor.GRAY));
            }
            default -> {
                s.sendMessage(st.fmt(s, "filter-usage"));
                for (String m : MODULES) {
                    s.sendMessage(st.msg(s, "module-line", Placeholder.unparsed("module", m),
                            Placeholder.parsed("state", st.raw(s, enabled(m) ? "state-on" : "state-off"))));
                }
            }
        }
    }

    List<String> tab(CommandSender s, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) out.addAll(List.of("list", "toggle", "reload", "log", "points", "clear", "test"));
        else if (a.length == 2 && a[0].equalsIgnoreCase("toggle")) out.addAll(MODULES);
        else if (a.length == 2 && List.of("log", "points", "clear").contains(a[0].toLowerCase(Locale.ROOT))) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        }
        return out;
    }
}
, 's'), Map.entry('!', 'i'), Map.entry('|', 'l'));
    private static final Map<Character, Character> HOMOGLYPH = Map.ofEntries(
            Map.entry('а', 'a'), Map.entry('е', 'e'), Map.entry('о', 'o'), Map.entry('р', 'p'), Map.entry('с', 'c'),
            Map.entry('х', 'x'), Map.entry('у', 'y'), Map.entry('і', 'i'), Map.entry('ѕ', 's'));

    private static char fold1(char c, boolean leet) {
        char r;
        if (c >= 'a' && c <= 'z') r = c;
        else if (c >= 'A' && c <= 'Z') r = (char) (c + 32);
        else if (c < 128) r = c;
        else if ((c >= '​' && c <= '‏') || c == '⁠' || c == '﻿' || (c >= '‪' && c <= '‮')) r = '\u0000';
        else {
            String d = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFKD);
            r = d.isEmpty() ? c : Character.toLowerCase(d.charAt(0));
            Character h = HOMOGLYPH.get(r);
            if (h != null) r = h;
        }
        if (leet) {
            Character l = LEET.get(r);
            if (l != null) r = l;
        }
        return r;
    }

    static String fold(String s, boolean leet) {
        char[] c = s.toCharArray();
        for (int i = 0; i < c.length; i++) c[i] = fold1(c[i], leet);
        return new String(c);
    }

    private static final Pattern DOT_BRACKET = Pattern.compile("[(\\[{]\\s*(?:dot|punto)\\s*[)\\]}]");
    private static final Pattern DOT_WORD = Pattern.compile(
            "(?<=[a-z0-9])\\s+(?:dot|punto)\\s+(?=[a-z]{2,12}\\b)");
    /** Espacios a ambos lados del punto, o solo antes ("a . com", "a .com"); nunca solo después (frases normales). */
    private static final Pattern DOT_SPACES = Pattern.compile("\\s+\\.\\s+|\\s+\\.(?=\\S)");

    /** Vista para publicidad: sin acentos/ceros anchos, "(dot)" -> ".", espacios alrededor de puntos eliminados. */
    private static String ads(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = fold1(s.charAt(i), false);
            if (c != '\u0000') sb.append(c);
        }
        String t = DOT_BRACKET.matcher(sb).replaceAll(".");
        t = DOT_WORD.matcher(t).replaceAll(".");
        return DOT_SPACES.matcher(t).replaceAll(".");
    }

    private static String view(String s, View v) {
        return switch (v) {
            case RAW -> s;
            case FOLD -> fold(s, false);
            case LEET -> fold(s, true);
            case ADS -> ads(s);
        };
    }

    // ------------------------------------------------------------ regex seguras

    /** CharSequence con presupuesto: si una regex consume demasiado, se aborta (defensa contra ReDoS). */
    static final class Guard implements CharSequence {
        private final CharSequence s;
        private final int[] budget;
        private final int from;
        private final int to;

        Guard(CharSequence s) {
            this(s, new int[]{50_000 + s.length() * 200});
        }

        Guard(CharSequence s, int[] budget) {
            this(s, budget, 0, s.length());
        }

        private Guard(CharSequence s, int[] budget, int from, int to) {
            this.s = s;
            this.budget = budget;
            this.from = from;
            this.to = to;
        }

        @Override
        public int length() {
            return to - from;
        }

        @Override
        public char charAt(int i) {
            if (--budget[0] < 0) throw new IllegalStateException("regex budget exceeded");
            return s.charAt(from + i);
        }

        @Override
        public CharSequence subSequence(int a, int b) {
            return new Guard(s, budget, from + a, from + b);
        }

        @Override
        public String toString() {
            return s.subSequence(from, to).toString();
        }
    }

    static final class Rx {
        private static final Pattern NESTED = Pattern.compile("\\((?:[^()\\\\]|\\\\.)*[+*}](?:[^()\\\\]|\\\\.)*\\)[+*{]|\\((?:[^()\\\\]|\\\\.)*\\|(?:[^()\\\\]|\\\\.)*\\)[+*{]");

        private Rx() {
        }

        static Pattern compile(String rx, boolean ci, java.util.function.Consumer<String> warn) {
            if (rx == null || rx.isBlank()) {
                warn.accept("expresión vacía");
                return null;
            }
            if (rx.length() > 300) {
                warn.accept("expresión demasiado larga (máx. 300)");
                return null;
            }
            if (NESTED.matcher(rx).find()) {
                warn.accept("cuantificadores anidados (riesgo de ReDoS)");
                return null;
            }
            try {
                Pattern p = Pattern.compile(rx, ci ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0);
                try {
                    p.matcher(new Guard("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa!")).find();
                } catch (IllegalStateException | StackOverflowError ex) {
                    warn.accept("consume demasiados recursos en la prueba de rendimiento");
                    return null;
                }
                return p;
            } catch (PatternSyntaxException ex) {
                warn.accept("sintaxis inválida: " + ex.getDescription());
                return null;
            }
        }
    }

    private List<int[]> find(Rule r, String text, int[] budget) {
        List<int[]> out = new ArrayList<>();
        try {
            Matcher m = r.pattern().matcher(new Guard(text, budget));
            while (m.find() && out.size() < 16) {
                if (m.end() > m.start()) out.add(new int[]{m.start(), m.end()});
            }
        } catch (IllegalStateException | StackOverflowError ex) {
            if (warned.add(r.module() + "/" + r.id())) {
                plugin.getLogger().warning("La regla " + r.module() + "/" + r.id() + " superó su presupuesto de CPU; el mensaje se bloqueó por seguridad.");
            }
            return null; // A rule that exceeds its CPU budget must fail closed, never silently allow the input.
        }
        return out;
    }

    static boolean validIpv4Endpoint(String value) {
        if (value == null || value.isBlank()) return false;
        String[] endpoint = value.split(":", -1);
        if (endpoint.length > 2) return false;
        String[] octets = endpoint[0].split("\\.", -1);
        if (octets.length != 4) return false;
        for (String octet : octets) {
            if (octet.isEmpty() || octet.length() > 3 || !octet.chars().allMatch(Character::isDigit)) return false;
            try {
                int number = Integer.parseInt(octet);
                if (number < 0 || number > 255) return false;
            } catch (NumberFormatException ex) {
                return false;
            }
        }
        if (endpoint.length == 2) {
            if (endpoint[1].isEmpty() || endpoint[1].length() > 5 || !endpoint[1].chars().allMatch(Character::isDigit)) return false;
            try {
                int port = Integer.parseInt(endpoint[1]);
                if (port < 1 || port > 65535) return false;
            } catch (NumberFormatException ex) {
                return false;
            }
        }
        return true;
    }

    private static boolean allowed(Rule r, String matched) {
        if (r.allow().isEmpty()) return false;
        String m = matched.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        for (String w : r.allow()) {
            if (r.host()) {
                String h = m.replaceFirst("^[a-z]+://", "").replaceFirst("^www\\.", "");
                int slash = h.indexOf('/');
                if (slash >= 0) h = h.substring(0, slash);
                if (h.equals(w) || h.endsWith("." + w)) return true;
            } else if (m.contains(w)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------ API pública

    boolean enabled(String module) {
        return Boolean.TRUE.equals(on.get(module));
    }

    /** Analiza un mensaje de chat (todos los módulos activos). Hilo asíncrono permitido. */
    Verdict checkChat(Player p, String text) {
        return evaluate(p, text, MODULES, false, null);
    }

    /** Textos que no son chat (carteles, libros, yunque, apodos): sin el módulo "user". */
    Verdict checkContent(Player p, String text) {
        return evaluate(p, text, List.of("security", "client", "advertisement", "offense"), false, null);
    }

    /** true si el texto (p. ej. un apodo) no activa ninguna regla. Sin efectos secundarios. */
    boolean clean(Player p, String text) {
        List<String> trace = new ArrayList<>();
        Verdict v = evaluate(p, text, List.of("security", "advertisement", "offense"), true, trace);
        return !v.blocked() && v.text().equals(text) && trace.isEmpty();
    }

    /** Prueba en seco para /sourcechat filter test. */
    List<String> test(Player p, String text) {
        List<String> trace = new ArrayList<>();
        Verdict v = evaluate(p, text, MODULES, true, trace);
        trace.add((v.blocked() ? "BLOQUEADO" : "PERMITIDO") + " → " + Styler.plain(v.text(), 120));
        return trace;
    }

    private Verdict evaluate(Player p, String text, List<String> mods, boolean dry, List<String> trace) {
        String cur = text;
        EnumMap<View, String> normalizedViews = new EnumMap<>(View.class);
        int[] regexBudget = {regexBudgetBase + Math.min(text.length(), 512) * regexBudgetPerChar};
        for (String mod : mods) {
            if (!enabled(mod)) continue;
            if (!dry && p.hasPermission("sourcechat.bypass.filter." + mod)) continue;
            if (mod.equals("user")) {
                Verdict v = user(p, cur, dry, trace);
                if (v != null) return v;
                continue;
            }
            for (Rule r : rules.getOrDefault(mod, List.of())) {
                if (!r.worlds().isEmpty() && !r.worlds().contains(p.getWorld().getName())) continue;
                if (!r.exceptPerm().isEmpty() && !dry && p.hasPermission(r.exceptPerm())) continue;
                String currentText = cur;
                String v = normalizedViews.computeIfAbsent(r.view(), key -> view(currentText, key));
                List<int[]> spans = find(r, v, regexBudget);
                if (spans == null) {
                    Rule budgetRule = synthetic(mod, "regex-budget-" + r.id(), 10, true);
                    hit(p, budgetRule, cur, "block", dry, trace);
                    if (dry && trace != null) trace.add("Regla omitida por presupuesto de CPU: " + r.id());
                    return new Verdict(true, cur, plugin.settings().msg(p, "filter-regex-budget"));
                }
                spans.removeIf(sp -> {
                    String matched = v.substring(sp[0], sp[1]);
                    return allowed(r, matched)
                            || (r.module().equals("advertisement") && r.id().equals("ip") && !validIpv4Endpoint(matched));
                });
                if (spans.isEmpty()) continue;
                String content = v.substring(spans.get(0)[0], spans.get(0)[1]);
                Act act = r.act() == Act.REPLACE && r.view() == View.ADS ? Act.BLOCK : r.act();
                switch (act) {
                    case WARN -> hit(p, r, content, "warn", dry, trace);
                    case BLOCK -> {
                        hit(p, r, content, "block", dry, trace);
                        return new Verdict(true, cur, blockMessage(p, r));
                    }
                    case REPLACE -> {
                        StringBuilder sb = new StringBuilder(cur);
                        for (int i = spans.size() - 1; i >= 0; i--) {
                            int[] sp = spans.get(i);
                            String rep = r.replace().isEmpty() && !r.module().equals("security") ? "*".repeat(sp[1] - sp[0]) : r.replace();
                            sb.replace(sp[0], sp[1], rep);
                        }
                        cur = sb.toString();
                        normalizedViews.clear();
                        hit(p, r, content, "replace", dry, trace);
                        if (notifyReplace && !dry && r.module().equals("offense")) {
                            p.sendActionBar(plugin.settings().fmt(p, "filter-censored"));
                        }
                    }
                }
            }
        }
        return new Verdict(false, cur, null);
    }

    private Component blockMessage(Player p, Rule r) {
        if (!r.message().isEmpty()) return Text.MM.deserialize(r.message());
        return plugin.settings().msg(p, "filter-" + r.module());
    }

    // ------------------------------------------------------------ módulo user (comportamiento)

    private double userPoints(String rule) {
        return userRulePoints.getOrDefault(rule, userPts);
    }

    private Verdict user(Player p, String text, boolean dry, List<String> trace) {
        long now = System.currentTimeMillis();
        Rate rt = rates.computeIfAbsent(p.getUniqueId(), k -> new Rate());
        String rule = null;
        String norm = fold(text, false).replaceAll("[^\\p{L}\\p{N}]", "");
        if (text.length() > maxLen) {
            rule = "length";
        } else {
            synchronized (rt) {
                while (!rt.times.isEmpty() && now - rt.times.peekFirst() > rateWindowMs) rt.times.pollFirst();
                while (!rt.recent.isEmpty() && now - rt.recent.peekFirst().time() > simWindowMs) rt.recent.pollFirst();
                while (!rt.sequence.isEmpty() && now - rt.sequence.peekFirst().time() > simWindowMs) rt.sequence.pollFirst();
                if (rt.times.size() >= rateMax) {
                    rule = "rate";
                } else if (text.length() >= symMin && symbolPercent(text) >= symPercent) {
                    rule = "symbols";
                } else if (norm.length() >= simMinLen) {
                    for (Sent s : rt.recent) {
                        if (similarity(norm, s.norm()) >= simThreshold) {
                            rule = "similar";
                            break;
                        }
                    }
                }
                if (rule == null && alternatingEnabled && norm.length() >= simMinLen) {
                    List<String> sequence = new ArrayList<>(rt.sequence.size());
                    for (Sequence sent : rt.sequence) sequence.add(sent.norm());
                    if (alternatingSpam(sequence, norm, alternatingMaxPatternLength, alternatingMinCycles)) {
                        rule = "alternating";
                    }
                }
                if (rule == null && !dry) {
                    rt.times.addLast(now);
                    rt.recent.addLast(new Sent(now, norm));
                    while (rt.recent.size() > simKeep) rt.recent.pollFirst();
                    rt.sequence.addLast(new Sequence(now, norm));
                    while (rt.sequence.size() > 8) rt.sequence.pollFirst();
                }
            }
        }
        if (rule == null) return null;
        Rule r = new Rule("user", "filters/user.yml", rule, null, View.RAW, Act.BLOCK, "", userPoints(rule), "", userAlerts,
                List.of(), Set.of(), "", List.of(), false);
        hit(p, r, text, "block", dry, trace);
        return new Verdict(true, text, plugin.settings().msg(p, "filter-user-" + rule));
    }

    /**
     * Detects repeated short cycles such as A-B-A-B or A-B-C-A-B-C.
     * The current candidate is evaluated without mutating the caller's history.
     */
    static boolean alternatingSpam(List<String> previous, String current, int maxPatternLength, int minCycles) {
        if (previous == null || current == null || current.isEmpty()) return false;
        int maxPeriod = Math.max(2, Math.min(3, maxPatternLength));
        int cycles = Math.max(2, Math.min(4, minCycles));
        for (int period = 2; period <= maxPeriod; period++) {
            int required = period * cycles;
            if (previous.size() + 1 < required) continue;
            int start = previous.size() + 1 - required;
            List<String> sample = new ArrayList<>(required);
            for (int i = start; i < previous.size(); i++) sample.add(previous.get(i));
            sample.add(current);
            boolean matches = true;
            for (int i = period; i < sample.size(); i++) {
                if (!sample.get(i).equals(sample.get(i % period))) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                Set<String> cycle = new HashSet<>();
                for (int i = 0; i < period; i++) cycle.add(sample.get(i));
                if (cycle.size() == period) return true;
            }
        }
        return false;
    }

    private static int symbolPercent(String s) {
        int sym = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isLetterOrDigit(c) && !Character.isWhitespace(c)) sym++;
        }
        return s.isEmpty() ? 0 : sym * 100 / s.length();
    }

    /** Coeficiente de Dice sobre bigramas (0..1). */
    static double similarity(String a, String b) {
        if (a.equals(b)) return 1;
        if (a.length() < 2 || b.length() < 2) return 0;
        Map<String, Integer> m = new HashMap<>();
        for (int i = 0; i < a.length() - 1; i++) m.merge(a.substring(i, i + 2), 1, Integer::sum);
        int inter = 0;
        for (int i = 0; i < b.length() - 1; i++) {
            String g = b.substring(i, i + 2);
            Integer c = m.get(g);
            if (c != null && c > 0) {
                inter++;
                m.put(g, c - 1);
            }
        }
        return 2.0 * inter / (a.length() + b.length() - 2);
    }

    // ------------------------------------------------------------ comandos (spam, restringidos)

    /** @return null si el comando puede ejecutarse; si no, el mensaje a mostrar. */
    Component checkCommand(Player p, String message) {
        String bare = commandRoot(message);
        if (enabled("security")) {
            CommandPolicy policy = commandPolicy(p);
            if (commandDenied(policy, bare) && !p.hasPermission("sourcechat.bypass.commands")) {
                Rule r = new Rule("security", "filters/security.yml", "blocked-command", null, View.RAW,
                        Act.BLOCK, "", policy.points(), policy.message(), policy.alert(), policy.commands(),
                        Set.of(), "", List.of(), false);
                hit(p, r, "/" + bare, "block", false, null);
                return policy.message().isBlank() ? plugin.settings().msg(p, "filter-cmd-blocked")
                        : Text.MM.deserialize(policy.message());
            }
            if (!p.hasPermission("sourcechat.bypass.filter")) {
                Verdict v = evaluate(p, message, List.of("security"), false, null);
                if (v.blocked()) return v.message();
            }
        }
        if (enabled("user") && !p.hasPermission("sourcechat.bypass.filter.user") && !p.hasPermission("sourcechat.bypass.filter")) {
            long now = System.currentTimeMillis();
            Rate rt = rates.computeIfAbsent(p.getUniqueId(), k -> new Rate());
            boolean spam;
            synchronized (rt) {
                while (!rt.cmds.isEmpty() && now - rt.cmds.peekFirst() > cmdWindowMs) rt.cmds.pollFirst();
                spam = rt.cmds.size() >= cmdMax;
                if (!spam) rt.cmds.addLast(now);
            }
            if (spam) {
                hit(p, synthetic("user", "command-spam", userPoints("command-spam"), userAlerts), "/" + bare, "block", false, null);
                return plugin.settings().msg(p, "filter-user-command");
            }
        }
        return null;
    }

    void clearContentSpyCache(UUID playerId) {
        lastAnvilSpy.remove(playerId);
    }

    boolean contentSpyEnabled() {
        return contentSpyEnabled;
    }

    void spyContent(String type, Player source, String content) {
        if (!contentSpyEnabled || source == null || !plugin.isEnabled()) return;
        if (!contentSpyIgnorePermission.isBlank() && source.hasPermission(contentSpyIgnorePermission)) return;
        String safe = content == null ? "" : content.replaceAll("[\\r\\n]+", " ");
        if (safe.length() > 120) safe = safe.substring(0, 120) + "…";
        if ("anvil".equals(type)) {
            String previous = lastAnvilSpy.put(source.getUniqueId(), safe);
            if (safe.equals(previous)) return; // PrepareAnvilEvent fires repeatedly while the rename preview is refreshed.
        }
        Settings settings = plugin.settings();
        for (UUID id : plugin.state().contentSpies) {
            Player staff = Bukkit.getPlayer(id);
            if (staff == null || !staff.isOnline() || staff.equals(source)
                    || !staff.hasPermission("sourcechat.spy.content")) continue;
            staff.sendMessage(settings.fmt(staff, "spy-content",
                    Placeholder.unparsed("type", type),
                    Placeholder.unparsed("player", source.getName()),
                    Placeholder.unparsed("content", safe)));
        }
    }

    boolean spyIgnored(String message) {
        return spyIgnore.contains(commandRoot(message));
    }

    static String commandRoot(String message) {
        if (message == null || message.isBlank()) return "";
        String command = message.stripLeading();
        while (command.startsWith("/")) command = command.substring(1);
        int end = 0;
        while (end < command.length() && !Character.isWhitespace(command.charAt(end))) end++;
        String root = command.substring(0, end).toLowerCase(Locale.ROOT);
        int namespace = root.lastIndexOf(':');
        return namespace >= 0 ? root.substring(namespace + 1) : root;
    }

    boolean dangerousBuffer(String buffer) {
        String b = buffer.toLowerCase(Locale.ROOT);
        return b.contains("${") || b.contains("%24%7b") || b.contains("jndi:");
    }

    boolean hideTabCommandName(Player player, String buffer) {
        String bare = commandRoot(buffer);
        CommandPolicy policy = commandPolicy(player);
        return shouldHideTab(policy.hideBlocked(), commandDenied(policy, bare), policy.hidden(), bare);
    }

    private CommandPolicy commandPolicy(Player player) {
        Set<String> blocked = new HashSet<>(blockedCommands);
        Set<String> allowed = new HashSet<>(allowedCommands);
        Set<String> hidden = new HashSet<>(hiddenTabCommands);
        String mode = commandMode;
        boolean hide = hideBlockedTab;
        String message = "";
        double pointsValue = 5.0;
        List<String> commands = List.of();
        boolean alert = true;

        CommandGroup selected = commandGroups.get("default");
        for (CommandGroup candidate : commandGroups.values()) {
            if (candidate.id().equals("default") || candidate.permission().isBlank()
                    || !player.hasPermission(candidate.permission())) continue;
            if (selected == null || candidate.priority() > selected.priority()
                    || (candidate.priority() == selected.priority() && candidate.id().compareTo(selected.id()) < 0)) {
                selected = candidate;
            }
        }

        List<CommandGroup> chain = commandGroupChain(commandGroups, selected == null ? null : selected.id());
        if (chain == null) {
            if (warned.add("command-group-invalid-chain")) {
                plugin.getLogger().warning("filters/security.yml · herencia de command-groups inválida; se usa la política global.");
            }
            return new CommandPolicy(commandMode, Set.copyOf(blockedCommands), Set.copyOf(allowedCommands),
                    Set.copyOf(hiddenTabCommands), hideBlockedTab, "", 5.0, List.of(), true);
        }

        for (int i = chain.size() - 1; i >= 0; i--) {
            CommandGroup group = chain.get(i);
            if (!group.mode().isBlank()) mode = group.mode();
            blocked.addAll(group.blocked());
            blocked.removeAll(group.unblocked());
            allowed.addAll(group.allowed());
            allowed.removeAll(group.denied());
            hidden.addAll(group.hidden());
            hidden.removeAll(group.unhidden());
            if (group.hideBlocked() != null) hide = group.hideBlocked();
            if (!group.message().isBlank()) message = group.message();
            if (group.points() >= 0.0) pointsValue = group.points();
            if (!group.commands().isEmpty()) commands = group.commands();
            if (group.alert() != null) alert = group.alert();
        }
        return new CommandPolicy(mode, Set.copyOf(blocked), Set.copyOf(allowed), Set.copyOf(hidden),
                hide, message, pointsValue, commands, alert);
    }

    static List<CommandGroup> commandGroupChain(Map<String, CommandGroup> groups, String selectedId) {
        if (selectedId == null || selectedId.isBlank()) return List.of();
        List<CommandGroup> chain = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        String id = selectedId.toLowerCase(Locale.ROOT);
        for (int depth = 0; depth < 16; depth++) {
            CommandGroup group = groups.get(id);
            if (group == null || !visited.add(id)) return null;
            chain.add(group);
            String parent = group.inherits();
            if (parent == null) return List.copyOf(chain);
            if (parent.equalsIgnoreCase("default")) {
                if (group.id().equals("default") || !groups.containsKey("default")) return List.copyOf(chain);
                id = "default";
            } else {
                id = parent.toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    private static boolean commandDenied(CommandPolicy policy, String root) {
        return isCommandDenied(policy.mode(), policy.blocked(), policy.allowed(), root);
    }

    static boolean isCommandDenied(String mode, Set<String> blocked, Set<String> allowed, String root) {
        if (root == null || root.isBlank()) return false;
        String name = root.toLowerCase(Locale.ROOT);
        return "allowlist".equals(mode) ? !allowed.contains(name) : blocked.contains(name);
    }

    static boolean shouldHideTab(boolean hideBlocked, boolean blocked, Set<String> hidden, String root) {
        return root != null && !root.isBlank()
                && ((hideBlocked && blocked) || (hidden != null && hidden.contains(root.toLowerCase(Locale.ROOT))));
    }

    private static Rule synthetic(String module, String id, double pts, boolean alert) {
        return new Rule(module, "filters/" + module + ".yml", id, null, View.RAW, Act.BLOCK, "", pts, "", alert,
                List.of(), Set.of(), "", List.of(), false);
    }

    // ------------------------------------------------------------ infracciones

    private void hit(Player p, Rule r, String content, String action, boolean dry, List<String> trace) {
        if (dry) {
            if (trace != null) trace.add(r.module() + "/" + r.id() + " → " + action + " (" + Styler.plain(content, 40) + ")");
            return;
        }
        Inf inf = new Inf(System.currentTimeMillis(), p.getUniqueId(), p.getName(), r.module(), r.id(), r.file(),
                content.length() > 120 ? content.substring(0, 120) : content, action, r.points());
        record(inf);
        List<String> acts = r.points() > 0 ? addPoints(p.getUniqueId(), r.points()) : null;
        if (!plugin.isEnabled()) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (r.alert()) alert(inf);
            if (action.equals("block")) plugin.sounds().play(p, "warn");
            for (String cmd : r.commands()) runCommand(p, cmd);
            if (acts != null && p.isOnline()) runActions(p, acts);
        });
    }

    private void record(Inf inf) {
        Deque<Inf> h = history.computeIfAbsent(inf.id(), k -> new ConcurrentLinkedDeque<>());
        h.addLast(inf);
        while (h.size() > historyMax) h.pollFirst();
        recent.addLast(inf);
        while (recent.size() > 500) recent.pollFirst();
        if (logToFile && plugin.isEnabled()) {
            String line = String.format(Locale.ROOT, "%tF %<tT | %s | %s/%s | %s | pts=%.1f | %s%n", inf.time(), inf.player(),
                    inf.module(), inf.rule(), inf.action(), inf.points(), inf.content().replaceAll("[\\r\\n]+", " "));
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    Files.createDirectories(logFile.toPath().getParent());
                    Files.writeString(logFile.toPath(), line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                } catch (IOException ignored) {
                    // el registro en archivo es opcional
                }
            });
        }
    }

    private double current(PState s, long now) {
        synchronized (s) {
            return Math.max(0, s.points - (now - s.last) / 60_000.0 * decay);
        }
    }

    /** Suma puntos y devuelve las acciones del umbral recién alcanzado (o null). */
    private List<String> addPoints(UUID id, double add) {
        AtomicReference<List<String>> actions = new AtomicReference<>();
        points.compute(id, (key, existing) -> {
            PState state = existing == null ? new PState() : existing;
            synchronized (state) {
                long now = System.currentTimeMillis();
                state.points = current(state, now) + add;
                state.last = now;
                int level = 0;
                for (int i = 0; i < thresholds.size(); i++) {
                    if (state.points >= thresholds.get(i).points()) level = i + 1;
                }
                if (level > state.level) actions.set(thresholds.get(level - 1).actions());
                state.level = level;
            }
            return state;
        });
        return actions.get();
    }

    private void runActions(Player p, List<String> acts) {
        Settings st = plugin.settings();
        PState ps = points.get(p.getUniqueId());
        String pts = String.format(Locale.ROOT, "%.0f", ps == null ? 0 : current(ps, System.currentTimeMillis()));
        for (String a : acts) {
            String low = a.toLowerCase(Locale.ROOT);
            if (low.equals("warn")) {
                p.sendMessage(st.msg(p, "filter-points-warn", Placeholder.unparsed("points", pts)));
                plugin.sounds().play(p, "warn");
            } else if (low.startsWith("mute:")) {
                long ms = Durations.parse(a.substring(5).trim());
                if (ms < 0) continue;
                Profile pr = plugin.profiles().of(p);
                pr.muteUntil = ms == 0 ? Long.MAX_VALUE : System.currentTimeMillis() + ms;
                pr.muteReason = st.raw(p, "filter-mute-reason");
                p.sendMessage(st.muted(p, pr));
            } else if (low.equals("kick")) {
                p.kick(st.msg(p, "filter-kick"));
            } else if (low.startsWith("command:")) {
                runCommand(p, a.substring(8).trim());
            }
        }
    }

    /** Solo texto de la configuración (admin). %player% es el nombre validado por el servidor. */
    private void runCommand(Player p, String cmd) {
        if (cmd.isBlank()) return;
        String c = cmd.replace("%player%", p.getName());
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.startsWith("/") ? c.substring(1) : c);
    }

    private void alert(Inf i) {
        Settings st = plugin.settings();
        for (Player s : Bukkit.getOnlinePlayers()) {
            if (!s.hasPermission("sourcechat.alerts")) continue;
            s.sendMessage(st.fmt(s, "filter-alert", Placeholder.unparsed("player", i.player()),
                    Placeholder.unparsed("module", i.module()), Placeholder.unparsed("rule", i.rule()),
                    Placeholder.unparsed("file", i.file()), Placeholder.unparsed("content", i.content()),
                    Placeholder.unparsed("action", i.action())));
        }
        plugin.getLogger().info("[Filtro] " + i.player() + " · " + i.module() + "/" + i.rule() + " (" + i.file() + ") → " + i.action());
        Discord d = plugin.discord();
        if (d != null) d.alert("Filtro · " + i.module(), "**" + i.player() + "** · `" + i.rule() + "` → " + i.action() + "\n`" + i.content().replace('`', '\'') + "`");
    }

    // ------------------------------------------------------------ persistencia del historial

    private void loadHistory() {
        if (!histFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(histFile);
        ConfigurationSection s = y.getConfigurationSection("players");
        if (s == null) return;
        for (String k : s.getKeys(false)) {
            UUID id;
            try {
                id = UUID.fromString(k);
            } catch (IllegalArgumentException ex) {
                continue;
            }
            Deque<Inf> d = new ConcurrentLinkedDeque<>();
            for (Map<?, ?> m : s.getMapList(k)) {
                try {
                    long time = ((Number) m.get("t")).longValue();
                    double infractionPoints = ((Number) m.get("x")).doubleValue();
                    if (time <= 0 || !Double.isFinite(infractionPoints) || infractionPoints < 0.0) continue;
                    d.addLast(new Inf(time, id, String.valueOf(m.get("p")), String.valueOf(m.get("m")), String.valueOf(m.get("r")),
                            String.valueOf(m.get("f")), String.valueOf(m.get("c")), String.valueOf(m.get("a")), infractionPoints));
                } catch (RuntimeException ignored) {
                    // entrada corrupta: se omite
                }
            }
            while (d.size() > historyMax) d.pollFirst();
            if (!d.isEmpty()) history.put(id, d);
        }
        long now = System.currentTimeMillis();
        pruneHistory(now);
        for (Map.Entry<UUID, Deque<Inf>> entry : history.entrySet()) {
            List<Long> times = new ArrayList<>();
            List<Double> values = new ArrayList<>();
            for (Inf infraction : entry.getValue()) {
                if (infraction.points() > 0.0) {
                    times.add(infraction.time());
                    values.add(infraction.points());
                }
            }
            double total = rebuildPoints(times, values, now, decay);
            if (total <= 0.01) continue;
            PState state = new PState();
            state.points = total;
            state.last = now;
            for (int i = 0; i < thresholds.size(); i++) {
                if (total >= thresholds.get(i).points()) state.level = i + 1;
            }
            points.put(entry.getKey(), state);
        }
    }

    static double rebuildPoints(List<Long> eventTimes, List<Double> additions, long now, double decayPerMinute) {
        if (eventTimes == null || additions == null || eventTimes.size() != additions.size()
                || !Double.isFinite(decayPerMinute) || decayPerMinute < 0.0) return 0.0;
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < eventTimes.size(); i++) order.add(i);
        order.sort((a, b) -> Long.compare(eventTimes.get(a), eventTimes.get(b)));
        double total = 0.0;
        long last = 0L;
        for (int index : order) {
            long time = eventTimes.get(index);
            double points = additions.get(index);
            if (time <= 0L || !Double.isFinite(points) || points <= 0.0) continue;
            if (last > 0L) {
                long elapsed = Math.max(0L, time - last);
                total = Math.max(0.0, total - elapsed / 60_000.0 * decayPerMinute);
            }
            total += points;
            last = Math.max(last, time);
        }
        if (last > 0L) {
            long elapsed = Math.max(0L, now - last);
            total = Math.max(0.0, total - elapsed / 60_000.0 * decayPerMinute);
        }
        return total;
    }

    /** El historial conserva un máximo por jugador y descarta entradas antiguas para no crecer indefinidamente. */
    private void pruneHistory(long now) {
        long retention = historyRetentionDays <= 0 ? 0L : historyRetentionDays * 86_400_000L;
        history.entrySet().removeIf(entry -> {
            Deque<Inf> entries = entry.getValue();
            if (retention > 0) entries.removeIf(inf -> now - inf.time() > retention);
            while (entries.size() > historyMax) entries.pollFirst();
            return entries.isEmpty();
        });
    }

    private void saveHistory() {
        synchronized (historyWriteLock) {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<UUID, Deque<Inf>> e : history.entrySet()) {
            List<Map<String, Object>> l = new ArrayList<>();
            for (Inf i : e.getValue()) {
                Map<String, Object> m = new HashMap<>();
                m.put("t", i.time());
                m.put("p", i.player());
                m.put("m", i.module());
                m.put("r", i.rule());
                m.put("f", i.file());
                m.put("c", i.content());
                m.put("a", i.action());
                m.put("x", i.points());
                l.add(m);
            }
            if (!l.isEmpty()) y.set("players." + e.getKey(), l);
        }
        Runnable w = () -> {
            try {
                File tmp = new File(histFile.getParentFile(), "infractions.yml.tmp");
                y.save(tmp);
                try {
                    Files.move(tmp.toPath(), histFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                    Files.move(tmp.toPath(), histFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException ex) {
                plugin.getLogger().warning("No se pudo guardar infractions.yml: " + ex.getMessage());
            }
        };
        w.run();
        }
    }

    // ------------------------------------------------------------ comandos de staff

    /** /sourcechat filter list | toggle &lt;mod&gt; | reload | log [jugador] | points &lt;jugador&gt; | clear &lt;jugador&gt; | test &lt;texto&gt; */
    void command(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        String sub = a.length == 0 ? "list" : a[0].toLowerCase(Locale.ROOT);
        String perm = "sourcechat.filter." + switch (sub) {
            case "log", "points", "clear", "test", "toggle", "reload" -> sub;
            default -> "list";
        };
        if (!s.hasPermission(perm) && !s.hasPermission("sourcechat.admin")) {
            s.sendMessage(st.msg(s, "no-permission"));
            return;
        }
        switch (sub) {
            case "toggle" -> {
                if (a.length < 2 || !MODULES.contains(a[1].toLowerCase(Locale.ROOT))) {
                    s.sendMessage(st.fmt(s, "filter-usage"));
                    return;
                }
                String m = a[1].toLowerCase(Locale.ROOT);
                YamlConfiguration y = ymls.get(m);
                boolean now = !y.getBoolean("enabled", true);
                y.set("enabled", now);
                try {
                    y.save(new File(plugin.getDataFolder(), "filters/" + m + ".yml"));
                } catch (IOException ex) {
                    plugin.getLogger().warning("No se pudo guardar filters/" + m + ".yml: " + ex.getMessage());
                }
                load();
                s.sendMessage(st.msg(s, "filter-toggled", Placeholder.unparsed("module", m),
                        Placeholder.parsed("state", st.raw(s, now ? "state-on" : "state-off"))));
            }
            case "reload" -> {
                load();
                s.sendMessage(st.msg(s, "filter-reloaded"));
            }
            case "log" -> {
                List<Inf> list = new ArrayList<>();
                if (a.length > 1) {
                    var t = plugin.profiles().target(a[1]);
                    if (t != null) {
                        Deque<Inf> d = history.get(t.id());
                        if (d != null) list.addAll(d);
                    }
                } else {
                    list.addAll(recent);
                }
                if (list.isEmpty()) {
                    s.sendMessage(st.msg(s, "filter-history-empty"));
                    return;
                }
                s.sendMessage(st.fmt(s, "filter-log-header", Placeholder.unparsed("count", String.valueOf(list.size()))));
                for (int i = Math.max(0, list.size() - 10); i < list.size(); i++) {
                    Inf n = list.get(i);
                    s.sendMessage(st.fmt(s, "filter-log-line",
                            Placeholder.unparsed("time", String.format(Locale.ROOT, "%tF %<tR", n.time())),
                            Placeholder.unparsed("player", n.player()), Placeholder.unparsed("module", n.module()),
                            Placeholder.unparsed("rule", n.rule()), Placeholder.unparsed("action", n.action()),
                            Placeholder.unparsed("content", n.content())));
                }
            }
            case "points" -> {
                var t = a.length > 1 ? plugin.profiles().target(a[1]) : null;
                if (t == null) {
                    s.sendMessage(st.msg(s, "player-not-found"));
                    return;
                }
                PState ps = points.get(t.id());
                double v = ps == null ? 0 : current(ps, System.currentTimeMillis());
                s.sendMessage(st.msg(s, "filter-points", Placeholder.unparsed("player", t.name()),
                        Placeholder.unparsed("points", String.format(Locale.ROOT, "%.1f", v))));
            }
            case "clear" -> {
                var t = a.length > 1 ? plugin.profiles().target(a[1]) : null;
                if (t == null) {
                    s.sendMessage(st.msg(s, "player-not-found"));
                    return;
                }
                points.remove(t.id());
                history.remove(t.id());
                s.sendMessage(st.msg(s, "filter-cleared", Placeholder.unparsed("player", t.name())));
            }
            case "test" -> {
                if (!(s instanceof Player p) || a.length < 2) {
                    s.sendMessage(st.fmt(s, "filter-usage"));
                    return;
                }
                String text = String.join(" ", java.util.Arrays.copyOfRange(a, 1, a.length));
                for (String line : test(p, text)) s.sendMessage(Component.text("  " + line, net.kyori.adventure.text.format.NamedTextColor.GRAY));
            }
            default -> {
                s.sendMessage(st.fmt(s, "filter-usage"));
                for (String m : MODULES) {
                    s.sendMessage(st.msg(s, "module-line", Placeholder.unparsed("module", m),
                            Placeholder.parsed("state", st.raw(s, enabled(m) ? "state-on" : "state-off"))));
                }
            }
        }
    }

    List<String> tab(CommandSender s, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) out.addAll(List.of("list", "toggle", "reload", "log", "points", "clear", "test"));
        else if (a.length == 2 && a[0].equalsIgnoreCase("toggle")) out.addAll(MODULES);
        else if (a.length == 2 && List.of("log", "points", "clear").contains(a[0].toLowerCase(Locale.ROOT))) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        }
        return out;
    }
}
