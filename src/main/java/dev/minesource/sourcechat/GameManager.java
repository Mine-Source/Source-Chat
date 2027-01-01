package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import org.bukkit.scheduler.BukkitTask;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Duration;
import java.time.DayOfWeek;
import java.time.temporal.TemporalAdjusters;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Minijuegos de chat: matemáticas, ordenar letras, escribir primero, trivia, al revés, letra faltante,
 * ítems de Minecraft, números romanos, binario, vocales, adivinar el número y ordenar números.
 * Recompensas: monedas y/o comandos. Ranking de victorias con /chatgame top.
 */
final class GameManager {

    static final List<String> KINDS = List.of("math", "unscramble", "type", "trivia", "reverse", "missing",
            "item", "roman", "binary", "vowels", "guess", "sort", "algebra", "reaction", "clue", "shopping", "click",
            "hover", "action");

    static final List<String> DIFFS = List.of("easy", "normal", "hard");

    /** Una partida en curso. answers = respuestas válidas (ya normalizadas); answer = la que se muestra. */
    private static final class Game {
        final String kind;
        final String question;
        final String answer;
        final Set<String> answers;
        final long startedAt;
        final String diff;
        final String token;
        long openAt;
        int target;
        String action = "";
        final Map<UUID, Integer> progress = new ConcurrentHashMap<>();

        Game(String kind, String question, String answer, long startedAt, String diff) {
            this(kind, question, answer, Set.of(answer), startedAt, diff);
        }

        Game(String kind, String question, String answer, Set<String> answers, long startedAt, String diff) {
            this.kind = kind;
            this.question = question;
            this.answer = answer;
            this.answers = answers;
            this.startedAt = startedAt;
            this.diff = diff;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) sb.append(CODE_CHARS.charAt(ThreadLocalRandom.current().nextInt(CODE_CHARS.length())));
            this.token = sb.toString();
            this.openAt = startedAt;
        }

        String kind() { return kind; }
        String question() { return question; }
        String answer() { return answer; }
        long startedAt() { return startedAt; }
        String diff() { return diff; }
    }

    private final Map<UUID, String> voted = new ConcurrentHashMap<>();
    private volatile List<String> voteOptions = List.of();
    private BukkitTask voteTask;
    private Listener actionListener;
    private PartyGames party;
    private final Map<String, List<String>> lists = new HashMap<>();
    private final Map<String, List<Map<?, ?>>> maps = new HashMap<>();
    private static final String[] DATA_FILES = {"games", "words", "trivia", "riddles", "shopping", "phrases"};

    /** Progreso de un desafío (diario o semanal). */
    record Chal(int progress, int target, long coins, boolean claimed) {
    }

    private final Map<UUID, String> hubKind = new ConcurrentHashMap<>();
    private final Map<UUID, String> hubDiff = new ConcurrentHashMap<>();
    private final Map<UUID, Long> hubCooldown = new ConcurrentHashMap<>();
    private volatile double globalBoost = 1.0;
    private volatile long globalBoostUntil;

    private static final String CODE_CHARS = "abcdefghjkmnpqrstuvwxyz23456789";
    private static final String VOWELS = "aeiouáéíóúü";

    private final SourceChat plugin;
    private volatile GameCfg gc;
    private BukkitTask timer;
    private BukkitTask timeout;
    private volatile Game current;
    private List<String> materialWords;

    GameManager(SourceChat plugin) {
        this.plugin = plugin;
    }

    /** Carga chatgames/*.yml (se crean solo si falta la carpeta; nunca se pisan). */
    void loadData() {
        File dir = new File(plugin.getDataFolder(), "chatgames");
        if (!dir.exists() && !dir.mkdirs()) {
            plugin.getLogger().warning("No se pudo crear la carpeta chatgames/");
        }
        // Copia los archivos que falten también en instalaciones existentes, sin sobrescribir personalizaciones.
        for (String d : DATA_FILES) {
            File target = new File(dir, d + ".yml");
            if (!target.exists() && plugin.getResource("chatgames/" + d + ".yml") != null) {
                plugin.saveResource("chatgames/" + d + ".yml", false);
            }
        }
        lists.clear();
        maps.clear();
        for (String d : new String[]{"words", "shopping", "phrases"}) {
            File f = new File(dir, d + ".yml");
            if (!f.exists()) continue;
            YamlConfiguration y = Cfg.load(plugin, "chatgames/" + d + ".yml");
            lists.put(d, y.getStringList(d.equals("shopping") ? "items" : d.equals("phrases") ? "phrases" : "words"));
        }
        for (String d : new String[]{"trivia", "riddles"}) {
            File f = new File(dir, d + ".yml");
            if (!f.exists()) continue;
            YamlConfiguration y = Cfg.load(plugin, "chatgames/" + d + ".yml");
            maps.put(d, y.getMapList(d));
        }
    }

    private List<String> list(String name, String cfgPath) {
        List<String> out = new ArrayList<>(lists.getOrDefault(name, List.of()));
        if (cfgPath != null) out.addAll(plugin.getConfig().getStringList(cfgPath));
        return out;
    }

    private List<Map<?, ?>> maps(String name, String cfgPath) {
        List<Map<?, ?>> out = new ArrayList<>(maps.getOrDefault(name, List.of()));
        if (cfgPath != null) out.addAll(plugin.getConfig().getMapList(cfgPath));
        return out;
    }

    GameCfg gc() {
        return gc;
    }

    void start() {
        loadData();   // primero: crea la carpeta chatgames/ con todos sus archivos si todavía no existe
        gc = new GameCfg(plugin);
        party = new PartyGames(plugin, this);
        if (actionListener == null) {
            actionListener = new ActionListener();
            Bukkit.getPluginManager().registerEvents(actionListener, plugin);
        }
        long ticks = Math.max(30, gc.getLong("interval-seconds", 300)) * 20L;
        timer = Bukkit.getScheduler().runTaskTimer(plugin, this::auto, ticks, ticks);
    }

    void stop() {
        if (party != null) party.stop();
        party = null;
        if (actionListener != null) HandlerList.unregisterAll(actionListener);
        actionListener = null;
        if (voteTask != null) voteTask.cancel();
        voteTask = null;
        voteOptions = List.of();
        voted.clear();
        if (timer != null) timer.cancel();
        if (timeout != null) timeout.cancel();
        timer = null;
        timeout = null;
        current = null;
        hubKind.clear();
        hubDiff.clear();
        hubCooldown.clear();
    }

    void forget(UUID id) {
        if (party != null) party.quit(id);
        hubKind.remove(id);
        hubDiff.remove(id);
        hubCooldown.remove(id);
    }

    boolean active() {
        return current != null;
    }

    boolean voting() {
        return !voteOptions.isEmpty();
    }

    private static String norm(String s) {
        return s.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    /** Lectura rápida desde el hilo del chat: ¿este mensaje puede ser un intento? */
    boolean interested(String text) {
        Game g = current;
        if (g == null) return false;
        if (g.kind().equals("click") || g.kind().equals("action") || System.currentTimeMillis() < g.openAt) return false;
        String t = norm(text);
        return g.answers.contains(t) || (g.kind().equals("guess") && t.matches("\\d{1,3}"));
    }

    /** Procesa un intento. Hilo principal. */
    void attempt(Player p, String text) {
        Game g = current;
        if (g == null || System.currentTimeMillis() < g.openAt) return;
        String t = norm(text);
        if (g.answers.contains(t)) {
            win(p, g);
        } else if (g.kind().equals("guess") && t.matches("\\d{1,3}")) {
            int n = Integer.parseInt(t);
            int target = Integer.parseInt(g.answer());
            p.sendMessage(plugin.messages().msg(p, n < target ? "game-higher" : "game-lower"));
        }
    }

    boolean startGame(boolean force) {
        return startGame(force, null, null);
    }

    /** Inicia un juego (kind null = aleatorio, diff null = el predeterminado). Con force=true ignora el mínimo de jugadores. */
    boolean startGame(boolean force, String kind, String diff) {
        if (current != null || (party != null && party.active()) || !voteOptions.isEmpty()) return false;
        if (!force && Bukkit.getOnlinePlayers().size() < gc.getInt("min-players", 2)) return false;

        String chosen = kind;
        if (chosen == null) chosen = pickKind(enabledKinds());
        if (chosen == null) return false;
        String d = diff != null && DIFFS.contains(diff) ? diff : defaultDiff();
        Game g = build(chosen, d);
        if (g == null) return false;
        current = g;

        int own = gc.getInt("kinds." + chosen + ".answer-seconds", 0);
        int seconds = own > 0 ? Math.max(5, own) : secondsFor(d);
        Settings s = plugin.settings();
        announce(g, seconds);
        long delay = seconds * 20L + Math.max(0, (g.openAt - g.startedAt) / 50);
        timeout = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (current == g) {
                current = null;
                Bukkit.broadcast(plugin.messages().msg("game-expired", Placeholder.unparsed("answer", g.answer())));
            }
        }, delay);
        return true;
    }

    /** Anuncio del juego según su tipo (chat normal, botón, pista con hover, fase de memorización o acción). */
    private void announce(Game g, int seconds) {
        Settings s = plugin.settings();
        for (Player p : Bukkit.getOnlinePlayers()) {
            var title = Placeholder.parsed("title", s.raw(p, "game-title-" + g.kind()) + " <dark_gray>· " + s.raw(p, "difficulty-" + g.diff()));
            var secs = Placeholder.unparsed("seconds", String.valueOf(seconds));
            switch (g.kind()) {
                case "click" -> p.sendMessage(plugin.messages().fmt(p, "game-announce-click", title, secs,
                        Placeholder.component("button", Component.text(s.raw(p, "game-click-button"))
                                .clickEvent(ClickEvent.runCommand("/chatgame click " + g.token))
                                .hoverEvent(HoverEvent.showText(Component.text(s.raw(p, "game-click-hover")))))));
                case "hover" -> p.sendMessage(plugin.messages().fmt(p, "game-announce-hover", title, secs,
                        Placeholder.component("hint", Component.text("[?]")
                                .hoverEvent(HoverEvent.showText(Component.text(g.answer()))))));
                case "shopping" -> p.sendMessage(plugin.messages().fmt(p, "game-announce-memorize", title,
                        Placeholder.unparsed("items", g.question()),
                        Placeholder.unparsed("seconds", String.valueOf(Math.max(1, (g.openAt - g.startedAt) / 1000)))));
                case "action" -> p.sendMessage(plugin.messages().fmt(p, "game-announce-action", title, secs,
                        Placeholder.parsed("action", s.raw(p, "game-action-" + g.action)),
                        Placeholder.unparsed("amount", String.valueOf(g.target))));
                default -> p.sendMessage(plugin.messages().fmt(p, "game-announce", title, Placeholder.unparsed("question", g.question()), secs));
            }
            plugin.sounds().play(p, "game-start");
        }
        if (g.kind().equals("shopping")) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (current != g) return;
                Component blank = Component.text("\n".repeat(30));
                for (Player p : Bukkit.getOnlinePlayers()) {
                    p.sendMessage(blank);
                    p.sendMessage(plugin.messages().fmt(p, "game-announce-recall", Placeholder.unparsed("n", String.valueOf(g.target))));
                }
            }, Math.max(1, (g.openAt - g.startedAt) / 50));
        }
    }

    // ------------------------------------------------------------ votación y rotación automática

    /** Cada intervalo: con votación activa se proponen 3 juegos; si no, se elige uno al azar. */
    private void auto() {
        if (gc.getBoolean("vote.enabled", true) && Bukkit.getOnlinePlayers().size() >= gc.getInt("min-players", 2)) {
            startVote();
        } else {
            startGame(false);
        }
    }

    boolean kindOn(String k) {
        return gc.getBoolean("kinds." + k + ".enabled", true);
    }

    /** Juegos activados en games.yml (kinds.<juego>.enabled). */
    List<String> enabledKinds() {
        List<String> out = new ArrayList<>();
        for (String k : KINDS) if (kindOn(k)) out.add(k);
        return out;
    }

    private int weight(String k) {
        return Math.max(0, Math.min(1000, gc.getInt("kinds." + k + ".weight", 10)));
    }

    /** Elige un juego al azar según su "weight" (peso 0 = nunca sale solo). null si no hay ninguno posible. */
    private String pickKind(List<String> pool) {
        int total = 0;
        for (String k : pool) total += weight(k);
        if (total <= 0) return null;
        int r = ThreadLocalRandom.current().nextInt(total);
        for (String k : pool) {
            r -= weight(k);
            if (r < 0) return k;
        }
        return null;
    }

    boolean startVote() {
        if (current != null || !voteOptions.isEmpty() || (party != null && party.active())) return false;
        List<String> pool = new ArrayList<>();
        for (String k : enabledKinds()) if (weight(k) > 0) pool.add(k);
        if (pool.isEmpty()) return false;
        List<String> picked = new ArrayList<>();
        while (picked.size() < 3 && !pool.isEmpty()) {
            String k = pickKind(pool);
            if (k == null) break;
            picked.add(k);
            pool.remove(k);
        }
        if (picked.isEmpty()) return false;
        voteOptions = List.copyOf(picked);
        voted.clear();
        int secs = Math.max(5, gc.getInt("vote.seconds", 15));
        Settings s = plugin.settings();
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(plugin.messages().fmt(p, "vote-header", Placeholder.unparsed("seconds", String.valueOf(secs))));
            for (int i = 0; i < voteOptions.size(); i++) {
                p.sendMessage(plugin.messages().fmt(p, "vote-option", Placeholder.parsed("n", String.valueOf(i + 1)),
                        Placeholder.parsed("game", s.raw(p, "game-title-" + voteOptions.get(i)))));
            }
        }
        voteTask = Bukkit.getScheduler().runTaskLater(plugin, this::endVote, secs * 20L);
        return true;
    }

    private void endVote() {
        List<String> opts = voteOptions;
        voteOptions = List.of();
        voteTask = null;
        if (opts.isEmpty()) return;
        Map<String, Integer> count = new HashMap<>();
        for (String k : voted.values()) count.merge(k, 1, Integer::sum);
        voted.clear();
        String best = null;
        int top = -1;
        List<String> shuffled = new ArrayList<>(opts);
        Collections.shuffle(shuffled);
        for (String k : shuffled) {
            int c = count.getOrDefault(k, 0);
            if (c > top) {
                top = c;
                best = k;
            }
        }
        if (!startGame(false, best, null)) startGame(false);
    }

    /** /chatgame vote <n>. Un voto por jugador (puede cambiarlo). */
    private void vote(Player p, String arg) {
        Settings st = plugin.settings();
        List<String> opts = voteOptions;
        if (opts.isEmpty()) {
            p.sendMessage(plugin.messages().msg(p, "vote-none"));
            return;
        }
        int n;
        try {
            n = Integer.parseInt(arg);
        } catch (NumberFormatException ex) {
            n = 0;
        }
        if (n < 1 || n > opts.size()) {
            p.sendMessage(plugin.messages().msg(p, "vote-none"));
            return;
        }
        voted.put(p.getUniqueId(), opts.get(n - 1));
        p.sendMessage(plugin.messages().msg(p, "vote-cast", Placeholder.parsed("game", st.raw(p, "game-title-" + opts.get(n - 1)))));
    }

    /** /chatgame click <token>: el primero que pulsa el botón gana. */
    private void click(Player p, String token) {
        Game g = current;
        if (g == null || !g.kind().equals("click") || !g.token.equals(token)) {
            p.sendMessage(plugin.messages().msg(p, "game-none"));
            return;
        }
        win(p, g);
    }

    /** Progreso de las pruebas de acción: romper, colocar, matar o agacharse. */
    private final class ActionListener implements Listener {
        private void tick(Player p, String what) {
            Game g = current;
            if (g == null || !g.kind().equals("action") || !g.action.equals(what)) return;
            int n = g.progress.merge(p.getUniqueId(), 1, Integer::sum);
            if (n >= g.target) Bukkit.getScheduler().runTask(plugin, () -> win(p, g));
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onBreak(BlockBreakEvent e) {
            tick(e.getPlayer(), "break");
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onPlace(BlockPlaceEvent e) {
            tick(e.getPlayer(), "place");
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onKill(EntityDeathEvent e) {
            Player k = e.getEntity().getKiller();
            if (k != null) tick(k, "kill");
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onSneak(PlayerToggleSneakEvent e) {
            if (e.isSneaking()) tick(e.getPlayer(), "sneak");
        }
    }

    boolean stopGame() {
        if (current == null) return false;
        current = null;
        if (timeout != null) timeout.cancel();
        return true;
    }

    private void win(Player p, Game g) {
        if (current != g) return;
        current = null;
        if (timeout != null) timeout.cancel();

        Profile pr = plugin.profiles().of(p);
        long now = System.currentTimeMillis();
        long window = Math.max(1, gc.getLong("streak.window-minutes", 30)) * 60_000L;
        pr.streak = pr.lastWin > 0 && now - pr.lastWin <= window ? pr.streak + 1 : 1;
        pr.lastWin = now;
        pr.bestStreak = Math.max(pr.bestStreak, pr.streak);
        pr.wins++;
        pr.points += 1 + DIFFS.indexOf(g.diff());


        double bonusPer = Math.max(0, gc.getDouble("streak.bonus-per-win", 0.10));
        double bonusMax = Math.max(0, gc.getDouble("streak.max-bonus", 1.0));
        double streakMult = 1 + Math.min(bonusMax, (pr.streak - 1) * bonusPer);
        double boost = boosterMult(pr);
        double mult = diffMult(g.diff()) * streakMult * boost;

        double secs = (now - g.startedAt()) / 1000.0;
        boolean quick = g.kind().equals("click") || g.kind().equals("action");
        Bukkit.broadcast(plugin.messages().msg(quick ? "game-win-quick" : "game-win",
                Placeholder.unparsed("player", p.getName()),
                Placeholder.unparsed("answer", g.answer()),
                Placeholder.unparsed("time", String.format(Locale.ROOT, "%.2f", secs))));

        plugin.sounds().playAsync(p, "game-win");
        long own = gc.getLong("kinds." + g.kind() + ".coins", -1);
        long base = own >= 0 ? own : gc.getLong("rewards.coins", 0);
        mult *= Math.max(0, gc.getDouble("kinds." + g.kind() + ".reward-multiplier", 1.0));
        long coins = Math.round(base * mult);
        if (coins > 0 && dispatchPayout(p, coins, "chatgame:" + g.kind())) {
            p.sendMessage(plugin.messages().msg(p, "game-reward", Placeholder.unparsed("coins", plugin.eco().fmt(coins))));
            p.sendMessage(plugin.messages().fmt(p, "game-reward-detail",
                    Placeholder.unparsed("mult", String.format(Locale.ROOT, "%.2f", mult)),
                    Placeholder.unparsed("streak", String.valueOf(pr.streak)),
                    Placeholder.unparsed("points", String.valueOf(pr.points))));
        }
        runRewards(p, gc.getStringList("rewards.commands"), coins, g.kind(), g.diff());
        runRewards(p, gc.getStringList("kinds." + g.kind() + ".commands"), coins, g.kind(), g.diff());
        runRewards(p, gc.getStringList("rewards.by-difficulty." + g.diff() + ".commands"), coins, g.kind(), g.diff());
        runRewards(p, gc.getStringList("rewards.milestones." + pr.wins), coins, g.kind(), g.diff());
        recordChallengeWin(p);
        plugin.profiles().touch();
    }

    /**
     * Entrega una recompensa mediante un comando de consola configurable.
     * Placeholders: %player%, %amount%, %reason%. No consulta ni modifica Vault ni el monedero interno.
     */
    boolean dispatchPayout(Player p, long amount, String reason) {
        if (amount <= 0) return true;
        String template = gc.getString("rewards.payout-command", "eco give %player% %amount% coins");
        if (template == null || template.isBlank()) {
            plugin.getLogger().warning("No se entregó una recompensa de " + amount + " a " + p.getName()
                    + ": rewards.payout-command está vacío.");
            return false;
        }
        return dispatchRewardCommand(p, template, amount, reason, "payout", "none");
    }

    /**
     * Ejecuta un comando de recompensa desde consola.
     * Placeholders: %player%, %amount%, %reason%, %game%, %difficulty%, %wins%, %points%.
     */
    private boolean dispatchRewardCommand(Player p, String template, long amount, String reason,
                                          String game, String difficulty) {
        if (!validRewardCommandTemplate(template)) {
            plugin.getLogger().warning("Se omitió un comando de recompensa vacío, multilínea o fuera del límite seguro de 512 caracteres.");
            return false;
        }
        Profile profile = plugin.profiles().of(p);
        String command = template
                .replace("%player%", p.getName())
                .replace("%amount%", String.valueOf(Math.max(0, amount)))
                .replace("%reason%", reason == null ? "game" : reason)
                .replace("%game%", game == null ? "none" : game)
                .replace("%difficulty%", difficulty == null ? "none" : difficulty)
                .replace("%wins%", String.valueOf(profile.wins))
                .replace("%points%", String.valueOf(profile.points));
        String normalized = command.strip();
        if (normalized.startsWith("/")) normalized = normalized.substring(1).stripLeading();
        if (!validRewardCommandTemplate(normalized)) {
            plugin.getLogger().warning("El comando de recompensa se rechazó después de sustituir sus parámetros.");
            return false;
        }
        boolean accepted = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), normalized);
        if (!accepted) {
            // Do not echo configured command arguments: admins may have embedded provider tokens in mistakes.
            plugin.getLogger().warning("El servidor no reconoció el comando de recompensa configurado para " + game + ".");
        }
        return accepted;
    }

    static boolean validRewardCommandTemplate(String template) {
        if (template == null || template.isBlank() || template.length() > 512) return false;
        for (int i = 0; i < template.length(); i++) {
            if (Character.isISOControl(template.charAt(i))) return false;
        }
        return true;
    }

    /** Comandos adicionales. No sustituyen el pago monetario configurado en rewards.payout-command. */
    private void runRewards(Player p, List<String> cmds, long amount, String game, String difficulty) {
        runRewards(p, cmds, amount, "chatgame:" + game, game, difficulty);
    }

    private void runRewards(Player p, List<String> cmds, long amount, String reason, String game, String difficulty) {
        if (cmds == null) return;
        for (String cmd : cmds.stream().limit(25).toList()) {
            if (!validRewardCommandTemplate(cmd)) continue;
            dispatchRewardCommand(p, cmd, amount, reason, game, difficulty);
        }
    }

    /** Pago de juegos sociales de grupo: usa el comando universal y conserva los puntos internos de SourceChat. */
    private boolean reward(Player p, long amount, int points, String reason) {
        boolean paid = amount <= 0 || dispatchPayout(p, amount, reason);
        if (paid && points > 0) {
            Profile pr = plugin.profiles().of(p);
            pr.points += points;
            plugin.profiles().touch();
        }
        return paid;
    }

    /**
     * Registra una victoria en los minijuegos del chat y los juegos sociales de grupo.
     * Los juegos de apuesta no llaman a este método para evitar progreso explotable por apuestas repetidas.
     */
    void recordChallengeWin(Player p) {
        Profile pr = plugin.profiles().of(p);
        roll(pr);
        pr.dailyWins++;
        pr.weeklyWins++;
        claim(p, pr, false);
        claim(p, pr, true);
        plugin.profiles().touch();
    }

    /** Pago genérico: recompensa × dificultad × booster. No toca la racha de victorias de chat. */
    long payout(Player p, String diff, long base, int points, String partyKind) {
        Profile pr = plugin.profiles().of(p);
        long coins = Math.round(Math.max(0, base) * diffMult(diff) * boosterMult(pr));
        boolean paid = reward(p, coins, points, "party-game:" + partyKind);
        if (paid) {
            runRewards(p, gc.getStringList("party.commands"), coins, "party-game:" + partyKind, "party", diff);
            runRewards(p, gc.getStringList("party.kinds." + partyKind + ".commands"),
                    coins, "party-game:" + partyKind, "party-" + partyKind, diff);
        }
        return paid ? coins : 0;
    }

    // ------------------------------------------------------------ progresión

    private static String dayKey() {
        return LocalDate.now().toString();
    }

    private static String weekKey() {
        LocalDate d = LocalDate.now();
        return d.get(IsoFields.WEEK_BASED_YEAR) + "-W" + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }

    /** Reinicia los desafíos si cambió el día o la semana. */
    private void roll(Profile pr) {
        String d = dayKey(), w = weekKey();
        boolean changed = false;
        if (!d.equals(pr.dailyKey)) {
            pr.dailyKey = d;
            pr.dailyWins = 0;
            pr.dailyClaimed = false;
            changed = true;
        }
        if (!w.equals(pr.weeklyKey)) {
            pr.weeklyKey = w;
            pr.weeklyWins = 0;
            pr.weeklyClaimed = false;
            changed = true;
        }
        if (changed) plugin.profiles().touch();
    }

    Chal chal(Profile pr, boolean weekly) {
        roll(pr);
        String base = "challenges." + (weekly ? "weekly" : "daily");
        var cfg = gc;
        return new Chal(weekly ? pr.weeklyWins : pr.dailyWins, Math.max(1, cfg.getInt(base + ".wins", weekly ? 15 : 3)),
                Math.max(0, cfg.getLong(base + ".coins", weekly ? 600 : 100)), weekly ? pr.weeklyClaimed : pr.dailyClaimed);
    }

    /** Intenta cobrar un desafío. También permite reintentar desde la GUI si el comando de economía falló. */
    boolean claimChallenge(Player p, boolean weekly) {
        Profile pr = plugin.profiles().of(p);
        Chal c = chal(pr, weekly);
        if (c.claimed() || c.progress() < c.target()) return false;
        String challengeType = weekly ? "weekly" : "daily";
        String reason = "challenge:" + challengeType;
        if (c.coins() > 0 && !dispatchPayout(p, c.coins(), reason)) {
            p.sendMessage(plugin.messages().msg(p, "challenge-payout-failed"));
            return false;
        }
        if (weekly) pr.weeklyClaimed = true;
        else pr.dailyClaimed = true;
        long pts = Math.max(0, gc.getLong("challenges." + challengeType + ".points", 0));
        pr.points += pts;
        // Los comandos adicionales se ejecutan solo después de aceptar el pago principal
        // y de actualizar el progreso, para que %points% refleje el nuevo total.
        runRewards(p, gc.getStringList("challenges." + challengeType + ".commands"),
                c.coins(), reason, "challenge-" + challengeType, "none");
        p.sendMessage(plugin.messages().fmt(p, "challenge-done",
                Placeholder.parsed("challenge", plugin.settings().raw(p, weekly ? "challenge-weekly" : "challenge-daily")),
                Placeholder.unparsed("coins", plugin.eco().fmt(c.coins()))));
        plugin.sounds().play(p, "reward");
        plugin.profiles().touch();
        return true;
    }

    /** Tiempo hasta el próximo reinicio usando la zona horaria del servidor. */
    long challengeResetMillis(boolean weekly) {
        LocalDateTime now = LocalDateTime.now();
        LocalDate reset = weekly
                ? now.toLocalDate().with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                : now.toLocalDate().plusDays(1);
        return Math.max(0, Duration.between(now, reset.atStartOfDay()).toMillis());
    }

    private void claim(Player p, Profile pr, boolean weekly) {
        claimChallenge(p, weekly);
    }

    double boosterMult(Profile pr) {
        long now = System.currentTimeMillis();
        double a = pr.boosterUntil > now ? pr.boosterMult : 1.0;
        double b = globalBoostUntil > now ? globalBoost : 1.0;
        return Math.max(a, b);
    }

    long boosterLeft(Profile pr) {
        long now = System.currentTimeMillis();
        return Math.max(Math.max(0, pr.boosterUntil - now), Math.max(0, globalBoostUntil - now));
    }

    static String dur(long ms) {
        long s = ms / 1000;
        if (s >= 86_400) return (s / 86_400) + "d " + ((s % 86_400) / 3600) + "h";
        if (s >= 3600) return (s / 3600) + "h " + ((s % 3600) / 60) + "m";
        if (s >= 60) return (s / 60) + "m " + (s % 60) + "s";
        return s + "s";
    }

    List<String> difficulties() {
        return DIFFS;
    }

    String defaultDiff() {
        String d = gc.getString("default-difficulty", "normal").toLowerCase(Locale.ROOT);
        return DIFFS.contains(d) ? d : "normal";
    }

    double diffMult(String d) {
        return Math.max(0.1, Math.min(20, gc.getDouble("difficulties." + d + ".reward-multiplier",
                switch (d) {
                    case "easy" -> 1.0;
                    case "hard" -> 2.5;
                    default -> 1.5;
                })));
    }

    int secondsFor(String d) {
        return Math.max(5, gc.getInt("difficulties." + d + ".answer-seconds",
                switch (d) {
                    case "easy" -> 40;
                    case "hard" -> 20;
                    default -> gc.getInt("answer-seconds", 30);
                }));
    }

    long rewardFor(String d) {
        return Math.round(gc.getLong("rewards.coins", 0) * diffMult(d));
    }

    // ------------------------------------------------------------ Games Hub

    String hubKind(Player p) {
        return hubKind.getOrDefault(p.getUniqueId(), "random");
    }

    String hubDiff(Player p) {
        return hubDiff.getOrDefault(p.getUniqueId(), defaultDiff());
    }

    void cycleKind(Player p, int dir) {
        List<String> all = new ArrayList<>();
        all.add("random");
        all.addAll(enabledKinds());
        int i = all.indexOf(hubKind(p));
        hubKind.put(p.getUniqueId(), all.get(Math.floorMod(i + dir, all.size())));
    }

    void cycleDiff(Player p, int dir) {
        int i = DIFFS.indexOf(hubDiff(p));
        hubDiff.put(p.getUniqueId(), DIFFS.get(Math.floorMod(i + dir, DIFFS.size())));
    }

    /** Inicia una partida desde el hub. Valida permiso y enfriamiento aquí (no solo ocultando el botón). Devuelve el error o null. */
    net.kyori.adventure.text.Component hubStart(Player p) {
        Settings st = plugin.settings();
        if (!p.hasPermission("sourcechat.games.start") && !p.hasPermission("sourcechat.admin")) return plugin.messages().msg(p, "no-permission");
        long now = System.currentTimeMillis();
        if (!p.hasPermission("sourcechat.admin")) {
            long wait = Math.max(0, gc.getLong("hub-cooldown-seconds", 120)) * 1000L;
            Long last = hubCooldown.get(p.getUniqueId());
            if (last != null && now - last < wait) {
                return plugin.messages().msg(p, "game-hub-cooldown", Placeholder.unparsed("seconds", String.valueOf((wait - (now - last)) / 1000 + 1)));
            }
        }
        String kind = hubKind(p).equals("random") ? null : hubKind(p);
        if (kind != null && !kindOn(kind)) return plugin.messages().msg(p, "game-kind-disabled");
        if (!startGame(true, kind, hubDiff(p))) return plugin.messages().msg(p, "game-already");
        hubCooldown.put(p.getUniqueId(), now);
        return null;
    }

    List<String[]> topList(int n) {
        List<Profile> list = new ArrayList<>();
        for (Profile p : plugin.profiles().all()) if (p.wins > 0 && p.name != null) list.add(p);
        list.sort(Comparator.comparingInt((Profile p) -> p.wins).reversed());
        List<String[]> out = new ArrayList<>();
        for (int i = 0; i < Math.min(n, list.size()); i++) out.add(new String[]{list.get(i).name, String.valueOf(list.get(i).wins)});
        return out;
    }

    // ------------------------------------------------------------ generación

    private static String scramble(String w) {
        if (w.length() < 3) return w;
        String out = w;
        for (int i = 0; i < 6 && out.equals(w); i++) {
            List<Character> chars = new ArrayList<>();
            for (char c : w.toCharArray()) chars.add(c);
            Collections.shuffle(chars);
            StringBuilder sb = new StringBuilder();
            chars.forEach(sb::append);
            out = sb.toString();
        }
        return out;
    }

    private static String roman(int n) {
        int[] v = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] r = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length; i++) {
            while (n >= v[i]) {
                sb.append(r[i]);
                n -= v[i];
            }
        }
        return sb.toString();
    }

    private String word(String diff) {
        List<String> words = list("words", "games.words");
        if (words.isEmpty()) return null;
        List<String> pool = new ArrayList<>();
        for (String w : words) {
            int n = w.trim().length();
            if (diff.equals("easy") ? n <= 7 : diff.equals("hard") ? n >= 8 : true) pool.add(w.trim());
        }
        if (pool.isEmpty()) pool = words;
        return pool.get(ThreadLocalRandom.current().nextInt(pool.size())).trim();
    }

    private String materialWord() {
        if (materialWords == null) {
            List<String> l = new ArrayList<>();
            for (Material m : Material.values()) {
                String n = m.name();
                if (m.isItem() && !n.startsWith("LEGACY") && !n.contains("_") && n.length() >= 5 && n.length() <= 10) {
                    l.add(n.toLowerCase(Locale.ROOT));
                }
            }
            materialWords = l;
        }
        return materialWords.isEmpty() ? null : materialWords.get(ThreadLocalRandom.current().nextInt(materialWords.size()));
    }

    /** Ajuste de un juego por dificultad: kinds.<juego>.<dificultad>.<clave>, luego kinds.<juego>.<clave>, luego el de fábrica. */
    private int gi(String kind, String diff, String key, int def) {
        String a = "kinds." + kind + "." + diff + "." + key;
        return gc.has(a) ? gc.getInt(a, def) : gc.getInt("kinds." + kind + "." + key, def);
    }

    private static int lim(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private Game build(String kind, String diff) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        long now = System.currentTimeMillis();
        int lv = Math.max(0, DIFFS.indexOf(diff));
        switch (kind) {
            case "math" -> {
                int aMin = lim(gi(kind, diff, "a-min", lv == 2 ? 10 : 2), 0, 9999), aMax = lim(gi(kind, diff, "a-max", lv == 0 ? 14 : lv == 1 ? 29 : 99), 0, 9999);
                int bMin = lim(gi(kind, diff, "b-min", lv == 2 ? 3 : 2), 0, 9999), bMax = lim(gi(kind, diff, "b-max", lv == 0 ? 5 : lv == 1 ? 11 : 19), 0, 9999);
                int a = r.nextInt(Math.min(aMin, aMax), Math.max(aMin, aMax) + 1);
                int b = r.nextInt(Math.min(bMin, bMax), Math.max(bMin, bMax) + 1);
                List<String> ops = new ArrayList<>();
                List<String> cfgOps = gc.has("kinds.math." + diff + ".operations") ? gc.getStringList("kinds.math." + diff + ".operations")
                        : gc.getStringList("kinds.math.operations");
                for (String o : cfgOps) {
                    String k = o.trim().toLowerCase(Locale.ROOT);
                    if (k.equals("add") || k.equals("sub") || k.equals("mul")) ops.add(k);
                }
                if (ops.isEmpty()) ops = lv == 0 ? List.of("add", "sub") : List.of("add", "sub", "mul");
                return switch (ops.get(r.nextInt(ops.size()))) {
                    case "add" -> new Game(kind, a + " + " + b + " = ?", String.valueOf(a + b), now, diff);
                    case "sub" -> new Game(kind, (a + b) + " - " + b + " = ?", String.valueOf(a), now, diff);
                    default -> new Game(kind, a + " x " + b + " = ?", String.valueOf(a * b), now, diff);
                };
            }
            case "unscramble" -> {
                String w = word(diff);
                return w == null ? null : new Game(kind, scramble(w), norm(w), now, diff);
            }
            case "type" -> {
                int len = lim(gi(kind, diff, "length", 8), 3, 20);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < len; i++) sb.append(CODE_CHARS.charAt(r.nextInt(CODE_CHARS.length())));
                return new Game(kind, sb.toString(), sb.toString(), now, diff);
            }
            case "trivia" -> {
                return qa(kind, maps("trivia", "games.trivia"), diff, now);
            }
            case "reverse" -> {
                String w = word(diff);
                return w == null ? null : new Game(kind, w, norm(new StringBuilder(w).reverse().toString()), now, diff);
            }
            case "missing" -> {
                String w = word(diff);
                if (w == null || w.length() < 4) return null;
                int i = r.nextInt(1, w.length());
                return new Game(kind, w.substring(0, i) + "_" + w.substring(i + 1), norm(w), now, diff);
            }
            case "item" -> {
                String w = materialWord();
                return w == null ? null : new Game(kind, scramble(w), w, now, diff);
            }
            case "roman" -> {
                int max = lim(gi(kind, diff, "max", lv == 0 ? 29 : lv == 1 ? 99 : 399), 2, 3999);
                int n = r.nextInt(1, max + 1);
                return new Game(kind, roman(n), String.valueOf(n), now, diff);
            }
            case "binary" -> {
                int max = lim(gi(kind, diff, "max", lv == 0 ? 15 : lv == 1 ? 63 : 255), 3, 65535);
                int n = r.nextInt(2, max + 1);
                return new Game(kind, Integer.toBinaryString(n), String.valueOf(n), now, diff);
            }
            case "vowels" -> {
                String w = word(diff);
                if (w == null) return null;
                int count = 0;
                for (char c : w.toLowerCase(Locale.ROOT).toCharArray()) if (VOWELS.indexOf(c) >= 0) count++;
                return new Game(kind, w, String.valueOf(count), now, diff);
            }
            case "guess" -> {
                // El intento se reconoce con hasta 3 cifras, por eso el máximo es 999.
                int max = lim(gi(kind, diff, "max", lv == 0 ? 50 : lv == 1 ? 100 : 500), 5, 999);
                return new Game(kind, "1 - " + max, String.valueOf(r.nextInt(1, max + 1)), now, diff);
            }
            case "sort" -> {
                int count = lim(gi(kind, diff, "count", lv == 0 ? 4 : lv == 1 ? 5 : 7), 3, 9);
                List<Integer> nums = new ArrayList<>(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9));
                Collections.shuffle(nums);
                List<Integer> five = new ArrayList<>(nums.subList(0, count));
                StringBuilder q = new StringBuilder();
                five.forEach(n -> q.append(n).append(' '));
                Collections.sort(five);
                StringBuilder a = new StringBuilder();
                five.forEach(n -> a.append(n).append(' '));
                return new Game(kind, q.toString().trim(), a.toString().trim(), now, diff);
            }
            case "clue" -> {
                return qa(kind, maps("riddles", null), diff, now);
            }
            case "algebra" -> {
                int x = r.nextInt(2, lim(gi(kind, diff, "x-max", lv == 0 ? 9 : lv == 1 ? 19 : 39), 2, 999) + 1);
                int a = r.nextInt(2, lim(gi(kind, diff, "a-max", lv == 0 ? 4 : lv == 1 ? 8 : 14), 2, 99) + 1);
                int b = r.nextInt(1, lim(gi(kind, diff, "b-max", lv == 0 ? 9 : lv == 1 ? 29 : 79), 1, 999) + 1);
                boolean minus = gi(kind, diff, "subtraction", lv > 0 ? 1 : 0) > 0 && r.nextBoolean();
                int rhs = minus ? a * x - b : a * x + b;
                return new Game(kind, a + "x " + (minus ? "- " : "+ ") + b + " = " + rhs + "   →   x = ?", String.valueOf(x), now, diff);
            }
            case "reaction" -> {
                List<String> ph = list("phrases", null);
                String t;
                if (ph.isEmpty()) {
                    int len = lim(gi(kind, diff, "length", 5 + lv * 2), 3, 20);
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < len; i++) sb.append(CODE_CHARS.charAt(r.nextInt(CODE_CHARS.length())));
                    t = sb.toString();
                } else {
                    t = ph.get(r.nextInt(ph.size())).trim();
                }
                return new Game(kind, t, norm(t), now, diff);
            }
            case "shopping" -> {
                List<String> items = list("shopping", null);
                int n = lim(gi(kind, diff, "items", lv == 0 ? 4 : lv == 1 ? 6 : 8), 2, 12);
                int secs = lim(gi(kind, diff, "memorize-seconds", lv == 0 ? 8 : lv == 1 ? 7 : 6), 2, 30);
                if (items.size() < n) return null;
                List<String> pick = new ArrayList<>(items);
                Collections.shuffle(pick);
                pick = new ArrayList<>(pick.subList(0, n));
                int idx = r.nextInt(n);
                Game g = new Game(kind, String.join(", ", pick), norm(pick.get(idx)), now, diff);
                g.openAt = now + secs * 1000L;
                g.target = idx + 1;
                return g;
            }
            case "click" -> {
                return new Game(kind, "click", "click", now, diff);
            }
            case "hover" -> {
                String w = word(diff);
                return w == null ? null : new Game(kind, "hover", norm(w), now, diff);
            }
            case "action" -> {
                List<String> acts = new ArrayList<>();
                for (String a : gc.getStringList("kinds.action.actions")) {
                    String k = a.trim().toLowerCase(Locale.ROOT);
                    if (List.of("break", "place", "kill", "sneak").contains(k) && !acts.contains(k)) acts.add(k);
                }
                if (acts.isEmpty()) acts = List.of("break", "place", "kill", "sneak");
                String act = acts.get(r.nextInt(acts.size()));
                Game g = new Game(kind, "action", "action", now, diff);
                g.action = act;
                int def = switch (act) {
                    case "kill" -> lv == 0 ? 3 : lv == 1 ? 5 : 8;
                    case "sneak" -> lv == 0 ? 6 : lv == 1 ? 10 : 16;
                    default -> lv == 0 ? 8 : lv == 1 ? 15 : 25;
                };
                g.target = lim(gi(kind, diff, act, def), 1, 500);
                return g;
            }
            default -> {
                return null;
            }
        }
    }

    /** Pregunta con varias respuestas válidas separadas por | (trivia y acertijos). */
    private Game qa(String kind, List<Map<?, ?>> list, String diff, long now) {
        if (list.isEmpty()) return null;
        Map<?, ?> m = list.get(ThreadLocalRandom.current().nextInt(list.size()));
        Object q = m.get("q"), a = m.get("a");
        if (q == null || a == null) return null;
        Set<String> ok = new HashSet<>();
        String shown = null;
        for (String part : String.valueOf(a).split("\\|")) {
            String n = norm(part);
            if (n.isEmpty()) continue;
            if (shown == null) shown = n;
            ok.add(n);
        }
        return shown == null ? null : new Game(kind, String.valueOf(q), shown, ok, now, diff);
    }

    // ------------------------------------------------------------ ranking y comandos

    void top(CommandSender s) {
        Settings st = plugin.settings();
        List<Profile> list = new ArrayList<>();
        for (Profile p : plugin.profiles().all()) if (p.wins > 0 && p.name != null) list.add(p);
        list.sort(Comparator.comparingInt((Profile p) -> p.wins).reversed());
        if (list.isEmpty()) {
            s.sendMessage(plugin.messages().msg(s, "game-top-empty"));
            return;
        }
        s.sendMessage(plugin.messages().fmt(s, "game-top-header"));
        for (int i = 0; i < Math.min(10, list.size()); i++) {
            s.sendMessage(plugin.messages().fmt(s, "game-top-line", Placeholder.unparsed("pos", String.valueOf(i + 1)),
                    Placeholder.unparsed("player", list.get(i).name), Placeholder.unparsed("wins", String.valueOf(list.get(i).wins))));
        }
    }

    /** /chatgame start [tipo] | stop | top | stats | types */
    void command(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        String sub = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "top" -> top(s);
            case "stats" -> {
                if (s instanceof Player p) {
                    Profile pr = plugin.profiles().of(p);
                    p.sendMessage(plugin.messages().msg(p, "game-stats", Placeholder.unparsed("wins", String.valueOf(pr.wins)),
                            Placeholder.unparsed("points", String.valueOf(pr.points)),
                            Placeholder.unparsed("streak", String.valueOf(pr.streak)),
                            Placeholder.unparsed("best", String.valueOf(pr.bestStreak))));
                } else {
                    s.sendMessage(plugin.messages().msg(s, "only-players"));
                }
            }
            case "types" -> s.sendMessage(plugin.messages().msg(s, "game-types", Placeholder.unparsed("list", String.join(", ", enabledKinds()))));
            case "start" -> {
                if (!s.hasPermission("sourcechat.admin")) {
                    s.sendMessage(plugin.messages().msg(s, "no-permission"));
                    return;
                }
                String kind = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : null;
                String diff = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : null;
                if (kind != null && kind.equals("random")) kind = null;
                if (diff != null && !DIFFS.contains(diff)) {
                    s.sendMessage(plugin.messages().msg(s, "game-diffs", Placeholder.unparsed("list", String.join(", ", DIFFS))));
                    return;
                }
                if (kind != null && !KINDS.contains(kind)) {
                    s.sendMessage(plugin.messages().msg(s, "game-types", Placeholder.unparsed("list", String.join(", ", KINDS))));
                    return;
                }
                if (kind != null && !kindOn(kind)) {
                    s.sendMessage(plugin.messages().msg(s, "game-kind-disabled"));
                    return;
                }
                s.sendMessage(plugin.messages().msg(s, startGame(true, kind, diff) ? "game-started-admin" : "game-already"));
            }
            case "stop" -> {
                if (!s.hasPermission("sourcechat.admin")) {
                    s.sendMessage(plugin.messages().msg(s, "no-permission"));
                    return;
                }
                s.sendMessage(plugin.messages().msg(s, stopGame() ? "game-stopped" : "game-none"));
            }
            case "booster" -> booster(s, a);
            case "click" -> {
                if (s instanceof Player p && a.length > 1) click(p, a[1]);
            }
            case "vote" -> {
                if (!(s instanceof Player p)) s.sendMessage(plugin.messages().msg(s, "only-players"));
                else if (!p.hasPermission("sourcechat.games.vote")) p.sendMessage(plugin.messages().msg(p, "no-permission"));
                else vote(p, a.length > 1 ? a[1] : "");
            }
            case "startvote" -> {
                if (!s.hasPermission("sourcechat.admin")) s.sendMessage(plugin.messages().msg(s, "no-permission"));
                else s.sendMessage(plugin.messages().msg(s, startVote() ? "game-started-admin" : "game-already"));
            }
            case "party" -> {
                if (!s.hasPermission("sourcechat.admin")) {
                    s.sendMessage(plugin.messages().msg(s, "no-permission"));
                } else {
                    String k = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
                    if (!PartyGames.KINDS.contains(k)) s.sendMessage(plugin.messages().msg(s, "party-types", Placeholder.unparsed("list", String.join(", ", PartyGames.KINDS))));
                    else s.sendMessage(plugin.messages().msg(s, party != null && party.start(k) ? "game-started-admin" : "game-already"));
                }
            }
            case "join" -> {
                if (s instanceof Player p && party != null) party.join(p);
            }
            case "pass" -> {
                if (s instanceof Player p && party != null && a.length > 1) party.pass(p, a[1]);
            }
            case "sit" -> {
                if (s instanceof Player p && party != null) party.sit(p);
            }
            case "hub", "menu" -> {
                if (s instanceof Player p) plugin.menus().openGames(p);
                else s.sendMessage(plugin.messages().msg(s, "only-players"));
            }
            default -> {
                if (a.length == 0 && s instanceof Player p) plugin.menus().openGames(p);
                else s.sendMessage(plugin.messages().fmt(s, "game-usage"));
            }
        }
    }

    /** /chatgame booster <jugador|all> <multiplicador> <duración> */
    private void booster(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!s.hasPermission("sourcechat.admin")) {
            s.sendMessage(plugin.messages().msg(s, "no-permission"));
            return;
        }
        double mult;
        long ms;
        try {
            mult = a.length > 2 ? Double.parseDouble(a[2].replace(',', '.')) : -1;
        } catch (NumberFormatException ex) {
            mult = -1;
        }
        ms = a.length > 3 ? Durations.parse(a[3]) : -1;
        if (a.length < 4 || !(mult >= 1.0 && mult <= 10.0) || ms <= 0) {
            s.sendMessage(plugin.messages().fmt(s, "booster-usage"));
            return;
        }
        long until = System.currentTimeMillis() + ms;
        if (a[1].equalsIgnoreCase("all")) {
            globalBoost = mult;
            globalBoostUntil = until;
            Bukkit.broadcast(plugin.messages().fmt("booster-global", Placeholder.unparsed("mult", String.format(Locale.ROOT, "%.2f", mult)),
                    Placeholder.unparsed("time", dur(ms))));
            return;
        }
        var t = plugin.profiles().target(a[1]);
        if (t == null) {
            s.sendMessage(plugin.messages().msg(s, "player-not-found"));
            return;
        }
        Profile pr = plugin.profiles().get(t.id());
        if (pr == null) {
            s.sendMessage(plugin.messages().msg(s, "player-not-found"));
            return;
        }
        pr.boosterMult = mult;
        pr.boosterUntil = until;
        plugin.profiles().touch();
        s.sendMessage(plugin.messages().msg(s, "booster-set", Placeholder.unparsed("player", t.name()),
                Placeholder.unparsed("mult", String.format(Locale.ROOT, "%.2f", mult)), Placeholder.unparsed("time", dur(ms))));
        if (t.online() != null) {
            t.online().sendMessage(plugin.messages().msg(t.online(), "booster-received", Placeholder.unparsed("mult", String.format(Locale.ROOT, "%.2f", mult)),
                    Placeholder.unparsed("time", dur(ms))));
            plugin.sounds().play(t.online(), "reward");
        }
    }

    List<String> tab(CommandSender s, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            out.addAll(List.of("top", "stats", "types", "hub", "vote"));
            if (s.hasPermission("sourcechat.admin")) out.addAll(List.of("start", "stop", "booster", "startvote", "party"));
        } else if (a.length == 2 && a[0].equalsIgnoreCase("start") && s.hasPermission("sourcechat.admin")) {
            out.add("random");
            out.addAll(KINDS);
        } else if (a.length == 3 && a[0].equalsIgnoreCase("start") && s.hasPermission("sourcechat.admin")) {
            out.addAll(DIFFS);
        } else if (a.length == 2 && a[0].equalsIgnoreCase("party") && s.hasPermission("sourcechat.admin")) {
            out.addAll(PartyGames.KINDS);
        } else if (a.length == 2 && a[0].equalsIgnoreCase("booster") && s.hasPermission("sourcechat.admin")) {
            out.add("all");
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        }
        return out;
    }
}
