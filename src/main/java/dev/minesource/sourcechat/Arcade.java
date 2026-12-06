package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;

/**
 * Juegos de arcade en menús (todo en el hilo principal): memoria, luces, rompecabezas, colores, topos, regalo,
 * tragaperras, ruleta, blackjack, patrón y reacción. Cada juego se valida al hacer click (nunca por el ítem que se ve),
 * todas las tareas se cancelan al cerrar el menú y los juegos con apuesta liquidan su resultado una sola vez.
 * Configuración: chatgames/arcade.yml.
 */
final class Arcade {

    static final List<String> IDS = List.of("memory", "lights", "slide", "colors", "mole", "gift", "pattern",
            "reaction", "slots", "roulette", "blackjack");
    private static final Set<String> BETTING = Set.of("slots", "roulette", "blackjack");

    private final SourceChat plugin;
    private final GameManager gm;
    private YamlConfiguration cfg;
    private final Map<UUID, Sess> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, String> diffOf = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> betIdx = new ConcurrentHashMap<>();
    private BukkitTask spotlightTask;

    Arcade(SourceChat plugin, GameManager gm) {
        this.plugin = plugin;
        this.gm = gm;
        reload();
    }

    void reload() {
        if (spotlightTask != null) spotlightTask.cancel();
        spotlightTask = null;
        cfg = Cfg.load(plugin, "chatgames/arcade.yml");
        loadPayouts();
        scheduleSpotlight();
    }

    /** Invita a jugar al Arcade sin abrir menús ni interrumpir al jugador. */
    private void scheduleSpotlight() {
        if (!cfg.getBoolean("automation.enabled", true)) return;
        long interval = Math.max(300, Math.min(86400, cfg.getLong("automation.interval-seconds", 900)));
        long initial = Math.max(60, Math.min(interval, cfg.getLong("automation.initial-delay-seconds", interval / 2)));
        spotlightTask = Bukkit.getScheduler().runTaskTimer(plugin, this::spotlight,
                initial * 20L, interval * 20L);
    }

    private void spotlight() {
        if (!cfg.getBoolean("enabled", true)) return;
        int min = Math.max(1, cfg.getInt("automation.min-players", 2));
        if (Bukkit.getOnlinePlayers().size() < min) return;
        List<String> pool = IDS.stream().filter(id -> !BETTING.contains(id) && enabled(id)).toList();
        if (pool.isEmpty()) return;
        String featured = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        for (Player p : Bukkit.getOnlinePlayers()) {
            Component button = Component.text(st().raw(p, "arcade-spotlight-button"))
                    .clickEvent(ClickEvent.runCommand("/chatgame arcade"))
                    .hoverEvent(HoverEvent.showText(Component.text(st().raw(p, "arcade-spotlight-hover"))));
            p.sendMessage(st().fmt(p, "arcade-spotlight",
                    Placeholder.parsed("game", st().raw(p, "arcade-title-" + featured)),
                    Placeholder.component("button", button)));
            plugin.sounds().play(p, "game-start");
        }
    }

    /** Ajuste por dificultad: games.<id>.<dificultad>.<clave>, luego games.<id>.<clave> y, si no hay, el valor de fábrica. */
    private int pi(String id, String diff, String key, int def) {
        String a = "games." + id + "." + diff + "." + key;
        return cfg.contains(a) ? cfg.getInt(a, def) : cfg.getInt("games." + id + "." + key, def);
    }

    /** Material de una clave de arcade.yml (icons.<juego>, board-background...); null si no existe o no es válido. */
    private Material mat(String path, Material def) {
        String v = cfg.getString(path, "");
        if (v == null || v.isBlank()) return def;
        if (v.equalsIgnoreCase("none")) return null;
        Material m = Material.matchMaterial(v.trim());
        if (m == null || !m.isItem()) {
            plugin.getLogger().warning("arcade.yml: el material '" + v + "' (" + path + ") no es válido; se usa el de fábrica.");
            return def;
        }
        return m;
    }

    /** Al apagar: cierra los menús abiertos; las apuestas sin resolver se devuelven. */
    void stop() {
        if (spotlightTask != null) spotlightTask.cancel();
        spotlightTask = null;
        for (Sess s : new ArrayList<>(sessions.values())) {
            s.refundOnStop();
            s.p.closeInventory();
        }
        sessions.clear();
        diffOf.clear();
        betIdx.clear();
    }

    void forget(UUID id) {
        diffOf.remove(id);
        betIdx.remove(id);
        // Desconexión: se devuelve cualquier apuesta retenida (cerrar el menú a propósito sí cuenta como rendirse).
        Sess s = sessions.remove(id);
        if (s != null) {
            s.refundOnStop();
            s.closed();
        }
    }

    /**
     * Recupera un saldo pendiente incluso si el módulo de juegos está desactivado.
     * Solo se limpia el registro cuando el proveedor confirma el depósito.
     */
    static void recoverPending(SourceChat plugin, Player p) {
        Profile pr = plugin.profiles().of(p);
        long pending = pr.arcadeStake;
        if (pending <= 0) return;
        if (!plugin.eco().deposit(p, pending)) {
            plugin.getLogger().severe("No se pudo devolver el saldo pendiente del Arcade a " + p.getName()
                    + " (" + pending + "). Se conserva en data.yml para reintentar.");
            p.sendMessage(plugin.settings().msg(p, "arcade-refund-failed",
                    Placeholder.unparsed("coins", plugin.eco().fmt(pending))));
            return;
        }
        pr.arcadeStake = 0;
        plugin.profiles().touch();
        plugin.profiles().flush();
        p.sendMessage(plugin.settings().msg(p, "arcade-refund",
                Placeholder.unparsed("coins", plugin.eco().fmt(pending))));
    }

    // ------------------------------------------------------------ configuración

    private Settings st() {
        return plugin.settings();
    }

    private Component t(Player p, String key, TagResolver... r) {
        return st().fmt(p, key, r);
    }

    private boolean enabled(String id) {
        return cfg.getBoolean("enabled", true) && cfg.getBoolean("games." + id + ".enabled", true);
    }

    private long reward(String id) {
        return Math.max(0, cfg.getLong("games." + id + ".reward", 40));
    }

    private int cooldown(String id) {
        return Math.max(0, cfg.getInt("games." + id + ".cooldown", id.equals("gift") ? 1800 : BETTING.contains(id) ? 0 : 60));
    }

    private List<Long> bets() {
        List<Long> out = new ArrayList<>();
        for (long b : cfg.getLongList("bets")) if (b > 0 && b <= 1_000_000_000L) out.add(b);
        if (out.isEmpty()) out.addAll(List.of(10L, 50L, 100L, 500L, 1000L));
        return out;
    }

    private long bet(Player p) {
        List<Long> b = bets();
        return b.get(Math.floorMod(betIdx.getOrDefault(p.getUniqueId(), 0), b.size()));
    }

    private String diff(Player p) {
        return diffOf.getOrDefault(p.getUniqueId(), gm.defaultDiff());
    }

    private long today() {
        return LocalDate.now().toEpochDay();
    }

    private long capLeft(Player p) {
        long cap = Math.max(0, cfg.getLong("daily-cap-coins", 2000));
        if (cap == 0) return Long.MAX_VALUE;
        Profile pr = plugin.profiles().of(p);
        if (pr.arcadeDay != today()) return cap;
        return Math.max(0, cap - pr.arcadeCoins);
    }

    /** Paga un juego sin apuesta: recompensa × factor × booster, limitada por el tope diario. Devuelve lo pagado. */
    private long payFree(Player p, String id, double factor, int points) {
        Profile pr = plugin.profiles().of(p);
        long want = Math.round(reward(id) * Math.max(0, factor) * gm.boosterMult(pr));
        long coins = Math.min(want, capLeft(p));
        long paid = gm.reward(p, coins, points, "arcade:" + id);
        gm.recordChallengeWin(p);
        if (paid > 0) {
            if (pr.arcadeDay != today()) {
                pr.arcadeDay = today();
                pr.arcadeCoins = 0;
            }
            pr.arcadeCoins += paid;
        }
        return paid;
    }

    // ------------------------------------------------------------ menú principal

    private Material defIcon(String id) {
        return switch (id) {
            case "memory" -> Material.ENDER_EYE;
            case "lights" -> Material.REDSTONE_LAMP;
            case "slide" -> Material.OAK_SIGN;
            case "colors" -> Material.CYAN_DYE;
            case "mole" -> Material.ZOMBIE_HEAD;
            case "gift" -> Material.CHEST;
            case "pattern" -> Material.NOTE_BLOCK;
            case "reaction" -> Material.CLOCK;
            case "slots" -> Material.GOLD_INGOT;
            case "roulette" -> Material.COMPASS;
            default -> Material.PAPER;
        };
    }

    void open(Player p) {
        if (!p.hasPermission("sourcechat.arcade")) {
            p.sendMessage(st().msg(p, "no-permission"));
            return;
        }
        Menus mn = plugin.menus();
        mn.gui(p, "arcade", t(p, "arcade-title"), 5, Set.of("memory", "lights", "slide", "colors", "mole", "gift", "pattern", "reaction", "slots", "roulette", "blackjack", "difficulty", "bet", "cap", "back"), g -> {
            int[] slots = {10, 11, 12, 13, 14, 15, 16, 20, 21, 22, 23};
            for (int i = 0; i < IDS.size(); i++) {
                final String id = IDS.get(i);
                boolean on = enabled(id);
                List<Component> lore = new ArrayList<>(st().lines(p, "arcade-desc-" + id));
                if (BETTING.contains(id)) {
                    lore.add(t(p, "arcade-line-bet", Placeholder.unparsed("bet", plugin.eco().fmt(bet(p)))));
                } else {
                    lore.add(t(p, "arcade-line-reward", Placeholder.unparsed("coins", plugin.eco().fmt(reward(id))),
                            Placeholder.parsed("difficulty", st().raw(p, "difficulty-" + diff(p)))));
                    long left = cooldownLeft(p, id);
                    if (left > 0) lore.add(t(p, "arcade-line-cooldown", Placeholder.unparsed("time", GameManager.dur(left))));
                }
                lore.add(t(p, on ? "arcade-line-play" : "arcade-line-off"));
                Material icon = mat("icons." + id, defIcon(id));
                mn.put(g, p, "arcade", id, slots[i], mn.look(icon == null ? defIcon(id) : icon, t(p, "arcade-name-" + id), lore),
                        c -> launch(p, id), Placeholder.unparsed("coins", plugin.eco().fmt(reward(id))));
            }
            mn.put(g, p, "arcade", "difficulty", 38, mn.look(Material.REDSTONE_TORCH, t(p, "arcade-diff-name"),
                    st().lines(p, "arcade-diff-lore", Placeholder.parsed("difficulty", st().raw(p, "difficulty-" + diff(p))))), c -> {
                List<String> d = gm.difficulties();
                int i = d.indexOf(diff(p));
                diffOf.put(p.getUniqueId(), d.get(Math.floorMod(i + (c.isRightClick() ? -1 : 1), d.size())));
                g.render();
            }, Placeholder.parsed("difficulty", st().raw(p, "difficulty-" + diff(p))));
            mn.put(g, p, "arcade", "bet", 40, mn.look(Material.GOLD_NUGGET, t(p, "arcade-bet-name"),
                    st().lines(p, "arcade-bet-lore", Placeholder.unparsed("bet", plugin.eco().fmt(bet(p))),
                            Placeholder.unparsed("coins", plugin.eco().fmt(plugin.eco().balance(p))))), c -> {
                betIdx.merge(p.getUniqueId(), c.isRightClick() ? -1 : 1, Integer::sum);
                g.render();
            }, Placeholder.unparsed("bet", plugin.eco().fmt(bet(p))));
            mn.put(g, p, "arcade", "cap", 42, mn.look(Material.PAPER, t(p, "arcade-cap-name"), st().lines(p, "arcade-cap-lore",
                    Placeholder.unparsed("left", capLeft(p) == Long.MAX_VALUE ? "∞" : plugin.eco().fmt(capLeft(p))))), null);
            mn.put(g, p, "arcade", "back", 44, mn.look(Material.ARROW, t(p, "menu-back"), null), c -> plugin.menus().openGames(p));
        }).open();
    }

    private long cooldownLeft(Player p, String id) {
        Long until = plugin.profiles().of(p).arcadeCd.get(id);
        return until == null ? 0 : Math.max(0, until - System.currentTimeMillis());
    }

    private void launch(Player p, String id) {
        if (!p.isOnline() || !IDS.contains(id)) return;
        if (!p.hasPermission("sourcechat.arcade")) {
            p.sendMessage(st().msg(p, "no-permission"));
            return;
        }
        if (!enabled(id)) {
            p.sendMessage(st().msg(p, "arcade-disabled"));
            return;
        }
        long left = cooldownLeft(p, id);
        if (left > 0) {
            plugin.sounds().play(p, "error");
            p.sendMessage(st().msg(p, "arcade-cooldown", Placeholder.unparsed("time", GameManager.dur(left))));
            return;
        }
        String d = diff(p);
        if (BETTING.contains(id)) {
            long b = bet(p);
            if (plugin.eco().balance(p) < b) {
                plugin.sounds().play(p, "error");
                p.sendMessage(st().msg(p, "arcade-no-funds", Placeholder.unparsed("bet", plugin.eco().fmt(b))));
                return;
            }
        } else if (capLeft(p) <= 0) {
            p.sendMessage(st().msg(p, "arcade-cap-reached"));
            return;
        }
        Sess s = switch (id) {
            case "memory" -> new Memory(p, d);
            case "lights" -> new Lights(p, d);
            case "slide" -> new Slide(p, d);
            case "colors" -> new Colors(p, d);
            case "mole" -> new Mole(p, d);
            case "gift" -> new Gift(p, d);
            case "pattern" -> new Pattern(p, d);
            case "reaction" -> new Reaction(p, d);
            case "slots" -> new Slots(p, d);
            case "roulette" -> new Roulette(p, d);
            default -> new Blackjack(p, d);
        };
        int cd = cooldown(id);
        if (cd > 0) {
            plugin.profiles().of(p).arcadeCd.put(id, System.currentTimeMillis() + cd * 1000L);
            plugin.profiles().touch();
        }
        s.begin();
    }

    // ------------------------------------------------------------ base de sesiones

    private abstract class Sess {
        final Player p;
        final String id;
        final String diff;
        final int lv;
        Gui gui;
        boolean over;
        final List<BukkitTask> tasks = new ArrayList<>();

        Sess(Player p, String id, String diff) {
            this.p = p;
            this.id = id;
            this.diff = diff;
            this.lv = Math.max(0, gm.difficulties().indexOf(diff));
        }

        abstract void begin();

        /** El jugador cerró el menú sin terminar (o se apagó el plugin). Los juegos con apuesta lo sobrescriben. */
        void abandoned() {
        }

        void refundOnStop() {
        }

        Gui open(int rows, Consumer<Gui> renderer) {
            gui = new Gui(p, t(p, "arcade-title-" + id), rows, renderer).quiet().onClose(this::closed);
            gui.background(mat("board-background", Material.BLACK_STAINED_GLASS_PANE));
            sessions.put(p.getUniqueId(), this);
            gui.open();
            return gui;
        }

        void closed() {
            for (BukkitTask k : tasks) k.cancel();
            tasks.clear();
            if (!over) {
                over = true;
                abandoned();
            }
            sessions.remove(p.getUniqueId(), this);
        }

        void later(long ticks, Runnable r) {
            tasks.add(Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!over && p.isOnline()) r.run();
            }, ticks));
        }

        /** Repite hasta que el cuerpo devuelva false. */
        void repeat(long period, BooleanSupplier body) {
            final BukkitTask[] ref = new BukkitTask[1];
            ref[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                if (over || !p.isOnline() || !body.getAsBoolean()) ref[0].cancel();
            }, period, period);
            tasks.add(ref[0]);
        }

        void tone(float pitch) {
            p.playSound(p.getLocation(), "block.note_block.pling", 0.7f, pitch);
        }

        void backButton(Gui g, int slot) {
            g.set(slot, Items.of(Material.ARROW, t(p, "menu-back"), null), c -> {
                over = true;
                open0();
            });
        }

        void open0() {
            for (BukkitTask k : tasks) k.cancel();
            tasks.clear();
            over = true;
            sessions.remove(p.getUniqueId(), this);
            Arcade.this.open(p);
        }

        /** Fin de un juego de habilidad. */
        void finish(boolean win) {
            if (over) return;
            over = true;
            for (BukkitTask k : tasks) k.cancel();
            tasks.clear();
            if (win) {
                long coins = payFree(p, id, gm.diffMult(diff), 1 + lv);
                plugin.sounds().play(p, "game-win");
                p.sendMessage(st().msg(p, "arcade-win", Placeholder.parsed("game", st().raw(p, "arcade-name-" + id)),
                        Placeholder.unparsed("coins", plugin.eco().fmt(coins))));
            } else {
                plugin.sounds().play(p, "error");
                p.sendMessage(st().msg(p, "arcade-lose", Placeholder.parsed("game", st().raw(p, "arcade-name-" + id))));
            }
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && sessions.get(p.getUniqueId()) == this) {
                    sessions.remove(p.getUniqueId(), this);
                    Arcade.this.open(p);
                }
            }, 30L);
        }
    }

    private ItemStack pane(Material m, Component name, boolean glow) {
        return Items.glow(Items.of(m, name, null), glow);
    }

    private static Component txt(String s, NamedTextColor c) {
        return Component.text(s, c);
    }

    // ------------------------------------------------------------ Memory Match

    private static final List<Material> CARDS = List.of(Material.DIAMOND, Material.EMERALD, Material.GOLD_INGOT,
            Material.IRON_INGOT, Material.REDSTONE, Material.LAPIS_LAZULI, Material.COAL, Material.APPLE,
            Material.BREAD, Material.COOKIE);

    private final class Memory extends Sess {
        Material[] cards;
        boolean[] up, done;
        int first = -1, matched, pairs;
        boolean lock;

        Memory(Player p, String d) {
            super(p, "memory", d);
        }

        int slot(int i) {
            return 9 + (i / 7) * 9 + 1 + i % 7;
        }

        @Override
        void begin() {
            pairs = Math.max(2, Math.min(10, pi("memory", diff, "pairs", lv == 0 ? 6 : lv == 1 ? 8 : 10)));
            List<Material> list = new ArrayList<>();
            for (int i = 0; i < pairs; i++) {
                list.add(CARDS.get(i));
                list.add(CARDS.get(i));
            }
            Collections.shuffle(list);
            cards = list.toArray(new Material[0]);
            up = new boolean[cards.length];
            done = new boolean[cards.length];
            open(5, g -> {
                for (int i = 0; i < cards.length; i++) {
                    final int idx = i;
                    ItemStack it = done[i] || up[i] ? pane(cards[i], txt(cards[i].name(), NamedTextColor.AQUA), done[i])
                            : pane(Material.GRAY_STAINED_GLASS_PANE, txt("?", NamedTextColor.GRAY), false);
                    g.set(slot(i), it, c -> flip(idx));
                }
                backButton(g, 40);
            });
        }

        void flip(int i) {
            if (over || lock || done[i] || up[i]) return;
            up[i] = true;
            tone(1.2f);
            if (first < 0) {
                first = i;
            } else {
                final int a = first, b = i;
                first = -1;
                if (cards[a] == cards[b]) {
                    done[a] = done[b] = true;
                    matched++;
                    tone(1.8f);
                    if (matched == pairs) {
                        gui.render();
                        finish(true);
                        return;
                    }
                } else {
                    lock = true;
                    later(18, () -> {
                        up[a] = false;
                        up[b] = false;
                        lock = false;
                        gui.render();
                    });
                }
            }
            gui.render();
        }
    }

    // ------------------------------------------------------------ Lights Out

    private final class Lights extends Sess {
        int n;
        boolean[][] on;

        Lights(Player p, String d) {
            super(p, "lights", d);
        }

        void press(int r, int c) {
            int[][] dirs = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] d : dirs) {
                int rr = r + d[0], cc = c + d[1];
                if (rr >= 0 && rr < n && cc >= 0 && cc < n) on[rr][cc] = !on[rr][cc];
            }
        }

        boolean solved() {
            for (boolean[] row : on) for (boolean b : row) if (b) return false;
            return true;
        }

        @Override
        void begin() {
            n = Math.max(2, Math.min(5, pi("lights", diff, "size", lv == 0 ? 3 : lv == 1 ? 4 : 5)));
            on = new boolean[n][n];
            ThreadLocalRandom r = ThreadLocalRandom.current();
            do {
                // Se parte de "todo apagado" y se aplican pulsaciones: siempre tiene solución.
                for (int i = 0; i < 4 + lv * 4 + n; i++) press(r.nextInt(n), r.nextInt(n));
            } while (solved());
            open(n + 1, g -> {
                for (int rr = 0; rr < n; rr++) {
                    for (int cc = 0; cc < n; cc++) {
                        final int fr = rr, fc = cc;
                        boolean lit = on[rr][cc];
                        g.set(rr * 9 + 2 + cc, pane(lit ? Material.YELLOW_STAINED_GLASS_PANE : Material.GRAY_STAINED_GLASS_PANE,
                                txt(lit ? "●" : "○", lit ? NamedTextColor.YELLOW : NamedTextColor.DARK_GRAY), lit), c -> {
                            if (over) return;
                            press(fr, fc);
                            tone(lit ? 0.8f : 1.4f);
                            gui.render();
                            if (solved()) finish(true);
                        });
                    }
                }
                backButton(g, n * 9 + 4);
            });
        }
    }

    // ------------------------------------------------------------ Sliding puzzle

    private final class Slide extends Sess {
        final int[] b = new int[9];

        Slide(Player p, String d) {
            super(p, "slide", d);
        }

        boolean solved() {
            for (int i = 0; i < 8; i++) if (b[i] != i + 1) return false;
            return true;
        }

        int empty() {
            for (int i = 0; i < 9; i++) if (b[i] == 0) return i;
            return 8;
        }

        boolean adjacent(int a, int c) {
            return (a / 3 == c / 3 && Math.abs(a - c) == 1) || (a % 3 == c % 3 && Math.abs(a - c) == 3);
        }

        @Override
        void begin() {
            for (int i = 0; i < 8; i++) b[i] = i + 1;
            b[8] = 0;
            ThreadLocalRandom r = ThreadLocalRandom.current();
            int moves = Math.max(2, Math.min(500, pi("slide", diff, "shuffle-moves", lv == 0 ? 14 : lv == 1 ? 40 : 90))), prev = -1;
            for (int k = 0; k < moves || solved(); k++) {
                int e = empty();
                List<Integer> opts = new ArrayList<>();
                for (int i = 0; i < 9; i++) if (adjacent(e, i) && i != prev) opts.add(i);
                int m = opts.get(r.nextInt(opts.size()));
                b[e] = b[m];
                b[m] = 0;
                prev = e;
            }
            open(4, g -> {
                for (int i = 0; i < 9; i++) {
                    final int idx = i;
                    int slot = (i / 3) * 9 + 3 + i % 3;
                    if (b[i] == 0) {
                        g.set(slot, Items.filler(Material.AIR), null);
                        continue;
                    }
                    ItemStack it = Items.of(b[i] == i + 1 ? Material.LIME_STAINED_GLASS_PANE : Material.WHITE_STAINED_GLASS_PANE,
                            txt(String.valueOf(b[i]), NamedTextColor.WHITE), null);
                    it.setAmount(b[i]);
                    g.set(slot, it, c -> {
                        if (over) return;
                        int e = empty();
                        if (!adjacent(idx, e)) return;
                        b[e] = b[idx];
                        b[idx] = 0;
                        tone(1.0f);
                        gui.render();
                        if (solved()) finish(true);
                    });
                }
                backButton(g, 31);
            });
        }
    }

    // ------------------------------------------------------------ Color sort

    private static final List<Material> RAINBOW = List.of(Material.RED_STAINED_GLASS_PANE, Material.ORANGE_STAINED_GLASS_PANE,
            Material.YELLOW_STAINED_GLASS_PANE, Material.LIME_STAINED_GLASS_PANE, Material.CYAN_STAINED_GLASS_PANE,
            Material.BLUE_STAINED_GLASS_PANE, Material.PURPLE_STAINED_GLASS_PANE, Material.MAGENTA_STAINED_GLASS_PANE,
            Material.PINK_STAINED_GLASS_PANE);

    private final class Colors extends Sess {
        List<Material> row;
        int n, sel = -1;

        Colors(Player p, String d) {
            super(p, "colors", d);
        }

        boolean sorted() {
            for (int i = 0; i < n; i++) if (row.get(i) != RAINBOW.get(i)) return false;
            return true;
        }

        @Override
        void begin() {
            n = Math.max(3, Math.min(9, pi("colors", diff, "colors", lv == 0 ? 5 : lv == 1 ? 7 : 9)));
            row = new ArrayList<>(RAINBOW.subList(0, n));
            do {
                Collections.shuffle(row);
            } while (sorted());
            open(4, g -> {
                int off = (9 - n) / 2;
                for (int i = 0; i < n; i++) {
                    final int idx = i;
                    g.set(off + i, pane(RAINBOW.get(i), txt("✔", NamedTextColor.GRAY), false), null);
                    g.set(18 + off + i, pane(row.get(i), txt(String.valueOf(i + 1), NamedTextColor.WHITE), sel == i), c -> {
                        if (over) return;
                        if (sel < 0) {
                            sel = idx;
                        } else {
                            Collections.swap(row, sel, idx);
                            sel = -1;
                        }
                        tone(1.3f);
                        gui.render();
                        if (sorted()) finish(true);
                    });
                }
                backButton(g, 31);
            });
        }
    }

    // ------------------------------------------------------------ Whack-a-mole

    private final class Mole extends Sess {
        int mole = -1, hits, goal, ticks, period;

        Mole(Player p, String d) {
            super(p, "mole", d);
        }

        @Override
        void begin() {
            goal = Math.max(1, Math.min(100, pi("mole", diff, "hits", lv == 0 ? 8 : lv == 1 ? 12 : 16)));
            period = Math.max(4, Math.min(80, pi("mole", diff, "speed-ticks", lv == 0 ? 22 : lv == 1 ? 16 : 11)));
            open(3, g -> {
                for (int i = 0; i < 27; i++) {
                    final int idx = i;
                    if (i == mole) {
                        g.set(i, Items.of(Material.ZOMBIE_HEAD, txt("¡GOLPEA!", NamedTextColor.RED), null), c -> {
                            if (over || mole != idx) return;
                            hits++;
                            mole = -1;
                            tone(1.7f);
                            gui.render();
                        });
                    } else {
                        g.set(i, pane(Material.BROWN_STAINED_GLASS_PANE, txt(" ", NamedTextColor.GRAY), false), null);
                    }
                }
            });
            repeat(period, () -> {
                ticks += period;
                if (ticks >= 400) {
                    finish(hits >= goal);
                    return false;
                }
                int next;
                do {
                    next = ThreadLocalRandom.current().nextInt(27);
                } while (next == mole);
                mole = next;
                gui.render();
                p.sendActionBar(t(p, "arcade-mole-bar", Placeholder.unparsed("hits", String.valueOf(hits)),
                        Placeholder.unparsed("goal", String.valueOf(goal)),
                        Placeholder.unparsed("seconds", String.valueOf(Math.max(0, (400 - ticks) / 20)))));
                return true;
            });
        }
    }

    // ------------------------------------------------------------ Present pick

    private final class Gift extends Sess {
        final double[] prize = prizes();
        boolean picked;

        Gift(Player p, String d) {
            super(p, "gift", d);
        }

        @Override
        void begin() {
            List<Double> l = new ArrayList<>();
            for (double x : prize) l.add(x);
            Collections.shuffle(l);
            open(3, g -> {
                for (int i = 0; i < 9; i++) {
                    final int idx = i;
                    if (!picked) {
                        g.set(9 + i, Items.of(Material.CHEST, t(p, "arcade-gift-closed"), null), c -> {
                            if (over || picked) return;
                            picked = true;
                            double f = l.get(idx);
                            long coins = payFree(p, "gift", f, 1);
                            plugin.sounds().play(p, f >= 2 ? "game-win" : "reward");
                            p.sendMessage(st().msg(p, "arcade-gift-open", Placeholder.unparsed("coins", plugin.eco().fmt(coins))));
                            for (int j = 0; j < 9; j++) {
                                double v = l.get(j);
                                g.set(9 + j, Items.glow(Items.of(v >= 2 ? Material.EMERALD : v >= 1 ? Material.GOLD_INGOT : Material.COAL,
                                        txt("x" + v, v >= 2 ? NamedTextColor.GREEN : NamedTextColor.GRAY), null), j == idx), null);
                            }
                            over = true;
                            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                                if (p.isOnline() && sessions.get(p.getUniqueId()) == this) {
                                    sessions.remove(p.getUniqueId(), this);
                                    Arcade.this.open(p);
                                }
                            }, 50L);
                        });
                    }
                }
                backButton(g, 22);
            });
        }
    }

    // ------------------------------------------------------------ Memory pattern (Simon)

    private final class Pattern extends Sess {
        final Material[] colors = {Material.RED_CONCRETE, Material.LIME_CONCRETE, Material.BLUE_CONCRETE, Material.YELLOW_CONCRETE};
        final int[] slots = {10, 12, 14, 16};
        int[] seq;
        int pos, lit = -1;
        boolean showing = true;

        Pattern(Player p, String d) {
            super(p, "pattern", d);
        }

        @Override
        void begin() {
            int len = Math.max(2, Math.min(14, pi("pattern", diff, "length", lv == 0 ? 4 : lv == 1 ? 6 : 8)));
            seq = new int[len];
            for (int i = 0; i < len; i++) seq[i] = ThreadLocalRandom.current().nextInt(4);
            open(3, g -> {
                for (int i = 0; i < 4; i++) {
                    final int idx = i;
                    g.set(slots[i], pane(colors[i], txt("●", NamedTextColor.WHITE), lit == i), c -> press(idx));
                }
                backButton(g, 22);
            });
            for (int i = 0; i < len; i++) {
                final int k = i;
                later(20L + i * 16L, () -> {
                    lit = seq[k];
                    tone(0.8f + seq[k] * 0.3f);
                    gui.render();
                });
                later(20L + i * 16L + 9, () -> {
                    lit = -1;
                    gui.render();
                });
            }
            later(20L + len * 16L, () -> {
                showing = false;
                p.sendActionBar(t(p, "arcade-pattern-go"));
            });
        }

        void press(int i) {
            if (over || showing) return;
            if (seq[pos] != i) {
                tone(0.5f);
                finish(false);
                return;
            }
            tone(0.8f + i * 0.3f);
            pos++;
            if (pos >= seq.length) finish(true);
        }
    }

    // ------------------------------------------------------------ Reaction grid

    private final class Reaction extends Sess {
        int round, ok, target = -1;
        long shownAt;
        boolean waiting;
        BukkitTask armed;

        Reaction(Player p, String d) {
            super(p, "reaction", d);
        }

        long limit() {
            return Math.max(200, Math.min(5000, pi("reaction", diff, "limit-ms", lv == 0 ? 1200 : lv == 1 ? 800 : 550)));
        }

        @Override
        void begin() {
            open(3, g -> {
                for (int i = 0; i < 27; i++) {
                    final int idx = i;
                    g.set(i, pane(i == target ? Material.LIME_CONCRETE : Material.GRAY_CONCRETE,
                            txt(i == target ? "¡YA!" : " ", NamedTextColor.GREEN), i == target), c -> hit(idx));
                }
            });
            next();
        }

        void next() {
            if (round >= 3) {
                finish(ok >= 2);
                return;
            }
            round++;
            target = -1;
            waiting = true;
            gui.render();
            p.sendActionBar(t(p, "arcade-reaction-wait", Placeholder.unparsed("round", String.valueOf(round))));
            armed = Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (over || !p.isOnline()) return;
                target = ThreadLocalRandom.current().nextInt(27);
                shownAt = System.nanoTime();
                tone(1.9f);
                gui.render();
            }, 20 + ThreadLocalRandom.current().nextInt(40));
            tasks.add(armed);
        }

        void hit(int i) {
            if (over || !waiting) return;
            waiting = false;
            if (target < 0) {
                if (armed != null) armed.cancel();
                p.sendMessage(st().msg(p, "arcade-reaction-early"));
                tone(0.5f);
            } else if (i == target) {
                long ms = (System.nanoTime() - shownAt) / 1_000_000L;
                boolean good = ms <= limit();
                if (good) ok++;
                p.sendMessage(st().msg(p, good ? "arcade-reaction-good" : "arcade-reaction-slow", Placeholder.unparsed("ms", String.valueOf(ms))));
            } else {
                p.sendMessage(st().msg(p, "arcade-reaction-miss"));
            }
            target = -1;
            gui.render();
            later(16, this::next);
        }
    }

    // ------------------------------------------------------------ base de apuestas

    private abstract class BetSess extends Sess {
        long bet;
        long stake; // apuesta retenida de una mano en curso (solo blackjack la mantiene abierta)
        boolean payoutPending; // el proveedor rechazó el premio; queda guardado para reintentar al volver

        BetSess(Player p, String id, String d) {
            super(p, id, d);
            this.bet = bet(p);
        }

        boolean take() {
            if (stake > 0) return false;
            if (!plugin.eco().withdraw(p, bet)) {
                plugin.sounds().play(p, "error");
                p.sendMessage(st().msg(p, "arcade-no-funds", Placeholder.unparsed("bet", plugin.eco().fmt(bet))));
                return false;
            }
            stake = bet;
            Profile pr = plugin.profiles().of(p);
            pr.arcadeStake = bet; // si el servidor cae ahora, se devuelve al volver a entrar
            plugin.profiles().touch();
            plugin.profiles().flush();
            return true;
        }

        private void release() {
            stake = 0;
            Profile pr = plugin.profiles().of(p);
            if (pr.arcadeStake != 0) {
                pr.arcadeStake = 0;
                plugin.profiles().touch();
                plugin.profiles().flush();
            }
        }

        private void keepPending(long amount) {
            stake = 0;
            Profile pr = plugin.profiles().of(p);
            pr.arcadeStake = Math.max(0L, amount);
            plugin.profiles().touch();
            plugin.profiles().flush();
            payoutPending = true;
            plugin.getLogger().severe("Premio Arcade pendiente para " + p.getName() + " (" + amount
                    + "). Se conservará en data.yml para reintentar al volver a entrar.");
        }

        /** El resultado se liquida antes de la animación; si el proveedor falla, el premio queda pendiente. */
        boolean payNow(long pay) {
            if (pay > 0 && !plugin.eco().deposit(p, pay)) {
                keepPending(pay);
                return false;
            }
            release();
            return true;
        }

        void showPending(long amount) {
            if (p.isOnline()) p.sendMessage(st().msg(p, "arcade-payout-pending",
                    Placeholder.unparsed("coins", plugin.eco().fmt(amount))));
        }

        void show(long pay, boolean win) {
            if (!p.isOnline()) return;
            if (payoutPending) {
                showPending(pay);
                return;
            }
            plugin.sounds().play(p, win ? "game-win" : "error");
            p.sendMessage(st().msg(p, win ? "arcade-bet-win" : "arcade-bet-lose",
                    Placeholder.unparsed("coins", plugin.eco().fmt(pay)), Placeholder.unparsed("bet", plugin.eco().fmt(bet))));
        }

        /** Liquida y muestra (blackjack). */
        void settle(long pay, boolean win) {
            payNow(pay);
            show(pay, win);
        }

        @Override
        void abandoned() {
            if (!payoutPending) release(); // cerrar a mitad de una mano = rendirse
        }

        @Override
        void refundOnStop() {
            long back = stake;
            if (back > 0) {
                if (plugin.eco().deposit(p, back)) release();
                else keepPending(back);
            } else if (!payoutPending) {
                release();
            }
            over = true;
        }
    }

    // ------------------------------------------------------------ Slots

    private static final Material[] SYM = {Material.COAL, Material.COPPER_INGOT, Material.GOLD_INGOT, Material.EMERALD,
            Material.DIAMOND, Material.NETHER_STAR};
    private static final int[] DEF_W = {30, 25, 20, 14, 8, 3};
    // Multiplicador por tres iguales. Dos iguales devuelven 0.8x. Retorno teórico al jugador ≈ 96,6 %.
    private static final int[] DEF_X = {6, 10, 16, 28, 75, 280};

    private int[] symW = DEF_W, symX = DEF_X;
    private int pair10 = 8;
    private int roulColor = 2, roulParity = 2, roulDozen = 3, roulZero = 36;
    private double bjWin = 2.0, bjNatural = 2.5;

    /** Lee los pagos de tragaperras, ruleta y blackjack de arcade.yml (valores no válidos = los de fábrica). */
    private void loadPayouts() {
        List<Integer> w = cfg.getIntegerList("games.slots.weights");
        List<Integer> x = cfg.getIntegerList("games.slots.multipliers");
        symW = DEF_W;
        symX = DEF_X;
        if (w.size() == 6 && x.size() == 6) {
            int total = 0;
            boolean ok = true;
            for (int i = 0; i < 6; i++) {
                if (w.get(i) < 0 || w.get(i) > 10_000 || x.get(i) < 0 || x.get(i) > 10_000) ok = false;
                total += w.get(i);
            }
            if (ok && total > 0) {
                symW = new int[6];
                symX = new int[6];
                for (int i = 0; i < 6; i++) {
                    symW[i] = w.get(i);
                    symX[i] = x.get(i);
                }
            } else {
                plugin.getLogger().warning("arcade.yml: games.slots.weights/multipliers no son válidos; se usan los de fábrica.");
            }
        }
        pair10 = (int) Math.max(0, Math.min(100, Math.round(cfg.getDouble("games.slots.pair-return", 0.8) * 10)));
        roulColor = Math.max(1, Math.min(100, cfg.getInt("games.roulette.payouts.color", 2)));
        roulParity = Math.max(1, Math.min(100, cfg.getInt("games.roulette.payouts.parity", 2)));
        roulDozen = Math.max(1, Math.min(100, cfg.getInt("games.roulette.payouts.dozen", 3)));
        roulZero = Math.max(1, Math.min(500, cfg.getInt("games.roulette.payouts.zero", 36)));
        bjWin = Math.max(1.0, Math.min(10.0, cfg.getDouble("games.blackjack.win-payout", 2.0)));
        bjNatural = Math.max(1.0, Math.min(10.0, cfg.getDouble("games.blackjack.natural-payout", 2.5)));
    }

    /** Premios del regalo sorpresa: 9 multiplicadores (games.gift.prizes). */
    private double[] prizes() {
        List<Double> l = cfg.getDoubleList("games.gift.prizes");
        if (l.size() == 9) {
            double[] out = new double[9];
            boolean ok = true;
            for (int i = 0; i < 9; i++) {
                out[i] = l.get(i);
                if (out[i] < 0 || out[i] > 1000) ok = false;
            }
            if (ok) return out;
        }
        return new double[]{0, 0.5, 1, 1, 1.5, 2, 3, 5, 10};
    }

    private int drawSym() {
        int total = 0;
        for (int w : symW) total += w;
        int r = ThreadLocalRandom.current().nextInt(Math.max(1, total)), acc = 0;
        for (int i = 0; i < symW.length; i++) {
            acc += symW[i];
            if (r < acc) return i;
        }
        return 0;
    }

    private final class Slots extends BetSess {
        final int[] reel = new int[3];
        boolean spinning;

        Slots(Player p, String d) {
            super(p, "slots", d);
        }

        @Override
        void begin() {
            for (int i = 0; i < 3; i++) reel[i] = drawSym();
            open(3, g -> {
                for (int i = 0; i < 3; i++) {
                    g.set(11 + i * 2, Items.of(SYM[reel[i]], txt(SYM[reel[i]].name(), NamedTextColor.GOLD), null), null);
                }
                g.set(22, Items.of(Material.LIME_DYE, t(p, "arcade-slots-spin", Placeholder.unparsed("bet", plugin.eco().fmt(bet))), null), c -> spin());
                g.set(18, Items.of(Material.ARROW, t(p, "menu-back"), null), c -> {
                    if (spinning) return;
                    open0();
                });
            });
        }

        void spin() {
            if (over || spinning || !take()) return;
            spinning = true;
            final int[] fin = {drawSym(), drawSym(), drawSym()};
            long mult10;
            if (fin[0] == fin[1] && fin[1] == fin[2]) mult10 = symX[fin[0]] * 10L;
            else if (fin[0] == fin[1] || fin[1] == fin[2] || fin[0] == fin[2]) mult10 = pair10;
            else mult10 = 0;
            final long pay = bet * mult10 / 10;
            payNow(pay);
            final int[] t = {0};
            repeat(3, () -> {
                t[0]++;
                for (int i = 0; i < 3; i++) if (t[0] < 6 + i * 5) reel[i] = ThreadLocalRandom.current().nextInt(SYM.length);
                else reel[i] = fin[i];
                tone(1.0f + (t[0] % 3) * 0.2f);
                gui.render();
                if (t[0] >= 6 + 2 * 5) {
                    spinning = false;
                    show(pay, pay >= bet);
                    return false;
                }
                return true;
            });
        }
    }

    // ------------------------------------------------------------ Roulette

    private static final Set<Integer> REDS = new HashSet<>(List.of(1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36));

    private final class Roulette extends BetSess {
        int shown = -1;
        boolean spinning;

        Roulette(Player p, String d) {
            super(p, "roulette", d);
        }

        @Override
        void begin() {
            open(4, g -> {
                String[] keys = {"red", "black", "even", "odd", "d1", "d2", "d3", "zero"};
                Material[] mats = {Material.RED_CONCRETE, Material.BLACK_CONCRETE, Material.LIGHT_BLUE_CONCRETE, Material.ORANGE_CONCRETE,
                        Material.WHITE_CONCRETE, Material.GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.LIME_CONCRETE};
                for (int i = 0; i < keys.length; i++) {
                    final String key = keys[i];
                    g.set(10 + i, Items.of(mats[i], t(p, "arcade-roulette-" + key, Placeholder.unparsed("bet", plugin.eco().fmt(bet))), null),
                            c -> spin(key));
                }
                for (int i = 0; i < 9; i++) g.set(18 + i, Items.filler(Material.GRAY_STAINED_GLASS_PANE), null);
                if (shown >= 0) {
                    g.set(22, Items.glow(Items.of(shown == 0 ? Material.LIME_CONCRETE : REDS.contains(shown) ? Material.RED_CONCRETE
                            : Material.BLACK_CONCRETE, txt(String.valueOf(shown), NamedTextColor.WHITE), null), true), null);
                }
                g.set(27, Items.of(Material.ARROW, t(p, "menu-back"), null), c -> {
                    if (spinning) return;
                    open0();
                });
            });
        }

        long payout(String key, int n) {
            boolean red = REDS.contains(n);
            boolean win = switch (key) {
                case "red" -> n > 0 && red;
                case "black" -> n > 0 && !red;
                case "even" -> n > 0 && n % 2 == 0;
                case "odd" -> n % 2 == 1;
                case "d1" -> n >= 1 && n <= 12;
                case "d2" -> n >= 13 && n <= 24;
                case "d3" -> n >= 25 && n <= 36;
                default -> n == 0;
            };
            if (!win) return 0;
            int mult = switch (key) {
                case "d1", "d2", "d3" -> roulDozen;
                case "zero" -> roulZero;
                case "red", "black" -> roulColor;
                default -> roulParity;
            };
            return bet * mult;
        }

        void spin(String key) {
            if (over || spinning || !take()) return;
            spinning = true;
            final int result = ThreadLocalRandom.current().nextInt(37);
            final long pay = payout(key, result);
            payNow(pay);
            final int[] t = {0};
            repeat(3, () -> {
                t[0]++;
                shown = t[0] >= 14 ? result : ThreadLocalRandom.current().nextInt(37);
                tone(0.9f + (t[0] % 4) * 0.15f);
                gui.render();
                if (t[0] >= 14) {
                    spinning = false;
                    show(pay, pay > 0);
                    return false;
                }
                return true;
            });
        }
    }

    // ------------------------------------------------------------ Blackjack

    private final class Blackjack extends BetSess {
        List<Integer> deck = new ArrayList<>();
        final List<Integer> hand = new ArrayList<>();
        final List<Integer> dealer = new ArrayList<>();
        boolean playing, revealed;

        Blackjack(Player p, String d) {
            super(p, "blackjack", d);
        }

        int draw() {
            if (deck.isEmpty()) {
                for (int i = 0; i < 52; i++) deck.add(i);
                Collections.shuffle(deck);
            }
            return deck.remove(deck.size() - 1);
        }

        int value(List<Integer> cards) {
            int total = 0, aces = 0;
            for (int c : cards) {
                int r = c % 13;
                if (r == 0) {
                    aces++;
                    total += 11;
                } else total += Math.min(10, r + 1);
            }
            while (total > 21 && aces-- > 0) total -= 10;
            return total;
        }

        ItemStack card(int c, boolean hidden) {
            if (hidden) return Items.of(Material.GRAY_STAINED_GLASS_PANE, txt("?", NamedTextColor.GRAY), null);
            String[] ranks = {"A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K"};
            String[] suits = {"♠", "♥", "♦", "♣"};
            boolean red = c / 13 == 1 || c / 13 == 2;
            return Items.of(Material.PAPER, txt(ranks[c % 13] + suits[c / 13], red ? NamedTextColor.RED : NamedTextColor.WHITE), null);
        }

        @Override
        void begin() {
            deck = new ArrayList<>();
            open(4, g -> {
                for (int i = 0; i < dealer.size(); i++) g.set(1 + i, card(dealer.get(i), i == 1 && playing && !revealed), null);
                for (int i = 0; i < hand.size(); i++) g.set(19 + i, card(hand.get(i), false), null);
                g.set(9, Items.of(Material.PLAYER_HEAD, t(p, "arcade-bj-total", Placeholder.unparsed("total", String.valueOf(value(hand)))), null), null);
                if (playing) {
                    g.set(29, Items.of(Material.LIME_DYE, t(p, "arcade-bj-hit"), null), c -> hit());
                    g.set(33, Items.of(Material.RED_DYE, t(p, "arcade-bj-stand"), null), c -> stand());
                } else {
                    g.set(31, Items.of(Material.EMERALD, t(p, "arcade-bj-deal", Placeholder.unparsed("bet", plugin.eco().fmt(bet))), null), c -> deal());
                    g.set(27, Items.of(Material.ARROW, t(p, "menu-back"), null), c -> open0());
                }
            });
            deal();
        }

        void deal() {
            if (over || playing || !take()) {
                if (stake == 0 && !playing && hand.isEmpty()) {
                    // No alcanzó el saldo en la primera mano: se vuelve al menú.
                    Bukkit.getScheduler().runTask(plugin, this::open0);
                }
                return;
            }
            hand.clear();
            dealer.clear();
            revealed = false;
            playing = true;
            hand.add(draw());
            dealer.add(draw());
            hand.add(draw());
            dealer.add(draw());
            tone(1.4f);
            gui.render();
            if (value(hand) == 21) {
                revealed = true;
                playing = false;
                gui.render();
                if (value(dealer) == 21) settle(stake, false, "arcade-bj-push");
                else settle(Math.round(bet * bjNatural), true, null);
            }
        }

        void settle(long pay, boolean win, String key) {
            if (key != null) {
                if (payNow(pay)) {
                    p.sendMessage(st().msg(p, key, Placeholder.unparsed("bet", plugin.eco().fmt(bet))));
                } else {
                    showPending(pay);
                }
                return;
            }
            settle(pay, win);
        }

        void hit() {
            if (over || !playing) return;
            hand.add(draw());
            tone(1.2f);
            if (value(hand) > 21) {
                playing = false;
                revealed = true;
                gui.render();
                settle(0, false);
                return;
            }
            if (value(hand) == 21) {
                stand();
                return;
            }
            gui.render();
        }

        void stand() {
            if (over || !playing) return;
            playing = false;
            revealed = true;
            while (value(dealer) < 17) dealer.add(draw());
            gui.render();
            int pv = value(hand), dv = value(dealer);
            if (dv > 21 || pv > dv) settle(Math.round(bet * bjWin), true);
            else if (pv == dv) settle(stake, false, "arcade-bj-push");
            else settle(0, false);
        }

    }

    /** Pequeño utilitario para depurar listas de apuestas en pruebas manuales. */
    Map<String, Object> debug() {
        Map<String, Object> m = new HashMap<>();
        m.put("sessions", sessions.size());
        m.put("bets", bets());
        m.put("enabled", IDS.stream().filter(this::enabled).map(s -> s.toLowerCase(Locale.ROOT)).toList());
        return m;
    }
}
