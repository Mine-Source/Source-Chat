package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Sociales: /msg, /reply, /ignore, /togglemsg. */
final class Commands implements TabExecutor {

    private final SourceChat plugin;

    Commands(SourceChat plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        return switch (cmd.getName().toLowerCase(Locale.ROOT)) {
            case "msg" -> msg(s, a);
            case "reply" -> reply(s, a);
            case "ignore" -> ignore(s, a);
            case "togglemsg" -> toggleMsg(s);
            case "conv" -> conv(s, a);
            default -> false;
        };
    }

    // ---------------------------------------------------------------- conversación automática

    /** /conv <jugador>: lo que escribas en el chat va por privado a esa persona. /conv off lo desactiva. */
    private boolean conv(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!(s instanceof Player p)) {
            plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
            return true;
        }
        Profile me = plugin.profiles().of(p);
        if (a.length == 0 || a[0].equalsIgnoreCase("off")) {
            if (me.conv == null && a.length == 0) {
                plugin.messageService().send(s, MessageRequest.prefixed("usage-conv"));
                return true;
            }
            me.conv = null;
            plugin.messageService().send(s, MessageRequest.prefixed("conv-off"));
            return true;
        }
        Player target = plugin.names().byName(a[0]);
        if (target == null || target.equals(p)) {
            plugin.messageService().send(s, MessageRequest.prefixed("player-not-found"));
            return true;
        }
        me.conv = target.getUniqueId();
        s.sendMessage(plugin.messages().msg(s, "conv-on", Placeholder.unparsed("player", target.getName())));
        return true;
    }

    // ---------------------------------------------------------------- mensajes privados

    private boolean msg(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (a.length < 2) {
            plugin.messageService().send(s, MessageRequest.prefixed("usage-msg"));
            return true;
        }
        Player target = plugin.names().byName(a[0]);
        if (target == null) {
            plugin.messageService().send(s, MessageRequest.prefixed("player-not-found"));
            return true;
        }
        whisper(s, target, String.join(" ", Arrays.copyOfRange(a, 1, a.length)));
        return true;
    }

    private boolean reply(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!(s instanceof Player p)) {
            plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
            return true;
        }
        if (a.length == 0) {
            plugin.messageService().send(s, MessageRequest.prefixed("usage-reply"));
            return true;
        }
        UUID last = plugin.profiles().of(p).lastMsg;
        Player target = last == null ? null : Bukkit.getPlayer(last);
        if (target == null) {
            plugin.messageService().send(s, MessageRequest.prefixed("reply-none"));
            return true;
        }
        whisper(s, target, String.join(" ", a));
        return true;
    }

    void whisper(CommandSender s, Player target, String raw) {
        Settings st = plugin.settings();
        if (s instanceof Player p) {
            Profile mine = plugin.profiles().of(p);
            if (mine.muted()) {
                String muteTime = mine.muteUntil == Long.MAX_VALUE
                        ? st.raw(s, "time-permanent")
                        : Durations.format(mine.muteUntil - System.currentTimeMillis());
                plugin.messageService().send(s, MessageRequests.muted(muteTime, mine.muteReason));
                return;
            }
            if (p.equals(target)) {
                plugin.messageService().send(s, MessageRequest.prefixed("msg-self"));
                return;
            }
            Filters fl = plugin.filters();
            if (fl != null && !p.hasPermission("sourcechat.bypass.filter")) {
                Filters.Verdict fv = fl.checkPrivateChat(p, raw);
                if (fv.blocked()) {
                    if (fv.message() != null) plugin.messageService().send(s, fv.message());
                    else plugin.messageService().send(s, MessageRequest.prefixed("blocked"));
                    return;
                }
                raw = fv.text();
            }
            boolean bypass = p.hasPermission("sourcechat.bypass.ignore");
            Profile tp = plugin.profiles().of(target);
            if (!bypass && tp.ignored.contains(plugin.profiles().id(p))) {
                plugin.messageService().send(s, MessageRequest.prefixed("msg-ignored"));
                return;
            }
            if (!bypass && !tp.messages) {
                plugin.messageService().send(s, MessageRequest.prefixed("msg-disabled"));
                return;
            }
        }
        Component body = Text.user(s, raw);
        Component from = s instanceof Player sp ? plugin.names().name(sp, plugin.profiles().of(sp)) : Component.text(s.getName());
        Component to = plugin.names().name(target, plugin.profiles().of(target));
        target.sendMessage(plugin.messages().fmt(target, "pm-from", Placeholder.component("player", from), Placeholder.component("message", body)));
        plugin.sounds().play(target, "pm");
        s.sendMessage(plugin.messages().fmt(s, "pm-to", Placeholder.component("player", to), Placeholder.component("message", body)));
        for (UUID u : plugin.state().spies) {
            Player sp = Bukkit.getPlayer(u);
            if (sp != null && !sp.equals(target) && !sp.equals(s)) {
                sp.sendMessage(plugin.messages().fmt(sp, "spy-pm",
                        Placeholder.unparsed("from", s.getName()),
                        Placeholder.unparsed("to", target.getName()),
                        Placeholder.component("message", body)));
            }
        }
        Profile tp = plugin.profiles().of(target);
        if (tp.sounds) target.playSound(target.getLocation(), "entity.experience_orb.pickup", 0.8f, 1.6f);
        if (s instanceof Player p) {
            tp.lastMsg = p.getUniqueId();
            plugin.profiles().of(p).lastMsg = target.getUniqueId();
        }
    }

    // ---------------------------------------------------------------- /ignore y /togglemsg

    private boolean ignore(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!(s instanceof Player p)) {
            plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
            return true;
        }
        if (a.length == 0) {
            plugin.messageService().send(s, MessageRequest.prefixed("usage-ignore"));
            return true;
        }
        Player target = plugin.names().byName(a[0]);
        if (target == null) {
            plugin.messageService().send(s, MessageRequest.prefixed("player-not-found"));
            return true;
        }
        if (target.equals(p)) {
            plugin.messageService().send(s, MessageRequest.prefixed("ignore-self"));
            return true;
        }
        Profile me = plugin.profiles().of(p);
        UUID tid = plugin.profiles().id(target);
        if (me.ignored.remove(tid)) {
            s.sendMessage(plugin.messages().msg(s, "ignore-off", Placeholder.unparsed("player", target.getName())));
        } else if (target.hasPermission("sourcechat.bypass.ignore")) {
            plugin.messageService().send(s, MessageRequest.prefixed("ignore-bypass"));
            return true;
        } else {
            me.ignored.add(tid);
            s.sendMessage(plugin.messages().msg(s, "ignore-on", Placeholder.unparsed("player", target.getName())));
        }
        plugin.profiles().touch();
        return true;
    }

    private boolean toggleMsg(CommandSender s) {
        Settings st = plugin.settings();
        if (!(s instanceof Player p)) {
            plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
            return true;
        }
        Profile pr = plugin.profiles().of(p);
        pr.messages = !pr.messages;
        plugin.profiles().touch();
        s.sendMessage(plugin.messages().msg(s, pr.messages ? "togglemsg-on" : "togglemsg-off"));
        return true;
    }

    // ---------------------------------------------------------------- tab

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        if ((name.equals("msg") || name.equals("ignore") || name.equals("conv")) && a.length == 1) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        }
        String last = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(o -> !o.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
