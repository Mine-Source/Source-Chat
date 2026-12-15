package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Todos los menús: inicio, preferencias, idioma (con banderas), juegos de chat, tienda de cosméticos y panel de administración.
 * Cada menú lee su archivo de menus/ (tipo de inventario, filas, título, relleno y la posición/aspecto de cada botón); la lógica
 * (qué hace cada botón) está aquí. Si el archivo no existe se usan los valores integrados.
 */
final class Menus {

    static final Set<String> PREFS_IDS = Set.of("mentions", "sounds", "messages", "chat", "back");
    static final Set<String> LANG_IDS = Set.of("flags", "back");
    static final Set<String> GAMES_IDS = Set.of("start", "kind", "difficulty", "stats", "rewards", "challenges", "booster",
            "top", "back");
    static final Set<String> CHALLENGES_IDS = Set.of("daily", "weekly", "info", "back");
    private static final Set<String> ADMIN_IDS = Set.of("module-namesync", "module-games",
            "module-announcements", "module-discord", "module-tokens", "module-mentions", "module-joinquit", "module-motd", "module-filters", "module-mail", "module-chatbots",
            "filter-gui", "lock", "slow", "clear", "spy", "gamestart", "gamestop", "broadcast", "reload", "back", "close");
    private static final int[] LANG_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25};

    private static final String[] MODULES = {"namesync", "games", "announcements", "discord", "tokens", "mentions", "joinquit", "filters", "mail", "motd", "chatbots"};
    private static final int[] MODULE_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 17, 18, 21};
    private static final int[] SLOW_STEPS = {0, 3, 5, 10, 30};

    private final SourceChat plugin;

    Menus(SourceChat plugin) {
        this.plugin = plugin;
    }

    private Settings st() {
        return plugin.settings();
    }

    private Component t(Player p, String key, TagResolver... r) {
        String o = override(key);
        if (o != null) return Text.MM.deserialize(Text.legacyToMini(o), TagResolver.resolver(r));
        return plugin.messages().fmt(p, key, r);
    }

    private String override(String key) {
        MenuFile mf = plugin.menuFile();
        return mf == null ? null : mf.text(key);
    }

    private MenuFile.Look btn(Player p, Material m, String key, TagResolver... r) {
        MenuFile mf = plugin.menuFile();
        Material mm = mf == null ? null : mf.material(key);
        String lo = override(key + "-lore");
        List<Component> lore;
        if (lo != null) {
            lore = new ArrayList<>();
            for (String line : lo.split("\\n")) lore.add(Text.MM.deserialize(Text.legacyToMini(line), TagResolver.resolver(r)));
        } else {
            lore = plugin.messages().lines(p, key + "-lore", r);
        }
        return MenuFile.Look.of(mm != null ? mm : m, t(p, key + "-name", r), lore);
    }

    private void click(Player p) {
        p.playSound(p.getLocation(), "ui.button.click", 0.6f, 1.4f);
    }

    private void back(Gui g, Player p, String menu, int slot, Runnable to) {
        put(g, p, menu, "back", slot, MenuFile.Look.of(Material.ARROW, t(p, "menu-back"), null), c -> {
            click(p);
            to.run();
        });
    }

    private void disabled(Player p) {
        plugin.messageService().send(p, MessageRequest.prefixed("module-disabled"));
    }

    private MenuFile mf() {
        return plugin.menuFile();
    }

    /** Crea el menú: el archivo menus/<menu>.yml manda (tipo, filas, título, relleno, marco); si no existe, valores integrados. */
    Gui gui(Player p, String menu, Component defTitle, int defRows, Set<String> known, Consumer<Gui> renderer,
            TagResolver... titleVars) {
        return mf().make(p, menu, defTitle, defRows, Material.BLACK_STAINED_GLASS_PANE, known, renderer, titleVars);
    }

    private static ItemStack mk(MenuFile.Look look) {
        if (look.ready() != null) return look.ready();
        ItemStack it = Items.of(look.mat(), look.name(), look.lore());
        return look.glow() ? Items.glow(it, true) : it;
    }

    /**
     * Coloca un botón integrado. Si menus/<menu>.yml lo menciona se aplican sus ajustes (slot/slots, material, nombre, lore,
     * brillo, permisos, condiciones, sonido, enabled); si no, va en su posición habitual.
     */
    void put(Gui g, Player p, String menu, String id, int defSlot, MenuFile.Look look, Consumer<ClickType> action,
             TagResolver... extra) {
        // el menú admin revalida el permiso en cada click (ocultar un botón no es protección)
        final Consumer<ClickType> act = (action != null && menu.equals("admin") && !id.equals("back") && !id.equals("close"))
                ? c -> {
                    if (p.hasPermission("sourcechat.admin")) action.accept(c);
                }
                : action;
        MenuFile.Item e = mf().elem(menu, id);
        if (e == null) {
            g.set(defSlot, mk(look), act);
            return;
        }
        if (!mf().visible(p, e)) return;
        ItemStack it = mf().render(p, e, look, extra);
        Consumer<ClickType> wrapped = act == null ? null : c -> {
            if (mf().allowClick(p, menu, e)) act.accept(c);
        };
        int[] slots = e.slots().length > 0 ? e.slots() : new int[]{defSlot};
        for (int s : slots) g.set(s, it.clone(), wrapped);
    }

    /** Posiciones del archivo para un grupo de ítems (flags, items...). Devuelve null si el grupo está oculto. */
    int[] area(Player p, String menu, String id, int[] def) {
        MenuFile.Item e = mf().elem(menu, id);
        if (e == null) return def;
        if (!mf().visible(p, e)) return null;
        return e.slots().length > 0 ? e.slots() : def;
    }

    MenuFile.Look look(Material m, Component name, List<Component> lore) {
        return MenuFile.Look.of(m, name, lore);
    }

    // ================================================================ INICIO

    /** Menú de inicio: usa menu.yml (menu "hub") y si no está disponible o falla, el diseño integrado. */
    void openHub(Player p) {
        MenuFile mf = plugin.menuFile();
        if (mf != null && mf.openCustom(p, "hub")) return;
        openHubBuiltin(p);
    }

    void openHubBuiltin(Player p) {
        gui(p, "hub", t(p, "menu-hub-title"), 5, Set.of(), g -> {
            Profile pr = plugin.profiles().of(p);
            // La tienda vive en SourceCosmetics: el botón solo aparece si ese plugin está instalado.
            if (shopInstalled()) {
                put(g, p, "hub", "shop", 10, btn(p, Material.ENDER_CHEST, "menu-hub-shop"), c -> {
                    click(p);
                    openShop(p);
                });
            }
            put(g, p, "hub", "prefs", 12, btn(p, Material.COMPARATOR, "menu-hub-prefs"), c -> {
                click(p);
                openPrefs(p);
            });
            put(g, p, "hub", "language", 14, MenuFile.Look.ready(flag(p, plugin.lang().of(p), true, "menu-hub-lang")), c -> {
                click(p);
                openLang(p);
            });
            put(g, p, "hub", "games", 16, btn(p, Material.FIREWORK_ROCKET, "menu-hub-games",
                    Placeholder.unparsed("wins", String.valueOf(pr.wins))), c -> {
                click(p);
                if (plugin.games() == null) disabled(p);
                else openGames(p);
            });
            put(g, p, "hub", "nick", 28, btn(p, Material.NAME_TAG, "menu-hub-nick"), c -> {
                click(p);
                if (!p.hasPermission("sourcechat.nick")) {
                    plugin.messageService().send(p, MessageRequest.prefixed("no-permission"));
                } else if (c.isRightClick()) {
                    plugin.names().resetNick(p, p);
                    g.render();
                } else {
                    plugin.prompts().ask(p, "prompt-nick", text -> plugin.names().setNick(p, p, text));
                }
            });
            put(g, p, "hub", "help", 30, btn(p, Material.BOOK, "menu-hub-help"), c -> {
                p.closeInventory();
                plugin.messageService().send(p, MessageRequest.of("help"));
            });
            if (p.hasPermission("sourcechat.mod")) {
                put(g, p, "hub", "admin", 32, btn(p, Material.COMMAND_BLOCK, "menu-hub-admin"), c -> {
                    click(p);
                    openAdmin(p);
                });
            }
            put(g, p, "hub", "close", 34, btn(p, Material.BARRIER, "menu-hub-close"), c -> p.closeInventory());
        }).open();
    }

    // ================================================================ GAMES HUB

    void openGames(Player p) {
        GameManager gm = plugin.games();
        if (gm == null) {
            disabled(p);
            return;
        }
        gui(p, "games", t(p, "menu-games-title"), 5, GAMES_IDS, g -> {
            Profile pr = plugin.profiles().of(p);
            String kind = gm.hubKind(p), diff = gm.hubDiff(p);
            TagResolver kindR = Placeholder.parsed("kind", st().raw(p, "game-title-" + kind));
            TagResolver diffR = Placeholder.parsed("difficulty", st().raw(p, "difficulty-" + diff));

            put(g, p, "games", "start", 10, btn(p, Material.LIME_DYE, "menu-games-start", kindR, diffR), c -> {
                var err = gm.hubStart(p);
                if (err != null) {
                    plugin.sounds().play(p, "error");
                    p.sendMessage(err);
                } else {
                    p.closeInventory();
                }
            }, kindR, diffR);
            put(g, p, "games", "kind", 11, btn(p, Material.COMPASS, "menu-games-kind", kindR), c -> {
                gm.cycleKind(p, c.isRightClick() ? -1 : 1);
                g.render();
            }, kindR);
            put(g, p, "games", "difficulty", 12, btn(p, Material.REDSTONE_TORCH, "menu-games-diff", diffR), c -> {
                gm.cycleDiff(p, c.isRightClick() ? -1 : 1);
                g.render();
            }, diffR);

            TagResolver[] statVars = {Placeholder.unparsed("wins", String.valueOf(pr.wins)),
                    Placeholder.unparsed("points", String.valueOf(pr.points)),
                    Placeholder.unparsed("streak", String.valueOf(pr.streak)),
                    Placeholder.unparsed("best", String.valueOf(pr.bestStreak))};
            put(g, p, "games", "stats", 14, btn(p, Material.PAPER, "menu-games-stats", statVars), null, statVars);

            List<Component> rew = new ArrayList<>(plugin.messages().lines(p, "menu-games-rewards-lore"));
            for (String d : gm.difficulties()) {
                rew.add(t(p, "menu-games-reward-line", Placeholder.parsed("difficulty", st().raw(p, "difficulty-" + d)),
                        Placeholder.unparsed("coins", plugin.eco().fmt(gm.rewardFor(d))),
                        Placeholder.unparsed("seconds", String.valueOf(gm.secondsFor(d)))));
            }
            put(g, p, "games", "rewards", 15, look(Material.CHEST, t(p, "menu-games-rewards-name"), rew), null);

            List<Component> ch = new ArrayList<>(plugin.messages().lines(p, "menu-games-challenges-lore"));
            boolean allDone = true;
            for (boolean weekly : new boolean[]{false, true}) {
                GameManager.Chal c = gm.chal(pr, weekly);
                allDone &= c.claimed();
                ch.add(t(p, "menu-games-chal-line", Placeholder.parsed("challenge", st().raw(p, weekly ? "challenge-weekly" : "challenge-daily")),
                        Placeholder.unparsed("progress", String.valueOf(Math.min(c.progress(), c.target()))),
                        Placeholder.unparsed("target", String.valueOf(c.target())),
                        Placeholder.unparsed("coins", plugin.eco().fmt(c.coins())),
                        Placeholder.parsed("state", st().raw(p, c.claimed() ? "challenge-claimed" : "challenge-open"))));
            }
            put(g, p, "games", "challenges", 16, look(Material.TARGET, t(p, "menu-games-challenges-name"), ch).glow(allDone), c -> {
                click(p);
                openChallenges(p);
            });

            double bm = gm.boosterMult(pr);
            List<Component> bl = new ArrayList<>();
            if (bm > 1.0) {
                bl.addAll(plugin.messages().lines(p, "menu-games-booster-active", Placeholder.unparsed("mult", String.format(java.util.Locale.ROOT, "%.2f", bm)),
                        Placeholder.unparsed("time", GameManager.dur(gm.boosterLeft(pr)))));
            } else {
                bl.addAll(plugin.messages().lines(p, "menu-games-booster-none"));
            }
            put(g, p, "games", "booster", 20, look(Material.BLAZE_POWDER, t(p, "menu-games-booster-name"), bl).glow(bm > 1.0), null);

            List<Component> top = new ArrayList<>(plugin.messages().lines(p, "menu-games-top-lore"));
            List<String[]> rows = gm.topList(5);
            if (rows.isEmpty()) top.add(t(p, "game-top-empty"));
            for (int i = 0; i < rows.size(); i++) {
                top.add(t(p, "game-top-line", Placeholder.unparsed("pos", String.valueOf(i + 1)),
                        Placeholder.unparsed("player", rows.get(i)[0]), Placeholder.unparsed("wins", rows.get(i)[1])));
            }
            put(g, p, "games", "top", 24, look(Material.GOLDEN_HELMET, t(p, "menu-games-top-name"), top), c -> {
                p.closeInventory();
                gm.top(p);
            });
            back(g, p, "games", 40, () -> openHub(p));
        }).open();
    }

    /** Libro de desafíos diarios y semanales con progreso, recompensa y cuenta atrás. */
    void openChallenges(Player p) {
        GameManager gm = plugin.games();
        if (gm == null) {
            disabled(p);
            return;
        }
        gui(p, "challenges", t(p, "menu-challenges-title"), 3, CHALLENGES_IDS, g -> {
            Profile pr = plugin.profiles().of(p);
            for (boolean weekly : new boolean[]{false, true}) {
                GameManager.Chal c = gm.chal(pr, weekly);
                int progress = Math.min(c.progress(), c.target());
                int percent = (int) Math.round(progress * 100.0 / Math.max(1, c.target()));
                int filled = (int) Math.round(percent / 10.0);
                String bar = "<green>" + "▰".repeat(Math.max(0, Math.min(10, filled)))
                        + "<dark_gray>" + "▱".repeat(10 - Math.max(0, Math.min(10, filled)));
                String period = weekly ? "weekly" : "daily";
                List<Component> lore = new ArrayList<>(plugin.messages().lines(p, "menu-challenges-" + period + "-lore"));
                lore.add(t(p, "menu-challenges-progress",
                        Placeholder.parsed("bar", bar),
                        Placeholder.unparsed("progress", String.valueOf(progress)),
                        Placeholder.unparsed("target", String.valueOf(c.target())),
                        Placeholder.unparsed("percent", String.valueOf(percent))));
                lore.add(t(p, "menu-challenges-reward",
                        Placeholder.unparsed("coins", plugin.eco().fmt(c.coins())),
                        Placeholder.unparsed("points", String.valueOf(Math.max(0, gm.gc().getLong("challenges." + period + ".points", 0))))));
                lore.add(t(p, "menu-challenges-reset",
                        Placeholder.unparsed("time", GameManager.dur(gm.challengeResetMillis(weekly)))));
                lore.add(t(p, "menu-challenges-state",
                        Placeholder.parsed("state", st().raw(p, c.claimed() ? "challenge-claimed"
                                : progress >= c.target() ? "challenge-ready" : "challenge-open"))));
                lore.addAll(plugin.messages().lines(p, "menu-challenges-click-hint"));
                Material icon = weekly ? Material.KNOWLEDGE_BOOK : Material.CLOCK;
                put(g, p, "challenges", period, weekly ? 15 : 11,
                        look(icon, t(p, "menu-challenges-" + period + "-name"), lore)
                                .glow(c.claimed() || progress >= c.target()),
                        clickType -> {
                            if (progress >= c.target() && !c.claimed()) {
                                if (gm.claimChallenge(p, weekly)) click(p);
                                g.render();
                            } else {
                                click(p);
                                plugin.messageService().send(p, MessageRequest.prefixed(c.claimed() ? "challenge-already-claimed" : "challenge-not-ready"));
                            }
                        });
            }
            List<Component> info = plugin.messages().lines(p, "menu-challenges-info-lore");
            put(g, p, "challenges", "info", 13,
                    look(Material.BOOK, t(p, "menu-challenges-info-name"), info), null);
            back(g, p, "challenges", 22, () -> openGames(p));
        }).open();
    }

    // ================================================================ PREFERENCIAS

    void openPrefs(Player p) {
        gui(p, "prefs", t(p, "menu-prefs-title"), 3, PREFS_IDS, g -> {
            Profile pr = plugin.profiles().of(p);
            toggle(g, p, "mentions", 10, Material.BELL, "menu-prefs-mentions", pr.mentions, () -> pr.mentions = !pr.mentions);
            toggle(g, p, "sounds", 12, Material.NOTE_BLOCK, "menu-prefs-sounds", pr.sounds, () -> pr.sounds = !pr.sounds);
            toggle(g, p, "messages", 14, Material.WRITABLE_BOOK, "menu-prefs-messages", pr.messages, () -> pr.messages = !pr.messages);
            toggle(g, p, "chat", 16, Material.SPYGLASS, "menu-prefs-chat", pr.chat, () -> pr.chat = !pr.chat);
            back(g, p, "prefs", 22, () -> openHub(p));
        }).open();
    }

    private void toggle(Gui g, Player p, String id, int slot, Material m, String key, boolean on, Runnable flip) {
        List<Component> lore = new ArrayList<>(plugin.messages().lines(p, key + "-lore"));
        lore.add(Component.empty());
        lore.add(t(p, on ? "menu-on" : "menu-off"));
        put(g, p, "prefs", id, slot, look(m, t(p, key + "-name"), lore).glow(on), c -> {
            flip.run();
            plugin.profiles().touch();
            click(p);
            g.render();
        }, Placeholder.parsed("state", st().raw(p, on ? "menu-on" : "menu-off")));
    }

    // ================================================================ IDIOMA

    ItemStack flag(Player p, String code, boolean current, String keyPrefix) {
        Lang.Meta m = plugin.lang().meta(code);
        Component name = Text.MM.deserialize(m.name());
        List<Component> lore = new ArrayList<>();
        if (keyPrefix.equals("menu-hub-lang")) {
            lore.addAll(plugin.messages().lines(p, "menu-hub-lang-lore", Placeholder.unparsed("language", Styler.plain(m.name(), 30))));
        } else {
            lore.add(t(p, current ? "menu-lang-current" : "menu-lang-click"));
            if (p.hasPermission("sourcechat.admin")) lore.add(t(p, "menu-lang-admin"));
        }
        ItemStack it;
        if (m.flag() != null && !m.flag().isBlank()) {
            it = Items.head(m.flag(), name, lore);
        } else {
            Material icon = m.icon() == null ? null : Material.matchMaterial(m.icon());
            it = Items.of(icon != null ? icon : Material.WHITE_BANNER, name, lore);
        }
        return current ? Items.glow(it, true) : it;
    }

    void openLang(Player p) {
        gui(p, "lang", t(p, "menu-lang-title"), 4, LANG_IDS, g -> {
            List<String> codes = plugin.lang().codes();
            int[] slots = area(p, "lang", "flags", LANG_SLOTS);
            String cur = plugin.lang().of(p);
            for (int i = 0; slots != null && i < codes.size() && i < slots.length; i++) {
                String code = codes.get(i);
                g.set(slots[i], flag(p, code, code.equals(cur), "menu-lang"), c -> {
                    click(p);
                    String shown = Styler.plain(plugin.lang().meta(code).name(), 30);
                    if (c.isRightClick() && p.hasPermission("sourcechat.admin")) {
                        plugin.getConfig().set("language.default", code);
                        plugin.saveConfig();
                        plugin.lang().load();
                        plugin.messageService().send(p, MessageRequest.prefixed("language-default-set")
                                .with(MessageRequest.Argument.untrustedText("language", shown)));
                    } else {
                        plugin.profiles().of(p).lang = code;
                        plugin.profiles().touch();
                        plugin.messageService().send(p, MessageRequest.prefixed("language-set")
                                .with(MessageRequest.Argument.untrustedText("language", shown)));
                    }
                    openLang(p);
                });
            }
            back(g, p, "lang", 31, () -> openHub(p));
        }).open();
    }

    // ================================================================ TIENDA (SourceCosmetics)

    /** true si hay un plugin que ofrece el comando /cosmetics (SourceCosmetics). */
    boolean shopInstalled() {
        return Bukkit.getPluginManager().isPluginEnabled("SourceCosmetics") && Bukkit.getCommandMap().getCommand("cosmetics") != null;
    }

    /** Abre la tienda de SourceCosmetics (el jugador ejecuta /cosmetics). Si no está instalado, avisa. */
    void openShop(Player p) {
        if (!shopInstalled()) {
            plugin.messageService().send(p, MessageRequest.prefixed("shop-missing"));
            return;
        }
        p.closeInventory();
        p.performCommand("cosmetics");
    }

    // ================================================================ PANEL ADMIN / STAFF

    void openAdmin(Player p) {
        if (!p.hasPermission("sourcechat.mod")) {
            plugin.messageService().send(p, MessageRequest.prefixed("no-permission"));
            return;
        }
        gui(p, "admin", t(p, "menu-admin-title"), 6, ADMIN_IDS, g -> {
            boolean admin = p.hasPermission("sourcechat.admin");
            ChatState state = plugin.state();

            for (int i = 0; i < MODULES.length; i++) {
                String m = MODULES[i];
                boolean on = st().module(m);
                List<Component> lore = new ArrayList<>(plugin.messages().lines(p, "module-" + m + "-desc"));
                lore.add(Component.empty());
                lore.add(t(p, on ? "menu-on" : "menu-off"));
                put(g, p, "admin", "module-" + m, MODULE_SLOTS[i], look(on ? Material.LIME_DYE : Material.GRAY_DYE,
                        t(p, "module-" + m), lore).glow(on), c -> {
                    if (!admin) {
                        plugin.messageService().send(p, MessageRequest.prefixed("no-permission"));
                        return;
                    }
                    click(p);
                    plugin.setModule(m, !on);
                    g.render();
                }, Placeholder.parsed("state", st().raw(p, on ? "menu-on" : "menu-off")));
            }

            put(g, p, "admin", "filter-gui", 23, btn(p, Material.HOPPER, "menu-admin-filter-gui"), c -> {
                if (plugin.filters() == null) disabled(p);
                else plugin.filters().openAdminGui(p);
            });
            put(g, p, "admin", "lock", 28, btn(p, Material.IRON_DOOR, "menu-admin-lock").glow(state.locked), c -> {
                state.locked = !state.locked;
                plugin.messageService().broadcastDefault(MessageRequest.prefixed(state.locked ? "lock-on" : "lock-off")
                        .with(MessageRequest.Argument.untrustedText("player", p.getName())));
                click(p);
                g.render();
            });
            put(g, p, "admin", "slow", 29, btn(p, Material.CLOCK, "menu-admin-slow", Placeholder.unparsed("seconds", String.valueOf(state.slowSeconds))), c -> {
                int next = SLOW_STEPS[0];
                for (int i = 0; i < SLOW_STEPS.length; i++) {
                    if (SLOW_STEPS[i] == state.slowSeconds) {
                        next = SLOW_STEPS[(i + 1) % SLOW_STEPS.length];
                        break;
                    }
                }
                state.slowSeconds = next;
                MessageRequest slowNotice = next == 0 ? MessageRequest.prefixed("slow-off")
                        : MessageRequest.prefixed("slow-on")
                                .with(MessageRequest.Argument.untrustedText("seconds", String.valueOf(next)));
                plugin.messageService().broadcastDefault(slowNotice);
                click(p);
                g.render();
            }, Placeholder.unparsed("seconds", String.valueOf(state.slowSeconds)));
            put(g, p, "admin", "clear", 30, btn(p, Material.BUCKET, "menu-admin-clear"), c -> {
                Component blank = Component.text("\n".repeat(100));
                for (Player o : Bukkit.getOnlinePlayers()) if (!o.hasPermission("sourcechat.bypass.clear")) o.sendMessage(blank);
                plugin.messageService().broadcastDefault(MessageRequest.prefixed("clearchat-done")
                        .with(MessageRequest.Argument.untrustedText("player", p.getName())));
            });
            boolean spying = state.spies.contains(p.getUniqueId());
            put(g, p, "admin", "spy", 31, btn(p, Material.ENDER_EYE, "menu-admin-spy").glow(spying), c -> {
                if (!state.spies.remove(p.getUniqueId())) state.spies.add(p.getUniqueId());
                click(p);
                g.render();
            });
            put(g, p, "admin", "gamestart", 32, btn(p, Material.FIREWORK_ROCKET, "menu-admin-gamestart"), c -> {
                if (plugin.games() == null) disabled(p);
                else plugin.messageService().send(p, MessageRequest.prefixed(plugin.games().startGame(true) ? "game-started-admin" : "game-already"));
            });
            put(g, p, "admin", "gamestop", 33, btn(p, Material.TNT, "menu-admin-gamestop"), c -> {
                if (plugin.games() == null) disabled(p);
                else plugin.messageService().send(p, MessageRequest.prefixed(plugin.games().stopGame() ? "game-stopped" : "game-none"));
            });
            put(g, p, "admin", "broadcast", 34, btn(p, Material.BELL, "menu-admin-broadcast"), c ->
                    plugin.prompts().ask(p, "prompt-broadcast", text ->
                            plugin.messageService().broadcastDefault(MessageRequest.of("broadcast-format")
                                    .with(MessageRequest.Argument.trustedMarkup("message", text)))));

            if (admin) {
                put(g, p, "admin", "reload", 49, btn(p, Material.REPEATER, "menu-admin-reload"), c -> {
                    plugin.reloadAll();
                    plugin.messageService().send(p, MessageRequest.prefixed("reloaded"));
                    openAdmin(p);
                });
            }
            back(g, p, "admin", 45, () -> openHub(p));
            put(g, p, "admin", "close", 53, btn(p, Material.BARRIER, "menu-hub-close"), c -> p.closeInventory());
        }).open();
    }
}
