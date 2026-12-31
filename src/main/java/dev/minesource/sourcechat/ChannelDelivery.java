package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.function.Consumer;

/** Shared recipient policy for the legacy Adventure API and the platform-neutral API. */
final class ChannelDelivery {

    private ChannelDelivery() {
    }

    static int deliver(SourceChat plugin, Player sender, String channelId, Consumer<Player> delivery) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(delivery, "delivery");
        if (!plugin.settings().chatEnabled() || sender == null || !sender.isOnline()
                || channelId == null || channelId.isBlank()) return 0;

        String id = channelId.trim().toLowerCase(java.util.Locale.ROOT);
        Channel channel = plugin.settings().channels().get(id);
        if (channel == null || !channel.canUse(sender)) return 0;

        Settings settings = plugin.settings();
        var origin = sender.getLocation();
        boolean worldSplit = settings.worldChatFor(channel.id())
                && !sender.hasPermission("sourcechat.worldchat.bypass");
        String senderGroup = worldSplit ? settings.worldGroup(origin.getWorld().getName()) : null;
        Profile senderProfile = plugin.profiles().of(sender);
        long channelMuteUntil = senderProfile.channelMutedUntil(channel.id());
        if (!senderProfile.chat || senderProfile.muted()
                || channelMuteUntil == Long.MAX_VALUE || channelMuteUntil > System.currentTimeMillis()) return 0;

        var senderId = plugin.profiles().id(sender);
        boolean bypassIgnore = sender.hasPermission("sourcechat.bypass.ignore");
        int delivered = 0;

        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!channel.canUse(viewer)) continue;
            if (worldSplit && !viewer.hasPermission("sourcechat.worldchat.bypass")
                    && !senderGroup.equals(settings.worldGroup(viewer.getWorld().getName()))) continue;
            if ((channel.worldOnly() || channel.radius() >= 0) && !viewer.getWorld().equals(origin.getWorld())) continue;
            if (channel.radius() >= 0 && viewer.getLocation().distanceSquared(origin)
                    > (double) channel.radius() * channel.radius()) continue;

            Profile profile = plugin.profiles().of(viewer);
            if (!profile.chat || (!bypassIgnore && profile.ignored.contains(senderId))) continue;
            delivery.accept(viewer);
            delivered++;
        }
        return delivered;
    }
}
