package dev.minesource.sourcechat;

import net.kyori.adventure.bossbar.BossBar;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * Anuncios por grupos independientes (announcements/*.yml). Cada grupo tiene su intervalo, orden (secuencial o
 * aleatorio), categoría (los jugadores pueden silenciarla con /sourcechat notify), permiso y mundos. Cada anuncio
 * combina chat, título, actionbar, bossbar, sonido y comandos, con permisos, mundos, exclusiones y condiciones.
 */
final class Announcer {

    private static final List<String> TYPES = List.of("chat", "actionbar", "title", "bossbar");
    private static final String[] DEFAULTS = {"server", "features", "events"};

    record Msg(String id, boolean enabled, List<String> chat, String title, String subtitle, int in, int stay, int out,
               String actionbar, String bossText, String bossColor, String bossOverlay, int bossSeconds, String sound,
               List<String> commands, String permission, List<String> worlds, Set<String> exclude, int minPlayers,
               int maxPlayers, int priority, String toastIcon, String toastFrame, String toastTitle, String toastDesc) {
        Msg(String id, boolean enabled, List<String> chat, String title, String subtitle, int in, int stay, int out,
            String actionbar, String bossText, String bossColor, String bossOverlay, int bossSeconds, String sound,
            List<String> commands, String permission, List<String> worlds, Set<String> exclude, int minPlayers,
            int maxPlayers, int priority) {
            this(id, enabled, chat, title, subtitle, in, stay, out, actionbar, bossText, bossColor, bossOverlay, bossSeconds,
                    sound, commands, permission, worlds, exclude, minPlayers, maxPlayers, priority, "PAPER", "goal", "", "");
        }
    }

    private static final class Group {
        String name;
        File file;
        boolean enabled = true;
        int interval = 120;
        int startDelay = 30;
        boolean random;
        int minPlayers = 1;
        String category = "general";
        String permission = "";
        List<String> worlds = List.of();
        final List<Msg> msgs = new ArrayList<>();
        BukkitTask task;
        int index;
    }

    private final SourceChat plugin;
    private final File dir;
    private final Map<String, Group> groups = new LinkedHashMap<>();

    Announcer(SourceChat plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "announcements");
    }

    void start() {
        if (!dir.exists()) {
            dir.mkdirs();
            for (String d : DEFAULTS) {
                if (plugin.getResource("announcements/" + d + ".yml") != null) plugin.saveResource("announcements/" + d + ".yml", false);
            }
        }
        load();
    }

    void stop() {
        for (Group g : groups.values()) if (g.task != null) g.task.cancel();
        groups.clear();
    }

    private void load() {
        stop();
        File[] files = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files == null) return;
        Arrays.sort(files);
        for (File f : files) {
            String name = f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT);
            YamlConfiguration y = Cfg.load(plugin, "announcements/" + f.getName());
            Group g = new Group();
            g.name = name;
            g.file = f;
            g.enabled = y.getBoolean("group.enabled", true);
            g.interval = Math.max(10, y.getInt("group.interval", 120));
            g.startDelay = Math.max(1, y.getInt("group.start-delay", 30));
            g.random = y.getBoolean("group.random", false);
            g.minPlayers = Math.max(0, y.getInt("group.min-players", 1));
            g.category = y.getString("group.category", "general").toLowerCase(Locale.ROOT);
            g.permission = y.getString("group.permission", "");
            g.worlds = y.getStringList("group.worlds");
            ConfigurationSection ms = y.getConfigurationSection("messages");
            if (ms != null) {
                for (String id : ms.getKeys(false)) {
                    ConfigurationSection x = ms.getConfigurationSection(id);
                    if (x == null) continue;
                    Msg m = parse(id.toLowerCase(Locale.ROOT), x);
                    if (m != null) g.msgs.add(m);
                }
            }
            g.msgs.sort((a, b) -> Integer.compare(b.priority(), a.priority()));
            groups.put(name, g);
            schedule(g);
        }
    }

    private static Msg parse(String id, ConfigurationSection x) {
        List<String> chat = x.getStringList("chat");
        String title = x.getString("title.title", "");
        String sub = x.getString("title.subtitle", "");
        String bar = x.getString("actionbar", "");
        String boss = x.getString("bossbar.text", "");
        if (chat.isEmpty() && title.isEmpty() && sub.isEmpty() && bar.isEmpty() && boss.isEmpty()
                && x.getString("toast.title", "").isEmpty() && x.getStringList("commands").isEmpty()) return null;
        return new Msg(id, x.getBoolean("enabled", true), List.copyOf(chat), title, sub,
                x.getInt("title.fade-in", 10), x.getInt("title.stay", 60), x.getInt("title.fade-out", 20), bar, boss,
                x.getString("bossbar.color", "PURPLE"), x.getString("bossbar.overlay", "PROGRESS"),
                Math.max(1, x.getInt("bossbar.seconds", 8)), x.getString("sound", ""), x.getStringList("commands"),
                x.getString("permission", ""), x.getStringList("worlds"), new HashSet<>(lower(x.getStringList("exclude"))),
                x.getInt("condition.min-players", 0), x.getInt("condition.max-players", 0), x.getInt("priority", 0),
                x.getString("toast.icon", "PAPER"), x.getString("toast.frame", "goal"), x.getString("toast.title", ""),
                x.getString("toast.description", ""));
    }

    private static List<String> lower(List<String> l) {
        List<String> o = new ArrayList<>();
        for (String s : l) o.add(s.toLowerCase(Locale.ROOT));
        return o;
    }

    private void schedule(Group g) {
        if (g.task != null) g.task.cancel();
        g.task = null;
        if (!g.enabled || g.msgs.isEmpty()) return;
        g.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(g), g.startDelay * 20L, g.interval * 20L);
    }

    // ------------------------------------------------------------ envío

    private void tick(Group g) {
        int online = Bukkit.getOnlinePlayers().size();
        if (online < Math.max(1, g.minPlayers)) return;
        List<Msg> active = new ArrayList<>();
        for (Msg m : g.msgs) if (m.enabled() && online >= m.minPlayers() && (m.maxPlayers() <= 0 || online <= m.maxPlayers())) active.add(m);
        if (active.isEmpty()) return;
        Msg next;
        if (g.random) {
            int total = 0;
            for (Msg m : active) total += Math.max(1, m.priority() + 1);
            int r = ThreadLocalRandom.current().nextInt(total);
            next = active.get(0);
            for (Msg m : active) {
                r -= Math.max(1, m.priority() + 1);
                if (r < 0) {
                    next = m;
                    break;
                }
            }
        } else {
            next = active.get(g.index++ % active.size());
        }
        deliver(g, next);
    }

    private void deliver(Group g, Msg m) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!allowed(p, g.permission, g.worlds) || !allowed(p, m.permission(), m.worlds())) continue;
            if (m.exclude().contains(p.getName().toLowerCase(Locale.ROOT))) continue;
            if (plugin.profiles().of(p).annOff.contains(g.category)) continue;
            send(p, m);
        }
        for (String c : m.commands()) {
            if (c.isBlank()) continue;
            String cmd = c.replace("%online%", String.valueOf(Bukkit.getOnlinePlayers().size()));
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.startsWith("/") ? cmd.substring(1) : cmd);
        }
    }

    private static boolean allowed(Player p, String perm, List<String> worlds) {
        if (!perm.isEmpty()) {
            boolean neg = perm.startsWith("!");
            boolean has = p.hasPermission(neg ? perm.substring(1) : perm);
            if (neg == has) return false;
        }
        return worlds.isEmpty() || worlds.contains(p.getWorld().getName());
    }

    private Component line(Player p, String raw, boolean prefix) {
        return build(p, resolve(p, raw), prefix);
    }

    /** PlaceholderAPI se resuelve una sola vez; las animaciones solo cambian {phase}. */
    private String resolve(Player p, String raw) {
        return plugin.papi() ? PapiHook.safe(p, raw) : raw;
    }

    private Component build(Player p, String resolved, boolean prefix) {
        String t = Text.legacyToMini(resolved);
        if (prefix) t = plugin.getConfig().getString("announcements.prefix", "") + t;
        return Text.MM.deserialize(t, Placeholder.unparsed("player", p.getName()),
                Placeholder.unparsed("online", String.valueOf(Bukkit.getOnlinePlayers().size())));
    }

    private void send(Player p, Msg m) {
        for (int i = 0; i < m.chat().size(); i++) p.sendMessage(line(p, m.chat().get(i), i == 0));
        if (!m.title().isEmpty() || !m.subtitle().isEmpty()) {
            if (Fx.animated(m.title()) || Fx.animated(m.subtitle())) {
                Fx.title(plugin, p, resolve(p, m.title()), resolve(p, m.subtitle()), m.in(), m.stay(), m.out(), t -> build(p, t, false));
            } else {
                Fx.title(p, line(p, m.title(), false), line(p, m.subtitle(), false), m.in(), m.stay(), m.out());
            }
        }
        if (!m.actionbar().isEmpty()) {
            if (Fx.animated(m.actionbar())) Fx.actionbar(plugin, p, resolve(p, m.actionbar()), t -> build(p, t, false));
            else p.sendActionBar(line(p, m.actionbar(), false));
        }
        if (!m.toastTitle().isEmpty() && Toast.enabled(plugin)) {
            Toast.send(plugin, p, m.toastIcon(), m.toastFrame(), line(p, m.toastTitle(), false), line(p, m.toastDesc(), false));
        }
        if (!m.bossText().isEmpty()) {
            Fx.bossbar(plugin, p, line(p, m.bossText(), false), Fx.color(m.bossColor(), BossBar.Color.PURPLE),
                    Fx.overlay(m.bossOverlay()), m.bossSeconds());
        }
        if (!m.sound().isEmpty()) Sounds.raw(p, m.sound());
        else plugin.sounds().play(p, "announce");
    }

    // ------------------------------------------------------------ edición de archivos

    private void edit(Group g, Consumer<YamlConfiguration> change) {
        YamlConfiguration y = Cfg.load(plugin, "announcements/" + g.file.getName());
        change.accept(y);
        try {
            y.save(g.file);
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudo guardar " + g.file.getName() + ": " + ex.getMessage());
        }
    }

    private Group groupOf(String msgId) {
        for (Group g : groups.values()) for (Msg m : g.msgs) if (m.id().equals(msgId)) return g;
        return null;
    }

    private Msg find(String id) {
        for (Group g : groups.values()) for (Msg m : g.msgs) if (m.id().equals(id)) return m;
        return null;
    }

    private static Msg temp(String type, String text) {
        List<String> lines = new ArrayList<>();
        for (String x : text.split("\\s*\\|\\|\\s*")) if (!x.isBlank()) lines.add(x.trim());
        if (lines.isEmpty()) lines.add(text);
        String l0 = lines.get(0);
        String l1 = lines.size() > 1 ? lines.get(1) : "";
        return switch (type) {
            case "actionbar" -> new Msg("temp", true, List.of(), "", "", 10, 60, 20, l0, "", "PURPLE", "PROGRESS", 8, "", List.of(), "", List.of(), Set.of(), 0, 0, 0);
            case "title" -> new Msg("temp", true, List.of(), l0, l1, 10, 60, 20, "", "", "PURPLE", "PROGRESS", 8, "", List.of(), "", List.of(), Set.of(), 0, 0, 0);
            case "bossbar" -> new Msg("temp", true, List.of(), "", "", 10, 60, 20, "", l0, "PURPLE", "PROGRESS", 8, "", List.of(), "", List.of(), Set.of(), 0, 0, 0);
            default -> new Msg("temp", true, lines, "", "", 10, 60, 20, "", "", "PURPLE", "PROGRESS", 8, "", List.of(), "", List.of(), Set.of(), 0, 0, 0);
        };
    }

    // ------------------------------------------------------------ comandos

    /** /announce list | now | send | add | remove | toggle | group | interval | reload. Líneas separadas por ||. */
    void command(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!s.hasPermission("sourcechat.announce")) {
            plugin.messageService().send(s, MessageRequest.prefixed("no-permission"));
            return;
        }
        if (a.length == 0) {
            plugin.messageService().send(s, MessageRequest.of("ann-usage"));
            return;
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "list" -> {
                int total = 0;
                for (Group g : groups.values()) total += g.msgs.size();
                s.sendMessage(plugin.messages().msg(s, "ann-list-header", Placeholder.unparsed("count", String.valueOf(total)),
                        Placeholder.unparsed("groups", String.valueOf(groups.size()))));
                for (Group g : groups.values()) {
                    s.sendMessage(plugin.messages().fmt(s, "ann-group-line", Placeholder.unparsed("group", g.name),
                            Placeholder.unparsed("interval", String.valueOf(g.interval)),
                            Placeholder.unparsed("category", g.category),
                            Placeholder.parsed("state", st.raw(s, g.enabled ? "state-on" : "state-off"))));
                    for (Msg m : g.msgs) {
                        String preview = !m.chat().isEmpty() ? m.chat().get(0) : !m.title().isEmpty() ? m.title()
                                : !m.actionbar().isEmpty() ? m.actionbar() : m.bossText();
                        s.sendMessage(plugin.messages().fmt(s, "ann-list-line", Placeholder.unparsed("id", m.id()),
                                Placeholder.parsed("state", st.raw(s, m.enabled() ? "state-on" : "state-off")),
                                Placeholder.unparsed("preview", Styler.plain(preview, 40))));
                    }
                }
            }
            case "now" -> {
                Msg m = a.length > 1 ? find(a[1].toLowerCase(Locale.ROOT)) : null;
                if (m == null) {
                    plugin.messageService().send(s, MessageRequest.prefixed("ann-unknown"));
                    return;
                }
                Group g = groupOf(m.id());
                for (Player p : Bukkit.getOnlinePlayers()) send(p, m);
                if (g != null) for (String c : m.commands()) if (!c.isBlank()) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.startsWith("/") ? c.substring(1) : c);
                plugin.messageService().send(s, MessageRequest.prefixed("ann-sent"));
            }
            case "send" -> {
                if (a.length < 3 || !TYPES.contains(a[1].toLowerCase(Locale.ROOT))) {
                    plugin.messageService().send(s, MessageRequest.of("ann-usage"));
                    return;
                }
                Msg m = temp(a[1].toLowerCase(Locale.ROOT), String.join(" ", Arrays.copyOfRange(a, 2, a.length)));
                for (Player p : Bukkit.getOnlinePlayers()) send(p, m);
                plugin.messageService().send(s, MessageRequest.prefixed("ann-sent"));
            }
            case "add" -> {
                if (a.length < 4 || !TYPES.contains(a[2].toLowerCase(Locale.ROOT))) {
                    plugin.messageService().send(s, MessageRequest.of("ann-usage"));
                    return;
                }
                String id = Styler.slug(a[1]);
                String type = a[2].toLowerCase(Locale.ROOT);
                Msg base = temp(type, String.join(" ", Arrays.copyOfRange(a, 3, a.length)));
                File f = new File(dir, "custom.yml");
                if (!f.exists()) {
                    YamlConfiguration init = new YamlConfiguration();
                    init.set("group.enabled", true);
                    init.set("group.interval", 300);
                    init.set("group.category", "custom");
                    try {
                        init.save(f);
                    } catch (IOException ex) {
                        plugin.getLogger().warning("No se pudo crear announcements/custom.yml: " + ex.getMessage());
                        return;
                    }
                }
                YamlConfiguration y = Cfg.load(plugin, "announcements/custom.yml");
                String b = "messages." + id + ".";
                if (!base.chat().isEmpty()) y.set(b + "chat", base.chat());
                if (!base.title().isEmpty()) y.set(b + "title.title", base.title());
                if (!base.subtitle().isEmpty()) y.set(b + "title.subtitle", base.subtitle());
                if (!base.actionbar().isEmpty()) y.set(b + "actionbar", base.actionbar());
                if (!base.bossText().isEmpty()) y.set(b + "bossbar.text", base.bossText());
                y.set(b + "enabled", true);
                try {
                    y.save(f);
                } catch (IOException ex) {
                    plugin.getLogger().warning("No se pudo guardar custom.yml: " + ex.getMessage());
                    return;
                }
                load();
                s.sendMessage(plugin.messages().msg(s, "ann-added", Placeholder.unparsed("id", id)));
            }
            case "remove" -> {
                Group g = a.length > 1 ? groupOf(a[1].toLowerCase(Locale.ROOT)) : null;
                if (g == null) {
                    plugin.messageService().send(s, MessageRequest.prefixed("ann-unknown"));
                    return;
                }
                String id = a[1].toLowerCase(Locale.ROOT);
                edit(g, y -> y.set("messages." + id, null));
                load();
                plugin.messageService().send(s, MessageRequest.prefixed("ann-removed"));
            }
            case "toggle" -> {
                Msg m = a.length > 1 ? find(a[1].toLowerCase(Locale.ROOT)) : null;
                Group g = m == null ? null : groupOf(m.id());
                if (g == null) {
                    plugin.messageService().send(s, MessageRequest.prefixed("ann-unknown"));
                    return;
                }
                boolean now = !m.enabled();
                edit(g, y -> y.set("messages." + m.id() + ".enabled", now));
                load();
                s.sendMessage(plugin.messages().msg(s, "ann-toggled", Placeholder.unparsed("id", m.id()),
                        Placeholder.parsed("state", st.raw(s, now ? "state-on" : "state-off"))));
            }
            case "group" -> {
                Group g = a.length > 1 ? groups.get(a[1].toLowerCase(Locale.ROOT)) : null;
                if (g == null) {
                    plugin.messageService().send(s, MessageRequest.prefixed("ann-unknown"));
                    return;
                }
                boolean now = a.length > 2 ? a[2].equalsIgnoreCase("on") : !g.enabled;
                edit(g, y -> y.set("group.enabled", now));
                load();
                s.sendMessage(plugin.messages().msg(s, "ann-global", Placeholder.unparsed("group", g.name),
                        Placeholder.parsed("state", st.raw(s, now ? "state-on" : "state-off"))));
            }
            case "interval" -> {
                Group g = a.length > 1 ? groups.get(a[1].toLowerCase(Locale.ROOT)) : null;
                if (g == null || a.length < 3 || !a[2].matches("\\d{1,6}")) {
                    plugin.messageService().send(s, MessageRequest.of("ann-usage"));
                    return;
                }
                int sec = Math.max(10, Integer.parseInt(a[2]));
                edit(g, y -> y.set("group.interval", sec));
                load();
                s.sendMessage(plugin.messages().msg(s, "ann-interval", Placeholder.unparsed("seconds", String.valueOf(sec)),
                        Placeholder.unparsed("group", g.name)));
            }
            case "reload" -> {
                load();
                plugin.messageService().send(s, MessageRequest.prefixed("ann-reloaded"));
            }
            default -> plugin.messageService().send(s, MessageRequest.of("ann-usage"));
        }
    }

    /** /sourcechat notify [categoría]: cada jugador activa o desactiva las categorías de anuncios que recibe. */
    void notifyCommand(Player p, String[] a) {
        Settings st = plugin.settings();
        Set<String> cats = new HashSet<>();
        for (Group g : groups.values()) cats.add(g.category);
        Profile pr = plugin.profiles().of(p);
        if (a.length == 0 || !cats.contains(a[0].toLowerCase(Locale.ROOT))) {
            p.sendMessage(plugin.messages().msg(p, "notify-usage", Placeholder.unparsed("list", String.join(", ", cats))));
            for (String c : cats) {
                p.sendMessage(plugin.messages().msg(p, "module-line", Placeholder.unparsed("module", c),
                        Placeholder.parsed("state", st.raw(p, pr.annOff.contains(c) ? "state-off" : "state-on"))));
            }
            return;
        }
        String c = a[0].toLowerCase(Locale.ROOT);
        boolean nowOff = pr.annOff.add(c);
        if (!nowOff) pr.annOff.remove(c);
        plugin.profiles().touch();
        p.sendMessage(plugin.messages().msg(p, "notify-set", Placeholder.unparsed("category", c),
                Placeholder.parsed("state", st.raw(p, nowOff ? "state-off" : "state-on"))));
    }

    List<String> tab(CommandSender s, String[] a) {
        List<String> out = new ArrayList<>();
        if (!s.hasPermission("sourcechat.announce")) return out;
        if (a.length == 1) {
            out.addAll(List.of("list", "now", "send", "add", "remove", "toggle", "group", "interval", "reload"));
        } else if (a.length == 2) {
            switch (a[0].toLowerCase(Locale.ROOT)) {
                case "now", "remove", "toggle" -> {
                    for (Group g : groups.values()) for (Msg m : g.msgs) out.add(m.id());
                }
                case "send" -> out.addAll(TYPES);
                case "group", "interval" -> out.addAll(groups.keySet());
                default -> {
                }
            }
        } else if (a.length == 3) {
            if (a[0].equalsIgnoreCase("add")) out.addAll(TYPES);
            else if (a[0].equalsIgnoreCase("group")) out.addAll(List.of("on", "off"));
        }
        return out;
    }

    List<String> categories() {
        Set<String> c = new HashSet<>();
        for (Group g : groups.values()) c.add(g.category);
        return new ArrayList<>(c);
    }
}
