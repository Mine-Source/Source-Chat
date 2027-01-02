package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Bukkit-only implementation of SourceChat's local player mute commands.
 * Kept separate from ModCommands so the Spigot classloader never links Paper/Adventure code.
 */
final class SpigotModCommands implements TabExecutor {
    private static final String MOD = "sourcechat.mod";
    private final SourceChat plugin;

    SpigotModCommands(SourceChat plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(MOD)) {
            plugin.messageService().send(sender, MessageRequest.prefixed("no-permission"));
            return true;
        }
        switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "chatmute" -> mute(sender, args);
            case "chatunmute" -> unmute(sender, args);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void mute(CommandSender sender, String[] args) {
        if (args.length < 1) {
            plugin.messageService().send(sender, MessageRequest.prefixed("usage-mute"));
            return;
        }
        ProfileStore.Target target = plugin.profiles().target(args[0]);
        if (target == null) {
            plugin.messageService().send(sender, MessageRequest.prefixed("player-not-found"));
            return;
        }

        long duration = 0L;
        int reasonStart = 1;
        if (args.length > 1) {
            long parsed = Durations.parse(args[1]);
            if (parsed >= 0) {
                duration = parsed;
                reasonStart = 2;
            } else if (!args[1].isEmpty() && Character.isDigit(args[1].charAt(0))) {
                plugin.messageService().send(sender, MessageRequest.prefixed("usage-mute"));
                return;
            }
        }
        String reason = reasonStart < args.length
                ? String.join(" ", Arrays.copyOfRange(args, reasonStart, args.length))
                : plugin.settings().raw(sender, "mute-default-reason");

        Profile profile = plugin.profiles().get(target.id());
        profile.muteUntil = duration == 0L ? Long.MAX_VALUE : System.currentTimeMillis() + duration;
        profile.muteReason = reason;
        plugin.profiles().touch();
        plugin.modlog().record(sender.getName(), "mute", target.name(),
                (duration == 0L ? "perm" : Durations.format(duration)) + " · " + reason);

        String displayTime = duration == 0L
                ? plugin.settings().raw(sender, "time-permanent")
                : Durations.format(duration);
        plugin.messageService().send(sender, MessageRequest.prefixed("mute-done")
                .with(MessageRequest.Argument.untrustedText("player", target.name()))
                .with(MessageRequest.Argument.trustedMarkup("time", displayTime)));

        if (target.online() != null) {
            String remaining = profile.muteUntil == Long.MAX_VALUE
                    ? plugin.settings().raw(target.online(), "time-permanent")
                    : Durations.format(profile.muteUntil - System.currentTimeMillis());
            plugin.messageService().send(target.online(), MessageRequests.muted(remaining, reason));
        }
    }

    private void unmute(CommandSender sender, String[] args) {
        if (args.length < 1) {
            plugin.messageService().send(sender, MessageRequest.prefixed("usage-unmute"));
            return;
        }
        ProfileStore.Target target = plugin.profiles().target(args[0]);
        if (target == null) {
            plugin.messageService().send(sender, MessageRequest.prefixed("player-not-found"));
            return;
        }
        Profile profile = plugin.profiles().get(target.id());
        if (!profile.muted()) {
            plugin.messageService().send(sender, MessageRequest.prefixed("not-muted")
                    .with(MessageRequest.Argument.untrustedText("player", target.name())));
            return;
        }
        profile.muteUntil = 0L;
        profile.muteReason = "";
        plugin.profiles().touch();
        plugin.modlog().record(sender.getName(), "unmute", target.name(), "");
        plugin.messageService().send(sender, MessageRequest.prefixed("unmute-done"));
        if (target.online() != null) {
            plugin.messageService().send(target.online(), MessageRequest.prefixed("unmute-notify"));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(MOD)) return List.of();
        String name = command.getName().toLowerCase(Locale.ROOT);
        List<String> candidates = new ArrayList<>();
        if ((name.equals("chatmute") || name.equals("chatunmute")) && args.length == 1) {
            for (Player player : Bukkit.getOnlinePlayers()) candidates.add(player.getName());
        } else if (name.equals("chatmute") && args.length == 2) {
            candidates.addAll(List.of("10m", "1h", "1d", "perm"));
        }
        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        candidates.removeIf(candidate -> !candidate.toLowerCase(Locale.ROOT).startsWith(prefix));
        return candidates;
    }
}
