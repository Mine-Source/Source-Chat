package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Native Spigot chat adapter. The asynchronous Bukkit event is cancelled immediately;
 * all Bukkit/profile/channel access and delivery then occurs on the server thread.
 *
 * <p>This adapter intentionally uses the shared ChatMessageEngine for deterministic
 * routing and rate decisions. Feature-specific moderation and rich formatting are
 * connected in the subsequent platform-integration stages.</p>
 */
final class SpigotChatListener implements Listener {
    private final SourceChat plugin;
    private final ChatMessageEngine engine = new ChatMessageEngine();

    SpigotChatListener(SourceChat plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        Player sender = event.getPlayer();
        String message = event.getMessage();
        List<UUID> recipients = new ArrayList<>();
        for (Player recipient : event.getRecipients()) recipients.add(recipient.getUniqueId());
        event.setCancelled(true);
        if (Bukkit.isPrimaryThread()) {
            process(sender, message, recipients);
        } else {
            Bukkit.getScheduler().runTask(plugin, () -> process(sender, message, recipients));
        }
    }

    private void process(Player player, String original, List<UUID> recipientIds) {
        if (!player.isOnline()) return;
        Settings settings = plugin.settings();
        if (!settings.chatEnabled()) return;

        UUID id = plugin.profiles().id(player);
        Profile profile = plugin.profiles().get(id);
        if (plugin.prompts().handle(player, original)) return;
        if (profile.muted()) {
            String left = profile.muteUntil == Long.MAX_VALUE
                    ? settings.raw(player, "time-permanent")
                    : Durations.format(profile.muteUntil - System.currentTimeMillis());
            plugin.messageService().send(player, MessageRequests.muted(left, profile.muteReason));
            return;
        }
        if (!profile.chat) {
            plugin.messageService().send(player, MessageRequest.prefixed("chat-hidden-self"));
            return;
        }
        if (plugin.state().locked && !player.hasPermission("sourcechat.bypass.lock")) {
            plugin.messageService().send(player, MessageRequest.prefixed("chat-locked"));
            return;
        }
        Extras extras = plugin.extras();
        boolean bypassFilter = player.hasPermission("sourcechat.bypass.filter");
        if (extras != null && !bypassFilter) {
            if (extras.antibotBlocked(player)) {
                plugin.messageService().send(player, MessageRequest.prefixed("antibot-chat"));
                return;
            }
            long newbieLeft = extras.newbieChatLeft(player);
            if (newbieLeft > 0L) {
                plugin.messageService().send(player, MessageRequest.prefixed("newbie-chat")
                        .with(MessageRequest.Argument.untrustedText("time",
                                Durations.format(newbieLeft * 1000L))));
                return;
            }
        }

        String plain = original;
        ChatMessageEngine.ChannelSelection selection = engine.selectShortcut(plain,
                settings.channels().values(), Channel::id, Channel::shortcut, channel -> channel.canUse(player));
        plain = selection.message();
        Channel channel = selection.channelId() == null ? settings.channel(profile.channel)
                : settings.channel(selection.channelId());
        if (!channel.canUse(player)) channel = settings.channel(null);
        long now = System.currentTimeMillis();
        long channelMute = profile.channelMutedUntil(channel.id());
        if (channelMute > now) {
            String left = channelMute == Long.MAX_VALUE ? settings.raw(player, "time-permanent")
                    : Durations.format(channelMute - now);
            plugin.messageService().send(player, MessageRequest.prefixed("channel-muted")
                    .with(MessageRequest.Argument.untrustedText("channel", channel.id()))
                    .with(MessageRequest.Argument.trustedMarkup("time", left)));
            return;
        }
        if (channel.cooldown() > 0 && !player.hasPermission("sourcechat.bypass.filter")) {
            long remaining = engine.reserveChannel(id, channel.id(), now, channel.cooldown() * 1000L);
            if (remaining > 0) {
                plugin.messageService().send(player, MessageRequest.prefixed("cooldown")
                        .with(MessageRequest.Argument.untrustedText("seconds",
                                String.valueOf(remaining / 1000L + 1L))));
                return;
            }
        }

        // Execute the same configured moderation modules as the Paper backend.
        // This adapter is already on the primary thread, so Bukkit-dependent policy
        // and punishment commits remain safe. Any filter failure is fail-closed.
        if (!bypassFilter) {
            Filters filters = plugin.filters();
            if (filters != null && filters.hasChatWork(player)) {
                try {
                    Filters.Verdict verdict = filters.checkChat(player, plain);
                    if (verdict != null) {
                        if (verdict.blocked()) {
                            if (verdict.message() != null) plugin.messageService().send(player, verdict.message());
                            else plugin.messageService().send(player, MessageRequest.prefixed("blocked"));
                            return;
                        }
                        plain = verdict.text();
                    }
                } catch (RuntimeException failure) {
                    plugin.failModule("filters", failure);
                    plugin.messageService().send(player, MessageRequest.prefixed("blocked"));
                    return;
                }
            }
            int[] regexBudget = {50_000 + Math.min(plain.length(), 4096) * 200};
            for (java.util.regex.Pattern blocked : settings.blocked()) {
                List<String> matches = Settings.findAllWithinBudget(blocked, plain, regexBudget);
                if (matches == null || !matches.isEmpty()) {
                    plugin.messageService().send(player, MessageRequest.prefixed("blocked"));
                    return;
                }
            }
            if (settings.floodPattern() != null) {
                plain = settings.floodPattern().matcher(plain).replaceAll(settings.floodReplacement());
            }
        }
        ChatMessageEngine.RateDecision rate = engine.checkRate(id, now,
                Math.max(settings.cooldownMs(), plugin.state().slowSeconds * 1000L), plain,
                settings.blockDupes() && !bypassFilter);
        if (rate.rejection() == ChatMessageEngine.Rejection.COOLDOWN) {
            plugin.messageService().send(player, MessageRequest.prefixed("cooldown")
                    .with(MessageRequest.Argument.untrustedText("seconds",
                            String.valueOf(rate.remainingMillis() / 1000L + 1L))));
            return;
        }
        if (rate.rejection() == ChatMessageEngine.Rejection.DUPLICATE) {
            plugin.messageService().send(player, MessageRequest.prefixed("chat-duplicate"));
            return;
        }
        if (settings.antiLink() && !player.hasPermission("sourcechat.bypass.links")
                && containsBlockedLink(plain, settings)) {
            plugin.messageService().send(player, MessageRequest.prefixed("blocked"));
            return;
        }

        plain = ChatMessageEngine.fixCaps(plain, settings.capsMin(), settings.capsPercent());
        plain = ChatMessageEngine.grammar(plain, false, false, 0);
        if (plain.isBlank()) return;
        engine.recordAccepted(id, now, plain);

        final Channel selected = channel;
        final String body = plain;
        final String format = selected.format().isBlank()
                ? settings.formatFor(player).format() : selected.format();
        final String line = renderFormat(format, player, selected, body);
        boolean restricted = selected.radius() >= 0 || selected.worldOnly()
                || !selected.permission().isEmpty() || !selected.worlds().isEmpty()
                || settings.worldChatFor(selected.id());
        Set<UUID> allowed = Set.copyOf(recipientIds);
        Set<UUID> deliveredViewers = new java.util.HashSet<>();
        for (UUID recipientId : allowed) {
            Player recipient = Bukkit.getPlayer(recipientId);
            if (recipient == null || !recipient.isOnline() || recipient.equals(player)) continue;
            if (!selected.canUse(recipient)) continue;
            if (!recipient.hasPermission("sourcechat.bypass.ignore")
                    && plugin.profiles().of(recipient).ignored.contains(id)) continue;
            if (!plugin.profiles().of(recipient).chat) continue;
            if (selected.worldOnly() || selected.radius() >= 0) {
                if (!recipient.getWorld().equals(player.getWorld())) continue;
                if (selected.radius() >= 0 && recipient.getLocation().distanceSquared(player.getLocation())
                        > (double) selected.radius() * selected.radius()) continue;
            }
            if (settings.worldChatFor(selected.id()) && !player.hasPermission("sourcechat.worldchat.bypass")
                    && !recipient.hasPermission("sourcechat.worldchat.bypass")
                    && !settings.worldGroup(player.getWorld().getName())
                    .equals(settings.worldGroup(recipient.getWorld().getName()))) continue;
            recipient.sendMessage(line);
            deliveredViewers.add(recipientId);
        }
        player.sendMessage(line);
        deliveredViewers.add(player.getUniqueId());
        if (plugin.chatLog() != null) {
            plugin.chatLog().add(new ChatLog.Entry(plugin.chatLog().nextId(), now, player.getUniqueId(),
                    player.getName(), selected.id(), body,
                    MessageDocument.of(new MessageSegment.Literal(ChatColor.stripColor(line))),
                    Set.copyOf(deliveredViewers), null, restricted));
        }
        Logs logs = plugin.logs();
        if (logs != null) logs.chat(player, selected.id(), body, restricted);

        // Restricted-channel ChatSpy is deliberately separate from the normal audience.
        // A spy never receives a second copy if already eligible to see the message.
        if (restricted) {
            for (UUID spyId : Set.copyOf(plugin.state().spies)) {
                Player spy = Bukkit.getPlayer(spyId);
                if (spy == null || !spy.isOnline() || spy.equals(player)
                        || deliveredViewers.contains(spyId)) continue;
                plugin.messageService().send(spy, MessageRequest.of("spy-chat")
                        .with(MessageRequest.Argument.untrustedText("channel", selected.id()))
                        .with(MessageRequest.Argument.untrustedText("player", player.getName()))
                        .with(MessageRequest.Argument.untrustedText("message", body)));
            }
        }
        Discord discord = plugin.discord();
        if (discord != null && ChatMessageEngine.shouldForwardToDiscord(
                settings.discordChannels().contains(selected.id()), restricted,
                plugin.getConfig().getBoolean("discord.include-restricted", false))) {
            discord.send(player.getName(), body);
        }
    }

    private static boolean containsBlockedLink(String text, Settings settings) {
        List<String> matches = Settings.findAllWithinBudget(settings.linkPattern(), text, new int[]{50_000});
        if (matches == null) return true;
        for (String match : matches) {
            String host = match.toLowerCase(Locale.ROOT);
            int scheme = host.indexOf("://");
            if (scheme >= 0) host = host.substring(scheme + 3);
            int slash = host.indexOf('/');
            if (slash >= 0) host = host.substring(0, slash);
            if (host.startsWith("www.")) host = host.substring(4);
            boolean allowed = false;
            for (String whitelist : settings.linkWhitelist()) {
                if (host.equals(whitelist) || host.endsWith("." + whitelist)) {
                    allowed = true;
                    break;
                }
            }
            if (!allowed) return true;
        }
        return false;
    }

    private String renderFormat(String configured, Player player, Channel channel, String message) {
        String format = LegacyText.toMini(configured == null ? "" : configured);
        format = format.replace("<player>", escape(player.getName()))
                .replace("<displayname>", escape(player.getDisplayName()))
                .replace("<world>", escape(player.getWorld().getName()))
                .replace("<message>", escape(message))
                .replace("<channel>", channel.display())
                .replace("<prefix>", plugin.getConfig().getString("prefix", ""))
                .replace("<tag>", "")
                .replace("<radius>", channel.radius() >= 0 ? String.valueOf(channel.radius()) : "")
                .replace("<time>", java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)));
        format = format.replaceAll("</?(?:player|displayname|world|message|channel|prefix|tag|radius|time)>", "");
        return SpigotMessageService.translate(format);
    }

    private static String escape(String value) { return value == null ? "" : value.replace("<", "‹").replace(">", "›"); }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        engine.forget(plugin.profiles().id(event.getPlayer()));
    }
}
