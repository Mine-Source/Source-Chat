package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Funciones extra de chat y servidor, todas configurables: anti-bot (no hablar hasta moverse), restricciones para
 * recién llegados, colores en carteles, espía automático, canal inicial, /rules, /ping, /players y /staff.
 */
final class Extras implements Listener, CommandExecutor, TabCompleter {

    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private final SourceChat plugin;

    // Anti-bot
    private final Map<UUID, double[]> unverified = new ConcurrentHashMap<>();
    private final Set<UUID> verified = ConcurrentHashMap.newKeySet();
    private volatile boolean antibot;
    private volatile double antibotDist = 1.0;
    private volatile boolean antibotCommands = true;
    private volatile Set<String> antibotAllowed = Set.of();

    // Recién llegados: ticks jugados al entrar + momento de entrada (se puede leer desde el hilo asíncrono del chat)
    private final Map<UUID, long[]> played = new ConcurrentHashMap<>();
    private volatile boolean newbie;
    private volatile int newbieMinutes = 10;
    private volatile boolean newbieChat = true;
    private volatile Set<String> newbieCommands = Set.of();

    private volatile List<List<String>> rules = List.of();

    Extras(SourceChat plugin) {
        this.plugin = plugin;
    }

    void load() {
        var c = plugin.getConfig();
        antibot = c.getBoolean("antibot.enabled", false);
        antibotDist = Math.max(0.1, c.getDouble("antibot.min-distance", 1.0));
        antibotCommands = c.getBoolean("antibot.block-commands", true);
        antibotAllowed = lower(c.getStringList("antibot.allowed-commands"));
        if (!antibot) {
            unverified.clear();
            verified.clear();
        }

        newbie = c.getBoolean("newbie.enabled", false);
        newbieMinutes = Math.max(1, c.getInt("newbie.minutes", 10));
        newbieChat = c.getBoolean("newbie.block-chat", true);
        newbieCommands = lower(c.getStringList("newbie.blocked-commands"));

        YamlConfiguration r = Cfg.load(plugin, "rules.yml");
        List<List<String>> pages = new ArrayList<>();
        for (Object o : r.getList("pages", List.of())) {
            if (o instanceof List<?> l) {
                List<String> lines = new ArrayList<>();
                for (Object x : l) lines.add(String.valueOf(x));
                if (!lines.isEmpty()) pages.add(List.copyOf(lines));
            } else if (o != null) {
                pages.add(List.of(String.valueOf(o)));
            }
        }
        rules = List.copyOf(pages);
        refreshPlayerTracking();
    }

    static boolean shouldMarkUnverified(boolean enabled, boolean alreadyVerified, boolean bypass) {
        return enabled && !alreadyVerified && !bypass;
    }

    private void refreshPlayerTracking() {
        if (!antibot) {
            unverified.clear();
            verified.clear();
        } else {
            for (Player p : Bukkit.getOnlinePlayers()) {
                UUID id = p.getUniqueId();
                if (p.hasPermission("sourcechat.bypass.antibot")) {
                    unverified.remove(id);
                    verified.add(id);
                } else if (shouldMarkUnverified(true, verified.contains(id), false)) {
                    var location = p.getLocation();
                    unverified.computeIfAbsent(id, ignored ->
                            new double[]{location.getX(), location.getY(), location.getZ()});
                }
            }
        }

        if (!newbie) {
            played.clear();
        } else {
            long now = System.currentTimeMillis();
            for (Player p : Bukkit.getOnlinePlayers()) {
                UUID id = p.getUniqueId();
                played.computeIfAbsent(id, ignored ->
                        new long[]{p.getStatistic(Statistic.PLAY_ONE_MINUTE), now});
            }
        }
    }

    private static Set<String> lower(List<String> in) {
        Set<String> out = new HashSet<>();
        for (String s : in) {
            String t = s.trim().toLowerCase(Locale.ROOT);
            if (t.startsWith("/")) t = t.substring(1);
            if (!t.isEmpty()) out.add(t);
        }
        return Set.copyOf(out);
    }

    // ------------------------------------------------------------ consultas (seguras desde el hilo del chat)

    boolean antibotBlocked(Player p) {
        if (!antibot) return false;
        UUID id = p.getUniqueId();
        if (p.hasPermission("sourcechat.bypass.antibot")) {
            unverified.remove(id);
            verified.add(id);
            return false;
        }
        return unverified.containsKey(id);
    }

    /** Segundos que le faltan a un recién llegado para poder escribir (0 = puede). */
    long newbieChatLeft(Player p) {
        if (!newbie || !newbieChat || p.hasPermission("sourcechat.bypass.newbie")) return 0;
        return left(p);
    }

    private long left(Player p) {
        long[] t = played.get(p.getUniqueId());
        if (t == null) return 0;
        long secs = t[0] / 20 + (System.currentTimeMillis() - t[1]) / 1000;
        return Math.max(0, newbieMinutes * 60L - secs);
    }

    // ------------------------------------------------------------ eventos

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        var c = plugin.getConfig();
        if (antibot) {
            UUID id = p.getUniqueId();
            if (p.hasPermission("sourcechat.bypass.antibot")) {
                unverified.remove(id);
                verified.add(id);
            } else {
                verified.remove(id);
                var l = p.getLocation();
                unverified.put(id, new double[]{l.getX(), l.getY(), l.getZ()});
            }
        }
        if (newbie) {
            played.put(p.getUniqueId(), new long[]{p.getStatistic(Statistic.PLAY_ONE_MINUTE), System.currentTimeMillis()});
        }
        // Espía automático para el staff.
        if (c.getBoolean("spy.auto-enable", false) && p.hasPermission("sourcechat.spy")) plugin.state().spies.add(p.getUniqueId());
        if (c.getBoolean("spy.auto-enable-commands", false) && p.hasPermission("sourcechat.spy.commands")) {
            plugin.state().cmdSpies.add(p.getUniqueId());
        }
        // Canal al entrar.
        String jc = c.getString("channels.join-channel", "").toLowerCase(Locale.ROOT);
        if (!jc.isEmpty()) {
            Channel ch = plugin.settings().channels().get(jc);
            if (ch != null && ch.canUse(p)) plugin.profiles().of(p).channel = jc;
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        unverified.remove(e.getPlayer().getUniqueId());
        verified.remove(e.getPlayer().getUniqueId());
        played.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (unverified.isEmpty() || !e.hasChangedPosition()) return;
        double[] o = unverified.get(e.getPlayer().getUniqueId());
        if (o == null) return;
        var to = e.getTo();
        double dx = to.getX() - o[0], dy = to.getY() - o[1], dz = to.getZ() - o[2];
        if (dx * dx + dy * dy + dz * dz >= antibotDist * antibotDist) {
            UUID id = e.getPlayer().getUniqueId();
            if (unverified.remove(id) != null) verified.add(id);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        String msg = e.getMessage();
        String base = msg.startsWith("/") ? msg.substring(1) : msg;
        String first = base.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        int colon = first.indexOf(':');
        String bare = colon >= 0 ? first.substring(colon + 1) : first;
        Settings st = plugin.settings();
        if (antibot && antibotCommands && unverified.containsKey(p.getUniqueId()) && !antibotAllowed.contains(bare)) {
            e.setCancelled(true);
            plugin.messageService().send(p, MessageRequest.prefixed("antibot-command"));
            return;
        }
        if (newbie && newbieCommands.contains(bare) && !p.hasPermission("sourcechat.bypass.newbie")) {
            long left = left(p);
            if (left > 0) {
                e.setCancelled(true);
                p.sendMessage(plugin.messages().msg(p, "newbie-command", Placeholder.unparsed("time", Durations.format(left * 1000L))));
            }
        }
    }

    /** Colores en carteles (&a, &#rrggbb, <gradient>): solo con el permiso sourcechat.sign.color. Va después de los filtros. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSign(SignChangeEvent e) {
        if (!plugin.getConfig().getBoolean("signs.colors", true) || !e.getPlayer().hasPermission("sourcechat.sign.color")) return;
        List<Component> lines = e.lines();
        for (int i = 0; i < lines.size(); i++) {
            String t = PLAIN.serialize(lines.get(i));
            if (t.isEmpty() || (t.indexOf('&') < 0 && t.indexOf('<') < 0)) continue;
            e.line(i, Text.SAFE.deserialize(Text.legacyToMini(t)));
        }
    }

    // ------------------------------------------------------------ comandos

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        Settings st = plugin.settings();
        switch (cmd.getName().toLowerCase(Locale.ROOT)) {
            case "rules" -> rules(s, a);
            case "ping" -> ping(s, a);
            case "players" -> {
                List<Component> names = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) if (!vanished(p) || s.hasPermission("sourcechat.list.vanished")) names.add(display(p));
                s.sendMessage(plugin.messages().fmt(s, "list-players", Placeholder.unparsed("count", String.valueOf(names.size())),
                        Placeholder.component("players", join(names))));
            }
            case "staff" -> {
                String perm = plugin.getConfig().getString("lists.staff-permission", "sourcechat.staffchat");
                List<Component> names = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.hasPermission(perm) && (!vanished(p) || s.hasPermission("sourcechat.list.vanished"))) names.add(display(p));
                }
                if (names.isEmpty()) plugin.messageService().send(s, MessageRequest.prefixed("list-staff-none"));
                else s.sendMessage(plugin.messages().fmt(s, "list-staff", Placeholder.unparsed("count", String.valueOf(names.size())),
                        Placeholder.component("players", join(names))));
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private Component line(CommandSender s, String raw) {
        String t = raw;
        if (s instanceof Player p) {
            if (plugin.papi()) t = PapiHook.safe(p, t);
            t = Text.legacyToMini(t);
            return Text.MM.deserialize(t, Placeholder.unparsed("player", p.getName()),
                    Placeholder.unparsed("online", String.valueOf(Bukkit.getOnlinePlayers().size())));
        }
        return Text.MM.deserialize(Text.legacyToMini(t), Placeholder.unparsed("player", s.getName()),
                Placeholder.unparsed("online", String.valueOf(Bukkit.getOnlinePlayers().size())));
    }

    private void rules(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        List<List<String>> pages = rules;
        if (pages.isEmpty()) {
            plugin.messageService().send(s, MessageRequest.prefixed("rules-none"));
            return;
        }
        int n = 1;
        if (a.length > 0) {
            try {
                n = Integer.parseInt(a[0]);
            } catch (NumberFormatException ex) {
                n = 0;
            }
        }
        if (n < 1 || n > pages.size()) {
            s.sendMessage(plugin.messages().msg(s, "rules-page-invalid", Placeholder.unparsed("pages", String.valueOf(pages.size()))));
            return;
        }
        for (String l : pages.get(n - 1)) s.sendMessage(line(s, l));
        if (pages.size() > 1) {
            Component prev = n > 1 ? plugin.messages().fmt(s, "rules-prev").clickEvent(ClickEvent.runCommand("/rules " + (n - 1))) : Component.empty();
            Component next = n < pages.size() ? plugin.messages().fmt(s, "rules-next").clickEvent(ClickEvent.runCommand("/rules " + (n + 1))) : Component.empty();
            s.sendMessage(plugin.messages().fmt(s, "rules-nav", Placeholder.unparsed("page", String.valueOf(n)),
                    Placeholder.unparsed("pages", String.valueOf(pages.size())),
                    Placeholder.component("prev", prev), Placeholder.component("next", next)));
        }
    }

    private void ping(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        Player target;
        if (a.length > 0) {
            if (!s.hasPermission("sourcechat.ping.others")) {
                plugin.messageService().send(s, MessageRequest.prefixed("no-permission"));
                return;
            }
            target = Bukkit.getPlayerExact(a[0]);
            if (target == null) {
                plugin.messageService().send(s, MessageRequest.prefixed("player-not-found"));
                return;
            }
        } else if (s instanceof Player p) {
            target = p;
        } else {
            plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
            return;
        }
        int ms = target.getPing();
        Component shown = Component.text(ms + "ms", ms <= 80 ? NamedTextColor.GREEN : ms <= 150 ? NamedTextColor.YELLOW : NamedTextColor.RED);
        s.sendMessage(plugin.messages().msg(s, target.equals(s) ? "ping-self" : "ping-other",
                Placeholder.component("ping", shown), Placeholder.unparsed("player", target.getName())));
    }

    private Component display(Player p) {
        return plugin.names().name(p, plugin.profiles().of(p));
    }

    private static Component join(List<Component> l) {
        return Component.join(net.kyori.adventure.text.JoinConfiguration.separator(Component.text(", ", NamedTextColor.GRAY)), l);
    }

    private static boolean vanished(Player p) {
        for (var m : p.getMetadata("vanished")) if (m.asBoolean()) return true;
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        String n = cmd.getName().toLowerCase(Locale.ROOT);
        if (n.equals("ping") && a.length == 1 && s.hasPermission("sourcechat.ping.others")) {
            for (Player p : Bukkit.getOnlinePlayers()) if (!vanished(p)) out.add(p.getName());
        } else if (n.equals("rules") && a.length == 1) {
            for (int i = 1; i <= rules.size(); i++) out.add(String.valueOf(i));
        }
        String pre = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(pre));
        return out;
    }
}
