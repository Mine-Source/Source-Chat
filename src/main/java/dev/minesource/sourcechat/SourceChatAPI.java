package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Stable, versioned integration surface for plugins that need to inspect or publish SourceChat channel messages.
 *
 * <p>Publishing through this API is intended for trusted server plugins. It does not run player-chat moderation,
 * formatting, token expansion, logging, or Discord forwarding; callers must prepare a safe Component themselves.
 * All methods that access Bukkit player/world/profile state must be called on the server thread.</p>
 */
public final class SourceChatAPI {
    public static final int API_VERSION = 1;

    /** Immutable public view of a configured channel. */
    public record ChannelInfo(String id, String display, String permission, int radius,
                              boolean worldOnly, String shortcut, List<String> worlds, int cooldownSeconds) {
        public ChannelInfo {
            worlds = List.copyOf(worlds);
        }
    }

    private final SourceChat plugin;

    SourceChatAPI(SourceChat plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    public int apiVersion() {
        return API_VERSION;
    }

    /** Returns an immutable snapshot of the currently configured channels. */
    public List<ChannelInfo> channels() {
        requireServerThread();
        return plugin.settings().channels().values().stream()
                .map(channel -> new ChannelInfo(channel.id(), channel.display(), channel.permission(),
                        channel.radius(), channel.worldOnly(), channel.shortcut(), channel.worlds(), channel.cooldown()))
                .toList();
    }

    /** Finds a channel by its case-insensitive ID without silently falling back to the default channel. */
    public Optional<ChannelInfo> channel(String id) {
        requireServerThread();
        if (id == null || id.isBlank()) return Optional.empty();
        Channel channel = plugin.settings().channels().get(id.trim().toLowerCase(Locale.ROOT));
        return channel == null ? Optional.empty() : Optional.of(new ChannelInfo(channel.id(), channel.display(),
                channel.permission(), channel.radius(), channel.worldOnly(), channel.shortcut(),
                channel.worlds(), channel.cooldown()));
    }

    /** Checks whether a player can use a channel's permission and world restrictions. */
    public boolean canUseChannel(Player player, String channelId) {
        requireServerThread();
        if (!plugin.settings().chatEnabled() || player == null || !player.isOnline() || channelId == null) return false;
        Channel channel = plugin.settings().channels().get(channelId.trim().toLowerCase(Locale.ROOT));
        return channel != null && channel.canUse(player);
    }

    /**
     * Publishes a trusted system component to the eligible viewers of a channel.
     *
     * <p>Honors channel permission/world/radius restrictions, world-chat groups, hidden chat and ignore settings.
     * The sender receives the message too when eligible. Returns the number of recipients. This method deliberately
     * does not impersonate a player or apply player-chat moderation/formatting/logging.</p>
     */
    public int sendToChannel(Player sender, String channelId, Component message) {
        requireServerThread();
        if (!plugin.settings().chatEnabled() || sender == null || !sender.isOnline() || channelId == null || message == null) return 0;
        String id = channelId.trim().toLowerCase(Locale.ROOT);
        Channel channel = plugin.settings().channels().get(id);
        if (channel == null || !channel.canUse(sender)) return 0;

        var settings = plugin.settings();
        var origin = sender.getLocation();
        boolean worldSplit = settings.worldChatFor(channel.id()) && !sender.hasPermission("sourcechat.worldchat.bypass");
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
            viewer.sendMessage(message);
            delivered++;
        }
        return delivered;
    }

    private void requireServerThread() {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException("SourceChatAPI debe utilizarse desde el hilo principal del servidor.");
        }
        if (!plugin.isEnabled()) {
            throw new IllegalStateException("SourceChat no está habilitado.");
        }
    }
}
