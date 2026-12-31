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
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Motor de menús por YAML. Cada archivo de menus/ es un menú (el nombre del archivo es el nombre del menú) y define:
 * tipo de inventario (cofre, tolva, mesa de crafteo...), filas, título, relleno, marco y sus ítems.
 * <p>
 * Los menús integrados (preferencias, idioma, juegos, tienda...) también se leen de aquí: el archivo cambia su aspecto y
 * la posición de cada botón y, además, se pueden añadir botones propios con acciones. Todo lo que dependa de permisos o
 * condiciones se vuelve a comprobar al hacer click (ocultar un botón no es una protección) y solo existen las acciones de
 * una lista fija: nada de texto libre ejecutado como comando privilegiado.
 * <p>
 * Si un archivo falla o un menú no existe se usa el diseño integrado y se avisa en la consola.
 */
final class MenuFile {

    /** Aspecto base de un botón integrado: lo que se ve si el archivo YAML no dice otra cosa. */
    record Look(Material mat, Component name, List<Component> lore, boolean glow, ItemStack ready) {
        static Look of(Material m, Component name, List<Component> lore) {
            return new Look(m, name, lore == null ? List.of() : lore, false, null);
        }

        static Look ready(ItemStack it) {
            return new Look(it.getType(), null, List.of(), false, it);
        }

        Look glow(boolean on) {
            return new Look(mat, name, lore, on, ready);
        }
    }

    /** Un ítem de un menú: propio (con acciones) o ajuste de un botón integrado (mismo id). */
    record Item(String id, int[] slots, Boolean enabled, Material material, int amount, String name, List<String> lore,
                int model, Boolean glow, String head, boolean flag, String viewPerm, String clickPerm,
                List<String> conditions, String sound, List<String> any, List<String> left, List<String> right) {
    }

    record Def(String name, InventoryType type, int rows, String title, Material background, Material border,
               String openSound, String permission, List<String> commands, Map<String, Item> items) {
        int size() {
            return type == InventoryType.CHEST ? rows * 9 : type.getDefaultSize();
        }
    }

    private static final Map<String, String> TYPE_ALIASES = Map.ofEntries(
            Map.entry("CRAFTING_TABLE", "WORKBENCH"), Map.entry("CRAFTING", "WORKBENCH"), Map.entry("MESA_DE_CRAFTEO", "WORKBENCH"),
            Map.entry("ENCHANTING_TABLE", "ENCHANTING"), Map.entry("BREWING_STAND", "BREWING"),
            Map.entry("SMITHING_TABLE", "SMITHING"), Map.entry("CARTOGRAPHY_TABLE", "CARTOGRAPHY"),
            Map.entry("COFRE", "CHEST"), Map.entry("TOLVA", "HOPPER"), Map.entry("DISPENSADOR", "DISPENSER"),
            Map.entry("LANZADOR", "DROPPER"), Map.entry("HORNO", "FURNACE"), Map.entry("YUNQUE", "ANVIL"));

    private static final String[] DEFAULT_MENUS = {"hub", "prefs", "lang", "games", "challenges", "arcade", "admin", "info"};

    private final SourceChat plugin;
    private volatile Map<String, Def> menus = Map.of();
    private volatile Map<String, String> commands = Map.of();
    private volatile boolean allowConsole;
    private boolean warnedConsolePermission;
    private volatile Map<String, String> texts = Map.of();
    private volatile Map<String, Material> materials = Map.of();

    MenuFile(SourceChat plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------ consultas

    /** Texto sustituto para una clave de lang de un menú integrado (overrides.text de menu.yml; null si no hay). */
    String text(String key) {
        return texts.get(key);
    }

    Material material(String key) {
        return materials.get(key);
    }

    boolean has(String name) {
        return menus.containsKey(name.toLowerCase(Locale.ROOT));
    }

    Def def(String name) {
        return menus.get(name.toLowerCase(Locale.ROOT));
    }

    /** Ajuste de un botón integrado (null si el archivo no lo menciona o no hay archivo). */
    Item elem(String menu, String id) {
        Def d = menus.get(menu);
        return d == null ? null : d.items().get(id);
    }

    List<String> names() {
        return new ArrayList<>(menus.keySet());
    }

    static boolean menuPermissionAllows(String permission, boolean hasPermission) {
        return permission == null || permission.isBlank() || hasPermission;
    }

    static boolean canRunConsoleAction(boolean enabled, String clickPermission) {
        return enabled && clickPermission != null && !clickPermission.isBlank();
    }

    static boolean hasConsoleAction(Item item) {
        if (item == null) return false;
        for (String action : item.any()) if (isConsoleAction(action)) return true;
        for (String action : item.left()) if (isConsoleAction(action)) return true;
        for (String action : item.right()) if (isConsoleAction(action)) return true;
        return false;
    }

    private static boolean isConsoleAction(String action) {
        return action != null && action.trim().regionMatches(true, 0, "[console]", 0, 9);
    }

    private void warnConsoleActionBlocked() {
        if (warnedConsolePermission) return;
        warnedConsolePermission = true;
        plugin.getLogger().warning("menús: acción [console] bloqueada; requiere allow-console-actions: true y click-permission no vacío.");
    }

    private void denyClick(Player p) {
        plugin.sounds().play(p, "error");
        plugin.messageService().send(p, MessageRequest.prefixed("no-permission"));
    }

    /** Menú que se abre con un comando definido en open-command (null si no hay). */
    String byCommand(String label) {
        return commands.get(label.toLowerCase(Locale.ROOT));
    }

    // ------------------------------------------------------------ carga

    void load() {
        YamlConfiguration y = Cfg.load(plugin, "menu.yml");
        if (!y.getBoolean("enabled", true)) {
            menus = Map.of();
            commands = Map.of();
            texts = Map.of();
            materials = Map.of();
            return;
        }
        allowConsole = y.getBoolean("allow-console-actions", false);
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

        Map<String, Def> out = new LinkedHashMap<>();
        // 1) carpeta menus/ (un archivo = un menú). Se crea con los archivos de ejemplo solo si la carpeta no existe.
        File dir = new File(plugin.getDataFolder(), "menus");
        if (!dir.exists() && !dir.mkdirs()) plugin.getLogger().warning("No se pudo crear la carpeta menus/");
        // Copia los menús nuevos al actualizar, incluso si el servidor ya tenía la carpeta menus/.
        for (String d : DEFAULT_MENUS) {
            File target = new File(dir, d + ".yml");
            if (!target.exists() && plugin.getResource("menus/" + d + ".yml") != null) {
                plugin.saveResource("menus/" + d + ".yml", false);
            }
        }
        File[] files = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files != null) {
            Arrays.sort(files);
            for (File f : files) {
                String name = f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT);
                try {
                    YamlConfiguration m = Cfg.load(plugin, "menus/" + f.getName());
                    Def d = parse(name, m, "menus/" + f.getName());
                    if (d != null) out.put(name, d);
                } catch (RuntimeException ex) {
                    plugin.getLogger().warning("menus/" + f.getName() + " tiene errores y se ignora (" + ex.getMessage() + ").");
                }
            }
        }
        // 2) menu.yml → menus: (formato de la versión 3.0; el archivo de menus/ gana si hay el mismo nombre)
        ConfigurationSection root = y.getConfigurationSection("menus");
        if (root != null) {
            for (String name : root.getKeys(false)) {
                String n = name.toLowerCase(Locale.ROOT);
                if (out.containsKey(n)) continue;
                try {
                    Def d = parse(n, root.getConfigurationSection(name), "menu.yml → " + name);
                    if (d != null) out.put(n, d);
                } catch (RuntimeException ex) {
                    plugin.getLogger().warning("menu.yml: el menú '" + name + "' tiene errores y se ignora (" + ex.getMessage() + ").");
                }
            }
        }
        Map<String, String> cmds = new LinkedHashMap<>();
        for (Def d : out.values()) {
            for (String c : d.commands()) {
                String label = c.trim().toLowerCase(Locale.ROOT);
                if (label.startsWith("/")) label = label.substring(1);
                if (label.isEmpty() || label.contains(" ")) continue;
                cmds.put(label, d.name());
            }
        }
        commands = cmds;
        menus = out;
    }

    private Def parse(String name, ConfigurationSection c, String where) {
        if (c == null) return null;
        InventoryType type = InventoryType.CHEST;
        String ts = c.getString("type", "CHEST").trim().toUpperCase(Locale.ROOT).replace(' ', '_');
        ts = TYPE_ALIASES.getOrDefault(ts, ts);
        try {
            InventoryType t = InventoryType.valueOf(ts);
            if (t == InventoryType.CHEST || t.isCreatable()) type = t;
            else plugin.getLogger().warning(where + ": el tipo '" + ts + "' no se puede usar como menú; se usa CHEST.");
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().warning(where + ": tipo desconocido '" + ts + "'; se usa CHEST (ejemplos: CHEST, HOPPER, WORKBENCH, DROPPER).");
        }
        int rows = Math.max(1, Math.min(6, c.getInt("rows", 3)));
        Material bg = material(c.getString("background", ""), where + " background");
        Material border = material(c.getString("border", ""), where + " border");
        Map<String, Item> items = new LinkedHashMap<>();
        int capacity = type == InventoryType.CHEST ? rows * 9 : type.getDefaultSize();
        ConfigurationSection is = c.getConfigurationSection("items");
        if (is != null) {
            for (String rawId : is.getKeys(false)) {
                // YAML 1.1 convierte yes/no sin comillas en true/false: se devuelven a su nombre
                String id = rawId.equals("true") ? "yes" : rawId.equals("false") ? "no" : rawId;
                ConfigurationSection i = is.getConfigurationSection(rawId);
                if (i == null) continue;
                Item it = item(id, i, capacity, where);
                if (it != null) items.put(id, it);
            }
        }
        List<String> cmds = new ArrayList<>(list(c, "open-command"));
        cmds.addAll(list(c, "commands"));
        return new Def(name, type, rows, c.getString("title", ""), bg, border, c.getString("open-sound", ""),
                c.getString("permission", ""), cmds, items);
    }

    private Material material(String s, String where) {
        if (s == null || s.isBlank()) return null;
        Material m = Material.matchMaterial(s.trim());
        if (m == null || !m.isItem()) {
            plugin.getLogger().warning(where + ": el material '" + s + "' no existe y se ignora.");
            return null;
        }
        return m;
    }

    private Item item(String id, ConfigurationSection i, int capacity, String where) {
        String at = where + " → " + id;
        int[] slots = slots(i, capacity, at);
        Material m = null;
        if (i.contains("material")) m = material(i.getString("material", ""), at);
        for (String key : new String[]{"actions", "left-actions", "right-actions"}) {
            for (String a : list(i, key)) {
                if (!validAction(a)) plugin.getLogger().warning(at + ": acción desconocida '" + a + "' (se ignorará).");
            }
        }
        List<String> conditions = list(i, "conditions");
        for (String condition : conditions) {
            if (!validCondition(condition)) {
                plugin.getLogger().warning(at + ": condición inválida '" + condition
                        + "'; el botón quedará oculto por seguridad hasta corregirla.");
            }
        }
        return new Item(id, slots, i.contains("enabled") ? i.getBoolean("enabled", true) : null, m,
                Math.max(1, Math.min(64, i.getInt("amount", 1))),
                i.contains("name") ? i.getString("name", "") : null,
                i.isList("lore") || i.isString("lore") ? list(i, "lore") : null,
                i.getInt("model-data", 0), i.contains("glow") ? i.getBoolean("glow", false) : null,
                i.getString("head", ""), i.getBoolean("flag", false), i.getString("view-permission", ""),
                i.getString("click-permission", ""), conditions, i.getString("sound", ""),
                list(i, "actions"), list(i, "left-actions"), list(i, "right-actions"));
    }

    /** Admite slot: 10 · slots: [10, 12, "14-16"] · slots: "0-8" · slots: "1,3,5". Descarta los que no caben. */
    private int[] slots(ConfigurationSection i, int capacity, String at) {
        List<Integer> out = new ArrayList<>();
        List<String> raw = new ArrayList<>();
        for (String key : new String[]{"slot", "slots"}) {
            if (i.isList(key)) {
                for (Object o : i.getList(key, List.of())) raw.add(String.valueOf(o));
            } else if (i.contains(key)) {
                raw.add(String.valueOf(i.get(key)));
            }
        }
        for (String r : raw) {
            for (String part : r.split(",")) {
                String t = part.trim();
                if (t.isEmpty()) continue;
                try {
                    int dash = t.indexOf('-', 1);
                    int a = Integer.parseInt(dash > 0 ? t.substring(0, dash).trim() : t);
                    int b = dash > 0 ? Integer.parseInt(t.substring(dash + 1).trim()) : a;
                    for (int s = Math.min(a, b); s <= Math.max(a, b); s++) {
                        if (s < 0 || s >= capacity) {
                            plugin.getLogger().warning(at + ": el slot " + s + " no cabe en este menú (válidos: 0-" + (capacity - 1) + ").");
                        } else if (!out.contains(s)) {
                            out.add(s);
                        }
                    }
                } catch (NumberFormatException ex) {
                    plugin.getLogger().warning(at + ": slot no válido '" + t + "'.");
                }
            }
        }
        int[] arr = new int[out.size()];
        for (int k = 0; k < arr.length; k++) arr[k] = out.get(k);
        return arr;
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
            case "close", "menu", "message", "sound", "command", "console", "nick", "nickreset", "help", "refresh",
                 "toggle", "lang", "actionbar", "book" -> true;
            default -> false;
        };
    }

    // ------------------------------------------------------------ crear menús

    /**
     * Crea el Gui de un menú. Si hay archivo para "menu", manda el archivo (tipo, filas, título, relleno, marco, sonido) y
     * se añaden sus ítems propios; si no, se usan los valores integrados. "known" = ids de los botones integrados de ese
     * menú (el resto de ítems del archivo son botones propios con acciones).
     */
    Gui make(Player p, String menu, Component defTitle, int defRows, Material defBg, Set<String> known,
             Consumer<Gui> renderer, TagResolver... titleVars) {
        Def d = menus.get(menu);
        if (d == null) return new Gui(p, defTitle, defRows, renderer).background(defBg);
        Component title = d.title().isBlank() ? defTitle : text(p, d.title(), join(vars(p), titleVars));
        return new Gui(p, title, d.type(), d.rows(), g -> {
            renderer.accept(g);
            custom(p, g, d, known);
        }).background(d.background()).border(d.border()).openSound(d.openSound());
    }

    /** Abre un menú que solo existe en archivos (sin botones integrados). Devuelve false si no existe o falla. */
    boolean openCustom(Player p, String name) {
        Def d = menus.get(name.toLowerCase(Locale.ROOT));
        if (d == null) return false;
        if (!menuPermissionAllows(d.permission(), d.permission() == null || d.permission().isBlank() || p.hasPermission(d.permission()))) {
            denyClick(p);
            return true;
        }
        try {
            make(p, d.name(), Component.text(d.name()), d.rows(), null, Set.of(), g -> {
            }).open();
            return true;
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("menus: error al abrir '" + name + "' (" + ex.getMessage() + "); se usa el diseño integrado.");
            return false;
        }
    }

    /** Abre un menú por nombre: los integrados con su lógica y, si no, los que solo existen como archivo. */
    void open(Player p, String name) {
        String n = name.toLowerCase(Locale.ROOT);
        Menus m = plugin.menus();
        Def d = menus.get(n);
        if (d != null && !menuPermissionAllows(d.permission(), d.permission() == null || d.permission().isBlank() || p.hasPermission(d.permission()))) {
            denyClick(p);
            return;
        }
        switch (n) {
            case "hub" -> m.openHub(p);
            case "shop" -> m.openShop(p);
            case "prefs" -> m.openPrefs(p);
            case "lang" -> m.openLang(p);
            case "games" -> m.openGames(p);
            case "challenges" -> m.openChallenges(p);
            case "admin" -> m.openAdmin(p);
            default -> {
                if (!openCustom(p, n)) plugin.messageService().send(p, MessageRequest.prefixed("menu-unknown"));
            }
        }
    }

    // ------------------------------------------------------------ ítems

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

    private static TagResolver[] join(TagResolver[] a, TagResolver[] b) {
        if (b == null || b.length == 0) return a;
        TagResolver[] all = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, all, a.length, b.length);
        return all;
    }

    private Component text(Player p, String s, TagResolver[] r) {
        if (s.startsWith("lang:")) return plugin.messages().fmt(p, s.substring(5), r);
        String t = plugin.papi() ? PapiHook.safe(p, s) : s;
        return Text.MM.deserialize(Text.legacyToMini(t), r);
    }

    private List<Component> lore(Player p, List<String> lines, TagResolver[] r) {
        List<Component> lore = new ArrayList<>();
        for (String l : lines) {
            if (l.startsWith("lang:")) lore.addAll(plugin.messages().lines(p, l.substring(5), r));
            else lore.add(text(p, l, r));
        }
        return lore;
    }

    /** ¿Debe mostrarse este ítem a este jugador? (permiso de ver y condiciones). */
    boolean visible(Player p, Item it) {
        if (it.enabled() != null && !it.enabled()) return false;
        if (!it.viewPerm().isEmpty() && !p.hasPermission(it.viewPerm())) return false;
        return conds(p, it.conditions());
    }

    /** Construye el ítem final: el aspecto del archivo sobre el aspecto integrado. */
    ItemStack render(Player p, Item e, Look base, TagResolver... extra) {
        if (base.ready() != null && e.material() == null && e.name() == null && e.lore() == null && e.head().isBlank() && e.glow() == null) {
            ItemStack r = base.ready().clone();
            r.setAmount(e.amount());
            return r;
        }
        TagResolver[] r = join(vars(p), extra);
        Material m = e.material() != null ? e.material() : base.mat();
        Component name = e.name() != null ? text(p, e.name(), r) : base.name();
        List<Component> lore = e.lore() != null ? lore(p, e.lore(), r) : base.lore();
        boolean glow = e.glow() != null ? e.glow() : base.glow();
        ItemStack stack;
        String head = e.head().trim();
        if (head.equalsIgnoreCase("self") || head.equalsIgnoreCase("player")) {
            stack = Items.of(Material.PLAYER_HEAD, name, lore);
            try {
                if (stack.getItemMeta() instanceof SkullMeta sm) {
                    sm.setOwningPlayer(p);
                    stack.setItemMeta(sm);
                }
            } catch (RuntimeException ignored) {
                // se queda la cabeza por defecto
            }
        } else if (!head.isEmpty()) {
            stack = Items.head(head, name, lore);
        } else {
            stack = Items.of(m, name, lore);
        }
        stack.setAmount(e.amount());
        if (e.model() > 0) {
            try {
                ItemMeta meta = stack.getItemMeta();
                if (meta != null) {
                    meta.setCustomModelData(e.model());
                    stack.setItemMeta(meta);
                }
            } catch (RuntimeException | LinkageError ignored) {
                // la versión del servidor no admite este método: se omite
            }
        }
        return glow ? Items.glow(stack, true) : stack;
    }

    /** Pinta los ítems propios de un menú (los que no son botones integrados). */
    private void custom(Player p, Gui g, Def d, Set<String> known) {
        for (Item it : d.items().values()) {
            // "coins" era el botón de saldo del menú principal. Se omite también en configs antiguas
            // para que actualizar el JAR quite el botón sin exigir editar manualmente menus/hub.yml.
            if (d.name().equalsIgnoreCase("hub") && it.id().equalsIgnoreCase("coins")) continue;
            if (known.contains(it.id()) || it.slots().length == 0 || !visible(p, it)) continue;
            boolean clickable = !it.any().isEmpty() || !it.left().isEmpty() || !it.right().isEmpty();
            boolean hasAppearance = it.material() != null || it.name() != null || it.lore() != null
                    || !it.head().isBlank() || it.flag() || it.glow() != null || it.model() > 0;
            // Un item sin aspecto ni acciones suele ser una entrada obsoleta/incompleta del YAML.
            // No mostrar una piedra STONE vacía que parezca un botón funcional.
            if (!clickable && !hasAppearance) continue;
            Look base = it.flag() ? Look.ready(plugin.menus().flag(p, plugin.lang().of(p), true, "menu-hub-lang"))
                    : Look.of(it.material() != null ? it.material() : Material.STONE, Component.empty(), List.of());
            ItemStack st = render(p, it, base);
            for (int s : it.slots()) g.set(s, st.clone(), clickable ? c -> {
                if (!menuPermissionAllows(d.permission(), d.permission() == null || d.permission().isBlank() || p.hasPermission(d.permission()))) {
                    denyClick(p);
                    return;
                }
                run(p, it, c, g);
            } : null);
        }
    }

    // ------------------------------------------------------------ condiciones y acciones

    /** Configuración desconocida o mal formada nunca debe conceder visibilidad/ejecución. */
    static boolean validCondition(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > 192) return false;
        String condition = raw.trim();
        if (condition.startsWith("!")) condition = condition.substring(1);
        int separator = condition.indexOf(':');
        if (separator <= 0 || separator == condition.length() - 1) return false;
        String key = condition.substring(0, separator).toLowerCase(Locale.ROOT);
        String value = condition.substring(separator + 1).trim();
        if (value.isEmpty()) return false;
        return switch (key) {
            case "permission" -> value.matches("[A-Za-z0-9_*.-]{1,128}");
            case "module" -> Set.of("namesync", "games", "announcements", "discord", "tokens",
                    "mentions", "joinquit", "filters", "mail", "motd", "chatbots", "cosmetics")
                    .contains(value.toLowerCase(Locale.ROOT));
            case "world" -> value.length() <= 128 && value.matches("[A-Za-z0-9_ .-]+");
            case "pref" -> Set.of("mentions", "sounds", "messages", "chat").contains(value.toLowerCase(Locale.ROOT));
            case "coins", "wins" -> {
                try {
                    double number = Double.parseDouble(value.replace(',', '.'));
                    yield Double.isFinite(number) && number >= 0.0;
                } catch (NumberFormatException ex) {
                    yield false;
                }
            }
            default -> false;
        };
    }

    private boolean conds(Player p, List<String> conds) {
        for (String c : conds) {
            if (!validCondition(c)) return false;
            boolean neg = c.startsWith("!");
            String x = neg ? c.substring(1) : c;
            int i = x.indexOf(':');
            if (i < 0) continue;
            String k = x.substring(0, i).toLowerCase(Locale.ROOT), v = x.substring(i + 1).trim();
            boolean ok = switch (k) {
                case "permission" -> p.hasPermission(v);
                case "module" -> v.equalsIgnoreCase("cosmetics") ? plugin.menus().shopInstalled() : plugin.settings().module(v);
                case "world" -> p.getWorld().getName().equalsIgnoreCase(v);
                case "pref" -> pref(plugin.profiles().of(p), v);
                case "coins" -> plugin.eco().balance(p) >= num(v);
                case "wins" -> plugin.profiles().of(p).wins >= num(v);
                default -> false;
            };
            if (ok == neg) return false;
        }
        return true;
    }

    private static double num(String v) {
        try {
            return Double.parseDouble(v.replace(',', '.'));
        } catch (NumberFormatException ex) {
            return Double.MAX_VALUE;
        }
    }

    private static boolean pref(Profile pr, String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "mentions" -> pr.mentions;
            case "sounds" -> pr.sounds;
            case "messages" -> pr.messages;
            case "chat" -> pr.chat;
            default -> false;
        };
    }

    /** Clic en un botón propio. Los permisos y condiciones se vuelven a validar aquí. */
    void run(Player p, Item it, ClickType click, Gui g) {
        if (!it.viewPerm().isEmpty() && !p.hasPermission(it.viewPerm())) return;
        if (!conds(p, it.conditions())) return;
        if (!it.clickPerm().isEmpty() && !p.hasPermission(it.clickPerm())) {
            denyClick(p);
            return;
        }
        if (hasConsoleAction(it) && !canRunConsoleAction(allowConsole, it.clickPerm())) {
            warnConsoleActionBlocked();
            denyClick(p);
            return;
        }
        if (!it.sound().isEmpty()) Sounds.raw(p, it.sound());
        List<String> acts = new ArrayList<>(it.any());
        acts.addAll(click.isRightClick() ? it.right() : it.left());
        for (String a : acts) exec(p, a, g);
    }

    /** Comprobación de clic para un botón integrado con ajustes del archivo (permiso/condiciones/sonido). false = bloqueado. */
    boolean allowClick(Player p, String menu, Item it) {
        Def d = menus.get(menu.toLowerCase(Locale.ROOT));
        if (d != null && !menuPermissionAllows(d.permission(), d.permission() == null || d.permission().isBlank() || p.hasPermission(d.permission()))) {
            denyClick(p);
            return false;
        }
        if (!it.viewPerm().isEmpty() && !p.hasPermission(it.viewPerm())) return false;
        if (!conds(p, it.conditions())) return false;
        if (!it.clickPerm().isEmpty() && !p.hasPermission(it.clickPerm())) {
            denyClick(p);
            return false;
        }
        if (hasConsoleAction(it) && !canRunConsoleAction(allowConsole, it.clickPerm())) {
            warnConsoleActionBlocked();
            denyClick(p);
            return false;
        }
        if (!it.sound().isEmpty()) Sounds.raw(p, it.sound());
        return true;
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
            case "book" -> {
                if (plugin.customCommands() == null || !plugin.customCommands().openBook(p, arg)) {
                    plugin.messageService().send(p, MessageRequest.prefixed("book-not-found")
                            .with(MessageRequest.Argument.untrustedText("name", arg)));
                }
            }
            case "message" -> p.sendMessage(text(p, arg, vars(p)));
            case "actionbar" -> p.sendActionBar(text(p, arg, vars(p)));
            case "sound" -> Sounds.raw(p, arg);
            case "command" -> {
                String cmd = arg.replace("%player%", p.getName());
                if (cmd.startsWith("/")) cmd = cmd.substring(1);
                if (!cmd.isBlank()) p.performCommand(cmd);
            }
            case "console" -> {
                if (!allowConsole) {
                    plugin.getLogger().warning("menús: acción [console] bloqueada (allow-console-actions: false en menu.yml).");
                } else if (!arg.isBlank()) {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), arg.replace("%player%", p.getName()));
                }
            }
            case "nick" -> {
                if (!p.hasPermission("sourcechat.nick")) plugin.messageService().send(p, MessageRequest.prefixed("no-permission"));
                else plugin.prompts().ask(p, "prompt-nick", text -> plugin.names().setNick(p, p, text));
            }
            case "nickreset" -> {
                if (!p.hasPermission("sourcechat.nick")) {
                    plugin.messageService().send(p, MessageRequest.prefixed("no-permission"));
                } else {
                    plugin.names().resetNick(p, p);
                    g.render();
                }
            }
            case "help" -> {
                p.closeInventory();
                plugin.messageService().send(p, MessageRequest.of("help"));
            }
            case "refresh" -> g.render();
            case "toggle" -> {
                Profile pr = plugin.profiles().of(p);
                switch (arg.toLowerCase(Locale.ROOT)) {
                    case "mentions" -> pr.mentions = !pr.mentions;
                    case "sounds" -> pr.sounds = !pr.sounds;
                    case "messages" -> pr.messages = !pr.messages;
                    case "chat" -> pr.chat = !pr.chat;
                    default -> {
                        return;
                    }
                }
                plugin.profiles().touch();
                g.render();
            }
            case "lang" -> {
                String code = arg.toLowerCase(Locale.ROOT);
                if (!plugin.lang().has(code)) return;
                plugin.profiles().of(p).lang = code;
                plugin.profiles().touch();
                plugin.messageService().send(p, MessageRequest.prefixed("language-set")
                        .with(MessageRequest.Argument.untrustedText("language", Styler.plain(plugin.lang().meta(code).name(), 30))));
                g.render();
            }
            default -> {
            }
        }
    }
}
