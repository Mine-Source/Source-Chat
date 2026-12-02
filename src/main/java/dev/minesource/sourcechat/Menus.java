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
 * Todos los menús: inicio, preferencias, idioma (con banderas), juegos, arcade, tienda de cosméticos y panel de administración.
 * Cada menú lee su archivo de menus/ (tipo de inventario, filas, título, relleno y la posición/aspecto de cada botón); la lógica
 * (qué hace cada botón) está aquí. Si el archivo no existe se usan los valores integrados.
 */
final class Menus {

    static final Set<String> PREFS_IDS = Set.of("mentions", "sounds", "messages", "chat", "back");
    static final Set<String> LANG_IDS = Set.of("flags", "back");
    static final Set<String> GAMES_IDS = Set.of("start", "kind", "difficulty", "stats", "rewards", "challenges", "booster",
            "arcade", "top", "back");
    static final Set<String> SHOP_IDS = Set.of("prefix", "tag", "namecolor", "chatcolor", "joinmsg", "quitmsg", "jointitle",
            "coins", "back");
    static final Set<String> CATEGORY_IDS = Set.of("items", "back", "prev", "page", "next", "unequip");
    static final Set<String> CONFIRM_IDS = Set.of("yes", "item", "no");
    static final Set<String> ARCADE_IDS = Set.of("memory", "lights", "slide", "colors", "mole", "gift", "pattern", "reaction",
            "slots", "roulette", "blackjack", "difficulty", "bet", "cap", "back");
    private static final Set<String> ADMIN_IDS = Set.of("module-cosmetics", "module-namesync", "module-games",
            "module-announcements", "module-discord", "module-tokens", "module-mentions", "module-joinquit", "module-filters",
            "lock", "slow", "clear", "spy", "gamestart", "gamestop", "broadcast", "quick-prefix", "quick-tag",
            "quick-namecolor", "quick-chatcolor", "quick-joinmsg", "quick-quitmsg", "quick-jointitle", "reload", "back", "close");
    private static final int[] LANG_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25};
    private static final int[] CATEGORY_SLOTS = new int[28];

    static {
        for (int i = 0; i < 28; i++) CATEGORY_SLOTS[i] = (1 + i / 7) * 9 + 1 + i % 7;
    }

    private static final String[] MODULES = {"cosmetics", "namesync", "games", "announcements", "discord", "tokens", "mentions", "joinquit", "filters"};
    private static final int[] MODULE_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20};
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
        return st().fmt(p, key, r);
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
            lore = st().lines(p, key + "-lore", r);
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
        p.sendMessage(st().msg(p, "module-disabled"));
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
            if (mf().allowClick(p, e)) act.accept(c);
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
            put(g, p, "hub", "shop", 10, btn(p, Material.ENDER_CHEST, "menu-hub-shop"), c -> {
                click(p);
                if (plugin.cosmetics() == null) disabled(p);
                else openShop(p);
            });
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
            put(g, p, "hub", "coins", 22, btn(p, Material.GOLD_INGOT, "menu-hub-coins",
                    Placeholder.unparsed("coins", plugin.eco().fmt(plugin.eco().balance(p)))), null);
            put(g, p, "hub", "nick", 28, btn(p, Material.NAME_TAG, "menu-hub-nick"), c -> {
                click(p);
                if (!p.hasPermission("sourcechat.nick")) {
                    p.sendMessage(st().msg(p, "no-permission"));
                } else if (c.isRightClick()) {
                    plugin.names().resetNick(p, p);
                    g.render();
                } else {
                    plugin.prompts().ask(p, "prompt-nick", text -> plugin.names().setNick(p, p, text));
                }
            });
            put(g, p, "hub", "help", 30, btn(p, Material.BOOK, "menu-hub-help"), c -> {
                p.closeInventory();
                p.sendMessage(st().fmt(p, "help"));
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

            List<Component> rew = new ArrayList<>(st().lines(p, "menu-games-rewards-lore"));
            for (String d : gm.difficulties()) {
                rew.add(t(p, "menu-games-reward-line", Placeholder.parsed("difficulty", st().raw(p, "difficulty-" + d)),
                        Placeholder.unparsed("coins", plugin.eco().fmt(gm.rewardFor(d))),
                        Placeholder.unparsed("seconds", String.valueOf(gm.secondsFor(d)))));
            }
            put(g, p, "games", "rewards", 15, look(Material.CHEST, t(p, "menu-games-rewards-name"), rew), null);

            List<Component> ch = new ArrayList<>(st().lines(p, "menu-games-challenges-lore"));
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
            put(g, p, "games", "challenges", 16, look(Material.TARGET, t(p, "menu-games-challenges-name"), ch).glow(allDone), null);

            double bm = gm.boosterMult(pr);
            List<Component> bl = new ArrayList<>();
            if (bm > 1.0) {
                bl.addAll(st().lines(p, "menu-games-booster-active", Placeholder.unparsed("mult", String.format(java.util.Locale.ROOT, "%.2f", bm)),
                        Placeholder.unparsed("time", GameManager.dur(gm.boosterLeft(pr)))));
            } else {
                bl.addAll(st().lines(p, "menu-games-booster-none"));
            }
            put(g, p, "games", "booster", 20, look(Material.BLAZE_POWDER, t(p, "menu-games-booster-name"), bl).glow(bm > 1.0), null);

            List<Component> top = new ArrayList<>(st().lines(p, "menu-games-top-lore"));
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
            put(g, p, "games", "arcade", 22, btn(p, Material.NOTE_BLOCK, "menu-games-arcade"), c -> {
                click(p);
                openArcade(p);
            });
            back(g, p, "games", 40, () -> openHub(p));
        }).open();
    }

    /** Arcade de juegos en menú (Memory, Slots, Blackjack...). */
    void openArcade(Player p) {
        GameManager gm = plugin.games();
        if (gm == null || gm.arcade() == null) {
            disabled(p);
            return;
        }
        gm.arcade().open(p);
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
        List<Component> lore = new ArrayList<>(st().lines(p, key + "-lore"));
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
            lore.addAll(st().lines(p, "menu-hub-lang-lore", Placeholder.unparsed("language", Styler.plain(m.name(), 30))));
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
                        p.sendMessage(st().msg(p, "language-default-set", Placeholder.unparsed("language", shown)));
                    } else {
                        plugin.profiles().of(p).lang = code;
                        plugin.profiles().touch();
                        p.sendMessage(st().msg(p, "language-set", Placeholder.unparsed("language", shown)));
                    }
                    openLang(p);
                });
            }
            back(g, p, "lang", 31, () -> openHub(p));
        }).open();
    }

    // ================================================================ TIENDA

    void openShop(Player p) {
        Cosmetics c = plugin.cosmetics();
        if (c == null) {
            disabled(p);
            return;
        }
        gui(p, "shop", t(p, "menu-shop-title"), 5, SHOP_IDS, g -> {
            Profile pr = plugin.profiles().of(p);
            int[] slots = {10, 12, 14, 16, 20, 22, 24};
            CType[] types = CType.values();
            for (int i = 0; i < types.length; i++) {
                CType ty = types[i];
                List<Cosmetics.Item> list = c.list(ty, true);
                long owned = list.stream().filter(it -> c.owns(p, pr, it)).count();
                Cosmetics.Item eq = c.equipped(pr, ty);
                List<Component> lore = new ArrayList<>(st().lines(p, "type-" + ty.id + "-desc"));
                lore.add(Component.empty());
                lore.add(t(p, "menu-shop-count", Placeholder.unparsed("owned", String.valueOf(owned)),
                        Placeholder.unparsed("total", String.valueOf(list.size()))));
                lore.add(eq == null ? t(p, "menu-shop-none")
                        : t(p, "menu-shop-equipped", Placeholder.component("item", c.render(eq, p.getName()))));
                lore.add(Component.empty());
                lore.add(t(p, "menu-shop-open"));
                put(g, p, "shop", ty.id, slots[i], look(ty.icon, t(p, "type-" + ty.id), lore), cl -> {
                    click(p);
                    openCategory(p, ty, 0);
                }, Placeholder.unparsed("owned", String.valueOf(owned)), Placeholder.unparsed("total", String.valueOf(list.size())));
            }
            put(g, p, "shop", "coins", 4, btn(p, Material.GOLD_INGOT, "menu-hub-coins",
                    Placeholder.unparsed("coins", plugin.eco().fmt(plugin.eco().balance(p)))), null);
            back(g, p, "shop", 40, () -> openHub(p));
        }).open();
    }

    void openCategory(Player p, CType type, int page) {
        Cosmetics c = plugin.cosmetics();
        if (c == null) {
            disabled(p);
            return;
        }
        Component title = t(p, "menu-cat-title", Placeholder.unparsed("type", Styler.plain(st().raw(p, "type-" + type.id), 30)));
        gui(p, "category", title, 6, CATEGORY_IDS, g -> {
            Profile pr = plugin.profiles().of(p);
            List<Cosmetics.Item> list = c.list(type, true);
            int[] area = area(p, "category", "items", CATEGORY_SLOTS);
            int per = area == null ? 0 : Math.max(1, area.length);
            int pages = per == 0 ? 1 : Math.max(1, (list.size() + per - 1) / per);
            int pg = Math.min(Math.max(0, page), pages - 1);
            for (int i = 0; area != null && i < per; i++) {
                int idx = pg * per + i;
                if (idx >= list.size()) break;
                Cosmetics.Item it = list.get(idx);
                g.set(area[i], cosmeticIcon(p, pr, it), cl -> clickCosmetic(g, p, type, pg, it, cl));
            }
            back(g, p, "category", 45, () -> openShop(p));
            if (pg > 0) {
                put(g, p, "category", "prev", 48, look(Material.ARROW, t(p, "menu-prev"), null), cl -> openCategory(p, type, pg - 1));
            }
            put(g, p, "category", "page", 49, look(Material.PAPER, t(p, "menu-page", Placeholder.unparsed("page", String.valueOf(pg + 1)),
                    Placeholder.unparsed("pages", String.valueOf(pages))),
                    List.of(t(p, "menu-hub-coins-line", Placeholder.unparsed("coins", plugin.eco().fmt(plugin.eco().balance(p)))))), null,
                    Placeholder.unparsed("page", String.valueOf(pg + 1)), Placeholder.unparsed("pages", String.valueOf(pages)));
            if (pg < pages - 1) {
                put(g, p, "category", "next", 50, look(Material.ARROW, t(p, "menu-next"), null), cl -> openCategory(p, type, pg + 1));
            }
            put(g, p, "category", "unequip", 53, btn(p, Material.BARRIER, "menu-cat-unequip"), cl -> {
                c.unequip(p, type);
                p.sendMessage(st().msg(p, "cos-unequipped"));
                click(p);
                g.render();
            });
        }, Placeholder.unparsed("type", Styler.plain(st().raw(p, "type-" + type.id), 30))).open();
    }

    private ItemStack cosmeticIcon(Player p, Profile pr, Cosmetics.Item it) {
        Cosmetics c = plugin.cosmetics();
        Cosmetics.Item cur = c.equipped(pr, it.type());
        boolean eq = cur != null && cur.id().equals(it.id());
        boolean owns = c.owns(p, pr, it);
        List<Component> lore = new ArrayList<>();
        lore.add(t(p, "rarity-" + it.rarity()));
        lore.add(Component.empty());
        if (eq) lore.add(t(p, "menu-cos-equipped"));
        else if (owns) lore.add(t(p, "menu-cos-owned"));
        else lore.add(t(p, "menu-cos-price", Placeholder.unparsed("price", plugin.eco().fmt(it.price()))));
        lore.add(Component.empty());
        lore.addAll(st().lines(p, eq ? "menu-cos-hint-unequip" : owns ? "menu-cos-hint-equip" : "menu-cos-hint-buy"));
        return Items.glow(Items.of(it.icon(), c.render(it, p.getName()), lore), eq);
    }

    private void clickCosmetic(Gui g, Player p, CType type, int pg, Cosmetics.Item it, ClickType click) {
        Cosmetics c = plugin.cosmetics();
        if (c == null) return;
        Profile pr = plugin.profiles().of(p);
        if (click.isRightClick()) {
            c.preview(p, it);
            return;
        }
        click(p);
        Cosmetics.Item eq = c.equipped(pr, type);
        if (eq != null && eq.id().equals(it.id())) {
            c.unequip(p, type);
            p.sendMessage(st().msg(p, "cos-unequipped"));
            g.render();
        } else if (c.owns(p, pr, it)) {
            c.equip(p, it);
            p.sendMessage(st().msg(p, "cos-equipped", Placeholder.component("item", c.render(it, p.getName()))));
            g.render();
        } else {
            openConfirm(p, type, pg, it);
        }
    }

    private void openConfirm(Player p, CType type, int pg, Cosmetics.Item it) {
        Cosmetics c = plugin.cosmetics();
        if (c == null) return;
        gui(p, "confirm", t(p, "menu-confirm-title"), 3, CONFIRM_IDS, g -> {
            Profile pr = plugin.profiles().of(p);
            TagResolver price = Placeholder.unparsed("price", plugin.eco().fmt(it.price()));
            put(g, p, "confirm", "yes", 11, btn(p, Material.LIME_CONCRETE, "menu-confirm-yes", price), cl -> {
                buy(p, it);
                openCategory(p, type, pg);
            }, price);
            int[] shown = area(p, "confirm", "item", new int[]{13});
            for (int i = 0; shown != null && i < shown.length; i++) g.set(shown[i], cosmeticIcon(p, pr, it), cl -> c.preview(p, it));
            put(g, p, "confirm", "no", 15, btn(p, Material.RED_CONCRETE, "menu-confirm-no"), cl -> openCategory(p, type, pg));
        }).open();
    }

    /** Compra y (según cosmetics.auto-equip) equipa. Envía el resultado al jugador. */
    void buy(Player p, Cosmetics.Item it) {
        Cosmetics c = plugin.cosmetics();
        if (c == null) {
            disabled(p);
            return;
        }
        Component shown = c.render(it, p.getName());
        switch (c.buy(p, it)) {
            case OK -> {
                p.sendMessage(st().msg(p, "cos-bought", Placeholder.component("item", shown),
                        Placeholder.unparsed("price", plugin.eco().fmt(it.price()))));
                plugin.sounds().play(p, "purchase");
                if (plugin.getConfig().getBoolean("cosmetics.auto-equip", true)) c.equip(p, it);
            }
            case NOT_ENOUGH -> {
                plugin.sounds().play(p, "error");
                p.sendMessage(st().msg(p, "cos-not-enough",
                    Placeholder.unparsed("price", plugin.eco().fmt(it.price())),
                    Placeholder.unparsed("balance", plugin.eco().fmt(plugin.eco().balance(p)))));
            }
            case ALREADY -> p.sendMessage(st().msg(p, "cos-already"));
            case DISABLED -> p.sendMessage(st().msg(p, "cos-disabled"));
        }
    }

    // ================================================================ PANEL ADMIN / STAFF

    void openAdmin(Player p) {
        if (!p.hasPermission("sourcechat.mod")) {
            p.sendMessage(st().msg(p, "no-permission"));
            return;
        }
        gui(p, "admin", t(p, "menu-admin-title"), 6, ADMIN_IDS, g -> {
            boolean admin = p.hasPermission("sourcechat.admin");
            ChatState state = plugin.state();

            for (int i = 0; i < MODULES.length; i++) {
                String m = MODULES[i];
                boolean on = st().module(m);
                List<Component> lore = new ArrayList<>(st().lines(p, "module-" + m + "-desc"));
                lore.add(Component.empty());
                lore.add(t(p, on ? "menu-on" : "menu-off"));
                put(g, p, "admin", "module-" + m, MODULE_SLOTS[i], look(on ? Material.LIME_DYE : Material.GRAY_DYE,
                        t(p, "module-" + m), lore).glow(on), c -> {
                    if (!admin) {
                        p.sendMessage(st().msg(p, "no-permission"));
                        return;
                    }
                    click(p);
                    plugin.setModule(m, !on);
                    g.render();
                }, Placeholder.parsed("state", st().raw(p, on ? "menu-on" : "menu-off")));
            }

            put(g, p, "admin", "lock", 28, btn(p, Material.IRON_DOOR, "menu-admin-lock").glow(state.locked), c -> {
                state.locked = !state.locked;
                Bukkit.broadcast(st().msg(state.locked ? "lock-on" : "lock-off", Placeholder.unparsed("player", p.getName())));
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
                Bukkit.broadcast(next == 0 ? st().msg("slow-off")
                        : st().msg("slow-on", Placeholder.unparsed("seconds", String.valueOf(next))));
                click(p);
                g.render();
            }, Placeholder.unparsed("seconds", String.valueOf(state.slowSeconds)));
            put(g, p, "admin", "clear", 30, btn(p, Material.BUCKET, "menu-admin-clear"), c -> {
                Component blank = Component.text("\n".repeat(100));
                for (Player o : Bukkit.getOnlinePlayers()) if (!o.hasPermission("sourcechat.bypass.clear")) o.sendMessage(blank);
                Bukkit.broadcast(st().msg("clearchat-done", Placeholder.unparsed("player", p.getName())));
            });
            boolean spying = state.spies.contains(p.getUniqueId());
            put(g, p, "admin", "spy", 31, btn(p, Material.ENDER_EYE, "menu-admin-spy").glow(spying), c -> {
                if (!state.spies.remove(p.getUniqueId())) state.spies.add(p.getUniqueId());
                click(p);
                g.render();
            });
            put(g, p, "admin", "gamestart", 32, btn(p, Material.FIREWORK_ROCKET, "menu-admin-gamestart"), c -> {
                if (plugin.games() == null) disabled(p);
                else p.sendMessage(st().msg(p, plugin.games().startGame(true) ? "game-started-admin" : "game-already"));
            });
            put(g, p, "admin", "gamestop", 33, btn(p, Material.TNT, "menu-admin-gamestop"), c -> {
                if (plugin.games() == null) disabled(p);
                else p.sendMessage(st().msg(p, plugin.games().stopGame() ? "game-stopped" : "game-none"));
            });
            put(g, p, "admin", "broadcast", 34, btn(p, Material.BELL, "menu-admin-broadcast"), c ->
                    plugin.prompts().ask(p, "prompt-broadcast", text ->
                            Bukkit.broadcast(st().fmt("broadcast-format", Placeholder.parsed("message", text)))));

            if (admin) {
                CType[] types = CType.values();
                for (int i = 0; i < types.length; i++) {
                    CType ty = types[i];
                    TagResolver typeR = Placeholder.unparsed("type", Styler.plain(st().raw(p, "type-" + ty.id), 30));
                    put(g, p, "admin", "quick-" + ty.id, 37 + i, btn(p, ty.icon, "menu-admin-quick", typeR), c -> {
                        click(p);
                        if (plugin.quick() == null) {
                            disabled(p);
                            return;
                        }
                        plugin.prompts().ask(p, ty.message ? "prompt-quick-msg" : "prompt-quick-name", text -> {
                            int n = plugin.quick().apply(ty, QuickSetup.split(ty, text));
                            p.sendMessage(st().msg(p, "quick-done", Placeholder.unparsed("count", String.valueOf(n)),
                                    Placeholder.unparsed("type", ty.id)));
                        }, typeR);
                    }, typeR);
                }
                put(g, p, "admin", "reload", 49, btn(p, Material.REPEATER, "menu-admin-reload"), c -> {
                    plugin.reloadAll();
                    p.sendMessage(st().msg(p, "reloaded"));
                    openAdmin(p);
                });
            }
            back(g, p, "admin", 45, () -> openHub(p));
            put(g, p, "admin", "close", 53, btn(p, Material.BARRIER, "menu-hub-close"), c -> p.closeInventory());
        }).open();
    }
}
