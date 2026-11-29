package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Menús definidos en menu.yml (estructura al estilo DeluxeMenus). Cada ítem tiene material, nombre, lore, slot, model-data,
 * brillo, permisos, condiciones, sonido y acciones. Los permisos y condiciones se validan al hacer click (no basta con ocultar el botón),
 * y solo existen acciones de una lista fija: nada de texto libre ejecutado como comando privilegiado.
 * Si el archivo falla o un menú no existe, se usa el diseño integrado.
 */
final class MenuFile {

    private record Item(String id, int slot, Material material, String name, List<String> lore, int model, boolean glow,
                        String head, boolean flag, String viewPerm, String clickPerm, List<String> conditions, String sound,
                        List<String> any, List<String> left, List<String> right) {
    }

    private record Def(String name, String title, int rows, Material background, List<Item> items) {
    }

    private final SourceChat plugin;
    private volatile Map<String, Def> menus = Map.of();
    private volatile boolean allowConsole;
    private volatile Map<String, String> texts = Map.of();
    private volatile Map<String, Material> materials = Map.of();

    MenuFile(SourceChat plugin) {
        this.plugin = plugin;
    }

    /** Texto sustituto para una clave de lang de un menú integrado (null si no hay). */
    String text(String key) {
        return texts.get(key);
    }

    Material material(String key) {
        return materials.get(key);
    }

    boolean has(String name) {
        return menus.containsKey(name.toLowerCase(Locale.ROOT));
    }

    List<String> names() {
        return new ArrayList<>(menus.keySet());
    }

    void load() {
        YamlConfiguration y = Cfg.load(plugin, "menu.yml");
        Map<String, Def> out = new LinkedHashMap<>();
        if (!y.getBoolean("enabled", true)) {
            menus = Map.of();
            return;
        }
        allowConsole = y.getBoolean("allow-console-actions", false);
        // Cambios a los menús integrados: textos (cualquier clave menu-*) y materiales de botones.
        Map<String, String> tx = new LinkedHashMap<>();
        ConfigurationSection ot = y.getConfigurationSection("overrides.text");
        if (ot != null) for (String k : ot.getKeys(false)) if (k.startsWith("menu-") && ot.isString(k)) tx.put(k, ot.getString(k, ""));
        Map<String, Material> mt = new LinkedHashMap<>();
        ConfigurationSection om = y.getConfigurationSection("overrides.material");
        if (om != null) {
            for (String k : om.getKeys(false)) {
                Material m = Material.matchMaterial(om.getString(k, ""));
                if (m != null && m.isItem() && k.startsWith("menu-")) mt.put(k, m);
                else plugin.getLogger().warning("menu.yml: overrides.material." + k + " no es válido y se ignora.");
            }
        }
        texts = tx;
        materials = mt;
        ConfigurationSection root = y.getConfigurationSection("menus");
        if (root != null) {
            for (String name : root.getKeys(false)) {
                try {
                    Def d = parse(name.toLowerCase(Locale.ROOT), root.getConfigurationSection(name));
                    if (d != null) out.put(d.name(), d);
                } catch (RuntimeException ex) {
                    plugin.getLogger().warning("menu.yml: el menú '" + name + "' tiene errores y se ignora (" + ex.getMessage() + ").");
                }
            }
        }
        menus = out;
    }

    private Def parse(String name, ConfigurationSection c) {
        if (c == null) return null;
        int rows = Math.max(1, Math.min(6, c.getInt("rows", 3)));
        Material bg = c.getString("background", "").isBlank() ? null : Material.matchMaterial(c.getString("background", ""));
        List<Item> items = new ArrayList<>();
        ConfigurationSection is = c.getConfigurationSection("items");
        if (is != null) {
            for (String id : is.getKeys(false)) {
                ConfigurationSection i = is.getConfigurationSection(id);
                if (i == null) continue;
                int slot = i.getInt("slot", -1);
                if (slot < 0 || slot >= rows * 9) {
                    plugin.getLogger().warning("menu.yml: " + name + "." + id + " tiene un slot fuera del menú (0-" + (rows * 9 - 1) + ").");
                    continue;
                }
                Material m = Material.matchMaterial(i.getString("material", "STONE"));
                if (m == null || !m.isItem()) {
                    plugin.getLogger().warning("menu.yml: " + name + "." + id + " usa un material inválido.");
                    continue;
                }
                List<String> acts = new ArrayList<>();
                for (String key : new String[]{"actions", "left-actions", "right-actions"}) {
                    for (String a : list(i, key)) {
                        if (!validAction(a)) {
                            plugin.getLogger().warning("menu.yml: " + name + "." + id + " tiene una acción desconocida: " + a);
                        }
                    }
                }
                items.add(new Item(id, slot, m, i.getString("name", ""), list(i, "lore"), i.getInt("model-data", 0),
                        i.getBoolean("glow", false), i.getString("head", ""), i.getBoolean("flag", false),
                        i.getString("view-permission", ""), i.getString("click-permission", ""), list(i, "conditions"),
                        i.getString("sound", ""), list(i, "actions"), list(i, "left-actions"), list(i, "right-actions")));
                acts.clear();
            }
        }
        return new Def(name, c.getString("title", name), rows, bg, items);
    }

    private static List<String> list(ConfigurationSection s, String key) {
        if (s.isList(key)) return s.getStringList(key);
        String v = s.getString(key, "");
        return v == null || v.isEmpty() ? List.of() : List.of(v);
    }

    private static boolean validAction(String a) {
        if (a == null || !a.startsWith("[") || a.indexOf(']') < 0) return false;
        String tag = a.substring(1, a.indexOf(']')).toLowerCase(Locale.ROOT);
        return switch (tag) {
            case "close", "menu", "message", "sound", "command", "console", "nick", "nickreset", "help", "refresh" -> true;
            default -> false;
        };
    }

    // ------------------------------------------------------------ abrir

    /** Abre un menú de menu.yml. Devuelve false si no existe (para usar el diseño integrado). */
    boolean openCustom(Player p, String name) {
        Def d = menus.get(name.toLowerCase(Locale.ROOT));
        if (d == null) return false;
        try {
            new Gui(p, text(p, d.title(), vars(p)), d.rows(), g -> {
                for (Item it : d.items()) {
                    if (!it.viewPerm().isEmpty() && !p.hasPermission(it.viewPerm())) continue;
                    if (!conds(p, it.conditions())) continue;
                    g.set(it.slot(), build(p, it), c -> run(p, it, c, g));
                }
            }).background(d.background()).open();
            return true;
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("menu.yml: error al abrir el menú '" + name + "' (" + ex.getMessage() + "); se usa el diseño integrado.");
            return false;
        }
    }

    /** Abre un menú por nombre: primero menu.yml y luego los integrados. */
    void open(Player p, String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (openCustom(p, n)) return;
        Menus m = plugin.menus();
        switch (n) {
            case "hub" -> m.openHubBuiltin(p);
            case "shop" -> {
                if (plugin.cosmetics() == null) p.sendMessage(plugin.settings().msg(p, "module-disabled"));
                else m.openShop(p);
            }
            case "prefs" -> m.openPrefs(p);
            case "lang" -> m.openLang(p);
            case "games" -> m.openGames(p);
            case "admin" -> m.openAdmin(p);
            case "arcade" -> m.openArcade(p);
            default -> p.sendMessage(plugin.settings().msg(p, "menu-unknown"));
        }
    }

    private TagResolver[] vars(Player p) {
        Profile pr = plugin.profiles().of(p);
        return new TagResolver[]{
                Placeholder.unparsed("player", p.getName()),
                Placeholder.unparsed("coins", plugin.eco().fmt(plugin.eco().balance(p))),
                Placeholder.unparsed("wins", String.valueOf(pr.wins)),
                Placeholder.unparsed("points", String.valueOf(pr.points)),
                Placeholder.unparsed("streak", String.valueOf(pr.streak)),
                Placeholder.unparsed("online", String.valueOf(Bukkit.getOnlinePlayers().size())),
                Placeholder.unparsed("language", Styler.plain(plugin.lang().meta(plugin.lang().of(p)).name(), 30))
        };
    }

    private Component text(Player p, String s, TagResolver[] r) {
        if (s.startsWith("lang:")) return plugin.settings().fmt(p, s.substring(5), r);
        return Text.MM.deserialize(s, r);
    }

    private ItemStack build(Player p, Item it) {
        TagResolver[] r = vars(p);
        if (it.flag()) return plugin.menus().flag(p, plugin.lang().of(p), true, "menu-hub-lang");
        Component name = it.name().isEmpty() ? Component.empty() : text(p, it.name(), r);
        List<Component> lore = new ArrayList<>();
        for (String l : it.lore()) {
            if (l.startsWith("lang:")) lore.addAll(plugin.settings().lines(p, l.substring(5), r));
            else lore.add(Text.MM.deserialize(l, r));
        }
        ItemStack stack = it.head().isBlank() ? Items.of(it.material(), name, lore) : Items.head(it.head(), name, lore);
        if (it.model() > 0) {
            try {
                ItemMeta meta = stack.getItemMeta();
                if (meta != null) {
                    meta.setCustomModelData(it.model());
                    stack.setItemMeta(meta);
                }
            } catch (Throwable ignored) {
                // la versión del servidor no admite este método: se omite
            }
        }
        return it.glow() ? Items.glow(stack, true) : stack;
    }

    // ------------------------------------------------------------ condiciones y acciones

    private boolean conds(Player p, List<String> conds) {
        for (String c : conds) {
            boolean neg = c.startsWith("!");
            String x = neg ? c.substring(1) : c;
            int i = x.indexOf(':');
            if (i < 0) continue;
            String k = x.substring(0, i).toLowerCase(Locale.ROOT), v = x.substring(i + 1).trim();
            boolean ok = switch (k) {
                case "permission" -> p.hasPermission(v);
                case "module" -> plugin.settings().module(v);
                case "world" -> p.getWorld().getName().equalsIgnoreCase(v);
                default -> true;
            };
            if (ok == neg) return false;
        }
        return true;
    }

    private void run(Player p, Item it, ClickType click, Gui g) {
        // Se vuelve a validar aquí: ocultar el botón no es una protección.
        if (!it.viewPerm().isEmpty() && !p.hasPermission(it.viewPerm())) return;
        if (!conds(p, it.conditions())) return;
        if (!it.clickPerm().isEmpty() && !p.hasPermission(it.clickPerm())) {
            plugin.sounds().play(p, "error");
            p.sendMessage(plugin.settings().msg(p, "no-permission"));
            return;
        }
        if (!it.sound().isEmpty()) Sounds.raw(p, it.sound());
        List<String> acts = new ArrayList<>(it.any());
        acts.addAll(click.isRightClick() ? it.right() : it.left());
        for (String a : acts) exec(p, a, g);
    }

    private void exec(Player p, String a, Gui g) {
        if (!validAction(a)) return;
        int i = a.indexOf(']');
        String tag = a.substring(1, i).toLowerCase(Locale.ROOT);
        String arg = a.substring(i + 1).trim();
        switch (tag) {
            case "close" -> p.closeInventory();
            case "menu" -> {
                if (!arg.isEmpty()) open(p, arg);
            }
            case "message" -> p.sendMessage(Text.MM.deserialize(arg, vars(p)));
            case "sound" -> Sounds.raw(p, arg);
            case "command" -> {
                String cmd = arg.replace("%player%", p.getName());
                if (cmd.startsWith("/")) cmd = cmd.substring(1);
                if (!cmd.isBlank()) p.performCommand(cmd);
            }
            case "console" -> {
                if (!allowConsole) {
                    plugin.getLogger().warning("menu.yml: acción [console] bloqueada (allow-console-actions: false).");
                } else if (!arg.isBlank()) {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), arg.replace("%player%", p.getName()));
                }
            }
            case "nick" -> {
                if (!p.hasPermission("sourcechat.nick")) p.sendMessage(plugin.settings().msg(p, "no-permission"));
                else plugin.prompts().ask(p, "prompt-nick", text -> plugin.names().setNick(p, p, text));
            }
            case "nickreset" -> {
                if (!p.hasPermission("sourcechat.nick")) {
                    p.sendMessage(plugin.settings().msg(p, "no-permission"));
                } else {
                    plugin.names().resetNick(p, p);
                    g.render();
                }
            }
            case "help" -> {
                p.closeInventory();
                p.sendMessage(plugin.settings().fmt(p, "help"));
            }
            case "refresh" -> g.render();
            default -> {
            }
        }
    }
}
