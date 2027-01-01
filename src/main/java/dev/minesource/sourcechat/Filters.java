package dev.minesource.sourcechat;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.Material;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Protección del chat por módulos (filters/*.yml): security, client, advertisement, offense y user.
 * Reglas YAML con regex validadas (anti-ReDoS), puntos de infracción con escalado, alertas a staff e historial.
 * El análisis de reglas usa texto y regex con presupuesto acotado. Las entradas que consultan jugador/mundo
 * exigen el hilo principal; los efectos (alertas, comandos y castigos) también se ejecutan allí.
 */
final class Filters {

    static final List<String> MODULES = List.of("security", "client", "advertisement", "offense", "toxicity", "user");

    // Privacy-critical command roots are never exposed through CommandSpy, even when
    // an administrator has not configured additional exclusions.
    private static final Set<String> COMMAND_SPY_PRIVATE_ROOTS = Set.of(
            "msg", "m", "w", "tell", "whisper", "reply", "r", "conv",
            "mail", "correo", "mailbox",
            "login", "l", "log", "logout", "register", "reg", "unregister",
            "auth", "authme", "nlogin", "loginsecurity", "librelogin", "xauth",
            "advancedlogin", "fastlogin", "loginplugin",
            "password", "changepassword", "changepass", "changepw", "setpassword",
            "setpw", "resetpassword", "resetpw", "passwd", "pass", "pw",
            "2fa", "totp", "otp", "pin", "captcha", "verify", "verification",
            "recovery", "recover", "email", "changeemail", "setemail",
            "verifyemail", "emailverify", "premium", "cracked");


    static final String CLIENT_AD_REGEX =
            "\\b(?:meteor|rusherhack|wurst|aristois|liquidbounce|vape|future|impact|sigma|inertia|thunderhack|bleachhack|fdp|raven|rise|tenacity|astolfo|novoline|exhibition|drip|wolfram|ares|kami)\\b\\s+(?:client|hack|hacks|hacked|cheat|cheats|v?\\d+)\\b";
    static final String CLIENT_SPAM_REGEX =
            "\\b(?:meteor|rusherhack|wurst|aristois|liquidbounce|thunderhack|bleachhack|fdp|raven|rise|tenacity|astolfo|novoline|exhibition|drip|wolfram|ares|kami)\\b.{0,15}\\b(?:download|free|cracked|best|discord)\\b";

    /** Builds a bounded client-name alternation from client.yml; invalid entries are ignored. */
    static String clientNameRegex(List<String> configuredNames) {
        if (configuredNames == null || configuredNames.isEmpty()) return "(?!)";
        List<String> names = configuredNames.stream()
                .filter(java.util.Objects::nonNull)
                .map(name -> name.trim().toLowerCase(Locale.ROOT))
                .filter(name -> name.matches("[a-z0-9](?:[a-z0-9_-]{0,30}[a-z0-9])"))
                .distinct()
                .limit(100)
                .sorted((a, b) -> Integer.compare(b.length(), a.length()))
                .toList();
        if (names.isEmpty()) return "(?!)";
        return names.stream().map(Pattern::quote).collect(java.util.stream.Collectors.joining("|", "(?:", ")"));
    }

    static String clientAdvertisementRegex(List<String> configuredNames, boolean promotional) {
        String names = clientNameRegex(configuredNames);
        if (promotional) {
            String promotion = "\\b(?:download|free|cracked|best|discord|join|sale|selling|buy|paid|inject|cheat)\\b";
            return "(?:" + promotion + ".{0,24}\\b" + names + "\\b|\\b" + names + "\\b.{0,24}" + promotion + ")";
        }
        return "\\b" + names + "\\b\\s+(?:client|hack|hacks|hacked|cheat|cheats|mod|mods|v?\\d+(?:\\.\\d+){0,2})\\b";
    }

    static final String MINIMESSAGE_DANGEROUS_TAGS_REGEX =
            "<\\s*/?\\s*(?:click|hover|insert|insertion|font|selector|score|nbt|key|lang|translate|tr)\\b[^>]{0,200}>";

    enum Act { BLOCK, REPLACE, WARN }

    enum View { RAW, FOLD, LEET, ADS }

    private static final int VIEW_COUNT = View.values().length;

    record Rule(String module, String file, String id, Pattern pattern, View view, Act act, String replace,
                double points, String message, boolean alert, List<String> commands, Set<String> worlds,
                String exceptPerm, List<String> allow, int priority, boolean host) {
        Rule {
            module = java.util.Objects.requireNonNull(module, "module");
            file = java.util.Objects.requireNonNullElse(file, "");
            id = java.util.Objects.requireNonNullElse(id, "");
            // Synthetic moderation rules intentionally have no regex pattern.
            java.util.Objects.requireNonNull(view, "view");
            java.util.Objects.requireNonNull(act, "act");
            replace = java.util.Objects.requireNonNullElse(replace, "");
            message = java.util.Objects.requireNonNullElse(message, "");
            commands = List.copyOf(commands == null ? List.of() : commands);
            worlds = Set.copyOf(worlds == null ? Set.of() : worlds);
            exceptPerm = java.util.Objects.requireNonNullElse(exceptPerm, "");
            allow = List.copyOf(allow == null ? List.of() : allow);
        }
    }

    record Verdict(boolean blocked, String text, MessageDocument message,
                   String module, String rule, String action, boolean alert) {
        Verdict(boolean blocked, String text, MessageDocument message) {
            this(blocked, text, message, "", "", "", false);
        }
    }

    /**
     * Frozen rule map built once per configuration reload. The marker lets per-player
     * snapshots share the already immutable configuration without copying every rule.
     */
    private static final class FrozenRuleMap extends java.util.AbstractMap<String, List<Rule>> {
        private final Map<String, List<Rule>> delegate;

        FrozenRuleMap(Map<String, List<Rule>> source) {
            Map<String, List<Rule>> frozen = new HashMap<>();
            if (source != null) {
                source.forEach((module, moduleRules) ->
                        frozen.put(module, List.copyOf(moduleRules == null ? List.of() : moduleRules)));
            }
            delegate = Map.copyOf(frozen);
        }

        @Override
        public Set<Map.Entry<String, List<Rule>>> entrySet() {
            return delegate.entrySet();
        }

        @Override
        public List<Rule> get(Object key) {
            return delegate.get(key);
        }
    }

    /**
     * Immutable input for the rule-only moderation stage. It contains no Bukkit objects,
     * live Player references, profile references, or mutable configuration sections.
     */
    record RuleSnapshot(long revision, List<String> modules, Map<String, List<Rule>> rules,
                        Set<String> enabledModules, String world,
                        Set<String> bypassedModules, Set<String> exceptPermissions,
                        int regexBudgetBase, int regexBudgetPerChar) {
        RuleSnapshot {
            modules = List.copyOf(modules);
            if (!(rules instanceof FrozenRuleMap)) {
                Map<String, List<Rule>> copiedRules = new HashMap<>();
                if (rules != null) {
                    rules.forEach((module, moduleRules) ->
                            copiedRules.put(module, List.copyOf(moduleRules == null ? List.of() : moduleRules)));
                }
                rules = Map.copyOf(copiedRules);
            }
            enabledModules = Set.copyOf(enabledModules);
            world = world == null ? "" : world;
            bypassedModules = Set.copyOf(bypassedModules);
            exceptPermissions = Set.copyOf(exceptPermissions);
            regexBudgetBase = Math.max(0, regexBudgetBase);
            regexBudgetPerChar = Math.max(0, regexBudgetPerChar);
        }
    }

    record RuleEffect(Rule rule, String content, String action) {
    }

    record RuleCommitResult(boolean applied, Verdict verdict) {
    }

    record RulePreparation(boolean evaluateRules, List<String> modules, RuleSnapshot snapshot,
                           Verdict immediateVerdict, boolean userBypassed, boolean dry) {
        RulePreparation {
            modules = List.copyOf(modules);
        }
    }

    record RuleEvaluation(long revision, String text, boolean blocked, Rule blockedRule,
                          boolean regexBudgetExceeded, List<RuleEffect> effects) {
        RuleEvaluation {
            text = text == null ? "" : text;
            effects = List.copyOf(effects);
        }
    }

    record NormalizedView(String text, int[] sourceStarts, int[] sourceEnds) {
    }

    record Inf(long time, UUID id, String player, String module, String rule, String file, String content,
               String action, double points) {
    }

    record Threshold(double points, List<String> actions) {
    }

    record CommandGroup(String id, String permission, int priority, String inherits, String mode,
                                Set<String> blocked, Set<String> unblocked, Set<String> allowed, Set<String> denied,
                                Set<String> hidden, Set<String> unhidden,
                                Set<String> blockedSubcommands, Set<String> unblockedSubcommands,
                                Set<String> allowedSubcommands, Set<String> deniedSubcommands,
                                Set<String> hiddenSubcommands, Set<String> unhiddenSubcommands,
                                Boolean hideBlocked, String message, double points, List<String> commands,
                                Boolean alert, Key sound, String title, String subtitle) {
    }

    private record CommandPolicy(String mode, Set<String> blocked, Set<String> allowed, Set<String> hidden,
                                 Set<String> blockedSubcommands, Set<String> allowedSubcommands, Set<String> hiddenSubcommands,
                                 boolean hideBlocked, String message, double points, List<String> commands,
                                 boolean alert, Key sound, String title, String subtitle) {
    }

    private static final class PState {
        double points;
        long last;
    }

    record Sent(long time, String norm) {
    }

    record Sequence(long time, String norm) {
    }

    static final class Rate {
        final ArrayDeque<Long> times = new ArrayDeque<>();
        final ArrayDeque<Sent> recent = new ArrayDeque<>();
        final ArrayDeque<Sequence> sequence = new ArrayDeque<>();
        final ArrayDeque<Long> cmds = new ArrayDeque<>();
        // Reused while the Rate lock is held; avoids a temporary List/array on every message.
        final String[] alternatingScratch = new String[12];
    }

    /**
     * Creates an isolated view of a player's anti-spam windows for dry-run evaluation.
     * Pruning expired entries on the copy must never mutate live moderation state.
     */
    static Rate copyRateForDryRun(Rate source) {
        Rate copy = new Rate();
        if (source == null) return copy;
        synchronized (source) {
            copy.times.addAll(source.times);
            copy.recent.addAll(source.recent);
            copy.sequence.addAll(source.sequence);
            copy.cmds.addAll(source.cmds);
        }
        return copy;
    }

    // ------------------------------------------------------------ estado

    private final SourceChat plugin;
    private final File logFile;
    private final File histFile;
    private final Map<String, YamlConfiguration> ymls = new ConcurrentHashMap<>();
    private volatile Map<String, Boolean> on = Map.of();
    private volatile Map<String, List<Rule>> rules = Map.of();
    private volatile Map<String, Set<String>> ruleExceptionPermissions = Map.of();
    private volatile long rulesRevision;
    private volatile List<Threshold> thresholds = List.of();
    private volatile Set<String> blockedCommands = Set.of();
    private volatile Set<String> allowedCommands = Set.of();
    private volatile Set<String> hiddenTabCommands = Set.of();
    private volatile Set<String> blockedSubcommands = Set.of();
    private volatile Set<String> allowedSubcommands = Set.of();
    private volatile Set<String> hiddenTabSubcommands = Set.of();
    private volatile Map<String, CommandGroup> commandGroups = Map.of();
    private volatile Map<String, String> commandAliases = Map.of();
    private volatile String commandMode = "blocklist";
    private volatile boolean hideBlockedTab = true;
    private volatile Set<String> spyIgnore = Set.of();
    private volatile boolean contentSpyEnabled;
    private volatile String contentSpyIgnorePermission = "sourcechat.spy.content.bypass";
    private volatile double decay = 1.0;
    private volatile boolean notifyReplace = true;
    private volatile boolean logToFile = true;
    private volatile long filterLogMaxBytes = 20L * 1024L * 1024L;
    private volatile int maxLen = 256;
    private volatile int maxCommandLength = 1024;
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
    private volatile boolean adaptiveSpam = true;
    private volatile double adaptivePointsPerStep = 5.0;
    private volatile int adaptiveMaxReduction = 3;
    private volatile long rateWindowMs = 8_000;
    private volatile int cmdMax = 8;
    private volatile long cmdWindowMs = 5_000;
    private volatile double userPts = 1;
    private volatile Map<String, Double> userRulePoints = Map.of();
    private volatile boolean userAlerts = false;
    private volatile int historyMax = 100;
    private volatile int historyRetentionDays = 90;
    private volatile int offenseTermCount;
    private volatile int offensePatternCount;
    private volatile int offenseDuplicates;
    private volatile int offenseRejected;
    private volatile int offenseTruncated;
    private volatile Map<String, Integer> offenseSourceCounts = Map.of();
    private volatile Set<String> offenseCanonicalTerms = Set.of();

    private final Map<UUID, PState> points = new ConcurrentHashMap<>();
    private final Map<UUID, Rate> rates = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Inf>> history = new ConcurrentHashMap<>();
    private final Deque<Inf> recent = new ConcurrentLinkedDeque<>();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private final Map<UUID, String> lastAnvilSpy = new ConcurrentHashMap<>();
    private record AnvilCache(String text, String world, int permissionMask, Verdict verdict) {}
    private final Map<UUID, AnvilCache> anvilChecks = new ConcurrentHashMap<>();
    private final Object historyWriteLock = new Object();
    private final Object historyCapacityLock = new Object();
    private int historyEntryCount;
    private static final int MAX_RULE_MATCHES = 128;
    private static final int MAX_HISTORY_PLAYERS = 50_000;
    private static final int MAX_HISTORY_ENTRIES = 250_000;
    private static final int[] NO_OFFSETS = new int[0];
    private static final ConcurrentHashMap<String, Pattern> WORD_WHITELIST_PATTERNS = new ConcurrentHashMap<>();
    private static final int FILTER_LOG_QUEUE_CAPACITY = 2048;
    private static final int FILTER_LOG_BATCH_SIZE = 256;
    private final Object filterLogWriteLock = new Object();
    private final Object filterLogDrainLock = new Object();
    private final BlockingQueue<String> filterLogQueue = new ArrayBlockingQueue<>(FILTER_LOG_QUEUE_CAPACITY);
    private final AtomicBoolean filterLogDrainQueued = new AtomicBoolean();
    private final AtomicLong filterLogDropped = new AtomicLong();
    private volatile boolean historyStorageHealthy = true;
    private final AtomicBoolean historyDirty = new AtomicBoolean();
    private final AtomicBoolean historySaveQueued = new AtomicBoolean();
    private BukkitTask cleaner;
    private FilterListener listener;
    private volatile boolean stopping;

    Filters(SourceChat plugin) {
        this.plugin = plugin;
        this.logFile = new File(plugin.getDataFolder(), "logs/filters.log");
        this.histFile = new File(plugin.getDataFolder(), "infractions.yml");
    }

    void start() {
        stopping = false;
        load();
        loadHistory();
        listener = new FilterListener(plugin, this);
        plugin.getServer().getPluginManager().registerEvents(listener, plugin);
        cleaner = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::cleanup, 6000L, 6000L);
    }

    void stop() {
        stopping = true;
        if (cleaner != null) cleaner.cancel();
        cleaner = null;
        if (listener != null) org.bukkit.event.HandlerList.unregisterAll(listener);
        listener = null;
        saveHistory();
        drainFilterLogQueueFully();
        points.clear();
        rates.clear();
        lastAnvilSpy.clear();
        anvilChecks.clear();
    }

    private static long rateClockMillis() {
        return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
    }

    private void cleanup() {
        long now = System.currentTimeMillis();
        long rateNow = rateClockMillis();
        points.forEach((id, state) -> points.computeIfPresent(id, (key, currentState) -> {
            if (currentState != state) return currentState;
            synchronized (currentState) {
                return current(currentState, now) <= 0.01 ? null : currentState;
            }
        }));
        rates.forEach((id, observed) -> rates.computeIfPresent(id, (key, currentState) -> {
            if (currentState != observed) return currentState;
            synchronized (currentState) {
                boolean stale = (currentState.times.isEmpty() || rateNow - currentState.times.peekLast() > 120_000)
                        && (currentState.cmds.isEmpty() || rateNow - currentState.cmds.peekLast() > 120_000)
                        && (currentState.recent.isEmpty()
                        || rateNow - currentState.recent.peekLast().time() > Math.max(120_000L, simWindowMs));
                return stale ? null : currentState;
            }
        }));
        pruneHistory(System.currentTimeMillis());
        saveHistory();
    }

    // ------------------------------------------------------------ carga

    void load() {
        // A reload replaces rules and module state; cached anvil verdicts are no longer authoritative.
        anvilChecks.clear();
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
        rebuildCommandAliases();
        blockedCommands = lowerCommandRoots(boundedStrings(sec, "blocked-commands", 1000, "filters/security.yml"));
        allowedCommands = lowerCommandRoots(boundedStrings(sec, "allowed-commands", 1000, "filters/security.yml"));
        hiddenTabCommands = lowerCommandRoots(boundedStrings(sec, "hide-tab-commands", 1000, "filters/security.yml"));
        blockedSubcommands = lowerCommandPaths(boundedStrings(sec, "blocked-subcommands", 2000, "filters/security.yml"));
        allowedSubcommands = lowerCommandPaths(boundedStrings(sec, "allowed-subcommands", 2000, "filters/security.yml"));
        hiddenTabSubcommands = lowerCommandPaths(boundedStrings(sec, "hide-tab-subcommands", 2000, "filters/security.yml"));
        Map<String, CommandGroup> groups = new HashMap<>();
        ConfigurationSection groupSection = sec.getConfigurationSection("command-groups");
        if (groupSection != null) {
            int groupCount = 0;
            for (String rawId : groupSection.getKeys(false)) {
                if (groupCount >= 100) {
                    plugin.getLogger().warning("filters/security.yml · máximo 100 command-groups; los restantes se ignoran.");
                    break;
                }
                groupCount++;
                ConfigurationSection group = groupSection.getConfigurationSection(rawId);
                if (group == null) continue;
                String id = rawId.toLowerCase(Locale.ROOT);
                if (id.length() > 64) { plugin.getLogger().warning("filters/security.yml · id de command-group demasiado largo; se ignora."); continue; }
                String mode = java.util.Objects.requireNonNullElse(group.getString("mode", ""), "").trim().toLowerCase(Locale.ROOT);
                if (!mode.isEmpty() && !mode.equals("blocklist") && !mode.equals("allowlist")) {
                    plugin.getLogger().warning("filters/security.yml · grupo '" + id + "': mode inválido; se hereda el modo padre.");
                    mode = "";
                }
                String permission = java.util.Objects.requireNonNullElse(group.getString("permission", ""), "").trim();
                String inherits = java.util.Objects.requireNonNullElse(group.getString("inherits", "default"), "default").trim().toLowerCase(Locale.ROOT);
                if (permission.length() > 128 || inherits.length() > 64) {
                    plugin.getLogger().warning("filters/security.yml · grupo '" + id + "': permission o inherits demasiado largo; se ignora.");
                    continue;
                }
                Boolean hide = group.contains("hide-blocked-tab-completions")
                        ? group.getBoolean("hide-blocked-tab-completions") : null;
                groups.put(id, new CommandGroup(id,
                        permission,
                        boundedInt(group.getInt("priority", 0), -10_000, 10_000),
                        inherits,
                        mode, lowerCommandRoots(boundedStrings(group, "blocked-commands", 1000, "filters/security.yml · grupo " + id)),
                        lowerCommandRoots(boundedStrings(group, "unblocked-commands", 1000, "filters/security.yml · grupo " + id)),
                        lowerCommandRoots(boundedStrings(group, "allowed-commands", 1000, "filters/security.yml · grupo " + id)),
                        lowerCommandRoots(boundedStrings(group, "denied-commands", 1000, "filters/security.yml · grupo " + id)),
                        lowerCommandRoots(boundedStrings(group, "hide-tab-commands", 1000, "filters/security.yml · grupo " + id)),
                        lowerCommandRoots(boundedStrings(group, "show-tab-commands", 1000, "filters/security.yml · grupo " + id)),
                        lowerCommandPaths(boundedStrings(group, "blocked-subcommands", 1000, "filters/security.yml · grupo " + id)),
                        lowerCommandPaths(boundedStrings(group, "unblocked-subcommands", 1000, "filters/security.yml · grupo " + id)),
                        lowerCommandPaths(boundedStrings(group, "allowed-subcommands", 1000, "filters/security.yml · grupo " + id)),
                        lowerCommandPaths(boundedStrings(group, "denied-subcommands", 1000, "filters/security.yml · grupo " + id)),
                        lowerCommandPaths(boundedStrings(group, "hide-tab-subcommands", 1000, "filters/security.yml · grupo " + id)),
                        lowerCommandPaths(boundedStrings(group, "show-tab-subcommands", 1000, "filters/security.yml · grupo " + id)), hide,
                        java.util.Objects.requireNonNullElse(group.getString("message", ""), "").substring(0,
                                Math.min(512, java.util.Objects.requireNonNullElse(group.getString("message", ""), "").length())),
                        group.contains("points") ? boundedDouble(group.getDouble("points", 5.0), 5.0, 0.0, 100.0) : -1.0,
                        boundedStrings(group, "commands", 8, "filters/security.yml · grupo " + id).stream().filter(command -> command.length() <= 256).toList(),
                        group.contains("alert") ? group.getBoolean("alert") : null,
                        parseCommandSound(group.getString("sound", ""), id),
                        java.util.Objects.requireNonNullElse(group.getString("title", ""), "").substring(0,
                                Math.min(256, java.util.Objects.requireNonNullElse(group.getString("title", ""), "").length())),
                        java.util.Objects.requireNonNullElse(group.getString("subtitle", ""), "").substring(0,
                                Math.min(256, java.util.Objects.requireNonNullElse(group.getString("subtitle", ""), "").length()))));
            }
        }
        commandGroups = Map.copyOf(groups);
        commandMode = sec.getString("command-mode", "blocklist").equalsIgnoreCase("allowlist") ? "allowlist" : "blocklist";
        maxCommandLength = boundedInt(sec.getInt("max-command-length", 1024), 64, 4096);
        hideBlockedTab = sec.getBoolean("hide-blocked-tab-completions", true);
        spyIgnore = lower(boundedStrings(sec, "command-spy.ignore", 500, "filters/security.yml"));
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
        adaptiveSpam = u.getBoolean("adaptive.enabled", true);
        adaptivePointsPerStep = boundedDouble(u.getDouble("adaptive.points-per-step", 5.0), 5.0, 0.5, 1000.0);
        adaptiveMaxReduction = boundedInt(u.getInt("adaptive.max-limit-reduction", 3), 0, 10);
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
        filterLogMaxBytes = Math.max(1L, Math.min(2048L, plugin.getConfig().getLong("logs.max-file-mb", 20L))) * 1024L * 1024L;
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
        rules = new FrozenRuleMap(rl);
        Map<String, Set<String>> exceptionPermissions = new HashMap<>();
        rl.forEach((module, moduleRules) -> {
            Set<String> permissions = new HashSet<>();
            for (Rule rule : moduleRules) {
                if (rule.exceptPerm() != null && !rule.exceptPerm().isBlank()) {
                    permissions.add(rule.exceptPerm());
                }
            }
            exceptionPermissions.put(module, Set.copyOf(permissions));
        });
        ruleExceptionPermissions = Map.copyOf(exceptionPermissions);
        rulesRevision++;
        warned.clear();
        lastAnvilSpy.clear();
        anvilChecks.clear();
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!plugin.isEnabled()) return;
                for (Player online : Bukkit.getOnlinePlayers()) online.updateCommands();
            });
        }
    }

    private Key parseCommandSound(String raw, String groupId) {
        if (raw == null || raw.isBlank()) return null;
        NamespacedKey namespacedKey = NamespacedKey.fromString(raw.trim().toLowerCase(Locale.ROOT));
        if (namespacedKey == null) {
            plugin.getLogger().warning("filters/security.yml · grupo '" + groupId + "': clave de sonido inválida '" + raw
                    + "'; usa una clave namespaced como minecraft:block.note_block.bass.");
            return null;
        }
        if (Registry.SOUND_EVENT.get(namespacedKey) == null) {
            plugin.getLogger().fine("filters/security.yml · sonido '" + namespacedKey
                    + "' no registrado por el servidor; se permite para resource packs personalizados.");
        }
        return Key.key(namespacedKey.toString());
    }

    private static int boundedInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double boundedDouble(double value, double fallback, double min, double max) {
        return Double.isFinite(value) ? Math.max(min, Math.min(max, value)) : fallback;
    }

    private static Set<String> lower(List<String> l) {
        Set<String> normalized = new HashSet<>();
        if (l == null) return Set.of();
        for (String value : l.stream().limit(1000).toList()) {
            if (value == null || value.isBlank()) continue;
            String command = value.strip().toLowerCase(Locale.ROOT);
            while (command.startsWith("/")) command = command.substring(1);
            int end = 0;
            while (end < command.length() && !Character.isWhitespace(command.charAt(end))) end++;
            String root = command.substring(0, end);
            int namespace = root.lastIndexOf(':');
            if (namespace >= 0) root = root.substring(namespace + 1);
            if (!root.isBlank()) normalized.add(root);
        }
        return Set.copyOf(normalized);
    }

    private Set<String> lowerCommandRoots(List<String> values) {
        Set<String> normalized = new HashSet<>();
        if (values == null) return Set.of();
        for (String value : values.stream().limit(1000).toList()) {
            String root = resolveCommandRoot(value);
            if (!root.isBlank()) normalized.add(root);
        }
        return Set.copyOf(normalized);
    }

    private Set<String> lowerCommandPaths(List<String> values) {
        Set<String> normalized = new HashSet<>();
        if (values == null) return Set.of();
        for (String value : values.stream().limit(1000).toList()) {
            if (value == null || value.strip().split("\\s+").length != 2) continue;
            String path = normalizeCommandPath(value);
            if (!path.isBlank()) normalized.add(path);
        }
        return Set.copyOf(normalized);
    }

    private String normalizeCommandPath(String value) {
        if (value == null || value.isBlank()) return "";
        String[] parts = value.strip().split("\\s+");
        if (parts.length < 2) return "";
        String root = resolveCommandRoot(parts[0]);
        String subcommand = parts[1].toLowerCase(Locale.ROOT);
        if (!subcommand.matches("[a-z0-9:_-]{1,64}")) return "";
        int namespace = subcommand.lastIndexOf(':');
        if (namespace >= 0) subcommand = subcommand.substring(namespace + 1);
        return root.isBlank() ? "" : root + " " + subcommand;
    }

    private String commandSubcommandPath(String message) {
        return normalizeCommandPath(message);
    }

    private String resolveCommandRoot(String message) {
        String root = commandRoot(message);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 5 && !root.isBlank() && seen.add(root); i++) {
            String target = commandAliases.get(root);
            if (target == null || target.equals(root)) break;
            root = target;
        }
        return root;
    }

    private void rebuildCommandAliases() {
        Map<String, String> aliases = new HashMap<>();
        try {
            plugin.getServer().getCommandAliases().forEach((alias, targets) -> {
                if (alias == null || targets == null || targets.length == 0) return;
                String key = commandRoot(alias);
                String target = commandRoot(targets[0]);
                if (!key.isBlank() && !target.isBlank()) aliases.put(key, target);
            });
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Command Guard: no se pudieron leer los aliases globales del servidor.");
        }
        for (org.bukkit.plugin.Plugin loaded : plugin.getServer().getPluginManager().getPlugins()) {
            Map<String, Map<String, Object>> definitions = loaded.getDescription().getCommands();
            if (definitions == null) continue;
            for (Map.Entry<String, Map<String, Object>> entry : definitions.entrySet()) {
                String target = commandRoot(entry.getKey());
                if (target.isBlank() || entry.getValue() == null) continue;
                Object rawAliases = entry.getValue().get("aliases");
                if (rawAliases instanceof String alias) {
                    String key = commandRoot(alias);
                    if (!key.isBlank()) aliases.putIfAbsent(key, target);
                } else if (rawAliases instanceof List<?> list) {
                    for (Object raw : list) {
                        String key = commandRoot(raw == null ? "" : String.valueOf(raw));
                        if (!key.isBlank()) aliases.putIfAbsent(key, target);
                    }
                }
            }
        }
        commandAliases = Map.copyOf(aliases);
    }

    private static String boundedText(String value, int maxLength) {
        if (value == null) return "";
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static void addLimited(Set<String> target, List<String> values, int maxEntries) {
        if (target == null || values == null) return;
        for (String value : values) {
            if (target.size() >= maxEntries) return;
            if (value != null && !value.isBlank()) target.add(value);
        }
    }

    private static List<String> safeStrings(List<String> values) {
        if (values == null || values.isEmpty()) return List.of();
        return values.stream().filter(v -> v != null && !v.isBlank()).toList();
    }

    private static boolean exceedsListLimit(ConfigurationSection section, String path, int max) {
        if (section == null || max < 1) return false;
        List<?> values = section.getList(path);
        return values != null && values.size() > max;
    }

    private List<String> boundedStrings(ConfigurationSection section, String path, int max, String source) {
        if (section == null || max < 1) return List.of();
        List<?> values = section.getList(path);
        if (values == null || values.isEmpty()) return List.of();
        int inspected = Math.min(max, values.size());
        List<String> bounded = new ArrayList<>(inspected);
        for (int index = 0; index < inspected; index++) {
            Object raw = values.get(index);
            if (raw instanceof String value && !value.isBlank()) bounded.add(value);
        }
        if (values.size() > max) {
            plugin.getLogger().warning(source + " · '" + path + "' supera el límite de " + max
                    + " entradas; las restantes se ignoran.");
        }
        return List.copyOf(bounded);
    }

    private List<Rule> buildRules(String mod, String file, YamlConfiguration y) {
        List<Rule> out = new ArrayList<>();
        switch (mod) {
            case "security" -> {
                add(out, builtin(y, mod, file, "lookup", "(?:\\$|%24|&#0*36;)\\s*(?:\\{|%7b|&#0*123;)", View.RAW, Act.BLOCK, 10, false));
                add(out, builtin(y, mod, file, "jndi", "jndi\\s*[:/]|(?:ldaps?|rmi|iiop)://", View.RAW, Act.BLOCK, 10, false));
                add(out, builtin(y, mod, file, "control-chars", "[\\p{Cc}\\u202A-\\u202E\\u2066-\\u2069\\u200B-\\u200F\\uFEFF]", View.RAW, Act.REPLACE, 0, false));
                add(out, builtin(y, mod, file, "minimessage-tags", MINIMESSAGE_DANGEROUS_TAGS_REGEX, View.RAW, Act.REPLACE, 1, false));
                add(out, builtin(y, mod, file, "placeholders", "%[A-Za-z0-9_]{2,40}(?:[:_][^%\\s]{0,60})?%", View.RAW, Act.REPLACE, 0, false));
            }
            case "client" -> {
                List<String> clientNames = boundedStrings(y, "client-names", 100, file);
                String configuredAd = y.contains("client-names")
                        ? clientAdvertisementRegex(clientNames, false) : CLIENT_AD_REGEX;
                String configuredSpam = y.contains("client-names")
                        ? clientAdvertisementRegex(clientNames, true) : CLIENT_SPAM_REGEX;
                add(out, builtin(y, mod, file, "client-ad", configuredAd, View.FOLD, Act.BLOCK, 3, false));
                add(out, builtin(y, mod, file, "client-spam", configuredSpam, View.FOLD, Act.BLOCK, 3, false));
                add(out, builtin(y, mod, file, "buy-hacks", "\\b(?:get|buy|download|use)\\s+(?:\\w+\\s+){0,2}(?:hacks?|hacked|cheats?)\\s+client\\b", View.FOLD, Act.BLOCK, 3, false));
                add(out, builtin(y, mod, file, "long-token", "\\S{40,}", View.RAW, Act.BLOCK, 2, false));
            }
            case "advertisement" -> {
                add(out, builtin(y, mod, file, "ip", IPV4_ENDPOINT.pattern(), View.ADS, Act.BLOCK, 4, true));
                add(out, builtin(y, mod, file, "ipv6", IPV6_ENDPOINT.pattern(), View.ADS, Act.BLOCK, 4, true));
                Set<String> tldSet = new LinkedHashSet<>();
                if (y.getBoolean("use-default-tlds", true)) {
                    YamlConfiguration defaults = Cfg.load(plugin, "filters/default-tlds.yml");
                    addLimited(tldSet, boundedStrings(defaults, "tlds", 500, "filters/default-tlds.yml"), 500);
                }
                addLimited(tldSet, boundedStrings(y, "tlds", 500, file), 500);
                StringBuilder tlds = new StringBuilder();
                List<String> validTlds = tldSet.stream()
                        .filter(t -> t.matches("[a-zA-Z]{2,24}"))
                        .map(t -> t.toLowerCase(Locale.ROOT))
                        .distinct()
                        .sorted((a, b) -> Integer.compare(b.length(), a.length()))
                        .toList();
                for (String t : validTlds) {
                    if (tlds.length() > 0) tlds.append('|');
                    tlds.append(t);
                }
                if (tlds.length() > 0) {
                    add(out, builtin(y, mod, file, "domain", "(?<![a-z0-9_-])(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+(?:" + tlds + ")(?![a-z0-9_])(?:/\\S*)?", View.ADS, Act.BLOCK, 4, true));
                }
            }
            case "offense" -> {
                List<String> selectedLanguages = y.contains("languages")
                        ? boundedStrings(y, "languages", 20, file) : List.of("es", "en");
                int maxOffenseWords = boundedInt(y.getInt("max-words", 6000), 500, 6000);
                FilterLexicon lexicon = new FilterLexicon(maxOffenseWords);
                for (String language : selectedLanguages) {
                    String code = language.toLowerCase(Locale.ROOT);
                    if (!code.matches("[a-z]{2}")) {
                        plugin.getLogger().warning(file + " · código de idioma inválido: " + language);
                        continue;
                    }
                    String packPath = "filters/languages/" + code + ".yml";
                    File existingPack = new File(plugin.getDataFolder(), packPath);
                    if (!existingPack.isFile()) {
                        try (InputStream resource = plugin.getResource(packPath)) {
                            if (resource == null) {
                                plugin.getLogger().warning(file + " · no existe el paquete de idioma '" + code + "'; se ignora.");
                                continue;
                            }
                        } catch (IOException ex) {
                            plugin.getLogger().warning(file + " · no se pudo comprobar el paquete '" + code + "': " + ex.getMessage());
                            continue;
                        }
                    }
                    YamlConfiguration pack = Cfg.load(plugin, packPath);
                    List<String> packWords = boundedStrings(pack, "words", 12_000, packPath);
                    if (packWords.isEmpty()) {
                        plugin.getLogger().warning(file + " · paquete de idioma vacío o inexistente '" + code + "'; se ignora.");
                        continue;
                    }
                    lexicon.addAll(code, packWords);
                }
                lexicon.addAll("custom", boundedStrings(y, "words", 12_000, file));
                FilterLexicon.Snapshot lexiconSnapshot = lexicon.snapshot();
                List<String> offensiveWords = lexiconSnapshot.terms();

                // Terms are validated and deduplicated before bounded regex compilation.
                // The configured cap counts distinct source terms, not generated evasions.
                List<String> orderedOffenses = offensiveWords.stream()
                        .sorted((a, b) -> Integer.compare(
                                normalizeOffenseWhitelistTerm(b).length(),
                                normalizeOffenseWhitelistTerm(a).length()))
                        .toList();
                List<List<String>> offenseChunks = offenseRegexChunks(orderedOffenses, 350, 80_000);
                offenseTermCount = offensiveWords.size();
                offensePatternCount = offenseChunks.size();
                offenseDuplicates = lexiconSnapshot.duplicates();
                offenseRejected = lexiconSnapshot.rejected();
                offenseTruncated = lexiconSnapshot.truncated();
                offenseSourceCounts = lexiconSnapshot.acceptedBySource();
                offenseCanonicalTerms = offensiveWords.stream().map(FilterLexicon::canonicalKey)
                        .collect(java.util.stream.Collectors.toUnmodifiableSet());
                for (int i = 0; i < offenseChunks.size(); i++) {
                    addOffenseChunk(out, y, mod, file, offenseChunks.get(i), i + 1);
                }
                if (!offensiveWords.isEmpty()) {
                    plugin.getLogger().info(file + " · " + offensiveWords.size() + "/" + maxOffenseWords
                            + " términos únicos cargados; por idioma: " + lexiconSnapshot.acceptedBySource()
                            + "; duplicados: " + lexiconSnapshot.duplicates()
                            + "; rechazados: " + lexiconSnapshot.rejected()
                            + "; descartados por límite: " + lexiconSnapshot.truncated() + ".");
                }
                if (lexiconSnapshot.truncated() > 0) {
                    plugin.getLogger().warning(file + " · diccionario limitado a " + maxOffenseWords + " términos únicos.");
                }
            }
            default -> {
            }
        }
        ConfigurationSection sec = y.getConfigurationSection("rules");
        if (sec != null) {
            int acceptedRules = 0;
            for (String id : sec.getKeys(false)) {
                if (acceptedRules >= 500) {
                    plugin.getLogger().warning(file + " · máximo 500 reglas personalizadas; las restantes se ignoran.");
                    break;
                }
                acceptedRules++;
                ConfigurationSection x = sec.getConfigurationSection(id);
                if (x == null || !x.getBoolean("enabled", true)) continue;
                String rx = x.getString("regex", "");
                if (rx == null || rx.isBlank()) continue;
                Pattern pt = Rx.compile(rx, x.getBoolean("ignore-case", true), why ->
                        plugin.getLogger().warning(file + " · regla '" + id + "' descartada: " + why));
                if (pt == null) continue;
                Set<String> worlds = new HashSet<>(boundedStrings(x, "worlds", 1000, file + " · regla " + id));
                List<String> allow = new ArrayList<>();
                for (String w : boundedStrings(x, "whitelist", 500, file + " · regla " + id)) allow.add(w.toLowerCase(Locale.ROOT));
                out.add(new Rule(mod, file, id.toLowerCase(Locale.ROOT), pt, parseView(x.getString("view", mod.equals("offense") ? "leet" : "raw")),
                        parseAct(x.getString("action", "block")), boundedText(x.getString("replace", ""), 512),
                        boundedDouble(x.getDouble("points", 1), 1.0, 0.0, 1000.0),
                        boundedText(x.getString("message", ""), 512), x.getBoolean("alert", true),
                        boundedStrings(x, "commands", 8, file + " · regla " + id).stream().filter(command -> command.length() <= 256).toList(), Set.copyOf(worlds),
                        boundedText(x.getString("except-permission", ""), 128), List.copyOf(allow),
                        boundedInt(x.getInt("priority", 0), -10_000, 10_000), false));
            }
        }
        return orderRules(out);
    }

    /** Priority is deterministic within a module; equal priorities preserve YAML declaration order. */
    static List<Rule> orderRules(List<Rule> source) {
        List<Rule> ordered = new ArrayList<>(source == null ? List.of() : source);
        ordered.sort((a, b) -> Integer.compare(b.priority(), a.priority()));
        return List.copyOf(ordered);
    }

    private static void add(List<Rule> l, Rule r) {
        if (r != null) l.add(r);
    }

    static List<List<String>> offenseRegexChunks(Collection<String> words, int maxEntries, int maxChars) {
        if (words == null || words.isEmpty()) return List.of();
        int entryLimit = Math.max(1, Math.min(1000, maxEntries));
        int charLimit = Math.max(256, Math.min(100_000, maxChars));
        List<List<String>> chunks = new ArrayList<>();
        List<String> current = new ArrayList<>();
        int currentChars = 0;
        for (String word : words) {
            String expression = wordRegex(word);
            if (expression == null || expression.length() > charLimit) continue;
            if (!current.isEmpty() && (current.size() >= entryLimit || currentChars + expression.length() + 1 > charLimit)) {
                chunks.add(List.copyOf(current));
                current.clear();
                currentChars = 0;
            }
            current.add(expression);
            currentChars += expression.length() + 1;
        }
        if (!current.isEmpty()) chunks.add(List.copyOf(current));
        return List.copyOf(chunks);
    }

    private void addOffenseChunk(List<Rule> out, YamlConfiguration y, String mod, String file,
                                 List<String> expressions, int chunkIndex) {
        String full = "(?<![\\p{L}\\p{N}])(?:" + String.join("|", expressions)
                + ")(?:e?s)?(?![\\p{L}\\p{N}])";
        Rule base = builtin(y, mod, file, "word", full, View.LEET, Act.REPLACE, 1, false);
        if (base == null) return;
        List<String> allow = new ArrayList<>();
        for (String term : boundedStrings(y, "word-whitelist", 500, file)) {
            allow.add(term.toLowerCase(Locale.ROOT));
        }
        String id = chunkIndex == 1 ? "word" : "word-" + chunkIndex;
        out.add(new Rule(base.module(), base.file(), id, base.pattern(), base.view(), base.act(), base.replace(),
                base.points(), base.message(), base.alert(), base.commands(), base.worlds(), base.exceptPerm(),
                List.copyOf(allow), base.priority(), false));
    }

    private Rule builtin(YamlConfiguration y, String mod, String file, String id, String regex, View view, Act act,
                         double pts, boolean host) {
        String b = "builtin." + id + ".";
        if (!y.getBoolean(b + "enabled", true)) return null;
        Pattern p = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        List<String> allow = new ArrayList<>();
        for (String w : boundedStrings(y, "whitelist", 500, file)) allow.add(w.toLowerCase(Locale.ROOT));
        return new Rule(mod, file, id, p, view, parseAct(y.getString(b + "action", act.name())),
                java.util.Objects.requireNonNullElse(y.getString(b + "replace", ""), ""),
                boundedDouble(y.getDouble(b + "points", pts), pts, 0.0, 1000.0),
                java.util.Objects.requireNonNullElse(y.getString(b + "message", ""), ""), y.getBoolean(b + "alert", true),
                boundedStrings(y, b + "commands", 8, file).stream().filter(command -> command.length() <= 256).toList(), Set.of(), "", host ? List.copyOf(allow) : List.of(), 0, host);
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
    static String normalizeOffenseWhitelistTerm(String value) {
        return value == null ? "" : fold(value.toLowerCase(Locale.ROOT), false).strip();
    }

    static String wordRegex(String w) {
        if (w == null) return null;
        String folded = fold(w.toLowerCase(Locale.ROOT), false).trim();
        String[] rawTokens = folded.split("\\s+");
        if (rawTokens.length == 0 || rawTokens.length > 6) return null;
        List<String> tokens = new ArrayList<>();
        for (String raw : rawTokens) {
            String token = raw.replaceAll("[^\\p{L}\\p{N}]", "");
            if (token.isEmpty()) continue;
            tokens.add(token);
        }
        int totalLength = tokens.stream().mapToInt(value ->
                value.codePointCount(0, value.length())).sum();
        if (tokens.isEmpty() || totalLength < 3 || totalLength > 30) return null;
        StringBuilder sb = new StringBuilder();
        for (String token : tokens) {
            if (sb.length() > 0) sb.append("[^\\p{L}\\p{N}]{1,6}");
            int position = 0;
            int index = 0;
            while (position < token.length()) {
                int cp = token.codePointAt(position);
                position += Character.charCount(cp);
                if (index++ > 0) sb.append("[^\\p{L}\\p{N}]{0,3}");
                sb.append(Pattern.quote(new String(Character.toChars(cp)))).append('+');
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ normalización (1:1 salvo ADS)

    private static final Map<Character, Character> LEET = Map.ofEntries(
            Map.entry('0', 'o'), Map.entry('1', 'i'), Map.entry('3', 'e'), Map.entry('4', 'a'), Map.entry('5', 's'),
            Map.entry('7', 't'), Map.entry('2', 'z'), Map.entry('6', 'g'), Map.entry('8', 'b'), Map.entry('9', 'g'),
            Map.entry('@', 'a'), Map.entry('$', 's'), Map.entry('!', 'i'), Map.entry('|', 'l'));
    private static final Map<Character, Character> HOMOGLYPH = Map.ofEntries(
            // Cyrillic characters commonly substituted for visually similar Latin letters.
            Map.entry('а', 'a'), Map.entry('ә', 'a'), Map.entry('е', 'e'), Map.entry('ё', 'e'),
            Map.entry('о', 'o'), Map.entry('ө', 'o'), Map.entry('р', 'p'), Map.entry('с', 'c'),
            Map.entry('х', 'x'), Map.entry('у', 'y'), Map.entry('ү', 'y'), Map.entry('і', 'i'),
            Map.entry('ї', 'i'), Map.entry('ј', 'j'), Map.entry('ѕ', 's'), Map.entry('в', 'b'),
            Map.entry('м', 'm'), Map.entry('т', 't'), Map.entry('к', 'k'), Map.entry('н', 'h'),
            Map.entry('ԁ', 'd'), Map.entry('ԛ', 'q'), Map.entry('ӏ', 'l'),
            // Greek lookalikes, including variants used in mixed-script obfuscation.
            Map.entry('α', 'a'), Map.entry('β', 'b'), Map.entry('ϐ', 'b'), Map.entry('ε', 'e'),
            Map.entry('ϵ', 'e'), Map.entry('ι', 'i'), Map.entry('κ', 'k'), Map.entry('μ', 'm'),
            Map.entry('ν', 'v'), Map.entry('ο', 'o'), Map.entry('ρ', 'p'), Map.entry('ς', 'σ'), Map.entry('ϱ', 'p'),
            Map.entry('τ', 't'), Map.entry('υ', 'y'), Map.entry('χ', 'x'), Map.entry('ϲ', 'c'),
            Map.entry('ϳ', 'j'), Map.entry('ℓ', 'l'),
            // Latin variants that NFKD does not reduce to their ASCII base.
            Map.entry('ı', 'i'), Map.entry('ſ', 's'));

    static String fold(String s, boolean leet) {
        return normalizeFold(s, leet, false).text();
    }

    private static NormalizedView foldWithOffsets(String s, boolean leet) {
        return normalizeFold(s, leet, true);
    }

    private static NormalizedView normalizeFold(String s, boolean leet, boolean withOffsets) {
        if (s == null || s.isEmpty()) return new NormalizedView("", NO_OFFSETS, NO_OFFSETS);
        StringBuilder result = new StringBuilder(s.length());
        List<Integer> starts = withOffsets ? new ArrayList<>(s.length()) : null;
        List<Integer> ends = withOffsets ? new ArrayList<>(s.length()) : null;
        int lastOutputStartIndex = -1;
        for (int offset = 0; offset < s.length();) {
            int sourceStart = offset;
            int sourceCodePoint = s.codePointAt(offset);
            offset += Character.charCount(sourceCodePoint);
            int sourceEnd = offset;
            String decomposed = Normalizer.normalize(
                    new String(Character.toChars(sourceCodePoint)), Normalizer.Form.NFKD).toLowerCase(Locale.ROOT);
            for (int index = 0; index < decomposed.length();) {
                int codePoint = decomposed.codePointAt(index);
                index += Character.charCount(codePoint);
                int type = Character.getType(codePoint);
                if (type == Character.FORMAT || type == Character.NON_SPACING_MARK
                        || type == Character.COMBINING_SPACING_MARK || type == Character.ENCLOSING_MARK) {
                    // Attach dropped marks/format controls to the preceding source character for safe replacement.
                    if (ends != null && lastOutputStartIndex >= 0) {
                        for (int mappedIndex = lastOutputStartIndex; mappedIndex < ends.size(); mappedIndex++) {
                            ends.set(mappedIndex, sourceEnd);
                        }
                    }
                    continue;
                }
                // Java lowercasing does not perform full Unicode case folding for sharp-s.
                if (codePoint == 0x00DF) {
                    lastOutputStartIndex = starts == null ? -1 : starts.size();
                    appendMapped(result, starts, ends, "ss", sourceStart, sourceEnd);
                    continue;
                }
                if (codePoint <= Character.MAX_VALUE) {
                    Character mapped = HOMOGLYPH.get((char) codePoint);
                    if (mapped != null) codePoint = mapped;
                    if (leet) {
                        Character replacement = LEET.get((char) codePoint);
                        if (replacement != null) codePoint = replacement;
                    }
                }
                String output = new String(Character.toChars(codePoint));
                lastOutputStartIndex = starts == null ? -1 : starts.size();
                appendMapped(result, starts, ends, output, sourceStart, sourceEnd);
            }
        }
        return new NormalizedView(result.toString(), toIntArray(starts), toIntArray(ends));
    }

    private static void appendMapped(StringBuilder result, List<Integer> starts, List<Integer> ends,
                                     String output, int sourceStart, int sourceEnd) {
        result.append(output);
        if (starts == null || ends == null) return;
        for (int i = 0; i < output.length(); i++) {
            starts.add(sourceStart);
            ends.add(sourceEnd);
        }
    }

    private static int[] toIntArray(List<Integer> values) {
        if (values == null || values.isEmpty()) return NO_OFFSETS;
        int[] result = new int[values.size()];
        for (int i = 0; i < values.size(); i++) result[i] = values.get(i);
        return result;
    }

    static String truncateUtf16(String value, int maxChars) {
        if (value == null || value.isEmpty() || maxChars <= 0) return "";
        if (value.length() <= maxChars) return value;
        int end = maxChars;
        if (end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))
                && Character.isLowSurrogate(value.charAt(end))) end--;
        return value.substring(0, end);
    }
    private static final Pattern DOT_BRACKET = Pattern.compile("[(\\[{]\\s*(?:dot|punto)\\s*[)\\]}]", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOT_SYMBOL_BRACKET = Pattern.compile("[(\\[{]\\s*\\.\\s*[)\\]}]");
    static final Pattern IPV4_ENDPOINT = Pattern.compile(
            "(?<![a-z0-9_])\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d{1,5})?(?![a-z0-9_])",
            Pattern.CASE_INSENSITIVE);
    static final Pattern IPV6_ENDPOINT = Pattern.compile(
            "(?<![a-z0-9_])(?:\\[[0-9a-f:]{2,45}\\](?::\\d{1,5})?|[0-9a-f:]{2,45})(?![a-z0-9_])",
            Pattern.CASE_INSENSITIVE);
    static boolean validIpv6Endpoint(String value) {
        if (value == null || value.isBlank()) return false;
        String address = value.trim();
        if (address.startsWith("[")) {
            int close = address.indexOf(']');
            if (close < 0) return false;
            String suffix = address.substring(close + 1);
            if (!suffix.isEmpty()) {
                if (!suffix.matches(":\\d{1,5}")) return false;
                try {
                    int port = Integer.parseInt(suffix.substring(1));
                    if (port < 1 || port > 65535) return false;
                } catch (NumberFormatException ex) {
                    return false;
                }
            }
            address = address.substring(1, close);
        } else if (address.indexOf('[') >= 0 || address.indexOf(']') >= 0) {
            return false;
        }
        if (!address.contains(":") || address.indexOf('%') >= 0) return false;
        try {
            return java.net.InetAddress.getByName(address) instanceof java.net.Inet6Address;
        } catch (java.net.UnknownHostException ex) {
            return false;
        }
    }

    private static final Pattern DOT_WORD = Pattern.compile(
            "(?<=[a-z0-9])\\s+(?:dot|punto)\\s+(?=[a-z]{2,24}\\b)");
    /** Espacios a ambos lados del punto, o solo antes ("a . com", "a .com"); nunca solo después (frases normales). */
    private static final Pattern DOT_SPACES = Pattern.compile("\\s+\\.\\s+|\\s+\\.(?=\\S)");

    /** Vista para publicidad: sin acentos/ceros anchos, "(dot)" -> ".", espacios alrededor de puntos eliminados. */
    static String ads(String s) {
        String t = DOT_BRACKET.matcher(fold(s, false)).replaceAll(".");
        t = DOT_SYMBOL_BRACKET.matcher(t).replaceAll(".");
        t = DOT_WORD.matcher(t).replaceAll(".");
        return DOT_SPACES.matcher(t).replaceAll(".");
    }

    private static String view(String s, View view) {
        return switch (view) {
            case RAW -> s;
            case FOLD -> fold(s, false);
            case LEET -> fold(s, true);
            case ADS -> ads(s);
        };
    }

    static NormalizedView viewWithOffsets(String s, View view) {
        return switch (view) {
            case RAW -> {
                int[] starts = new int[s.length()];
                int[] ends = new int[s.length()];
                for (int offset = 0; offset < s.length();) {
                    int sourceStart = offset;
                    offset += Character.charCount(s.codePointAt(offset));
                    for (int index = sourceStart; index < offset; index++) {
                        starts[index] = sourceStart;
                        ends[index] = offset;
                    }
                }
                yield new NormalizedView(s, starts, ends);
            }
            case FOLD -> foldWithOffsets(s, false);
            case LEET -> foldWithOffsets(s, true);
            // ADS rules are blocking rules; no source offsets are needed for replacement.
            case ADS -> new NormalizedView(ads(s), NO_OFFSETS, NO_OFFSETS);
        };
    }

    static List<int[]> sourceSpans(NormalizedView normalized, List<int[]> spans) {
        List<int[]> mapped = new ArrayList<>(spans.size());
        int[] starts = normalized.sourceStarts();
        int[] ends = normalized.sourceEnds();
        for (int[] span : spans) {
            if (span[0] < 0 || span[1] <= span[0] || span[1] > starts.length || span[1] > ends.length) continue;
            int start = starts[span[0]];
            int end = ends[span[1] - 1];
            if (end <= start) continue;
            if (!mapped.isEmpty() && start < mapped.get(mapped.size() - 1)[1]) {
                int[] previous = mapped.get(mapped.size() - 1);
                previous[1] = Math.max(previous[1], end);
            } else {
                mapped.add(new int[]{start, end});
            }
        }
        return mapped;
    }

    // ------------------------------------------------------------ regex seguras

    /** CharSequence con límite compartido de accesos a caracteres; no es un timeout de reloj. */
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
            if (i < 0 || i >= length()) throw new IndexOutOfBoundsException("index: " + i);
            if (--budget[0] < 0) throw new IllegalStateException("regex access budget exceeded");
            return s.charAt(from + i);
        }

        @Override
        public CharSequence subSequence(int a, int b) {
            if (a < 0 || b < a || b > length()) {
                throw new IndexOutOfBoundsException("range: " + a + ".." + b);
            }
            return new Guard(s, budget, from + a, from + b);
        }

        @Override
        public String toString() {
            StringBuilder result = new StringBuilder(length());
            for (int i = 0; i < length(); i++) result.append(charAt(i));
            return result.toString();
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
        boolean replaceAll = r.act() == Act.REPLACE && r.view() != View.ADS;
        try {
            Matcher m = r.pattern().matcher(new Guard(text, budget));
            while (m.find()) {
                if (m.end() <= m.start()) continue;
                String matched = text.substring(m.start(), m.end());
                boolean invalidAddress = (r.module().equals("advertisement") && r.id().equals("ip") && !validIpv4Endpoint(matched))
                        || (r.module().equals("advertisement") && r.id().equals("ipv6") && !validIpv6Endpoint(matched));
                if (allowed(r, matched) || invalidAddress) continue;
                if (out.size() >= MAX_RULE_MATCHES) {
                    if (warned.add(r.module() + "/" + r.id() + "/matches")) {
                        plugin.getLogger().warning("La regla " + r.module() + "/" + r.id()
                                + " superó el límite de " + MAX_RULE_MATCHES
                                + " coincidencias no permitidas; el mensaje se bloqueó por seguridad.");
                    }
                    return null;
                }
                out.add(new int[]{m.start(), m.end()});
                // BLOCK/WARN need only the first disallowed match; replacement rules must sanitize all.
                if (!replaceAll) break;
            }
        } catch (IllegalStateException | StackOverflowError ex) {
            if (warned.add(r.module() + "/" + r.id())) {
                plugin.getLogger().warning("La regla " + r.module() + "/" + r.id() + " agotó el límite de accesos a caracteres; el mensaje se bloqueó por seguridad.");
            }
            return null; // A rule that exceeds its analysis budget must fail closed, never silently allow the input.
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
        if (r.module().equals("offense") && (r.id().equals("word") || r.id().startsWith("word-"))) {
            return wordAllowed(matched, r.allow());
        }
        if (r.host()) return hostAllowed(matched, r.allow());
        String m = removeRegexWhitespace(matched.toLowerCase(Locale.ROOT));
        for (String w : r.allow()) if (m.contains(w)) return true;
        return false;
    }

    /** Matches the default Java regex \s class without compiling a Pattern per matched rule. */
    private static String removeRegexWhitespace(String value) {
        int firstWhitespace = -1;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\f' || c == '\r') {
                firstWhitespace = i;
                break;
            }
        }
        if (firstWhitespace < 0) return value;
        StringBuilder compact = new StringBuilder(value.length());
        compact.append(value, 0, firstWhitespace);
        for (int i = firstWhitespace + 1; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != ' ' && c != '\t' && c != '\n' && c != '\u000B' && c != '\f' && c != '\r') {
                compact.append(c);
            }
        }
        return compact.toString();
    }

    static boolean wordAllowed(String matched, Collection<String> allow) {
        if (matched == null || matched.isBlank() || allow == null || allow.isEmpty()) return false;
        String candidate = fold(matched, true);
        if (candidate.isBlank()) return false;
        for (String entry : allow) {
            Pattern pattern = wordWhitelistPattern(entry);
            if (pattern != null && pattern.matcher(candidate).matches()) return true;
        }
        return false;
    }

    private static Pattern wordWhitelistPattern(String entry) {
        if (entry == null || entry.isBlank()) return null;
        Pattern cached = WORD_WHITELIST_PATTERNS.get(entry);
        if (cached != null) return cached;
        String term = FilterLexicon.validateTerm(entry);
        if (term == null) return null;
        String expression = wordRegex(term);
        if (expression == null) return null;
        Pattern compiled = Pattern.compile("^(?:" + expression + ")$",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        // A whitelist is capped at 500 entries; this secondary cache stays bounded across reloads.
        if (WORD_WHITELIST_PATTERNS.size() < 1000) {
            Pattern previous = WORD_WHITELIST_PATTERNS.putIfAbsent(entry, compiled);
            return previous == null ? compiled : previous;
        }
        return compiled;
    }

    static boolean hostAllowed(String matched, Collection<String> allow) {
        if (matched == null || allow == null || allow.isEmpty()) return false;
        String full = normalizeAllowedUrl(matched);
        if (full.isEmpty()) return false;
        int endHost = full.length();
        int slash = full.indexOf('/');
        int query = full.indexOf('?');
        int fragment = full.indexOf('#');
        if (slash >= 0) endHost = Math.min(endHost, slash);
        if (query >= 0) endHost = Math.min(endHost, query);
        if (fragment >= 0) endHost = Math.min(endHost, fragment);
        String hostPort = full.substring(0, endHost);
        // Reject URL user-info: it makes visual host parsing ambiguous in a chat whitelist.
        if (hostPort.indexOf('@') >= 0) return false;
        String host = hostPort;
        int candidatePort = -1;
        int colon = hostPort.lastIndexOf(':');
        if (colon > 0 && hostPort.indexOf(':') == colon) {
            String rawPort = hostPort.substring(colon + 1);
            if (!isPortNumber(rawPort)) return false;
            try {
                candidatePort = Integer.parseInt(rawPort);
            } catch (NumberFormatException ex) {
                return false;
            }
            if (candidatePort < 1 || candidatePort > 65535) return false;
            host = hostPort.substring(0, colon);
        }
        for (String raw : allow) {
            if (raw == null || raw.isBlank()) continue;
            String whitelist = normalizeAllowedUrl(raw);
            if (whitelist.isEmpty()) continue;
            if (whitelist.contains("/")) {
                if (full.equals(whitelist) || full.startsWith(whitelist + "/")
                        || full.startsWith(whitelist + "?") || full.startsWith(whitelist + "#")) return true;
            } else {
                int suffix = whitelist.indexOf('?');
                if (suffix >= 0) whitelist = whitelist.substring(0, suffix);
                int allowedPort = -1;
                int allowedColon = whitelist.lastIndexOf(':');
                if (allowedColon > 0 && whitelist.indexOf(':') == allowedColon) {
                    String rawPort = whitelist.substring(allowedColon + 1);
                    if (!isPortNumber(rawPort)) continue;
                    try {
                        allowedPort = Integer.parseInt(rawPort);
                    } catch (NumberFormatException ex) {
                        continue;
                    }
                    if (allowedPort < 1 || allowedPort > 65535) continue;
                    whitelist = whitelist.substring(0, allowedColon);
                }
                if (allowedPort >= 0 && candidatePort != allowedPort) continue;
                if (host.equals(whitelist) || host.endsWith("." + whitelist)) return true;
            }
        }
        return false;
    }

    private static boolean isPortNumber(String value) {
        if (value.isEmpty() || value.length() > 5) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    private static String normalizeAllowedUrl(String value) {
        String normalized = removeRegexWhitespace(value.toLowerCase(Locale.ROOT));
        int schemeEnd = normalized.indexOf("://");
        if (schemeEnd > 0 && hasUrlScheme(normalized, schemeEnd)) {
            normalized = normalized.substring(schemeEnd + 3);
        }
        if (normalized.startsWith("www.")) normalized = normalized.substring(4);
        while (!normalized.isEmpty() && ".,!;:)]}".indexOf(normalized.charAt(normalized.length() - 1)) >= 0) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private static boolean hasUrlScheme(String value, int end) {
        if (end < 1 || value.charAt(0) < 'a' || value.charAt(0) > 'z') return false;
        for (int i = 1; i < end; i++) {
            char c = value.charAt(i);
            if ((c < 'a' || c > 'z') && (c < '0' || c > '9')
                    && c != '+' && c != '.' && c != '-') return false;
        }
        return true;
    }

    // ------------------------------------------------------------ API pública

    boolean hasChatWork(Player player) {
        if (player == null) return false;
        for (String module : MODULES) {
            if (enabled(module) && !player.hasPermission("sourcechat.bypass.filter." + module)) return true;
        }
        return false;
    }

    boolean hasContentWork(Player source) {
        if (source == null) return false;
        if (contentSpyEnabled && (contentSpyIgnorePermission.isBlank()
                || !source.hasPermission(contentSpyIgnorePermission))) return true;
        if (source.hasPermission("sourcechat.bypass.filter")) return false;
        for (String module : List.of("security", "client", "advertisement", "offense", "toxicity")) {
            if (enabled(module) && !source.hasPermission("sourcechat.bypass.filter." + module)) return true;
        }
        return false;
    }

    boolean enabled(String module) {
        return Boolean.TRUE.equals(on.get(module));
    }

    /** Analiza un mensaje de chat (todos los módulos activos). Debe ejecutarse en el hilo principal. */
    Verdict checkChat(Player p, String text) {
        return evaluate(p, text, MODULES, false, null);
    }

    /** Analiza chat privado con las mismas reglas y spam, pero redacta el contenido en historial y alertas. */
    Verdict checkPrivateChat(Player p, String text) {
        return evaluate(p, text, MODULES, false, null, true);
    }

    /**
     * Analiza mensajes de un origen externo (p. ej. Discord) sin inventar un jugador.
     * Solo permite reglas globales: si una regla activa depende de mundo o permiso,
     * el mensaje se bloquea porque el origen externo no tiene ese contexto.
     * No aplica rate-limit de jugador ni registra sanciones/alertas/comandos.
     */
    Verdict checkExternalContent(String text) {
        requireMainThread("External content filter evaluation");
        return evaluateExternalContent(text, rules, enabledExternalModules(), regexBudgetBase, regexBudgetPerChar);
    }

    /**
     * Reports an external moderation match without attributing it to a Minecraft player or
     * retaining the external message body. Must be called from the server thread.
     */
    void alertExternalContent(String author, String channel, Verdict verdict) {
        requireMainThread("External moderation alert");
        if (verdict == null || !verdict.alert()) return;

        String safeAuthor = boundedText(author, 32);
        String safeChannel = boundedText(channel, 64);
        String module = boundedText(verdict.module(), 32);
        String rule = boundedText(verdict.rule(), 64);
        String action = boundedText(verdict.action(), 24);
        String source = "Discord:" + (safeAuthor.isBlank() ? "unknown" : safeAuthor);
        String target = "#" + (safeChannel.isBlank() ? "unknown" : safeChannel);
        String detail = module + "/" + rule + " · " + action + " · blocked";
        ModLog log = plugin.modlog();
        if (log != null) log.record(source, "external-filter", target, detail);

        MessageRequest notice = MessageRequest.of("filter-alert")
                .with(MessageRequest.Argument.untrustedText("player", source))
                .with(MessageRequest.Argument.untrustedText("module", module))
                .with(MessageRequest.Argument.untrustedText("rule", rule))
                .with(MessageRequest.Argument.untrustedText("file", "Discord/Gateway"))
                .with(MessageRequest.Argument.untrustedText("content", "***"))
                .with(MessageRequest.Argument.untrustedText("action", action));
        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.hasPermission("sourcechat.alerts")) plugin.messageService().send(staff, notice);
        }

        plugin.getLogger().warning("[Filtro externo] " + source + " · " + target + " · " + detail);
        Discord discord = plugin.discord();
        if (discord != null) {
            discord.alert("Filtro externo · " + module,
                    "**" + Discord.escape(source) + "** · #" + Discord.escape(safeChannel)
                            + " · `" + Discord.escape(rule) + "` → " + Discord.escape(action)
                            + " (contenido omitido)");
        }
    }

    /** Pure external-content pipeline: identical rule semantics, without Bukkit/player side effects. */
    static Verdict evaluateExternalContent(String text, Map<String, List<Rule>> rules,
                                           Set<String> enabledModules, int regexBudgetBase,
                                           int regexBudgetPerChar) {
        if (text == null) return null;
        String cur = text;
        String[] normalizedViews = new String[VIEW_COUNT];
        NormalizedView[] mappedViews = new NormalizedView[VIEW_COUNT];
        int[] regexBudget = {Math.max(0, regexBudgetBase) + Math.min(text.length(), 512) * Math.max(0, regexBudgetPerChar)};
        for (String mod : List.of("security", "client", "advertisement", "offense", "toxicity")) {
            if (!enabledModules.contains(mod)) continue;
            for (Rule r : rules.getOrDefault(mod, List.of())) {
                if (!externalRuleScopeSupported(r)) {
                    return new Verdict(true, cur, null, r.module(), r.id(), "scope-block", r.alert());
                }
                String currentText = cur;
                int viewIndex = r.view().ordinal();
                String normalized = normalizedViews[viewIndex];
                if (normalized == null) {
                    normalized = view(currentText, r.view());
                    normalizedViews[viewIndex] = normalized;
                }
                List<int[]> spans = findExternal(r, normalized, regexBudget);
                if (spans == null) {
                    return new Verdict(true, cur, null, r.module(), r.id(), "regex-budget", true);
                }
                if (spans.isEmpty()) continue;
                Act act = r.act() == Act.REPLACE && r.view() == View.ADS ? Act.BLOCK : r.act();
                if (act == Act.BLOCK || act == Act.WARN) {
                    return new Verdict(true, cur, null, r.module(), r.id(),
                            act == Act.WARN ? "warn" : "block", r.alert());
                }
                NormalizedView mapped = mappedViews[viewIndex];
                if (mapped == null) {
                    mapped = viewWithOffsets(currentText, r.view());
                    mappedViews[viewIndex] = mapped;
                }
                List<int[]> originalSpans = sourceSpans(mapped, spans);
                if (originalSpans.isEmpty()) continue;
                StringBuilder sb = new StringBuilder(cur);
                for (int i = originalSpans.size() - 1; i >= 0; i--) {
                    int[] span = originalSpans.get(i);
                    String replacement = r.replace().isEmpty() && !r.module().equals("security")
                            ? "*".repeat(cur.codePointCount(span[0], span[1])) : r.replace();
                    sb.replace(span[0], span[1], replacement);
                }
                cur = sb.toString();
                java.util.Arrays.fill(normalizedViews, null);
                java.util.Arrays.fill(mappedViews, null);
            }
        }
        return new Verdict(false, cur, null);
    }

    private Set<String> enabledExternalModules() {
        return externalEnabledModules(on);
    }

    static Set<String> externalEnabledModules(Map<String, Boolean> moduleStates) {
        java.util.Set<String> active = new java.util.HashSet<>();
        for (String module : List.of("security", "client", "advertisement", "offense", "toxicity")) {
            if (Boolean.TRUE.equals(moduleStates.get(module))) active.add(module);
        }
        return Set.copyOf(active);
    }

    /** Same bounded matcher used by player filters, but isolated from Bukkit logging/state for deterministic tests. */
    private static List<int[]> findExternal(Rule rule, String text, int[] budget) {
        List<int[]> out = null;
        boolean replaceAll = rule.act() == Act.REPLACE && rule.view() != View.ADS;
        try {
            Matcher matcher = rule.pattern().matcher(new Guard(text, budget));
            while (matcher.find()) {
                if (matcher.end() <= matcher.start()) continue;
                String matched = text.substring(matcher.start(), matcher.end());
                boolean invalidAddress = (rule.module().equals("advertisement") && rule.id().equals("ip") && !validIpv4Endpoint(matched))
                        || (rule.module().equals("advertisement") && rule.id().equals("ipv6") && !validIpv6Endpoint(matched));
                if (allowed(rule, matched) || invalidAddress) continue;
                if (out != null && out.size() >= MAX_RULE_MATCHES) return null;
                if (out == null) out = new ArrayList<>(replaceAll ? 4 : 1);
                out.add(new int[]{matcher.start(), matcher.end()});
                if (!replaceAll) break;
            }
        } catch (IllegalStateException | StackOverflowError ex) {
            return null;
        }
        return out == null ? List.of() : out;
    }

    static boolean externalRuleScopeSupported(Rule rule) {
        return rule != null && rule.worlds().isEmpty() && rule.exceptPerm().isBlank();
    }

    /** Textos no chat (carteles, libros, yunque, apodos): sin el módulo "user". */
    Verdict checkContent(Player p, String text) {
        return evaluate(p, text, List.of("security", "client", "advertisement", "offense", "toxicity"), false, null);
    }

    /** Contenido privado sin rate-limit de chat; el historial conserva solo el tipo de infracción. */
    Verdict checkPrivateContent(Player p, String text) {
        return evaluate(p, text, List.of("security", "client", "advertisement", "offense", "toxicity"), false, null, true);
    }

    /** true si el texto (p. ej. un apodo) no activa ninguna regla. Sin efectos secundarios. */
    boolean clean(Player p, String text) {
        List<String> trace = new ArrayList<>();
        Verdict v = evaluate(p, text, List.of("security", "advertisement", "offense", "toxicity"), true, trace);
        return !v.blocked() && v.text().equals(text) && trace.isEmpty();
    }

    /** Prueba en seco para /sourcechat filter test. */
    List<String> test(Player p, String text) {
        List<String> trace = new ArrayList<>();
        Verdict v = evaluate(p, text, MODULES, true, trace);
        trace.add((v.blocked() ? "BLOQUEADO" : "PERMITIDO") + " → " + Styler.plain(v.text(), 120));
        return trace;
    }

    private static void requireMainThread(String operation) {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException(operation + " must run on the server main thread");
        }
    }

    private Verdict evaluate(Player p, String text, List<String> mods, boolean dry, List<String> trace) {
        return evaluate(p, text, mods, dry, trace, false);
    }

    private Verdict evaluate(Player p, String text, List<String> mods, boolean dry, List<String> trace, boolean privateContent) {
        RulePreparation preparation = prepareRuleEvaluation(p, text, mods, dry, trace, privateContent);
        if (!preparation.evaluateRules()) return preparation.immediateVerdict();

        RuleEvaluation evaluation = evaluatePreparedRules(text, preparation.snapshot());
        return completeRuleEvaluation(p, preparation, evaluation, trace, privateContent);
    }

    /**
     * Pure rule evaluation over an immutable snapshot. Safe to invoke from a bounded worker:
     * it reads no Bukkit state and performs no logging, persistence, permission check or effect.
     */
    RuleEvaluation evaluatePreparedRules(String text, RuleSnapshot snapshot) {
        long evaluationStarted = System.nanoTime();
        try {
            return evaluateRules(text, snapshot);
        } finally {
            plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.RULE_EVALUATION,
                    System.nanoTime() - evaluationStarted);
        }
    }

    /**
     * Main-thread preflight for the worker-safe rule engine. It handles the mutable
     * player antispam length gate first, then captures a deeply immutable rule snapshot.
     * No worker should receive the Player or Profile used here.
     */
    RulePreparation prepareRuleEvaluation(Player player, String text, List<String> modules,
                                          boolean dry, List<String> trace, boolean privateContent) {
        requireMainThread("Rule evaluation preparation");
        if (text == null) return new RulePreparation(false, modules, null, null, false, dry);

        boolean userBypassed = !dry && player.hasPermission("sourcechat.bypass.filter.user");
        if (modules.contains("user") && enabled("user") && !userBypassed && text.length() > maxLen) {
            long userStarted = System.nanoTime();
            try {
                return new RulePreparation(false, modules, null,
                        user(player, text, dry, trace, privateContent), userBypassed, dry);
            } finally {
                plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.USER_SPAM,
                        System.nanoTime() - userStarted);
            }
        }

        long snapshotStarted = System.nanoTime();
        RuleSnapshot snapshot = snapshotRuleState(player, modules, dry);
        plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.RULE_SNAPSHOT,
                System.nanoTime() - snapshotStarted);
        return new RulePreparation(true, modules, snapshot, null, userBypassed, dry);
    }

    /**
     * Main-thread completion for a prepared evaluation. The supplied evaluation may have
     * been calculated by a bounded worker; its revision is checked before any side effect.
     */
    Verdict completeRuleEvaluation(Player player, RulePreparation preparation,
                                   RuleEvaluation evaluation, List<String> trace,
                                   boolean privateContent) {
        requireMainThread("Rule evaluation completion");
        if (preparation == null || !preparation.evaluateRules()) {
            return preparation == null ? null : preparation.immediateVerdict();
        }

        RuleCommitResult committed = commitRuleEvaluation(player, preparation.snapshot(),
                evaluation, preparation.dry(), trace, privateContent);
        Verdict ruleVerdict = committed.verdict();
        if (ruleVerdict.blocked()) return ruleVerdict;

        if (preparation.modules().contains("user")
                && preparation.snapshot().enabledModules().contains("user")
                && !preparation.userBypassed()) {
            long userStarted = System.nanoTime();
            try {
                Verdict userVerdict = user(player, ruleVerdict.text(), preparation.dry(), trace, privateContent);
                if (userVerdict != null) return userVerdict;
            } finally {
                plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.USER_SPAM,
                        System.nanoTime() - userStarted);
            }
        }
        return new Verdict(false, ruleVerdict.text(), null);
    }

    /**
     * Applies effects from a pure evaluation on the server thread. A result from an
     * obsolete configuration revision is rejected before any infraction, points, alert,
     * command or notification can be committed.
     */
    RuleCommitResult commitRuleEvaluation(Player player, RuleSnapshot snapshot, RuleEvaluation evaluation,
                                          boolean dry, List<String> trace, boolean privateContent) {
        requireMainThread("Rule evaluation commit");
        if (!isCurrentRuleSnapshot(snapshot)
                || !ruleEvaluationMatchesSnapshot(snapshot, evaluation)) {
            String text = evaluation == null ? "" : evaluation.text();
            return new RuleCommitResult(false, new Verdict(true, text,
                    toMessageDocument(plugin.messages().msg(player, "filter-reload-retry"))));
        }

        long effectsStarted = System.nanoTime();
        try {
            for (RuleEffect effect : evaluation.effects()) {
                hit(player, effect.rule(), effect.content(), effect.action(), dry, trace, privateContent);
                if ("replace".equals(effect.action()) && notifyReplace && !dry
                        && effect.rule().module().equals("offense")) {
                    player.sendActionBar(plugin.messages().fmt(player, "filter-censored"));
                }
            }
        } finally {
            plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.RULE_EFFECTS,
                    System.nanoTime() - effectsStarted);
        }

        if (evaluation.regexBudgetExceeded() && dry && trace != null) {
            trace.add("Regla omitida por límite de accesos/coincidencias: "
                    + evaluation.blockedRule().id());
        }
        if (!evaluation.blocked()) {
            return new RuleCommitResult(true, new Verdict(false, evaluation.text(), null));
        }
        if (evaluation.regexBudgetExceeded()) {
            Rule failedRule = evaluation.blockedRule();
            if (warned.add(failedRule.module() + "/" + failedRule.id())) {
                plugin.getLogger().warning("La regla " + failedRule.module() + "/" + failedRule.id()
                        + " agotó el presupuesto de análisis; el mensaje se bloqueó por seguridad.");
            }
            return new RuleCommitResult(true, new Verdict(true, evaluation.text(),
                    toMessageDocument(plugin.messages().msg(player, "filter-regex-budget"))));
        }
        return new RuleCommitResult(true,
                new Verdict(true, evaluation.text(), blockMessage(player, evaluation.blockedRule())));
    }

    /**
     * Capture the platform-dependent inputs once on the server thread. The returned value
     * is safe to hand to a worker because it contains only immutable data and compiled rules.
     */
    RuleSnapshot snapshotRuleState(Player player, List<String> modules, boolean dry) {
        requireMainThread("Filter rule snapshot");
        Map<String, Boolean> enabledSnapshot = on;
        Map<String, Set<String>> exceptionPermissionsSnapshot = ruleExceptionPermissions;
        Set<String> active = new HashSet<>();
        Set<String> bypassed = new HashSet<>();
        Set<String> permissionExceptions = new HashSet<>();
        String world = player.getWorld().getName();

        for (String module : modules) {
            if (!Boolean.TRUE.equals(enabledSnapshot.get(module))) continue;
            active.add(module);
            if (!dry && player.hasPermission("sourcechat.bypass.filter." + module)) {
                bypassed.add(module);
            }
            if (!dry) {
                for (String exception : exceptionPermissionsSnapshot.getOrDefault(module, Set.of())) {
                    if (player.hasPermission(exception)) permissionExceptions.add(exception);
                }
            }
        }
        return new RuleSnapshot(rulesRevision, modules, rules, active, world, bypassed,
                permissionExceptions, regexBudgetBase, regexBudgetPerChar);
    }

    /** Must be checked on the server thread immediately before an asynchronous result is committed. */
    boolean isCurrentRuleSnapshot(RuleSnapshot snapshot) {
        requireMainThread("Rule snapshot revision check");
        return ruleSnapshotRevisionMatches(rulesRevision, snapshot);
    }

    static boolean ruleSnapshotRevisionMatches(long currentRevision, RuleSnapshot snapshot) {
        return snapshot != null && snapshot.revision() == currentRevision;
    }

    static boolean ruleEvaluationMatchesSnapshot(RuleSnapshot snapshot, RuleEvaluation evaluation) {
        return snapshot != null && evaluation != null
                && snapshot.revision() == evaluation.revision();
    }

    /**
     * Pure player-rule evaluation. No Bukkit calls, player state, logging, persistence,
     * or moderation side effects are allowed here. This is the unit that can later move
     * to a bounded worker executor without changing moderation policy.
     */
    static RuleEvaluation evaluateRules(String text, RuleSnapshot snapshot) {
        if (text == null) return new RuleEvaluation(snapshot == null ? 0L : snapshot.revision(), "", false, null, false, List.of());
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");

        String current = text;
        String[] normalizedViews = new String[VIEW_COUNT];
        NormalizedView[] mappedViews = new NormalizedView[VIEW_COUNT];
        int[] budget = {snapshot.regexBudgetBase()
                + Math.min(text.length(), 512) * snapshot.regexBudgetPerChar()};
        // Most messages pass every rule. Allocate the effects list only on the first
        // actual match so clean chat messages do not pay for an unused ArrayList.
        List<RuleEffect> effects = null;

        for (String module : snapshot.modules()) {
            if (module.equals("user") || !snapshot.enabledModules().contains(module)
                    || snapshot.bypassedModules().contains(module)) continue;

            for (Rule rule : snapshot.rules().getOrDefault(module, List.of())) {
                if (!rule.worlds().isEmpty() && !rule.worlds().contains(snapshot.world())) continue;
                if (!rule.exceptPerm().isEmpty()
                        && snapshot.exceptPermissions().contains(rule.exceptPerm())) continue;

                String currentText = current;
                int viewIndex = rule.view().ordinal();
                String normalized = normalizedViews[viewIndex];
                if (normalized == null) {
                    normalized = view(currentText, rule.view());
                    normalizedViews[viewIndex] = normalized;
                }
                List<int[]> spans = findExternal(rule, normalized, budget);
                if (spans == null) {
                    Rule budgetRule = synthetic(module, "regex-budget-" + rule.id(), 10, true);
                    if (effects == null) effects = new ArrayList<>(2);
                    effects.add(new RuleEffect(budgetRule, current, "block"));
                    return new RuleEvaluation(snapshot.revision(), current, true, budgetRule, true, effects);
                }
                if (spans.isEmpty()) continue;

                String matchedContent = normalized.substring(spans.get(0)[0], spans.get(0)[1]);
                Act action = rule.act() == Act.REPLACE && rule.view() == View.ADS
                        ? Act.BLOCK : rule.act();
                switch (action) {
                    case WARN -> {
                        if (effects == null) effects = new ArrayList<>(2);
                        effects.add(new RuleEffect(rule, matchedContent, "warn"));
                    }
                    case BLOCK -> {
                        if (effects == null) effects = new ArrayList<>(2);
                        effects.add(new RuleEffect(rule, matchedContent, "block"));
                        return new RuleEvaluation(snapshot.revision(), current, true, rule, false, effects);
                    }
                    case REPLACE -> {
                        NormalizedView mapped = mappedViews[viewIndex];
                        if (mapped == null) {
                            mapped = viewWithOffsets(currentText, rule.view());
                            mappedViews[viewIndex] = mapped;
                        }
                        List<int[]> originalSpans = sourceSpans(mapped, spans);
                        if (originalSpans.isEmpty()) continue;
                        StringBuilder sanitized = new StringBuilder(current);
                        for (int index = originalSpans.size() - 1; index >= 0; index--) {
                            int[] span = originalSpans.get(index);
                            String replacement = rule.replace().isEmpty() && !rule.module().equals("security")
                                    ? "*".repeat(current.codePointCount(span[0], span[1])) : rule.replace();
                            sanitized.replace(span[0], span[1], replacement);
                        }
                        current = sanitized.toString();
                        java.util.Arrays.fill(normalizedViews, null);
                        java.util.Arrays.fill(mappedViews, null);
                        if (effects == null) effects = new ArrayList<>(2);
                        effects.add(new RuleEffect(rule, matchedContent, "replace"));
                    }
                }
            }
        }
        return new RuleEvaluation(snapshot.revision(), current, false, null, false,
                effects == null ? List.of() : effects);
    }

    private MessageDocument toMessageDocument(Component component) {
        return MessageDocument.of(new MessageSegment.Placeholder(
                MessageRequest.Argument.trustedMarkup("message", Text.MM.serialize(component))));
    }

    private MessageDocument blockMessage(Player p, Rule r) {
        if (!r.message().isEmpty()) {
            return MessageDocument.of(new MessageSegment.Placeholder(
                    MessageRequest.Argument.trustedMarkup("message", r.message())));
        }
        return toMessageDocument(plugin.messages().msg(p, "filter-" + r.module()));
    }

    // ------------------------------------------------------------ módulo user (comportamiento)

    static int adaptiveLimit(int baseLimit, double currentPoints, double pointsPerStep, int maxReduction) {
        int base = Math.max(1, baseLimit);
        if (!Double.isFinite(currentPoints) || currentPoints <= 0.0
                || !Double.isFinite(pointsPerStep) || pointsPerStep <= 0.0 || maxReduction <= 0) return base;
        int reduction = (int) Math.min(maxReduction, Math.floor(currentPoints / pointsPerStep));
        return Math.max(1, base - reduction);
    }

    private int adaptiveLimit(UUID playerId, long now, int baseLimit) {
        if (!adaptiveSpam) return baseLimit;
        PState state = points.get(playerId);
        if (state == null) return baseLimit;
        synchronized (state) {
            return adaptiveLimit(baseLimit, current(state, now), adaptivePointsPerStep, adaptiveMaxReduction);
        }
    }

    private double userPoints(String rule) {
        return userRulePoints.getOrDefault(rule, userPts);
    }

    private Verdict user(Player p, String text, boolean dry, List<String> trace) {
        return user(p, text, dry, trace, false);
    }

    private Verdict user(Player p, String text, boolean dry, List<String> trace, boolean privateContent) {
        long now = rateClockMillis();
        long pointNow = System.currentTimeMillis();
        String rule;
        if (text.length() > maxLen) {
            rule = "length";
        } else {
            String norm = normalizeSpamText(text);
            UUID playerId = p.getUniqueId();
            AtomicReference<String> violation = new AtomicReference<>();
            if (dry) {
                // Expiration pruning happens inside userViolation; use a copy so a
                // diagnostic / dry-run command cannot mutate live anti-spam windows.
                Rate state = copyRateForDryRun(rates.get(playerId));
                violation.set(userViolation(state, now, pointNow, playerId, text, norm, false));
            } else {
                rates.compute(playerId, (id, existing) -> {
                    Rate state = existing == null ? new Rate() : existing;
                    synchronized (state) {
                        violation.set(userViolation(state, now, pointNow, playerId, text, norm, true));
                    }
                    return state;
                });
            }
            rule = violation.get();
        }
        if (rule == null) return null;
        Rule r = new Rule("user", "filters/user.yml", rule, null, View.RAW, Act.BLOCK, "", userPoints(rule), "", userAlerts,
                List.of(), Set.of(), "", List.of(), 0, false);
        hit(p, r, text, "block", dry, trace, privateContent);
        return new Verdict(true, text, toMessageDocument(plugin.messages().msg(p, "filter-user-" + rule)));
    }

    /**
     * Canonical form used only for spam similarity. It folds common leetspeak and
     * mixed-script lookalikes, removes separators/format controls, and caps long
     * repeated runs at two characters so "heyyyy" and "heyy" compare similarly.
     */
    static String normalizeSpamText(String text) {
        if (text == null || text.isEmpty()) return "";
        String folded = fold(text, true);
        StringBuilder normalized = new StringBuilder(folded.length());
        int previous = -1;
        int run = 0;
        for (int i = 0; i < folded.length();) {
            int cp = folded.codePointAt(i);
            i += Character.charCount(cp);
            if (!Character.isLetterOrDigit(cp)) continue;
            if (cp == previous) {
                run++;
                if (run > 2) continue;
            } else {
                previous = cp;
                run = 1;
            }
            normalized.appendCodePoint(cp);
        }
        return normalized.toString();
    }

    private String userViolation(Rate state, long now, long pointNow, UUID playerId, String text, String norm, boolean record) {
        while (!state.times.isEmpty() && now - state.times.peekFirst() > rateWindowMs) state.times.pollFirst();
        while (!state.recent.isEmpty() && now - state.recent.peekFirst().time() > simWindowMs) state.recent.pollFirst();
        while (!state.sequence.isEmpty() && now - state.sequence.peekFirst().time() > simWindowMs) state.sequence.pollFirst();
        String rule = null;
        if (state.times.size() >= adaptiveLimit(playerId, pointNow, rateMax)) {
            rule = "rate";
        } else if (text.length() >= symMin && symbolPercent(text) >= symPercent) {
            rule = "symbols";
        } else if (norm.length() >= simMinLen) {
            for (Sent sent : state.recent) {
                if (similarity(norm, sent.norm()) >= simThreshold) {
                    rule = "similar";
                    break;
                }
            }
        }
        if (rule == null && alternatingEnabled && norm.length() >= simMinLen
                && alternatingSpam(state, norm, alternatingMaxPatternLength, alternatingMinCycles)) {
            rule = "alternating";
        }
        if (rule == null && record) {
            state.times.addLast(now);
            state.recent.addLast(new Sent(now, norm));
            while (state.recent.size() > simKeep) state.recent.pollFirst();
            state.sequence.addLast(new Sequence(now, norm));
            while (state.sequence.size() > 12) state.sequence.pollFirst();
        }
        return rule;
    }

    /**
     * Detects repeated short cycles such as A-B-A-B or A-B-C-A-B-C.
     * The current candidate is evaluated without mutating the caller's history.
     */
    static boolean alternatingSpam(List<String> previous, String current, int maxPatternLength, int minCycles) {
        if (previous == null || current == null || current.isEmpty()) return false;
        int combinedSize = previous.size() + 1;
        int maxPeriod = Math.max(2, Math.min(3, maxPatternLength));
        int cycles = Math.max(2, Math.min(4, minCycles));
        for (int period = 2; period <= maxPeriod; period++) {
            int required = period * cycles;
            if (combinedSize < required) continue;
            int start = combinedSize - required;
            boolean matches = true;
            for (int i = period; i < required; i++) {
                if (!alternatingSampleValue(previous, current, start + i)
                        .equals(alternatingSampleValue(previous, current, start + (i % period)))) {
                    matches = false;
                    break;
                }
            }
            if (!matches) continue;

            // The first cycle must contain distinct messages. Pairwise comparison avoids
            // allocating a temporary HashSet for every chat message.
            boolean distinct = true;
            for (int i = 0; i < period && distinct; i++) {
                String candidate = alternatingSampleValue(previous, current, start + i);
                for (int j = 0; j < i; j++) {
                    if (candidate.equals(alternatingSampleValue(previous, current, start + j))) {
                        distinct = false;
                        break;
                    }
                }
            }
            if (distinct) return true;
        }
        return false;
    }

    /** Reuses per-player scratch storage while userViolation holds the Rate monitor. */
    static boolean alternatingSpam(Rate state, String current, int maxPatternLength, int minCycles) {
        if (state == null || current == null || current.isEmpty()) return false;
        int size = 0;
        int skip = Math.max(0, state.sequence.size() - (state.alternatingScratch.length - 1));
        int seen = 0;
        for (Sequence sent : state.sequence) {
            if (seen++ < skip) continue;
            state.alternatingScratch[size++] = sent.norm();
        }
        state.alternatingScratch[size] = current;
        int combinedSize = size + 1;
        int maxPeriod = Math.max(2, Math.min(3, maxPatternLength));
        int cycles = Math.max(2, Math.min(4, minCycles));
        boolean detected = false;
        for (int period = 2; period <= maxPeriod && !detected; period++) {
            int required = period * cycles;
            if (combinedSize < required) continue;
            int start = combinedSize - required;
            boolean matches = true;
            for (int i = period; i < required; i++) {
                if (!state.alternatingScratch[start + i]
                        .equals(state.alternatingScratch[start + (i % period)])) {
                    matches = false;
                    break;
                }
            }
            if (!matches) continue;
            boolean distinct = true;
            for (int i = 0; i < period && distinct; i++) {
                String candidate = state.alternatingScratch[start + i];
                for (int j = 0; j < i; j++) {
                    if (candidate.equals(state.alternatingScratch[start + j])) {
                        distinct = false;
                        break;
                    }
                }
            }
            detected = distinct;
        }
        java.util.Arrays.fill(state.alternatingScratch, 0, combinedSize, null);
        return detected;
    }

    private static String alternatingSampleValue(List<String> previous, String current, int index) {
        return index == previous.size() ? current : previous.get(index);
    }

    private static int symbolPercent(String s) {
        if (s == null || s.isEmpty()) return 0;
        int symbols = 0;
        int total = 0;
        for (int i = 0; i < s.length();) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            total++;
            if (!Character.isLetterOrDigit(cp) && !Character.isWhitespace(cp)) symbols++;
        }
        return total == 0 ? 0 : (int) ((long) symbols * 100L / total);
    }

    /** Coeficiente de Dice sobre bigramas (0..1). */
    static double similarity(String a, String b) {
        if (a == null || b == null) return 0;
        if (a.equals(b)) return 1;
        int[] left = a.codePoints().toArray();
        int[] right = b.codePoints().toArray();
        if (left.length < 2 || right.length < 2) return 0;
        Map<Long, Integer> bigrams = new HashMap<>();
        for (int i = 0; i < left.length - 1; i++) {
            long key = ((long) left[i] << 21) | rightShiftSafe(left[i + 1]);
            bigrams.merge(key, 1, Integer::sum);
        }
        int intersection = 0;
        for (int i = 0; i < right.length - 1; i++) {
            long key = ((long) right[i] << 21) | rightShiftSafe(right[i + 1]);
            Integer count = bigrams.get(key);
            if (count != null && count > 0) {
                intersection++;
                bigrams.put(key, count - 1);
            }
        }
        return 2.0 * intersection / (left.length + right.length - 2);
    }

    private static long rightShiftSafe(int codePoint) {
        return codePoint & 0x1FFFFF;
    }

    // ------------------------------------------------------------ comandos (spam, restringidos)

    static boolean canViewLexiconStats(boolean hasStatsPermission, boolean hasAdminPermission) {
        return hasStatsPermission || hasAdminPermission;
    }

    private void sendLexiconStats(CommandSender sender) {
        Settings st = plugin.settings();
        if (!canViewLexiconStats(sender.hasPermission("sourcechat.filter.stats"),
                sender.hasPermission("sourcechat.admin"))) {
            plugin.messageService().send(sender, MessageRequest.prefixed("no-permission"));
            return;
        }
        String bySource = offenseSourceCounts.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(java.util.stream.Collectors.joining(", "));
        plugin.messageService().send(sender, MessageRequest.prefixed("filter-stats-header"));
        plugin.messageService().send(sender, MessageRequest.prefixed("filter-stats-terms")
                .with(MessageRequest.Argument.untrustedText("terms", String.valueOf(offenseTermCount)))
                .with(MessageRequest.Argument.untrustedText("patterns", String.valueOf(offensePatternCount))));
        plugin.messageService().send(sender, MessageRequest.prefixed("filter-stats-sources")
                .with(MessageRequest.Argument.untrustedText("sources", bySource.isBlank() ? "-" : bySource)));
        plugin.messageService().send(sender, MessageRequest.prefixed("filter-stats-quality")
                .with(MessageRequest.Argument.untrustedText("duplicates", String.valueOf(offenseDuplicates)))
                .with(MessageRequest.Argument.untrustedText("rejected", String.valueOf(offenseRejected)))
                .with(MessageRequest.Argument.untrustedText("truncated", String.valueOf(offenseTruncated))));
        plugin.messageService().send(sender, MessageRequest.prefixed("filter-stats-note"));
    }

    /** @return null si el comando puede ejecutarse; si no, el mensaje a mostrar. */
    MessageDocument checkCommand(Player p, String message) {
        requireMainThread("Command filtering");
        if (message == null) return null;
        if ((enabled("security") || enabled("user")) && message.length() > maxCommandLength
                && !p.hasPermission("sourcechat.bypass.commands")) {
            Rule oversized = new Rule("security", "filters/security.yml", "command-length", null, View.RAW,
                    Act.BLOCK, "", 1.0, "", false, List.of(), Set.of(), "", List.of(), 0, false);
            hit(p, oversized, message, "block", false, null);
            return toMessageDocument(plugin.messages().msg(p, "filter-cmd-blocked"));
        }
        String bare = resolveCommandRoot(message);
        String subcommandPath = commandSubcommandPath(message);
        if (enabled("security")) {
            CommandPolicy policy = commandPolicy(p);
            if (commandDenied(policy, bare, subcommandPath) && !p.hasPermission("sourcechat.bypass.commands")) {
                Rule r = new Rule("security", "filters/security.yml", "blocked-command", null, View.RAW,
                        Act.BLOCK, "", policy.points(), policy.message(), policy.alert(), policy.commands(),
                        Set.of(), "", List.of(), 0, false);
                String blockedPath = subcommandPath.isBlank() ? bare : subcommandPath;
                hit(p, r, "/" + blockedPath, "block", false, null);
                commandFeedback(p, policy, blockedPath);
                return policy.message().isBlank()
                        ? toMessageDocument(plugin.messages().msg(p, "filter-cmd-blocked"))
                        : toMessageDocument(Text.MM.deserialize(policy.message(),
                                Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("command", bare)));
            }
            if (!p.hasPermission("sourcechat.bypass.filter")) {
                Verdict v = evaluate(p, message, List.of("security"), false, null);
                if (v.blocked()) return v.message();
            }
        }
        boolean commandSpamBypassed = commandSpamBypassed(
                p.hasPermission("sourcechat.bypass.commands"),
                p.hasPermission("sourcechat.bypass.filter.user"),
                p.hasPermission("sourcechat.bypass.filter"));
        if (enabled("user") && !commandSpamBypassed) {
            long now = rateClockMillis();
            long pointNow = System.currentTimeMillis();
            AtomicReference<Boolean> spamResult = new AtomicReference<>(false);
            rates.compute(p.getUniqueId(), (id, existing) -> {
                Rate state = existing == null ? new Rate() : existing;
                synchronized (state) {
                    while (!state.cmds.isEmpty() && now - state.cmds.peekFirst() > cmdWindowMs) state.cmds.pollFirst();
                    boolean spam = state.cmds.size() >= adaptiveLimit(id, pointNow, cmdMax);
                    if (!spam) state.cmds.addLast(now);
                    spamResult.set(spam);
                }
                return state;
            });
            if (spamResult.get()) {
                hit(p, synthetic("user", "command-spam", userPoints("command-spam"), userAlerts), "/" + bare, "block", false, null);
                return toMessageDocument(plugin.messages().msg(p, "filter-user-command"));
            }
        }
        return null;
    }

    static boolean commandSpamBypassed(boolean commandBypass, boolean userFilterBypass, boolean globalFilterBypass) {
        return commandBypass || userFilterBypass || globalFilterBypass;
    }

    static int anvilPermissionMask(boolean security, boolean client, boolean advertisement,
                                   boolean offense, boolean toxicity) {
        return (security ? 1 : 0) | (client ? 2 : 0) | (advertisement ? 4 : 0)
                | (offense ? 8 : 0) | (toxicity ? 16 : 0);
    }

    Verdict checkAnvilContent(Player player, String text) {
        requireMainThread("Anvil content filtering");
        UUID id = player.getUniqueId();
        String world = player.getWorld().getName();
        int permissionMask = anvilPermissionMask(
                player.hasPermission("sourcechat.bypass.filter.security"),
                player.hasPermission("sourcechat.bypass.filter.client"),
                player.hasPermission("sourcechat.bypass.filter.advertisement"),
                player.hasPermission("sourcechat.bypass.filter.offense"),
                player.hasPermission("sourcechat.bypass.filter.toxicity"));
        AnvilCache cached = anvilChecks.get(id);
        if (cached != null && cached.text().equals(text) && cached.world().equals(world)
                && cached.permissionMask() == permissionMask) {
            return cached.verdict();
        }
        Verdict verdict = checkContent(player, text);
        anvilChecks.put(id, new AnvilCache(text, world, permissionMask, verdict));
        return verdict;
    }

    void clearContentSpyCache(UUID playerId) {
        lastAnvilSpy.remove(playerId);
        anvilChecks.remove(playerId);
    }

    boolean contentSpyEnabled() {
        return contentSpyEnabled;
    }

    void spyContent(String type, Player source, String content) {
        requireMainThread("Content SocialSpy");
        if (!contentSpyEnabled || source == null || !plugin.isEnabled()) return;
        if (!contentSpyIgnorePermission.isBlank() && source.hasPermission(contentSpyIgnorePermission)) return;
        String safe = content == null ? "" : content.replaceAll("[\\r\\n]+", " ");
        if (safe.length() > 120) safe = truncateUtf16(safe, 120) + "…";
        List<Player> recipients = new ArrayList<>();
        for (UUID id : plugin.state().contentSpies) {
            Player staff = Bukkit.getPlayer(id);
            if (staff != null && staff.isOnline() && !staff.equals(source)
                    && staff.hasPermission("sourcechat.spy.content")) recipients.add(staff);
        }
        if (recipients.isEmpty()) return;
        if ("anvil".equals(type)) {
            String previous = lastAnvilSpy.put(source.getUniqueId(), safe);
            if (safe.equals(previous)) return; // PrepareAnvilEvent fires repeatedly while the rename preview is refreshed.
        }
        Settings settings = plugin.settings();
        for (Player staff : recipients) {
            MessageRequest notice = MessageRequest.of("spy-content")
                    .with(MessageRequest.Argument.untrustedText("type", type))
                    .with(MessageRequest.Argument.untrustedText("player", source.getName()))
                    .with(MessageRequest.Argument.untrustedText("content", safe));
            plugin.messageService().send(staff, notice);
        }
    }

    private void commandFeedback(Player player, CommandPolicy policy, String command) {
        try {
            if (policy.sound() != null) {
                player.playSound(net.kyori.adventure.sound.Sound.sound(policy.sound(),
                        net.kyori.adventure.sound.Sound.Source.MASTER, 1.0f, 1.0f));
            }
            if (!policy.title().isBlank() || !policy.subtitle().isBlank()) {
                Component title = policy.title().isBlank() ? Component.empty()
                        : Text.MM.deserialize(policy.title(), Placeholder.unparsed("player", player.getName()), Placeholder.unparsed("command", command));
                Component subtitle = policy.subtitle().isBlank() ? Component.empty()
                        : Text.MM.deserialize(policy.subtitle(), Placeholder.unparsed("player", player.getName()), Placeholder.unparsed("command", command));
                player.showTitle(Title.title(title, subtitle));
            }
        } catch (RuntimeException ex) {
            if (warned.add("command-feedback")) {
                plugin.getLogger().warning("No se pudo mostrar el feedback de un command-group: " + ex.getMessage());
            }
        }
    }

    boolean spyIgnored(String message) {
        String root = resolveCommandRoot(message);
        return isCommandSpyPrivateRoot(root)
                || (!root.isBlank() && spyIgnore != null && spyIgnore.contains(root));
    }

    static boolean isCommandSpyIgnored(Set<String> ignoredCommands, String message) {
        String root = commandRoot(message);
        return isCommandSpyPrivateRoot(root)
                || (!root.isBlank() && ignoredCommands != null && ignoredCommands.contains(root));
    }

    private static boolean isCommandSpyPrivateRoot(String root) {
        return root != null && COMMAND_SPY_PRIVATE_ROOTS.contains(root);
    }

    static String commandRoot(String message) {
        if (message == null || message.isBlank()) return "";
        String command = message.stripLeading();
        while (command.startsWith("/")) command = command.substring(1);
        int end = 0;
        while (end < command.length() && !Character.isWhitespace(command.charAt(end))) end++;
        String root = command.substring(0, end).toLowerCase(Locale.ROOT);
        int namespace = root.lastIndexOf(':');
        if (namespace >= 0) root = root.substring(namespace + 1);
        return root;
    }

    boolean dangerousBuffer(String buffer) {
        String b = buffer.toLowerCase(Locale.ROOT);
        return b.contains("${") || b.contains("%24%7b") || b.contains("jndi:");
    }

    void filterCommandTree(Player player, java.util.Collection<String> commands) {
        requireMainThread("Command tree filtering");
        if (player == null || commands == null || commands.isEmpty()) return;
        CommandPolicy policy = commandPolicy(player);
        commands.removeIf(command -> {
            String root = resolveCommandRoot(command);
            return shouldHideTab(policy.hideBlocked(), commandDenied(policy, root), policy.hidden(), root);
        });
    }

    boolean hideTabCommandName(Player player, String buffer) {
        requireMainThread("Tab completion filtering");
        String bare = resolveCommandRoot(buffer);
        String path = commandSubcommandPath(buffer);
        CommandPolicy policy = commandPolicy(player);
        return shouldHideTab(policy.hideBlocked(), commandDenied(policy, bare), policy.hidden(), bare)
                || (policy.hideBlocked() && subcommandDenied(policy, bare, path))
                || subcommandHidden(policy, path);
    }

    void filterTabCompletions(Player player, String buffer, List<String> completions) {
        requireMainThread("Subcommand tab filtering");
        if (player == null || buffer == null || completions == null || completions.isEmpty()) return;
        CommandPolicy policy = commandPolicy(player);
        String root = resolveCommandRoot(buffer);
        if (root.isBlank()) return;
        if (shouldHideTab(policy.hideBlocked(), commandDenied(policy, root), policy.hidden(), root)) {
            completions.clear();
            return;
        }
        String path = commandSubcommandPath(buffer);
        if (!path.isBlank()) {
            if ((policy.hideBlocked() && subcommandDenied(policy, root, path)) || subcommandHidden(policy, path)) completions.clear();
            return;
        }
        completions.removeIf(completion -> {
            if (completion == null || completion.isBlank()) return false;
            String candidate = normalizeCommandPath(root + " " + completion.strip().split("\\s+", 2)[0]);
            return !candidate.isBlank()
                    && ((policy.hideBlocked() && subcommandDenied(policy, root, candidate))
                    || subcommandHidden(policy, candidate));
        });
    }

    private CommandPolicy commandPolicy(Player player) {
        requireMainThread("Command policy resolution");
        Set<String> blocked = new HashSet<>(blockedCommands);
        Set<String> allowed = new HashSet<>(allowedCommands);
        Set<String> hidden = new HashSet<>(hiddenTabCommands);
        Set<String> blockedSubs = new HashSet<>(blockedSubcommands);
        Set<String> allowedSubs = new HashSet<>(allowedSubcommands);
        Set<String> hiddenSubs = new HashSet<>(hiddenTabSubcommands);
        String mode = commandMode;
        boolean hide = hideBlockedTab;
        String message = "";
        double pointsValue = 5.0;
        List<String> commands = List.of();
        boolean alert = true;
        Key sound = null;
        String title = "";
        String subtitle = "";

        Set<String> grantedGroupPermissions = new HashSet<>();
        for (CommandGroup candidate : commandGroups.values()) {
            if (!candidate.permission().isBlank() && player.hasPermission(candidate.permission())) {
                grantedGroupPermissions.add(candidate.permission());
            }
        }
        CommandGroup selected = selectCommandGroup(commandGroups, grantedGroupPermissions);

        List<CommandGroup> chain = commandGroupChain(commandGroups, selected == null ? null : selected.id());
        if (chain == null) {
            if (warned.add("command-group-invalid-chain")) {
                plugin.getLogger().warning("filters/security.yml · herencia de command-groups inválida; se usa la política global.");
            }
            return new CommandPolicy(commandMode, Set.copyOf(blockedCommands), Set.copyOf(allowedCommands),
                    Set.copyOf(hiddenTabCommands), Set.copyOf(blockedSubcommands), Set.copyOf(allowedSubcommands),
                    Set.copyOf(hiddenTabSubcommands), hideBlockedTab, "", 5.0, List.of(), true, null, "", "");
        }

        for (int i = chain.size() - 1; i >= 0; i--) {
            CommandGroup group = chain.get(i);
            if (!group.mode().isBlank()) mode = group.mode();
            if ("allowlist".equals(mode)) {
                allowed.addAll(group.allowed());
                allowed.addAll(group.unblocked());
                allowed.removeAll(group.denied());
                allowed.removeAll(group.blocked());
            } else {
                blocked.addAll(group.blocked());
                blocked.addAll(group.denied());
                blocked.removeAll(group.unblocked());
                blocked.removeAll(group.allowed());
            }
            hidden.addAll(group.hidden());
            hidden.removeAll(group.unhidden());
            if ("allowlist".equals(mode)) {
                allowedSubs.addAll(group.allowedSubcommands());
                allowedSubs.addAll(group.unblockedSubcommands());
                allowedSubs.removeAll(group.deniedSubcommands());
                allowedSubs.removeAll(group.blockedSubcommands());
            } else {
                blockedSubs.addAll(group.blockedSubcommands());
                blockedSubs.addAll(group.deniedSubcommands());
                blockedSubs.removeAll(group.unblockedSubcommands());
                blockedSubs.removeAll(group.allowedSubcommands());
            }
            hiddenSubs.addAll(group.hiddenSubcommands());
            hiddenSubs.removeAll(group.unhiddenSubcommands());
            if (group.hideBlocked() != null) hide = group.hideBlocked();
            if (!group.message().isBlank()) message = group.message();
            if (group.points() >= 0.0) pointsValue = group.points();
            if (!group.commands().isEmpty()) commands = group.commands();
            if (group.alert() != null) alert = group.alert();
            if (group.sound() != null) sound = group.sound();
            if (!group.title().isBlank()) title = group.title();
            if (!group.subtitle().isBlank()) subtitle = group.subtitle();
        }
        return new CommandPolicy(mode, Set.copyOf(blocked), Set.copyOf(allowed), Set.copyOf(hidden),
                Set.copyOf(blockedSubs), Set.copyOf(allowedSubs), Set.copyOf(hiddenSubs),
                hide, message, pointsValue, commands, alert, sound, title, subtitle);
    }

    static CommandGroup selectCommandGroup(Map<String, CommandGroup> groups, Set<String> grantedPermissions) {
        CommandGroup selected = null;
        for (CommandGroup candidate : groups.values()) {
            if (candidate.id().equals("default") || candidate.permission().isBlank()
                    || grantedPermissions == null || !grantedPermissions.contains(candidate.permission())) continue;
            if (selected == null || candidate.priority() > selected.priority()
                    || (candidate.priority() == selected.priority() && candidate.id().compareTo(selected.id()) < 0)) {
                selected = candidate;
            }
        }
        return selected != null ? selected : groups.get("default");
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

    private boolean commandDenied(CommandPolicy policy, String root, String path) {
        if (commandDenied(policy, root)) return true;
        if (path == null || path.isBlank()) return false;
        if ("allowlist".equals(policy.mode())) {
            boolean rootHasSubcommandAllowlist = policy.allowedSubcommands().stream()
                    .anyMatch(entry -> entry.startsWith(root + " "));
            return rootHasSubcommandAllowlist && !pathAllowed(policy.allowedSubcommands(), path);
        }
        return pathMatches(policy.blockedSubcommands(), path);
    }

    private boolean subcommandDenied(CommandPolicy policy, String root, String path) {
        return path != null && !path.isBlank() && !commandDenied(policy, root)
                && commandDenied(policy, root, path);
    }

    private static boolean subcommandHidden(CommandPolicy policy, String path) {
        return path != null && !path.isBlank() && pathMatches(policy.hiddenSubcommands(), path);
    }

    private static boolean pathMatches(Set<String> patterns, String path) {
        if (patterns == null || patterns.isEmpty() || path == null || path.isBlank()) return false;
        for (String pattern : patterns) {
            if (pattern.equals("*") || pattern.equals(path) || path.startsWith(pattern + " ")) return true;
            if (pattern.endsWith("*") && pattern.length() > 1
                    && path.startsWith(pattern.substring(0, pattern.length() - 1))) return true;
        }
        return false;
    }

    private static boolean pathAllowed(Set<String> allowed, String path) {
        if (allowed == null || allowed.isEmpty() || path == null || path.isBlank()) return false;
        for (String pattern : allowed) {
            if (pattern.equals(path) || path.startsWith(pattern + " ") || pattern.startsWith(path + " ")) return true;
        }
        return false;
    }

    static boolean isCommandDenied(String mode, Set<String> blocked, Set<String> allowed, String root) {
        if (root == null || root.isBlank()) return false;
        String name = root.toLowerCase(Locale.ROOT);
        return "allowlist".equals(mode) ? !commandSetContains(allowed, name) : commandSetContains(blocked, name);
    }

    private static boolean commandSetContains(Set<String> patterns, String command) {
        if (patterns == null || patterns.isEmpty()) return false;
        for (String pattern : patterns) {
            if (pattern.equals("*")) return true;
            if (pattern.equals(command)) return true;
            if (pattern.endsWith("*") && pattern.length() > 1
                    && command.startsWith(pattern.substring(0, pattern.length() - 1))) return true;
        }
        return false;
    }

    static boolean shouldHideTab(boolean hideBlocked, boolean blocked, Set<String> hidden, String root) {
        return root != null && !root.isBlank()
                && ((hideBlocked && blocked) || (hidden != null && hidden.contains(root.toLowerCase(Locale.ROOT))));
    }

    private static Rule synthetic(String module, String id, double pts, boolean alert) {
        return new Rule(module, "filters/" + module + ".yml", id, null, View.RAW, Act.BLOCK, "", pts, "", alert,
                List.of(), Set.of(), "", List.of(), 0, false);
    }

    // ------------------------------------------------------------ infracciones

    private void hit(Player p, Rule r, String content, String action, boolean dry, List<String> trace) {
        hit(p, r, content, action, dry, trace, false);
    }

    private void hit(Player p, Rule r, String content, String action, boolean dry, List<String> trace, boolean privateContent) {
        String recordedContent = privateContent ? "[private content redacted]" : content;
        if (dry) {
            if (trace != null) trace.add(r.module() + "/" + r.id() + " → " + action + " (" + Styler.plain(recordedContent, 40) + ")");
            return;
        }
        Inf inf = new Inf(System.currentTimeMillis(), p.getUniqueId(), p.getName(), r.module(), r.id(), r.file(),
                truncateUtf16(recordedContent, 120), action, r.points());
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

    private void queueHistorySave() {
        if (!historyStorageHealthy) return;
        historyDirty.set(true);
        if (!plugin.isEnabled() || !historySaveQueued.compareAndSet(false, true)) return;
        try {
            Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, () -> {
                try {
                    while (historyDirty.getAndSet(false)) saveHistory();
                } finally {
                    historySaveQueued.set(false);
                    if (historyDirty.get() && plugin.isEnabled()) queueHistorySave();
                }
            }, 20L);
        } catch (RuntimeException ex) {
            historySaveQueued.set(false);
            plugin.getLogger().warning("No se pudo programar el guardado del historial: " + ex.getMessage());
        }
    }

    private void record(Inf inf) {
        synchronized (historyCapacityLock) {
            Deque<Inf> entries = history.get(inf.id());
            if (entries == null) {
                if (history.size() >= MAX_HISTORY_PLAYERS) {
                    historyStorageHealthy = false;
                    if (warned.add("history-player-limit")) {
                        plugin.getLogger().severe("El historial de infracciones alcanzó el máximo global de "
                                + MAX_HISTORY_PLAYERS + " jugadores; se conserva el archivo anterior y se pausa "
                                + "la persistencia hasta el próximo arranque.");
                    }
                } else {
                    entries = new ConcurrentLinkedDeque<>();
                    history.put(inf.id(), entries);
                }
            }
            if (entries != null) {
                int previousSize = entries.size();
                if (previousSize < historyMax && historyEntryCount >= MAX_HISTORY_ENTRIES) {
                    historyStorageHealthy = false;
                    if (warned.add("history-entry-limit")) {
                        plugin.getLogger().severe("El historial de infracciones alcanzó el máximo global de "
                                + MAX_HISTORY_ENTRIES + " entradas; se conserva el archivo anterior y se pausa "
                                + "la persistencia hasta el próximo arranque.");
                    }
                    entries = null;
                } else {
                    entries.addLast(inf);
                    while (entries.size() > historyMax) entries.pollFirst();
                    historyEntryCount += entries.size() - previousSize;
                }
            }
        }
        queueHistorySave();
        recent.addLast(inf);
        while (recent.size() > 500) recent.pollFirst();
        if (logToFile && plugin.isEnabled() && !stopping) {
            String line = String.format(Locale.ROOT, "%tF %<tT | %s | %s/%s | %s | pts=%.1f | %s%n", inf.time(), inf.player(),
                    inf.module(), inf.rule(), inf.action(), inf.points(), inf.content().replaceAll("[\\r\\n]+", " "));
            if (!offerFilterLogLine(filterLogQueue, line)) {
                filterLogDropped.incrementAndGet();
                return;
            }
            scheduleFilterLogDrain();
        }
    }

    static boolean offerFilterLogLine(BlockingQueue<String> queue, String line) {
        return queue != null && line != null && queue.offer(line);
    }

    private void scheduleFilterLogDrain() {
        if (stopping || !plugin.isEnabled() || !filterLogDrainQueued.compareAndSet(false, true)) return;
        try {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, this::drainFilterLogQueue);
        } catch (RuntimeException ex) {
            filterLogDrainQueued.set(false);
            if (warned.add("filter-log-schedule")) {
                plugin.getLogger().warning("No se pudo programar la escritura agrupada de logs/filters.log: " + ex.getMessage());
            }
        }
    }

    static List<String> pollFilterLogBatch(BlockingQueue<String> queue, int maxEntries) {
        List<String> batch = new ArrayList<>(Math.max(0, maxEntries));
        if (queue == null || maxEntries <= 0) return batch;
        for (int i = 0; i < maxEntries; i++) {
            String line = queue.poll();
            if (line == null) break;
            batch.add(line);
        }
        return batch;
    }

    private void drainFilterLogQueue() {
        try {
            synchronized (filterLogDrainLock) {
                List<String> batch = pollFilterLogBatch(filterLogQueue, FILTER_LOG_BATCH_SIZE);
                if (!batch.isEmpty()) writeFilterLogBatch(batch);
                reportDroppedFilterLogs();
            }
        } finally {
            filterLogDrainQueued.set(false);
            if (!stopping && !filterLogQueue.isEmpty()) scheduleFilterLogDrain();
        }
    }

    private void drainFilterLogQueueFully() {
        synchronized (filterLogDrainLock) {
            List<String> batch;
            while (!(batch = pollFilterLogBatch(filterLogQueue, FILTER_LOG_BATCH_SIZE)).isEmpty()) {
                writeFilterLogBatch(batch);
            }
            reportDroppedFilterLogs();
        }
    }

    private void reportDroppedFilterLogs() {
        long dropped = filterLogDropped.getAndSet(0L);
        if (dropped > 0L) plugin.getLogger().warning("SourceChat: no se pudieron conservar " + dropped
                + " registros de filtros (cola llena o fallo de escritura).");
    }

    private void writeFilterLogBatch(List<String> batch) {
        if (batch.isEmpty()) return;
        StringBuilder content = new StringBuilder();
        for (String line : batch) content.append(line);
        try {
            synchronized (filterLogWriteLock) {
                Files.createDirectories(logFile.toPath().getParent());
                if (logFile.isFile() && logFile.length() > filterLogMaxBytes) {
                    File rotated = new File(logFile.getParentFile(), "filters.old.log");
                    try {
                        Files.move(logFile.toPath(), rotated.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                    } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                        Files.move(logFile.toPath(), rotated.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                }
                Files.writeString(logFile.toPath(), content, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
        } catch (IOException | SecurityException ex) {
            filterLogDropped.addAndGet(batch.size());
            if (warned.add("filter-log")) {
                plugin.getLogger().warning("No se pudo escribir logs/filters.log: " + ex.getMessage());
            }
        }
    }

    private double current(PState s, long now) {
        synchronized (s) {
            return decayedPoints(s.points, s.last, now, decay);
        }
    }

    static double decayedPoints(double points, long last, long now, double decayPerMinute) {
        if (!Double.isFinite(points) || points <= 0.0) return 0.0;
        if (!Double.isFinite(decayPerMinute) || decayPerMinute < 0.0) return points;
        long elapsed = now >= last ? now - last : 0L;
        return Math.max(0.0, points - elapsed / 60_000.0 * decayPerMinute);
    }

    static int thresholdLevel(double points, List<Threshold> thresholds) {
        if (!Double.isFinite(points) || points <= 0.0 || thresholds == null) return 0;
        int level = 0;
        for (int i = 0; i < thresholds.size(); i++) {
            if (points >= thresholds.get(i).points()) level = i + 1;
        }
        return level;
    }

    /** Suma puntos y devuelve las acciones del umbral recién alcanzado (o null). */
    private List<String> addPoints(UUID id, double add) {
        AtomicReference<List<String>> actions = new AtomicReference<>();
        synchronized (historyCapacityLock) {
            if (!points.containsKey(id) && points.size() >= MAX_HISTORY_PLAYERS) {
                historyStorageHealthy = false;
                if (warned.add("points-player-limit")) {
                    plugin.getLogger().severe("El estado de puntos de infracción alcanzó el máximo global de "
                            + MAX_HISTORY_PLAYERS + " jugadores; se conserva el archivo anterior y se pausa "
                            + "la persistencia hasta el próximo arranque.");
                }
                return null;
            }
            points.compute(id, (key, existing) -> {
                PState state = existing == null ? new PState() : existing;
                synchronized (state) {
                    long now = System.currentTimeMillis();
                    double previousPoints = current(state, now);
                    int previousLevel = thresholdLevel(previousPoints, thresholds);
                    state.points = previousPoints + add;
                    state.last = now;
                    int level = thresholdLevel(state.points, thresholds);
                    if (level > previousLevel) actions.set(thresholds.get(level - 1).actions());
                }
                return state;
            });
        }
        return actions.get();
    }

    private void runActions(Player p, List<String> acts) {
        Settings st = plugin.settings();
        PState ps = points.get(p.getUniqueId());
        String pts = String.format(Locale.ROOT, "%.0f", ps == null ? 0 : current(ps, System.currentTimeMillis()));
        for (String a : acts) {
            String low = a.toLowerCase(Locale.ROOT);
            if (low.equals("warn")) {
                plugin.messageService().send(p, MessageRequest.prefixed("filter-points-warn")
                        .with(MessageRequest.Argument.untrustedText("points", pts)));
                plugin.sounds().play(p, "warn");
            } else if (low.startsWith("mute:")) {
                long ms = Durations.parse(a.substring(5).trim());
                if (ms < 0) continue;
                Profile pr = plugin.profiles().of(p);
                pr.muteUntil = ms == 0 ? Long.MAX_VALUE : System.currentTimeMillis() + ms;
                pr.muteReason = st.raw(p, "filter-mute-reason");
                String muteTime = pr.muteUntil == Long.MAX_VALUE
                        ? st.raw(p, "time-permanent")
                        : Durations.format(pr.muteUntil - System.currentTimeMillis());
                plugin.messageService().send(p, MessageRequests.muted(muteTime, pr.muteReason));
            } else if (low.equals("kick")) {
                p.kick(plugin.messages().msg(p, "filter-kick"));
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
            MessageRequest notice = MessageRequest.of("filter-alert")
                    .with(MessageRequest.Argument.untrustedText("player", i.player()))
                    .with(MessageRequest.Argument.untrustedText("module", i.module()))
                    .with(MessageRequest.Argument.untrustedText("rule", i.rule()))
                    .with(MessageRequest.Argument.untrustedText("file", i.file()))
                    .with(MessageRequest.Argument.untrustedText("content", i.content()))
                    .with(MessageRequest.Argument.untrustedText("action", i.action()));
            plugin.messageService().send(s, notice);
        }
        plugin.getLogger().info("[Filtro] " + i.player() + " · " + i.module() + "/" + i.rule() + " (" + i.file() + ") → " + i.action());
        Discord d = plugin.discord();
        if (d != null) d.alert("Filtro · " + i.module(), "**" + Discord.escape(i.player()) + "** · `" + Discord.escape(i.rule()) + "` → " + Discord.escape(i.action()) + "\n`" + Discord.escape(i.content()) + "`");
    }

    // ------------------------------------------------------------ persistencia del historial

    static YamlConfiguration loadHistoryYaml(File source) throws IOException, InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(source);
        return yaml;
    }

    private void loadHistory() {
        if (!histFile.exists()) return;
        if (histFile.length() > 50L * 1024L * 1024L) {
            historyStorageHealthy = false;
            plugin.getLogger().severe("infractions.yml supera 50 MiB; se conserva sin sobrescribir y se desactiva su persistencia.");
            return;
        }
        YamlConfiguration y;
        try {
            y = loadHistoryYaml(histFile);
        } catch (IOException | InvalidConfigurationException ex) {
            historyStorageHealthy = false;
            plugin.getLogger().severe("infractions.yml está dañado o no se puede leer; se conserva sin sobrescribir y se desactiva su persistencia: " + ex.getMessage());
            return;
        }
        for (String key : y.getKeys(false)) {
            if (!key.equals("players") && !key.equals("points")) {
                historyStorageHealthy = false;
                plugin.getLogger().severe("infractions.yml contiene una sección desconocida; se conserva intacto y se desactiva su persistencia.");
                break;
            }
        }
        Object playersNode = y.get("players");
        Object pointsNode = y.get("points");
        if ((playersNode != null && !(playersNode instanceof ConfigurationSection))
                || (pointsNode != null && !(pointsNode instanceof ConfigurationSection))
                || (playersNode == null && pointsNode == null && !y.getKeys(false).isEmpty())) {
            historyStorageHealthy = false;
            plugin.getLogger().severe("infractions.yml tiene una estructura inesperada; se conserva sin sobrescribir y se desactiva su persistencia.");
            return;
        }
        ConfigurationSection s = y.getConfigurationSection("players");
        if (s != null) {
            if (s.getKeys(false).size() > MAX_HISTORY_PLAYERS) {
                historyStorageHealthy = false;
                plugin.getLogger().severe("infractions.yml contiene demasiados perfiles; se conserva intacto y se desactiva su persistencia.");
                return;
            }
            long retainedEntries = 0L;
            for (String key : s.getKeys(false)) {
                Object rawEntries = s.get(key);
                if (rawEntries instanceof List<?> entries) {
                    retainedEntries += Math.min((long) entries.size(), historyMax);
                    if (retainedEntries > MAX_HISTORY_ENTRIES) {
                        historyStorageHealthy = false;
                        plugin.getLogger().severe("infractions.yml supera el máximo global de "
                                + MAX_HISTORY_ENTRIES + " infracciones retenidas; se conserva intacto y no se carga parcialmente.");
                        return;
                    }
                }
            }
            for (String key : s.getKeys(false)) {
                UUID id;
                try {
                    id = UUID.fromString(key);
                } catch (IllegalArgumentException ex) {
                    historyStorageHealthy = false;
                    continue;
                }
                Object rawEntries = s.get(key);
                if (!(rawEntries instanceof List<?> entries)) {
                    historyStorageHealthy = false;
                    continue;
                }
                Deque<Inf> playerEntries = new ConcurrentLinkedDeque<>();
                int first = Math.max(0, entries.size() - historyMax);
                for (int index = first; index < entries.size(); index++) {
                    Object raw = entries.get(index);
                    if (!(raw instanceof Map<?, ?> entry)) {
                        historyStorageHealthy = false;
                        continue;
                    }
                    Object rawTime = entry.get("t");
                    Object rawPoints = entry.get("x");
                    Object rawPlayer = entry.get("p");
                    Object rawModule = entry.get("m");
                    Object rawRule = entry.get("r");
                    Object rawFile = entry.get("f");
                    Object rawContent = entry.get("c");
                    Object rawAction = entry.get("a");
                    if (!(rawTime instanceof Number timeValue) || !(rawPoints instanceof Number pointsValue)
                            || !(rawPlayer instanceof String playerName) || !(rawModule instanceof String moduleName)
                            || !(rawRule instanceof String ruleName) || !(rawFile instanceof String fileName)
                            || !(rawContent instanceof String content) || !(rawAction instanceof String action)) {
                        historyStorageHealthy = false;
                        continue;
                    }
                    long time = timeValue.longValue();
                    double infractionPoints = pointsValue.doubleValue();
                    if (time <= 0L || !Double.isFinite(infractionPoints) || infractionPoints < 0.0
                            || time > System.currentTimeMillis() + 300_000L) {
                        historyStorageHealthy = false;
                        continue;
                    }
                    playerEntries.addLast(new Inf(time, id, boundedText(playerName, 64), boundedText(moduleName, 64),
                            boundedText(ruleName, 128), boundedText(fileName, 128), boundedText(content, 512),
                            boundedText(action, 64), infractionPoints));
                }
                while (playerEntries.size() > historyMax) playerEntries.pollFirst();
                if (!playerEntries.isEmpty()) history.put(id, playerEntries);
            }
        }
        long now = System.currentTimeMillis();
        pruneHistory(now);
        Set<UUID> snapshotIds = new HashSet<>();
        ConfigurationSection pointSnapshots = y.getConfigurationSection("points");
        if (pointSnapshots != null) {
            if (pointSnapshots.getKeys(false).size() > MAX_HISTORY_PLAYERS) {
                historyStorageHealthy = false;
                plugin.getLogger().severe("infractions.yml contiene demasiados snapshots; se conserva intacto y se desactiva su persistencia.");
                return;
            }
            for (String key : pointSnapshots.getKeys(false)) {
                UUID id;
                try {
                    id = UUID.fromString(key);
                } catch (IllegalArgumentException ex) {
                    historyStorageHealthy = false;
                    continue;
                }
                ConfigurationSection snapshot = pointSnapshots.getConfigurationSection(key);
                if (snapshot == null || !(snapshot.get("value") instanceof Number savedValue)
                        || !(snapshot.get("time") instanceof Number savedTime)) {
                    historyStorageHealthy = false;
                    continue;
                }
                double savedPoints = savedValue.doubleValue();
                long savedAt = savedTime.longValue();
                if (!Double.isFinite(savedPoints) || savedPoints < 0.0 || savedPoints > 1_000_000.0
                        || savedAt <= 0L || savedAt > now + 300_000L) {
                    historyStorageHealthy = false;
                    continue;
                }
                snapshotIds.add(id);
                double restored = restorePointSnapshot(savedPoints, savedAt, now, decay);
                if (restored <= 0.01) {
                    points.remove(id);
                    continue;
                }
                PState state = new PState();
                state.points = restored;
                state.last = now;
                points.put(id, state);
            }
        }
        for (Map.Entry<UUID, Deque<Inf>> entry : history.entrySet()) {
            if (snapshotIds.contains(entry.getKey())) continue;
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
            points.put(entry.getKey(), state);
        }
        if (!historyStorageHealthy) {
            plugin.getLogger().severe("infractions.yml contiene registros incompletos o inválidos; se conserva intacto y no se volverá a guardar hasta el próximo arranque.");
        }
    }

    static double restorePointSnapshot(double savedPoints, long savedAt, long now, double decayPerMinute) {
        if (!Double.isFinite(savedPoints) || savedPoints < 0.0 || savedAt <= 0L
                || !Double.isFinite(decayPerMinute) || decayPerMinute < 0.0) return 0.0;
        long elapsed = Math.max(0L, now - Math.min(savedAt, now));
        return Math.min(1_000_000.0, Math.max(0.0, savedPoints - elapsed / 60_000.0 * decayPerMinute));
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
            long time = Math.min(eventTimes.get(index), now);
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

    /** Removes all in-memory infraction state for one player, including the staff-facing recent feed. */
    static void clearPlayerRecords(UUID playerId, Map<UUID, ?> pointStates,
                                   Map<UUID, ?> playerHistory, Deque<Inf> recentEvents) {
        if (playerId == null) return;
        if (pointStates != null) pointStates.remove(playerId);
        if (playerHistory != null) playerHistory.remove(playerId);
        if (recentEvents != null) recentEvents.removeIf(event -> playerId.equals(event.id()));
    }

    /** Reconciles the aggregate count after retention pruning or a staff history clear. */
    private void recountHistoryEntries() {
        synchronized (historyCapacityLock) {
            long count = 0L;
            for (Deque<Inf> entries : history.values()) count += entries.size();
            historyEntryCount = (int) Math.min(Integer.MAX_VALUE, count);
        }
    }

    /** El historial conserva un máximo por jugador y descarta entradas antiguas para no crecer indefinidamente. */
    private void pruneHistory(long now) {
        long retention = historyRetentionDays <= 0 ? 0L : historyRetentionDays * 86_400_000L;
        history.forEach((id, observed) -> history.computeIfPresent(id, (key, entries) -> {
            if (entries != observed) return entries;
            if (retention > 0) entries.removeIf(inf -> now - inf.time() > retention);
            while (entries.size() > historyMax) entries.pollFirst();
            return entries.isEmpty() ? null : entries;
        }));
        recountHistoryEntries();
    }

    private void saveHistory() {
        if (!historyStorageHealthy) return;
        synchronized (historyWriteLock) {
        YamlConfiguration y = new YamlConfiguration();
        long snapshotTime = System.currentTimeMillis();
        for (Map.Entry<UUID, PState> entry : points.entrySet()) {
            PState state = entry.getValue();
            synchronized (state) {
                double value = current(state, snapshotTime);
                if (value > 0.01) {
                    y.set("points." + entry.getKey() + ".value", value);
                    y.set("points." + entry.getKey() + ".time", snapshotTime);
                }
            }
        }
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
        File tmp = new File(histFile.getParentFile(), "infractions.yml.tmp");
        try {
            y.save(tmp);
            try {
                Files.move(tmp.toPath(), histFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(tmp.toPath(), histFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | SecurityException ex) {
            historyStorageHealthy = false;
            try { Files.deleteIfExists(tmp.toPath()); } catch (IOException | SecurityException ignored) { }
            plugin.getLogger().severe("No se pudo guardar infractions.yml; se conserva el archivo anterior y se desactiva la persistencia hasta el próximo arranque: " + ex.getMessage());
        }
        }
    }

    // ------------------------------------------------------------ panel GUI de filtros

    private boolean canToggleFilters(CommandSender sender) {
        return sender.hasPermission("sourcechat.filter.toggle") || sender.hasPermission("sourcechat.admin");
    }

    private boolean saveFilterFile(String module) {
        File target = new File(plugin.getDataFolder(), "filters/" + module + ".yml");
        File temp = new File(target.getParentFile(), target.getName() + ".tmp");
        try {
            if (target.isFile()) {
                YamlConfiguration existing = new YamlConfiguration();
                try {
                    existing.load(target);
                } catch (IOException | InvalidConfigurationException damaged) {
                    plugin.getLogger().severe("No se sobrescribe filters/" + module + ".yml porque el archivo existente está dañado; se conserva intacto.");
                    return false;
                }
            }
            YamlConfiguration current = ymls.get(module);
            if (current == null) return false;
            current.save(temp);
            try {
                Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            load();
            return true;
        } catch (IOException | SecurityException ex) {
            try { Files.deleteIfExists(temp.toPath()); } catch (IOException | SecurityException ignored) { }
            plugin.getLogger().warning("No se pudo guardar filters/" + module + ".yml: " + ex.getMessage());
            return false;
        }
    }

    void openAdminGui(Player player) {
        if (!player.hasPermission("sourcechat.filter.list")
                && !player.hasPermission("sourcechat.filter.lexicon")
                && !player.hasPermission("sourcechat.admin")) {
            plugin.messageService().send(player, MessageRequest.prefixed("no-permission"));
            return;
        }
        Gui gui = new Gui(player, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-title")), 3, g -> {
            g.set(4, Items.of(Material.SHIELD, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-title")),
                    plugin.messages().lines(player, "filter-gui-module-help")), null);
            for (int i = 0; i < MODULES.size(); i++) {
                String module = MODULES.get(i);
                boolean active = enabled(module);
                Material material = active ? Material.LIME_DYE : Material.GRAY_DYE;
                List<Component> lore = plugin.messages().lines(player, active ? "filter-gui-module-active" : "filter-gui-module-inactive");
                lore = new ArrayList<>(lore);
                lore.addAll(plugin.messages().lines(player, "filter-gui-module-help"));
                g.set(10 + i, Items.of(material, Component.text(module), lore), click -> {
                    if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                        if (!canToggleFilters(player)) {
                            plugin.messageService().send(player, MessageRequest.prefixed("no-permission"));
                            return;
                        }
                        YamlConfiguration yaml = ymls.get(module);
                        boolean previous = enabled(module);
                        yaml.set("enabled", !previous);
                        if (!saveFilterFile(module)) {
                            yaml.set("enabled", previous);
                            plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-save-failed"));
                            return;
                        }
                        plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-module-toggled")
                                .with(MessageRequest.Argument.untrustedText("module", module))
                                .with(MessageRequest.Argument.trustedMarkup("state",
                                        plugin.settings().raw(player, enabled(module) ? "state-on" : "state-off"))));
                        g.render();
                    } else {
                        openRulesGui(player, module, 0);
                    }
                });
            }
            List<Component> lexiconLore = new ArrayList<>(plugin.messages().lines(player, "filter-gui-lexicon-lore"));
            lexiconLore.add(Component.text(offenseTermCount + " términos · " + offensePatternCount + " bloques Regex",
                    net.kyori.adventure.text.format.NamedTextColor.GRAY));
            g.set(20, Items.of(Material.BOOK,
                    Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-lexicon-title")), lexiconLore),
                    click -> openLexiconGui(player));
            g.set(22, Items.of(Material.BARRIER, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-close")), List.of()),
                    click -> player.closeInventory());
        }).background(Material.BLACK_STAINED_GLASS_PANE).border(Material.PURPLE_STAINED_GLASS_PANE)
                .openSound("ui.button.click 0.7 1.0");
        gui.open();
    }

    private static final List<String> LEXICON_LANGUAGES = List.of("es", "en", "de", "fr", "pt", "ru", "it", "nl", "pl", "tr");

    private void openLexiconGui(Player player) {
        Gui gui = new Gui(player, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-lexicon-title")), 4, g -> {
            YamlConfiguration offense = ymls.get("offense");
            Set<String> activeLanguages = new HashSet<>();
            if (offense != null) {
                for (String language : boundedStrings(offense, "languages", 20, "filters/offense.yml")) {
                    if (language != null) activeLanguages.add(language.toLowerCase(Locale.ROOT));
                }
            }
            for (int i = 0; i < LEXICON_LANGUAGES.size(); i++) {
                String language = LEXICON_LANGUAGES.get(i);
                boolean active = activeLanguages.contains(language);
                int slot = i < 7 ? 10 + i : 12 + i;
                List<Component> lore = new ArrayList<>(plugin.messages().lines(player,
                        active ? "filter-gui-lexicon-language-active" : "filter-gui-lexicon-language-inactive"));
                int loadedTerms = offenseSourceCounts.getOrDefault(language, 0);
                lore.add(Component.text(loadedTerms + " términos cargados",
                        net.kyori.adventure.text.format.NamedTextColor.GRAY));
                g.set(slot, Items.of(active ? Material.LIME_DYE : Material.GRAY_DYE,
                        Component.text(language.toUpperCase(Locale.ROOT)), lore), click -> {
                    if (!canEditLexicon(player)) {
                        plugin.messageService().send(player, MessageRequest.prefixed("no-permission"));
                        return;
                    }
                    YamlConfiguration current = ymls.get("offense");
                    if (current == null) return;
                    if (exceedsListLimit(current, "languages", 20)) {
                        plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-save-failed"));
                        openLexiconGui(player);
                        return;
                    }
                    List<String> previous = new ArrayList<>(boundedStrings(current, "languages", 20, "filters/offense.yml"));
                    List<String> updated = new ArrayList<>(previous);
                    boolean enable = updated.stream().noneMatch(value -> value.equalsIgnoreCase(language));
                    if (enable) updated.add(language);
                    else updated.removeIf(value -> value.equalsIgnoreCase(language));
                    current.set("languages", updated);
                    if (!saveFilterFile("offense")) {
                        current.set("languages", previous);
                        plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-save-failed"));
                        return;
                    }
                    plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-language-toggled")
                            .with(MessageRequest.Argument.untrustedText("language", language))
                            .with(MessageRequest.Argument.trustedMarkup("state",
                                    plugin.settings().raw(player, enable ? "state-on" : "state-off"))));
                    openLexiconGui(player);
                });
            }
            g.set(22, Items.of(Material.SHIELD, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-lexicon-whitelist")),
                    plugin.messages().lines(player, "filter-gui-lexicon-whitelist-lore")), click -> {
                if (!canEditLexicon(player)) {
                    plugin.messageService().send(player, MessageRequest.prefixed("no-permission"));
                    return;
                }
                plugin.prompts().ask(player, "filter-gui-lexicon-whitelist-prompt",
                        input -> editWordWhitelist(player, input));
            });
            g.set(29, Items.of(Material.BOOK, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-lexicon-stats")),
                    plugin.messages().lines(player, "filter-gui-lexicon-lore")), click -> sendLexiconStats(player));
            g.set(31, Items.of(Material.WRITABLE_BOOK, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-lexicon-add")),
                    plugin.messages().lines(player, "filter-gui-lexicon-add-lore")), click -> {
                if (!canEditLexicon(player)) {
                    plugin.messageService().send(player, MessageRequest.prefixed("no-permission"));
                    return;
                }
                plugin.prompts().ask(player, "filter-gui-lexicon-add-prompt",
                        input -> editLexicon(player, input, true));
            });
            g.set(33, Items.of(Material.SHEARS, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-lexicon-remove")),
                    plugin.messages().lines(player, "filter-gui-lexicon-remove-lore")), click -> {
                if (!canEditLexicon(player)) {
                    plugin.messageService().send(player, MessageRequest.prefixed("no-permission"));
                    return;
                }
                plugin.prompts().ask(player, "filter-gui-lexicon-remove-prompt",
                        input -> editLexicon(player, input, false));
            });
            g.set(28, Items.of(Material.ARROW, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-back")), List.of()),
                    click -> openAdminGui(player));
            g.set(34, Items.of(Material.BARRIER, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-close")), List.of()),
                    click -> player.closeInventory());
        }).background(Material.BLACK_STAINED_GLASS_PANE).border(Material.PURPLE_STAINED_GLASS_PANE)
                .openSound("ui.button.click 0.7 1.0");
        gui.open();
    }

    static boolean lexiconCapacityAllows(int currentTerms, int maxTerms, boolean alreadyLoaded) {
        return alreadyLoaded || currentTerms < maxTerms;
    }

    private boolean canEditLexicon(CommandSender sender) {
        return sender.hasPermission("sourcechat.filter.lexicon") || sender.hasPermission("sourcechat.admin");
    }

    private void editLexicon(Player player, String input, boolean add) {
        if (player == null || !player.isOnline() || !canEditLexicon(player)) return;
        int separator = input == null ? -1 : input.indexOf(':');
        if (separator < 1 || separator == input.length() - 1) {
            plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-invalid"));
            openLexiconGui(player);
            return;
        }
        String language = input.substring(0, separator).trim().toLowerCase(Locale.ROOT);
        String rawTerm = input.substring(separator + 1).trim();
        if (!language.matches("[a-z]{2}")) {
            plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-invalid"));
            openLexiconGui(player);
            return;
        }
        String term = FilterLexicon.validateTerm(rawTerm);
        if (term == null) {
            plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-invalid"));
            openLexiconGui(player);
            return;
        }
        String relative = "filters/languages/" + language + ".yml";
        File target = new File(plugin.getDataFolder(), relative);
        if (!target.isFile()) {
            try (InputStream resource = plugin.getResource(relative)) {
                if (resource == null) {
                    plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-invalid"));
                    openLexiconGui(player);
                    return;
                }
            } catch (IOException ex) {
                plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-save-failed"));
                openLexiconGui(player);
                return;
            }
            try {
                plugin.saveResource(relative, false);
            } catch (IllegalArgumentException | SecurityException ex) {
                plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-save-failed"));
                openLexiconGui(player);
                return;
            }
        }
        if (!target.isFile() || target.length() > 2L * 1024L * 1024L) {
            plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-save-failed"));
            openLexiconGui(player);
            return;
        }
        YamlConfiguration pack = new YamlConfiguration();
        try {
            pack.load(target);
        } catch (IOException | InvalidConfigurationException ex) {
            plugin.getLogger().warning("No se modifica " + relative + " porque el paquete está dañado.");
            plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-save-failed"));
            openLexiconGui(player);
            return;
        }
        if (!pack.isList("words") || exceedsListLimit(pack, "words", 12_000)) {
            plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-save-failed"));
            openLexiconGui(player);
            return;
        }
        List<String> words = new ArrayList<>(boundedStrings(pack, "words", 12_000, "filters/languages/" + language + ".yml"));
        String key = FilterLexicon.canonicalKey(term);
        int existing = -1;
        for (int i = 0; i < words.size(); i++) {
            String candidate = FilterLexicon.validateTerm(words.get(i));
            if (candidate != null && FilterLexicon.canonicalKey(candidate).equals(key)) {
                existing = i;
                break;
            }
        }
        if (add) {
            YamlConfiguration offense = ymls.get("offense");
            boolean languageEnabled = offense != null && boundedStrings(offense, "languages", 20, "filters/offense.yml").stream()
                    .anyMatch(value -> value.equalsIgnoreCase(language));
            if (!languageEnabled) {
                plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-language-disabled"));
                openLexiconGui(player);
                return;
            }
            if (existing >= 0) {
                plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-duplicate"));
                openLexiconGui(player);
                return;
            }
            int max = offense == null ? 6000 : boundedInt(offense.getInt("max-words", 6000), 500, 6000);
            if (!lexiconCapacityAllows(offenseTermCount, max, offenseCanonicalTerms.contains(key))) {
                plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-save-failed"));
                openLexiconGui(player);
                return;
            }
            words.add(term);
        } else {
            if (existing < 0) {
                plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-not-found"));
                openLexiconGui(player);
                return;
            }
            words.remove(existing);
        }
        pack.set("words", words);
        if (!saveLanguagePack(relative, target, pack)) {
            plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-save-failed"));
            openLexiconGui(player);
            return;
        }
        load();
        plugin.messageService().send(player, MessageRequest.prefixed(add ? "filter-gui-lexicon-added" : "filter-gui-lexicon-removed")
                .with(MessageRequest.Argument.untrustedText("term", term))
                .with(MessageRequest.Argument.untrustedText("language", language)));
        openLexiconGui(player);
    }

    private void editWordWhitelist(Player player, String input) {
        if (player == null || !player.isOnline() || !canEditLexicon(player)) return;
        int separator = input == null ? -1 : input.indexOf(':');
        if (separator < 1 || separator == input.length() - 1) {
            plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-invalid"));
            openLexiconGui(player);
            return;
        }
        String action = input.substring(0, separator).trim().toLowerCase(Locale.ROOT);
        String term = FilterLexicon.validateTerm(input.substring(separator + 1));
        if ((!action.equals("add") && !action.equals("remove")) || term == null) {
            plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-invalid"));
            openLexiconGui(player);
            return;
        }
        YamlConfiguration offense = ymls.get("offense");
        if (offense == null) return;
        if (exceedsListLimit(offense, "word-whitelist", 500)) {
            plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-save-failed"));
            openLexiconGui(player);
            return;
        }
        List<String> previous = new ArrayList<>(boundedStrings(offense, "word-whitelist", 500, "filters/offense.yml"));
        List<String> updated = new ArrayList<>(previous);
        String key = FilterLexicon.canonicalKey(term);
        int existing = -1;
        for (int i = 0; i < updated.size(); i++) {
            String candidate = FilterLexicon.validateTerm(updated.get(i));
            if (candidate != null && FilterLexicon.canonicalKey(candidate).equals(key)) {
                existing = i;
                break;
            }
        }
        if (action.equals("add")) {
            if (existing >= 0) {
                plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-duplicate"));
                openLexiconGui(player);
                return;
            }
            if (updated.size() >= 500) {
                plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-save-failed"));
                openLexiconGui(player);
                return;
            }
            updated.add(term);
        } else {
            if (existing < 0) {
                plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-not-found"));
                openLexiconGui(player);
                return;
            }
            updated.remove(existing);
        }
        offense.set("word-whitelist", updated);
        if (!saveFilterFile("offense")) {
            offense.set("word-whitelist", previous);
            plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-lexicon-save-failed"));
            openLexiconGui(player);
            return;
        }
        plugin.messageService().send(player, MessageRequest.prefixed(
                        action.equals("add") ? "filter-gui-lexicon-whitelist-added" : "filter-gui-lexicon-whitelist-removed")
                .with(MessageRequest.Argument.untrustedText("term", term)));
        openLexiconGui(player);
    }

    private boolean saveLanguagePack(String relative, File target, YamlConfiguration pack) {
        File temp = new File(target.getParentFile(), target.getName() + ".tmp");
        try {
            YamlConfiguration existing = new YamlConfiguration();
            existing.load(target); // Refuse to replace a file that became malformed while editing.
            Files.writeString(temp.toPath(), pack.saveToString(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            try {
                Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException | InvalidConfigurationException | SecurityException ex) {
            try { Files.deleteIfExists(temp.toPath()); } catch (IOException | SecurityException ignored) { }
            plugin.getLogger().warning("No se pudo guardar " + relative + ": " + ex.getMessage());
            return false;
        }
    }

    private void openRulesGui(Player player, String module, int page) {
        YamlConfiguration yaml = ymls.get(module);
        if (yaml == null) return;
        List<String> paths = new ArrayList<>();
        ConfigurationSection builtins = yaml.getConfigurationSection("builtin");
        if (builtins != null) for (String id : builtins.getKeys(false)) paths.add("builtin." + id);
        ConfigurationSection custom = yaml.getConfigurationSection("rules");
        if (custom != null) for (String id : custom.getKeys(false)) paths.add("rules." + id);
        paths.sort(String.CASE_INSENSITIVE_ORDER);
        int pages = Math.max(1, (paths.size() + 44) / 45);
        int current = Math.max(0, Math.min(pages - 1, page));
        Gui gui = new Gui(player, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-rules-title"),
                Placeholder.unparsed("module", module)), 6, g -> {
            int start = current * 45;
            for (int slot = 0; slot < 45 && start + slot < paths.size(); slot++) {
                String path = paths.get(start + slot);
                boolean active = yaml.getBoolean(path + ".enabled", true);
                String id = path.substring(path.indexOf('.') + 1);
                List<Component> lore = plugin.messages().lines(player, active ? "filter-gui-rule-enabled" : "filter-gui-rule-disabled");
                lore = new ArrayList<>(lore);
                lore.addAll(plugin.messages().lines(player, "filter-gui-rule-click"));
                g.set(slot, Items.of(active ? Material.LIME_DYE : Material.GRAY_DYE, Component.text(id), lore), click -> {
                    if (!canToggleFilters(player)) {
                        plugin.messageService().send(player, MessageRequest.prefixed("no-permission"));
                        return;
                    }
                    yaml.set(path + ".enabled", !active);
                    if (!saveFilterFile(module)) {
                        yaml.set(path + ".enabled", active);
                        plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-save-failed"));
                        return;
                    }
                    plugin.messageService().send(player, MessageRequest.prefixed("filter-gui-rule-toggled")
                            .with(MessageRequest.Argument.untrustedText("rule", id))
                            .with(MessageRequest.Argument.trustedMarkup("state",
                                    plugin.settings().raw(player, !active ? "state-on" : "state-off"))));
                    openRulesGui(player, module, current);
                });
            }
            if (paths.isEmpty()) g.set(22, Items.of(Material.PAPER,
                    Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-empty")), List.of()), null);
            g.set(45, Items.of(Material.ARROW, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-back")), List.of()),
                    click -> openAdminGui(player));
            g.set(47, Items.of(Material.ARROW, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-prev")), List.of()),
                    click -> openRulesGui(player, module, current - 1));
            g.set(49, Items.of(Material.PAPER, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-page"),
                    Placeholder.unparsed("page", String.valueOf(current + 1)), Placeholder.unparsed("pages", String.valueOf(pages))), List.of()), null);
            g.set(53, Items.of(Material.ARROW, Text.MM.deserialize(plugin.settings().raw(player, "filter-gui-next")), List.of()),
                    click -> openRulesGui(player, module, current + 1));
        }).background(Material.BLACK_STAINED_GLASS_PANE).border(Material.PURPLE_STAINED_GLASS_PANE)
                .openSound("ui.button.click 0.7 1.0");
        gui.open();
    }

    // ------------------------------------------------------------ comandos de staff

    /** /sourcechat filter list | toggle &lt;mod&gt; | reload | log [jugador] | points &lt;jugador&gt; | clear &lt;jugador&gt; | test &lt;texto&gt; */
    void command(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        String sub = a.length == 0 ? "list" : a[0].toLowerCase(Locale.ROOT);
        String perm = "sourcechat.filter." + switch (sub) {
            case "log", "points", "clear", "test", "toggle", "reload", "stats" -> sub;
            default -> "list";
        };
        if (!s.hasPermission(perm) && !s.hasPermission("sourcechat.admin")) {
            plugin.messageService().send(s, MessageRequest.prefixed("no-permission"));
            return;
        }
        switch (sub) {
            case "toggle" -> {
                if (a.length < 2 || !MODULES.contains(a[1].toLowerCase(Locale.ROOT))) {
                    plugin.messageService().send(s, MessageRequest.of("filter-usage"));
                    return;
                }
                String m = a[1].toLowerCase(Locale.ROOT);
                YamlConfiguration y = ymls.get(m);
                boolean previous = y.getBoolean("enabled", true);
                boolean now = !previous;
                y.set("enabled", now);
                if (!saveFilterFile(m)) {
                    y.set("enabled", previous);
                    plugin.messageService().send(s, MessageRequest.prefixed("filter-gui-save-failed"));
                    return;
                }
                plugin.messageService().send(s, MessageRequest.prefixed("filter-toggled")
                        .with(MessageRequest.Argument.untrustedText("module", m))
                        .with(MessageRequest.Argument.trustedMarkup("state", st.raw(s, now ? "state-on" : "state-off"))));
            }
            case "reload" -> {
                load();
                plugin.messageService().send(s, MessageRequest.prefixed("filter-reloaded"));
            }
            case "stats" -> sendLexiconStats(s);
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
                    plugin.messageService().send(s, MessageRequest.prefixed("filter-history-empty"));
                    return;
                }
                plugin.messageService().send(s, MessageRequest.of("filter-log-header")
                        .with(MessageRequest.Argument.untrustedText("count", String.valueOf(list.size()))));
                for (int i = Math.max(0, list.size() - 10); i < list.size(); i++) {
                    Inf n = list.get(i);
                    MessageRequest line = MessageRequest.of("filter-log-line")
                            .with(MessageRequest.Argument.untrustedText("time", String.format(Locale.ROOT, "%tF %<tR", n.time())))
                            .with(MessageRequest.Argument.untrustedText("player", n.player()))
                            .with(MessageRequest.Argument.untrustedText("module", n.module()))
                            .with(MessageRequest.Argument.untrustedText("rule", n.rule()))
                            .with(MessageRequest.Argument.untrustedText("action", n.action()))
                            .with(MessageRequest.Argument.untrustedText("content", n.content()));
                    plugin.messageService().send(s, line);
                }
            }
            case "points" -> {
                var t = a.length > 1 ? plugin.profiles().target(a[1]) : null;
                if (t == null) {
                    plugin.messageService().send(s, MessageRequest.prefixed("player-not-found"));
                    return;
                }
                PState ps = points.get(t.id());
                double v = ps == null ? 0 : current(ps, System.currentTimeMillis());
                plugin.messageService().send(s, MessageRequest.prefixed("filter-points")
                        .with(MessageRequest.Argument.untrustedText("player", t.name()))
                        .with(MessageRequest.Argument.untrustedText("points", String.format(Locale.ROOT, "%.1f", v))));
            }
            case "clear" -> {
                var t = a.length > 1 ? plugin.profiles().target(a[1]) : null;
                if (t == null) {
                    plugin.messageService().send(s, MessageRequest.prefixed("player-not-found"));
                    return;
                }
                clearPlayerRecords(t.id(), points, history, recent);
                recountHistoryEntries();
                queueHistorySave();
                plugin.messageService().send(s, MessageRequest.prefixed("filter-cleared")
                        .with(MessageRequest.Argument.untrustedText("player", t.name())));
            }
            case "test" -> {
                if (!(s instanceof Player p) || a.length < 2) {
                    plugin.messageService().send(s, MessageRequest.of("filter-usage"));
                    return;
                }
                String text = String.join(" ", java.util.Arrays.copyOfRange(a, 1, a.length));
                for (String line : test(p, text)) s.sendMessage(Component.text("  " + line, net.kyori.adventure.text.format.NamedTextColor.GRAY));
            }
            default -> {
                plugin.messageService().send(s, MessageRequest.of("filter-usage"));
                for (String m : MODULES) {
                    plugin.messageService().send(s, MessageRequest.prefixed("module-line")
                            .with(MessageRequest.Argument.untrustedText("module", m))
                            .with(MessageRequest.Argument.trustedMarkup("state",
                                    st.raw(s, enabled(m) ? "state-on" : "state-off"))));
                }
            }
        }
    }

    List<String> tab(CommandSender s, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) out.addAll(List.of("gui", "list", "stats", "toggle", "reload", "log", "points", "clear", "test"));
        else if (a.length == 2 && a[0].equalsIgnoreCase("toggle")) out.addAll(MODULES);
        else if (a.length == 2 && List.of("log", "points", "clear").contains(a[0].toLowerCase(Locale.ROOT))) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        }
        return out;
    }
}