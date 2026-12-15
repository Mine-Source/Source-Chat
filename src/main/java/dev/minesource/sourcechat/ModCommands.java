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
import java.util.UUID;

/**
 * Moderación y canales: /mute /unmute /clearchat /lockchat /slowmode /chatspy /channel /broadcast
 * /staffchat /announce /chatgame.
 */
final class ModCommands implements TabExecutor {

    private static final String MOD = "sourcechat.mod";

    private final SourceChat plugin;

    ModCommands(SourceChat plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        Settings st = plugin.settings();
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        boolean needsMod = switch (name) {
            case "mute", "unmute", "clearchat", "lockchat", "slowmode", "broadcast", "channelmute", "channelunmute" -> true;
            default -> false;
        };
        if (needsMod && !s.hasPermission(MOD)) {
            plugin.messageService().send(s, MessageRequest.prefixed("no-permission"));
            return true;
        }
        switch (name) {
            case "mute" -> mute(s, a);
            case "unmute" -> unmute(s, a);
            case "channelmute" -> channelMute(s, a);
            case "channelunmute" -> channelUnmute(s, a);
            case "clearchat" -> clear(s);
            case "lockchat" -> lock(s);
            case "slowmode" -> slow(s, a);
            case "chatspy" -> spy(s, a);
            case "channel" -> channel(s, a);
            case "broadcast" -> broadcast(s, a);
            case "staffchat" -> staff(s, a);
            case "announce" -> {
                if (plugin.announcer() == null) plugin.messageService().send(s, MessageRequest.prefixed("module-disabled"));
                else plugin.announcer().command(s, a);
            }
            case "chatgame" -> {
                if (plugin.games() == null) plugin.messageService().send(s, MessageRequest.prefixed("module-disabled"));
                else plugin.games().command(s, a);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- silencios

    private void mute(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (a.length < 1) {
            plugin.messageService().send(s, MessageRequest.prefixed("usage-mute"));
            return;
        }
        ProfileStore.Target t = plugin.profiles().target(a[0]);
        if (t == null) {
            plugin.messageService().send(s, MessageRequest.prefixed("player-not-found"));
            return;
        }
        long ms = 0;
        int idx = 1;
        if (a.length > 1) {
            long d = Durations.parse(a[1]);
            if (d >= 0) {
                ms = d;
                idx = 2;
            } else if (Character.isDigit(a[1].charAt(0))) {
                plugin.messageService().send(s, MessageRequest.prefixed("usage-mute"));
                return;
            }
        }
        String reason = idx < a.length ? String.join(" ", Arrays.copyOfRange(a, idx, a.length)) : st.raw(s, "mute-default-reason");
        Profile pr = plugin.profiles().get(t.id());
        pr.muteUntil = ms == 0 ? Long.MAX_VALUE : System.currentTimeMillis() + ms;
        pr.muteReason = reason;
        plugin.profiles().touch();

        plugin.modlog().record(s.getName(), "mute", t.name(), (ms == 0 ? "perm" : Durations.format(ms)) + " · " + reason);
        if (plugin.discord() != null) plugin.discord().alert("Mute", "**" + t.name() + "** · " + s.getName());
        s.sendMessage(plugin.messages().msg(s, "mute-done", Placeholder.unparsed("player", t.name()),
                Placeholder.parsed("time", ms == 0 ? st.raw(s, "time-permanent") : Durations.format(ms))));
        if (t.online() != null) {
            String muteTime = pr.muteUntil == Long.MAX_VALUE
                    ? st.raw(t.online(), "time-permanent")
                    : Durations.format(pr.muteUntil - System.currentTimeMillis());
            plugin.messageService().send(t.online(), MessageRequests.muted(muteTime, pr.muteReason));
        }
    }

    private void unmute(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (a.length < 1) {
            plugin.messageService().send(s, MessageRequest.prefixed("usage-unmute"));
            return;
        }
        ProfileStore.Target t = plugin.profiles().target(a[0]);
        if (t == null) {
            plugin.messageService().send(s, MessageRequest.prefixed("player-not-found"));
            return;
        }
        Profile pr = plugin.profiles().get(t.id());
        if (!pr.muted()) {
            s.sendMessage(plugin.messages().msg(s, "not-muted", Placeholder.unparsed("player", t.name())));
            return;
        }
        pr.muteUntil = 0;
        pr.muteReason = "";
        plugin.profiles().touch();
        plugin.modlog().record(s.getName(), "unmute", t.name(), "");
        s.sendMessage(plugin.messages().msg(s, "unmute-done", Placeholder.unparsed("player", t.name())));
        if (t.online() != null) t.online().sendMessage(plugin.messages().msg(t.online(), "unmute-notify"));
    }

    // ---------------------------------------------------------------- silencio por canal

    private void channelMute(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (a.length < 2) {
            plugin.messageService().send(s, MessageRequest.prefixed("usage-channelmute"));
            return;
        }
        Channel ch = st.channels().get(a[1].toLowerCase(Locale.ROOT));
        if (ch == null) {
            s.sendMessage(plugin.messages().msg(s, "channel-unknown", Placeholder.unparsed("list", String.join(", ", st.channels().keySet()))));
            return;
        }
        ProfileStore.Target t = plugin.profiles().target(a[0]);
        if (t == null) {
            plugin.messageService().send(s, MessageRequest.prefixed("player-not-found"));
            return;
        }
        long ms = a.length > 2 ? Durations.parse(a[2]) : 0;
        if (a.length > 2 && ms < 0 && !a[2].equalsIgnoreCase("perm")) {
            plugin.messageService().send(s, MessageRequest.prefixed("usage-channelmute"));
            return;
        }
        if (ms < 0) ms = 0;
        Profile pr = plugin.profiles().get(t.id());
        pr.channelMutes.put(ch.id(), ms == 0 ? Long.MAX_VALUE : System.currentTimeMillis() + ms);
        plugin.profiles().touch();
        String time = ms == 0 ? st.raw(s, "time-permanent") : Durations.format(ms);
        plugin.modlog().record(s.getName(), "channel-mute", t.name(), ch.id() + " · " + time);
        s.sendMessage(plugin.messages().msg(s, "channelmute-done", Placeholder.unparsed("player", t.name()),
                Placeholder.unparsed("channel", ch.id()), Placeholder.parsed("time", time)));
        if (t.online() != null) {
            t.online().sendMessage(plugin.messages().msg(t.online(), "channelmute-notify", Placeholder.unparsed("channel", ch.id()),
                    Placeholder.parsed("time", time)));
        }
    }

    private void channelUnmute(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (a.length < 2) {
            plugin.messageService().send(s, MessageRequest.prefixed("usage-channelunmute"));
            return;
        }
        ProfileStore.Target t = plugin.profiles().target(a[0]);
        if (t == null) {
            plugin.messageService().send(s, MessageRequest.prefixed("player-not-found"));
            return;
        }
        String id = a[1].toLowerCase(Locale.ROOT);
        Profile pr = plugin.profiles().get(t.id());
        if (pr.channelMutedUntil(id) == 0) {
            s.sendMessage(plugin.messages().msg(s, "channelmute-none", Placeholder.unparsed("player", t.name()), Placeholder.unparsed("channel", id)));
            return;
        }
        pr.channelMutes.remove(id);
        plugin.profiles().touch();
        plugin.modlog().record(s.getName(), "channel-unmute", t.name(), id);
        s.sendMessage(plugin.messages().msg(s, "channelunmute-done", Placeholder.unparsed("player", t.name()), Placeholder.unparsed("channel", id)));
    }

    // ---------------------------------------------------------------- estado del chat

    private void clear(CommandSender s) {
        Component blank = Component.text("\n".repeat(100));
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.hasPermission("sourcechat.bypass.clear")) p.sendMessage(blank);
        }
        plugin.modlog().record(s.getName(), "clearchat", "", "");
        Bukkit.broadcast(plugin.messages().msg("clearchat-done", Placeholder.unparsed("player", s.getName())));
    }

    private void lock(CommandSender s) {
        ChatState state = plugin.state();
        state.locked = !state.locked;
        plugin.modlog().record(s.getName(), state.locked ? "lockchat-on" : "lockchat-off", "", "");
        Bukkit.broadcast(plugin.messages().msg(state.locked ? "lock-on" : "lock-off",
                Placeholder.unparsed("player", s.getName())));
    }

    private void slow(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (a.length < 1) {
            plugin.messageService().send(s, MessageRequest.prefixed("usage-slowmode"));
            return;
        }
        int secs;
        if (a[0].equalsIgnoreCase("off")) {
            secs = 0;
        } else {
            try {
                secs = Integer.parseInt(a[0]);
            } catch (NumberFormatException ex) {
                plugin.messageService().send(s, MessageRequest.prefixed("usage-slowmode"));
                return;
            }
        }
        secs = Math.max(0, Math.min(secs, 3600));
        plugin.state().slowSeconds = secs;
        if (secs == 0) {
            Bukkit.broadcast(plugin.messages().msg("slow-off"));
        } else {
            Bukkit.broadcast(plugin.messages().msg("slow-on", Placeholder.unparsed("seconds", String.valueOf(secs))));
        }
    }

    private void spy(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (a.length > 0 && a[0].equalsIgnoreCase("commands")) {
            if (!(s instanceof Player cp) || !cp.hasPermission("sourcechat.spy.commands")) {
                s.sendMessage(plugin.messages().msg(s, s instanceof Player ? "no-permission" : "only-players"));
                return;
            }
            boolean off = plugin.state().cmdSpies.remove(cp.getUniqueId());
            if (!off) plugin.state().cmdSpies.add(cp.getUniqueId());
            cp.sendMessage(plugin.messages().msg(cp, off ? "spyc-off" : "spyc-on"));
            return;
        }
        if (a.length > 0 && a[0].equalsIgnoreCase("content")) {
            if (!(s instanceof Player cp) || !cp.hasPermission("sourcechat.spy.content")) {
                s.sendMessage(plugin.messages().msg(s, s instanceof Player ? "no-permission" : "only-players"));
                return;
            }
            Filters filters = plugin.filters();
            if (filters == null || !filters.contentSpyEnabled()) {
                plugin.messageService().send(cp, MessageRequest.prefixed("spy-content-disabled"));
                return;
            }
            boolean off = plugin.state().contentSpies.remove(cp.getUniqueId());
            if (!off) plugin.state().contentSpies.add(cp.getUniqueId());
            cp.sendMessage(plugin.messages().msg(cp, off ? "spyc-content-off" : "spyc-content-on"));
            return;
        }
        if (!(s instanceof Player p) || !p.hasPermission("sourcechat.spy")) {
            s.sendMessage(plugin.messages().msg(s, s instanceof Player ? "no-permission" : "only-players"));
            return;
        }
        UUID id = p.getUniqueId();
        if (plugin.state().spies.remove(id)) {
            plugin.messageService().send(p, MessageRequest.prefixed("spy-off"));
        } else {
            plugin.state().spies.add(id);
            plugin.messageService().send(p, MessageRequest.prefixed("spy-on"));
        }
    }

    // ---------------------------------------------------------------- canales y staff chat

    private void channel(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!(s instanceof Player p)) {
            plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
            return;
        }
        Profile pr = plugin.profiles().of(p);
        if (a.length == 0) {
            List<String> usable = new ArrayList<>();
            for (Channel c : st.channels().values()) if (c.canUse(p)) usable.add(c.id());
            Channel cur = st.channel(pr.channel);
            p.sendMessage(plugin.messages().msg(p, "channel-list",
                    Placeholder.unparsed("current", cur.id()),
                    Placeholder.unparsed("list", String.join(", ", usable))));
            return;
        }
        Channel target = st.channels().get(a[0].toLowerCase(Locale.ROOT));
        if (target == null || !target.canUse(p)) {
            plugin.messageService().send(p, MessageRequest.prefixed("channel-unknown"));
            return;
        }
        pr.channel = target.id().equals(st.defaultChannel()) ? null : target.id();
        plugin.profiles().touch();
        p.sendMessage(plugin.messages().msg(p, "channel-set", Placeholder.unparsed("channel", target.id())));
    }

    /** /staffchat: sin argumentos alterna el canal de staff; con texto envía un mensaje directo al staff. */
    private void staff(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!s.hasPermission("sourcechat.staffchat")) {
            plugin.messageService().send(s, MessageRequest.prefixed("no-permission"));
            return;
        }
        if (a.length == 0) {
            if (!(s instanceof Player p)) {
                plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
                return;
            }
            String id = plugin.getConfig().getString("staffchat.channel", "staff").toLowerCase(Locale.ROOT);
            Channel ch = st.channels().get(id);
            if (ch == null) {
                plugin.messageService().send(p, MessageRequest.prefixed("staffchat-nochannel"));
                return;
            }
            Profile pr = plugin.profiles().of(p);
            if (id.equals(pr.channel)) {
                pr.channel = null;
                plugin.messageService().send(p, MessageRequest.prefixed("staffchat-off"));
            } else {
                pr.channel = id;
                plugin.messageService().send(p, MessageRequest.prefixed("staffchat-on"));
            }
            plugin.profiles().touch();
            return;
        }
        Component body = Text.user(s, String.join(" ", a));
        Component from = s instanceof Player sp ? plugin.names().name(sp, plugin.profiles().of(sp)) : Component.text(s.getName());
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o.hasPermission("sourcechat.staffchat")) {
                o.sendMessage(plugin.messages().fmt(o, "staffchat-format", Placeholder.component("player", from),
                        Placeholder.component("message", body)));
            }
        }
        Bukkit.getConsoleSender().sendMessage(plugin.messages().fmt("staffchat-format", Placeholder.component("player", from),
                Placeholder.component("message", body)));
    }

    private void broadcast(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (a.length == 0) {
            plugin.messageService().send(s, MessageRequest.prefixed("usage-broadcast"));
            return;
        }
        Bukkit.broadcast(plugin.messages().fmt("broadcast-format", Placeholder.parsed("message", String.join(" ", a))));
    }

    // ---------------------------------------------------------------- tab

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        if ((name.equals("channelmute") || name.equals("channelunmute")) && s.hasPermission(MOD)) {
            if (a.length == 1) for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            else if (a.length == 2) out.addAll(plugin.settings().channels().keySet());
            else if (a.length == 3 && name.equals("channelmute")) out.addAll(List.of("10m", "1h", "1d", "perm"));
        } else if ((name.equals("mute") || name.equals("unmute")) && a.length == 1) {
            if (s.hasPermission(MOD)) for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else if (name.equals("mute") && a.length == 2) {
            out.addAll(List.of("10m", "1h", "1d", "perm"));
        } else if (name.equals("slowmode") && a.length == 1) {
            out.addAll(List.of("off", "3", "5", "10"));
        } else if (name.equals("channel") && a.length == 1 && s instanceof Player p) {
            for (Channel c : plugin.settings().channels().values()) if (c.canUse(p)) out.add(c.id());
        } else if (name.equals("announce") && plugin.announcer() != null) {
            out.addAll(plugin.announcer().tab(s, a));
        } else if (name.equals("chatgame") && plugin.games() != null) {
            out.addAll(plugin.games().tab(s, a));
        }
        String last = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(o -> !o.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
