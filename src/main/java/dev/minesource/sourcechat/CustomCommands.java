package dev.minesource.sourcechat;

import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Comandos propios creados desde YAML (carpeta commands/): /discord, /ayuda con libro, /web... sin programar.
 * Cada comando puede mostrar mensajes, título, barra de acción, sonido, un libro y ejecutar comandos.
 */
final class CustomCommands implements Listener {

    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final String[] DEFAULTS = {"discord", "ayuda", "info"};
    private static final int MAX_PAGES = 50;
    private static final int MAX_PAGE_CHARS = 1500;

    private record Title2(String title, String subtitle, int in, int stay, int out) {
    }

    private record Def(String name, List<String> aliases, String description, String permission, int cooldown,
                       List<String> message, String actionbar, Title2 title, String sound,
                       String bookTitle, String bookAuthor, List<String> pages, List<String> run, boolean override) {
    }

    private final SourceChat plugin;
    private final List<Command> registered = new ArrayList<>();
    private final Map<Command, Map<String, Command>> displacedCommands = new IdentityHashMap<>();
    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    private final Set<UUID> running = ConcurrentHashMap.newKeySet();
    private boolean warnedConsolePermission;

    CustomCommands(SourceChat plugin) {
        this.plugin = plugin;
    }

    /** Comandos que nunca se pueden reemplazar con override (evita dejar el servidor sin control por un error). */
    // Never let configurable aliases replace server controls, SourceChat command handlers, or ecosystem-owned entry points.
    private static final Set<String> PROTECTED = Set.of(
            "stop", "op", "deop", "reload", "restart", "ban", "ban-ip", "pardon", "kick", "whitelist",
            "save-all", "save-off", "plugins", "pl", "version", "ver", "execute",
            "sourcechat", "schat", "nchat", "nc",
            "msg", "m", "w", "tell", "whisper", "reply", "r", "ignore", "unignore", "togglemsg", "tm",
            "helpop", "mail", "correo", "mailbox", "channel", "ch", "staffchat", "sc", "conv",
            "mute", "unmute", "channelmute", "cmute", "channelunmute", "cunmute", "clearchat", "cc",
            "lockchat", "slowmode", "chatspy", "spy", "broadcast", "bc", "announce", "ann", "anuncio",
            "chatgame", "cg", "nick", "nickname", "realname", "coins", "pay", "lang", "idioma",
            "language", "rules", "reglas", "ping", "players", "online", "plist", "staff", "stafflist",
            "discord", "ayuda", "info");

    static boolean isProtectedCommand(String name) {
        return name != null && PROTECTED.contains(name.toLowerCase(Locale.ROOT));
    }

    static boolean canRunConsoleAction(boolean allowConsole, String permission) {
        return allowConsole && permission != null && !permission.isBlank();
    }
    private static final Set<String> KEYS = Set.of("enabled", "aliases", "description", "permission", "cooldown", "message", "actionbar",
            "title", "sound", "book", "run", "override");
    private static final int MAX_RUN = 10;

    private final Map<String, List<Def>> lastGood = new java.util.HashMap<>();
    private final Map<String, Def> books = new java.util.HashMap<>();
    private volatile List<String> issues = List.of();

    /** Avisos de la última carga (los usa la autocomprobación). */
    List<String> issues() {
        return issues;
    }

    boolean hasBook(String name) {
        return books.containsKey(name.toLowerCase(Locale.ROOT));
    }

    /** Abre a un jugador el libro de un comando propio (aunque el comando tenga permiso: lo decide quien lo llama). */
    boolean openBook(Player p, String name) {
        Def d = books.get(name.toLowerCase(Locale.ROOT));
        if (d == null || d.pages().isEmpty()) return false;
        TagResolver r = resolver(p, new String[0], p);
        List<Component> pages = new ArrayList<>();
        for (String pg : d.pages()) pages.add(text(p, pg, r));
        p.openBook(Book.book(text(p, d.bookTitle(), r), text(p, d.bookAuthor(), r), pages));
        return true;
    }

    /** Carga (o recarga) los comandos de commands/*.yml. Los nuevos se registran; los quitados se eliminan. */
    void load() {
        unregisterAll();
        books.clear();
        List<String> warn = new ArrayList<>();
        if (!plugin.getConfig().getBoolean("custom-commands.enabled", true)) {
            issues = List.of();
            return;
        }
        File dir = new File(plugin.getDataFolder(), "commands");
        if (!dir.exists() && !dir.mkdirs()) {
            plugin.getLogger().warning("No se pudo crear la carpeta commands/");
        }
        // Añade nuevos comandos de ejemplo también en instalaciones existentes, sin sobrescribir YAML propios.
        for (String d : DEFAULTS) {
            File target = new File(dir, d + ".yml");
            if (!target.exists() && plugin.getResource("commands/" + d + ".yml") != null) {
                plugin.saveResource("commands/" + d + ".yml", false);
            }
        }
        File[] files = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files == null) return;
        java.util.Arrays.sort(files);
        CommandMap map = Bukkit.getCommandMap();
        boolean console = plugin.getConfig().getBoolean("custom-commands.allow-console-actions", false);
        Set<String> seenFiles = new java.util.HashSet<>();
        Set<String> used = new java.util.HashSet<>();
        int count = 0;
        for (File f : files) {
            String fn = f.getName();
            seenFiles.add(fn);
            YamlConfiguration y = new YamlConfiguration();
            List<Def> defs;
            try {
                y.load(f);
                defs = parseFile(fn, y, warn);
                lastGood.put(fn, defs);
            } catch (Exception ex) {
                // Poka-Yoke: un error al editar NO borra tus comandos; se mantiene la última versión buena.
                String msg = ex.getMessage() == null ? "?" : ex.getMessage().split("\n")[0];
                defs = lastGood.get(fn);
                warn.add("commands/" + fn + ": YAML inválido (" + msg + ")" + (defs != null
                        ? "; se mantienen los comandos de la última versión correcta." : "; sus comandos no se cargaron."));
                plugin.getLogger().severe("commands/" + fn + ": YAML inválido: " + msg);
                if (defs == null) continue;
            }
            for (Def d : defs) {
                if (!used.add(d.name())) {
                    warn.add("commands/" + fn + ": el comando '" + d.name() + "' está repetido en otro archivo; se ignora este.");
                    continue;
                }
                Map<String, Command> displaced = new LinkedHashMap<>();
                if (d.override()) {
                    if (isProtectedCommand(d.name())) {
                        warn.add("commands/" + fn + ": '/" + d.name() + "' está protegido y no se puede reemplazar (override ignorado).");
                    } else {
                        Command previous = map.getKnownCommands().remove(d.name());
                        if (previous != null) displaced.put(d.name(), previous);
                        for (String alias : d.aliases()) {
                            if (isProtectedCommand(alias)) continue;
                            previous = map.getKnownCommands().remove(alias);
                            if (previous != null) displaced.put(alias, previous);
                        }
                    }
                } else if (map.getCommand(d.name()) != null) {
                    warn.add("commands/" + fn + ": '/" + d.name() + "' ya existe en el servidor; se registra como /sourcechat:" + d.name()
                            + " (usa override: true para reemplazarlo).");
                }
                Handler h = new Handler(d, console);
                if (!displaced.isEmpty()) displacedCommands.put(h, displaced);
                map.register("sourcechat", h);
                registered.add(h);
                if (!d.pages().isEmpty()) books.put(d.name(), d);
                count++;
            }
        }
        lastGood.keySet().retainAll(seenFiles);
        if (console) warn.add("custom-commands.allow-console-actions está activado: las acciones [console] de commands/ se ejecutan con permisos totales.");
        issues = List.copyOf(warn);
        if (count > 0) plugin.getLogger().info("Comandos propios cargados: " + count);
    }

    void stop() {
        unregisterAll();
    }

    static void restoreDisplacedCommands(Map<String, Command> knownCommands, Map<String, Command> displaced) {
        if (knownCommands == null || displaced == null || displaced.isEmpty()) return;
        displaced.forEach((name, command) -> {
            if (command == null || knownCommands.containsKey(name)) return;
            if (command instanceof PluginCommand pluginCommand && !pluginCommand.getPlugin().isEnabled()) return;
            knownCommands.put(name, command);
        });
    }

    private void unregisterAll() {
        if (registered.isEmpty()) return;
        CommandMap map = Bukkit.getCommandMap();
        for (Command c : registered) {
            c.unregister(map);
            map.getKnownCommands().values().removeIf(x -> x == c);
            restoreDisplacedCommands(map.getKnownCommands(), displacedCommands.remove(c));
        }
        registered.clear();
        displacedCommands.clear();
        cooldowns.clear();
    }

    private List<Def> parseFile(String file, YamlConfiguration y, List<String> warn) {
        List<Def> out = new ArrayList<>();
        for (String k : y.getKeys(false)) {
            if (!k.equals("commands")) {
                warn.add("commands/" + file + ": la clave '" + k + "' no se usa; los comandos van dentro de 'commands:'.");
            }
        }
        ConfigurationSection root = y.getConfigurationSection("commands");
        if (root == null) {
            warn.add("commands/" + file + ": no tiene la sección 'commands:' (el archivo no define ningún comando).");
            return out;
        }
        for (String key : root.getKeys(false)) {
            ConfigurationSection c = root.getConfigurationSection(key);
            String name = key.toLowerCase(Locale.ROOT);
            if (c == null || !NAME.matcher(name).matches()) {
                warn.add("commands/" + file + ": el nombre '" + key + "' no es válido (solo a-z, 0-9, _ y -; sin espacios).");
                continue;
            }
            if (!c.getBoolean("enabled", true)) continue;
            for (String opt : c.getKeys(false)) {
                if (!KEYS.contains(opt.toLowerCase(Locale.ROOT))) {
                    String s = Suggest.closest(opt, KEYS);
                    warn.add("commands/" + file + " /" + name + ": la opción '" + opt + "' no existe" + (s != null ? " (¿quisiste decir '" + s + "'?)" : "") + ".");
                }
            }
            Def d = parse(name, c);
            String where = "commands/" + file + " /" + name;
            if (!Suggest.soundOk(d.sound())) warn.add(where + ": sonido '" + d.sound() + "' no válido (formato: clave volumen tono).");
            boolean empty = d.message().isEmpty() && d.actionbar().isBlank() && d.title() == null && d.pages().isEmpty()
                    && d.run().isEmpty() && d.sound().isBlank();
            if (empty) warn.add(where + ": no hace nada (añade message, book, title, sound o run).");
            if (c.isList("run") && c.getStringList("run").size() > MAX_RUN) {
                warn.add(where + ": run tiene más de " + MAX_RUN + " acciones; se usan solo las primeras " + MAX_RUN + ".");
            }
            ConfigurationSection b = c.getConfigurationSection("book");
            if (b != null) {
                int total = b.getStringList("pages").size();
                if (total == 0) warn.add(where + ": book no tiene 'pages' (el libro no se abrirá).");
                if (total > MAX_PAGES) warn.add(where + ": el libro tiene " + total + " páginas; se usan solo " + MAX_PAGES + ".");
                int n = 0;
                for (String pg : b.getStringList("pages")) {
                    n++;
                    String plain = Text.MM.stripTags(pg);
                    long lines = plain.lines().count();
                    if (lines > 14 || plain.length() > 300) {
                        warn.add(where + ": la página " + n + " del libro es muy larga (" + lines + " líneas, " + plain.length()
                                + " letras): el cliente la corta. Máximo recomendado: 14 líneas y ~250 letras.");
                    }
                }
            }
            out.add(d);
        }
        return out;
    }

    private Def parse(String name, ConfigurationSection c) {
        List<String> aliases = new ArrayList<>();
        for (String a : c.getStringList("aliases")) {
            String t = a.toLowerCase(Locale.ROOT).trim();
            if (NAME.matcher(t).matches() && !t.equals(name)) aliases.add(t);
        }
        Title2 t = null;
        ConfigurationSection ts = c.getConfigurationSection("title");
        if (ts != null) {
            t = new Title2(ts.getString("title", ""), ts.getString("subtitle", ""), clamp(ts.getInt("fade-in", 10), 0, 200),
                    clamp(ts.getInt("stay", 50), 0, 1200), clamp(ts.getInt("fade-out", 20), 0, 200));
        }
        List<String> pages = new ArrayList<>();
        ConfigurationSection b = c.getConfigurationSection("book");
        if (b != null) {
            for (String p : b.getStringList("pages")) {
                if (pages.size() >= MAX_PAGES) break;
                pages.add(p.length() > MAX_PAGE_CHARS ? p.substring(0, MAX_PAGE_CHARS) : p);
            }
        }
        // "message" puede ser una línea o una lista.
        List<String> msg = c.isList("message") ? c.getStringList("message") : (c.contains("message") ? List.of(c.getString("message", "")) : List.of());
        List<String> run = c.getStringList("run");
        if (run.size() > MAX_RUN) run = new ArrayList<>(run.subList(0, MAX_RUN));
        String bt = b == null ? "" : b.getString("title", "Libro");
        String ba = b == null ? "" : b.getString("author", "Server");
        return new Def(name, aliases, c.getString("description", "Comando de Source Chat"), c.getString("permission", ""),
                clamp(c.getInt("cooldown", 2), 0, 3600), msg, c.getString("actionbar", ""), t, c.getString("sound", ""),
                bt, ba, pages, run, c.getBoolean("override", false));
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        cooldowns.remove(e.getPlayer().getUniqueId());
        running.remove(e.getPlayer().getUniqueId());
    }

    private final class Handler extends Command {
        private final Def d;
        private final boolean allowConsole;

        Handler(Def d, boolean allowConsole) {
            super(d.name(), d.description(), "/" + d.name(), d.aliases());
            this.d = d;
            this.allowConsole = allowConsole;
            if (!d.permission().isBlank()) setPermission(d.permission());
        }

        @Override
        public boolean execute(CommandSender s, String label, String[] args) {
            Settings st = plugin.settings();
            if (!d.permission().isBlank() && !s.hasPermission(d.permission())) {
                plugin.messageService().send(s, MessageRequest.prefixed("no-permission"));
                return true;
            }
            Player p = s instanceof Player pl ? pl : null;
            if (p != null && d.cooldown() > 0 && !p.hasPermission("sourcechat.bypass.cooldown")) {
                long now = System.currentTimeMillis();
                Long until = cooldowns.get(p.getUniqueId());
                if (until != null && until > now) {
                    plugin.messageService().send(p, MessageRequest.prefixed("command-cooldown")
                            .with(MessageRequest.Argument.untrustedText("seconds", String.valueOf((until - now + 999) / 1000))));
                    return true;
                }
                if (cooldowns.size() > 500) cooldowns.values().removeIf(v -> v < now);
                cooldowns.put(p.getUniqueId(), now + d.cooldown() * 1000L);
            }
            TagResolver r = resolver(s, args, p);
            for (String line : d.message()) s.sendMessage(text(p, line, r));
            if (p == null) return true; // consola: solo mensajes
            if (!d.actionbar().isBlank()) p.sendActionBar(text(p, d.actionbar(), r));
            Title2 t = d.title();
            if (t != null && (!t.title().isBlank() || !t.subtitle().isBlank())) {
                p.showTitle(Title.title(text(p, t.title(), r), text(p, t.subtitle(), r),
                        Title.Times.times(Duration.ofMillis(t.in() * 50L), Duration.ofMillis(t.stay() * 50L), Duration.ofMillis(t.out() * 50L))));
            }
            Sounds.raw(p, d.sound());
            if (!d.pages().isEmpty()) {
                List<Component> pages = new ArrayList<>();
                for (String pg : d.pages()) pages.add(text(p, pg, r));
                p.openBook(Book.book(text(p, d.bookTitle(), r), text(p, d.bookAuthor(), r), pages));
            }
            runActions(p);
            return true;
        }

        private void runActions(Player p) {
            if (d.run().isEmpty() || !running.add(p.getUniqueId())) return; // evita que un comando se llame a sí mismo
            try {
                for (String a : d.run()) {
                    String line = a.trim();
                    if (line.regionMatches(true, 0, "[console]", 0, 9)) {
                        if (!canRunConsoleAction(allowConsole, d.permission())) {
                            if (!allowConsole) {
                                plugin.getLogger().warning("commands: acción [console] bloqueada (custom-commands.allow-console-actions: false).");
                            } else if (!warnedConsolePermission) {
                                warnedConsolePermission = true;
                                plugin.getLogger().warning("commands: acción [console] bloqueada; define un permiso no vacío en el comando para evitar ejecución privilegiada pública.");
                            }
                            continue;
                        }
                        String cmd = line.substring(9).trim().replace("%player%", p.getName());
                        if (!cmd.isEmpty()) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
                    } else {
                        if (line.regionMatches(true, 0, "[player]", 0, 8)) line = line.substring(8).trim();
                        line = line.replace("%player%", p.getName());
                        if (line.startsWith("/")) line = line.substring(1);
                        if (!line.isEmpty()) p.performCommand(line);
                    }
                }
            } finally {
                running.remove(p.getUniqueId());
            }
        }

        @Override
        public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
            return List.of();
        }
    }

    private TagResolver resolver(CommandSender s, String[] args, Player p) {
        String joined = String.join(" ", args);
        return TagResolver.resolver(
                Placeholder.unparsed("player", s.getName()),
                Placeholder.component("displayname", p == null ? Component.text(s.getName()) : plugin.names().name(p, plugin.profiles().of(p))),
                Placeholder.unparsed("online", String.valueOf(Bukkit.getOnlinePlayers().size())),
                Placeholder.unparsed("max", String.valueOf(Bukkit.getMaxPlayers())),
                Placeholder.unparsed("world", p == null ? "-" : p.getWorld().getName()),
                Placeholder.unparsed("args", joined.length() > 100 ? "" : joined));
    }

    private Component text(Player p, String raw, TagResolver r) {
        String t = raw == null ? "" : raw;
        if (p != null && plugin.papi()) t = PapiHook.safe(p, t);
        return Text.MM.deserialize(Text.legacyToMini(t), r);
    }

    /** Nombres de comandos propios cargados (para /sourcechat info). */
    List<String> names() {
        List<String> n = new ArrayList<>();
        for (Command c : registered) n.add(c.getName());
        return n;
    }
}
