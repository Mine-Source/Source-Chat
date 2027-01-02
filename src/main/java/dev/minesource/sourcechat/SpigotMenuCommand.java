package dev.minesource.sourcechat;

import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Small native-Spigot command/menu entry point for the isolated runtime. */
final class SpigotMenuCommand implements CommandExecutor, TabCompleter {
    private final SourceChat plugin;

    SpigotMenuCommand(SourceChat plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("This command is available in-game.");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("menu")) {
            open(player);
            return true;
        }
        if (args[0].equalsIgnoreCase("chat")) {
            Profile profile = plugin.profiles().of(player);
            profile.chat = !profile.chat;
            player.sendMessage("SourceChat: chat " + (profile.chat ? "enabled" : "disabled") + ".");
            return true;
        }
        if (args[0].equalsIgnoreCase("channel") && args.length > 1) {
            Channel channel = plugin.settings().channels().get(args[1].toLowerCase(Locale.ROOT));
            if (channel == null || !channel.canUse(player)) {
                player.sendMessage("Unknown channel or missing permission.");
                return true;
            }
            plugin.profiles().of(player).channel = channel.id();
            player.sendMessage("Active channel: " + channel.display());
            return true;
        }
        player.sendMessage("Usage: /sourcechat [menu|chat|channel <id>]");
        return true;
    }

    private void open(Player player) {
        List<Channel> channels = plugin.settings().channels().values().stream()
                .filter(channel -> channel.canUse(player)).limit(45).toList();
        int rows = channels.size() > 36 ? 6 : channels.size() > 18 ? 5 : 4;
        SpigotGui gui = plugin.spigotPlatform().chest(player, "SourceChat · Channels", rows, view -> {
            for (int i = 0; i < channels.size(); i++) {
                Channel channel = channels.get(i);
                Material material = channel.id().equalsIgnoreCase(plugin.profiles().of(player).channel)
                        ? Material.LIME_DYE : Material.PAPER;
                view.set(i, plugin.spigotPlatform().item(material, channel.display(),
                        List.of("ID: " + channel.id(), "Click to select")), click -> {
                    plugin.profiles().of(player).channel = channel.id();
                    player.closeInventory();
                    player.sendMessage("Active channel: " + channel.display());
                });
            }
            boolean enabled = plugin.profiles().of(player).chat;
            view.set(rows * 9 - 5, plugin.spigotPlatform().item(
                    enabled ? Material.LIME_WOOL : Material.RED_WOOL,
                    enabled ? "Chat: enabled" : "Chat: disabled",
                    List.of("Click to toggle chat")), click -> {
                Profile profile = plugin.profiles().of(player);
                profile.chat = !profile.chat;
                player.closeInventory();
                player.sendMessage("SourceChat: chat " + (profile.chat ? "enabled" : "disabled") + ".");
            });
            view.set(rows * 9 - 1, plugin.spigotPlatform().item(Material.BARRIER, "Close", List.of()),
                    click -> player.closeInventory());
        });
        gui.open();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("menu", "chat", "channel");
        if (args.length == 2 && args[0].equalsIgnoreCase("channel") && sender instanceof Player player) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return plugin.settings().channels().values().stream()
                    .filter(channel -> channel.canUse(player) && channel.id().startsWith(prefix))
                    .map(Channel::id).toList();
        }
        return new ArrayList<>();
    }
}
