package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Versioned platform-neutral integration API. No Adventure, MiniMessage, or Paper types
 * are exposed. Plain String content is always treated as literal text, never as markup.
 */
public final class SourceChatPlatformAPI {
    public static final int API_VERSION = 1;

    /** Immutable snapshot of a configured channel. */
    public record ChannelInfo(String id, String display, String permission, int radius,
                              boolean worldOnly, String shortcut, List<String> worlds, int cooldownSeconds) {
        public ChannelInfo {
            worlds = List.copyOf(worlds);
        }
    }

    private final SourceChat plugin;

    SourceChatPlatformAPI(SourceChat plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    public int apiVersion() {
        return API_VERSION;
    }

    public List<ChannelInfo> channels() {
        requireServerThread();
        return plugin.settings().channels().values().stream()
                .map(channel -> new ChannelInfo(channel.id(), channel.display(), channel.permission(),
                        channel.radius(), channel.worldOnly(), channel.shortcut(), channel.worlds(), channel.cooldown()))
                .toList();
    }

    public Optional<ChannelInfo> channel(String id) {
        requireServerThread();
        if (id == null || id.isBlank()) return Optional.empty();
        Channel channel = plugin.settings().channels().get(id.trim().toLowerCase(Locale.ROOT));
        return channel == null ? Optional.empty() : Optional.of(new ChannelInfo(channel.id(), channel.display(),
                channel.permission(), channel.radius(), channel.worldOnly(), channel.shortcut(),
                channel.worlds(), channel.cooldown()));
    }

    public boolean canUseChannel(Player player, String channelId) {
        requireServerThread();
        if (!plugin.settings().chatEnabled() || player == null || !player.isOnline() || channelId == null) return false;
        Channel channel = plugin.settings().channels().get(channelId.trim().toLowerCase(Locale.ROOT));
        return channel != null && channel.canUse(player);
    }

    /** Sends literal text; markup-like input remains plain text. */
    public int sendToChannel(Player sender, String channelId, String plainText) {
        requireServerThread();
        if (plainText == null) return 0;
        return deliver(sender, channelId, MessageDocument.of(new MessageSegment.Literal(plainText)));
    }

    /** Sends a platform-neutral document to eligible viewers using the active message backend. */
    public int sendDocumentToChannel(Player sender, String channelId, MessageDocument document) {
        requireServerThread();
        if (document == null) return 0;
        return deliver(sender, channelId, document);
    }

    private int deliver(Player sender, String channelId, MessageDocument document) {
        return ChannelDelivery.deliver(plugin, sender, channelId,
                viewer -> plugin.messageService().send(viewer, document));
    }

    private void requireServerThread() {
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException("SourceChatPlatformAPI debe utilizarse desde el hilo principal del servidor.");
        }
        if (!plugin.isEnabled()) {
            throw new IllegalStateException("SourceChat no está habilitado.");
        }
    }
}
