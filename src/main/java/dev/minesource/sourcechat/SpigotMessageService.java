package dev.minesource.sourcechat;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Spigot renderer for the platform-neutral message contract.
 *
 * <p>Uses the Bungee chat API exposed by Spigot itself; no Adventure or Paper
 * classes are referenced. Unsupported MiniMessage constructs degrade to readable
 * legacy text instead of preventing the plugin from sending a message.</p>
 */
final class SpigotMessageService implements MessageService {
    private static final Pattern TAG = Pattern.compile("</?([a-z_]+|#[0-9a-fA-F]{6})>");
    private static final Pattern ARG = Pattern.compile("<([a-zA-Z][a-zA-Z0-9_-]{0,31})>");
    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final String[] NAMES = {"black","dark_blue","dark_green","dark_aqua","dark_red","dark_purple",
            "gold","gray","dark_gray","blue","green","aqua","red","light_purple","yellow","white",
            "bold","italic","underlined","strikethrough","obfuscated","reset"};
    private static final char[] CODES = "0123456789abcdefklmnor".toCharArray();

    private final SourceChat plugin;

    SpigotMessageService(SourceChat plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    @Override public void send(CommandSender recipient, MessageRequest request) {
        Objects.requireNonNull(recipient, "recipient").sendMessage(render(recipient, request));
    }

    @Override public void sendDefault(CommandSender recipient, MessageRequest request) {
        Objects.requireNonNull(recipient, "recipient").sendMessage(renderDefault(request));
    }

    @Override public InteractionResult sendActionBar(Player recipient, MessageRequest request) {
        Objects.requireNonNull(recipient, "recipient").spigot().sendMessage(ChatMessageType.ACTION_BAR,
                TextComponent.fromLegacyText(render(recipient, request)));
        return InteractionResult.DELIVERED;
    }

    @Override public void broadcastDefault(MessageRequest request) {
        Bukkit.broadcastMessage(renderDefault(request));
    }

    @Override public void send(CommandSender recipient, MessageDocument document) {
        Objects.requireNonNull(recipient, "recipient").spigot().sendMessage(
                TextComponent.fromLegacyText(renderDocument(document)));
    }

    @Override public String plainText(CommandSender recipient, MessageRequest request) {
        return strip(render(recipient, request));
    }

    @Override public String plainText(CommandSender recipient, MessageDocument document) {
        return strip(renderDocument(document));
    }

    @Override public InteractionResult sendInteractive(CommandSender recipient, MessageRequest request,
                                                         MessageInteraction interaction) {
        Objects.requireNonNull(recipient, "recipient");
        Objects.requireNonNull(interaction, "interaction");
        BaseComponent[] components = TextComponent.fromLegacyText(render(recipient, request));
        ClickEvent.Action action = switch (interaction.action()) {
            case RUN_COMMAND -> ClickEvent.Action.RUN_COMMAND;
            case SUGGEST_COMMAND -> ClickEvent.Action.SUGGEST_COMMAND;
            case OPEN_URL -> ClickEvent.Action.OPEN_URL;
            case COPY_TO_CLIPBOARD -> null;
        };
        if (action == null) {
            recipient.sendMessage(render(recipient, request));
            return InteractionResult.DEGRADED_TO_PLAIN_TEXT;
        }
        String value = interaction.value();
        if (interaction.action() == Action.OPEN_URL) {
            URI uri = URI.create(value);
            if (!uri.isAbsolute() || uri.getHost() == null
                    || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getRawUserInfo() != null) {
                throw new IllegalArgumentException("OPEN_URL requires a valid absolute HTTP(S) URL");
            }
            value = uri.toASCIIString();
        }
        for (BaseComponent component : components) {
            component.setClickEvent(new ClickEvent(action, value));
            if (!interaction.hoverText().isBlank()) {
                component.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        new net.md_5.bungee.api.chat.hover.content.Text(TextComponent.fromLegacyText(legacy(interaction.hoverText())))));
            }
        }
        recipient.spigot().sendMessage(components);
        return InteractionResult.DELIVERED;
    }

    private String render(CommandSender recipient, MessageRequest request) {
        Objects.requireNonNull(request, "request");
        String raw = plugin.settings().raw(recipient, request.key());
        return renderRequest(request, raw, recipient);
    }

    private String renderDefault(MessageRequest request) {
        Objects.requireNonNull(request, "request");
        return renderRequest(request, plugin.settings().raw(request.key()), null);
    }

    private String renderRequest(MessageRequest request, String raw, CommandSender recipient) {
        String source = request.prefixed()
                ? "<prefix>" + raw.replace("<prefix>", "")
                : raw;
        if (request.prefixed()) {
            String prefix = plugin.getConfig().getString("prefix", "");
            source = source.replace("<prefix>", prefix);
        }
        for (MessageRequest.Argument argument : request.arguments()) {
            String value = argument.kind() == MessageRequest.ValueKind.TRUSTED_MARKUP
                    ? argument.value() : escapeTags(argument.value());
            source = source.replace("<" + argument.name() + ">", value);
        }
        return legacy(source);
    }

    private String renderDocument(MessageDocument document) {
        StringBuilder out = new StringBuilder();
        for (MessageSegment segment : document.segments()) appendSegment(out, segment);
        return legacy(out.toString());
    }

    private void appendSegment(StringBuilder out, MessageSegment segment) {
        if (segment instanceof MessageSegment.Literal literal) out.append(escapeTags(literal.value()));
        else if (segment instanceof MessageSegment.Player player) out.append(escapeTags(player.displayName()));
        else if (segment instanceof MessageSegment.Placeholder placeholder) {
            MessageRequest.Argument arg = placeholder.argument();
            out.append(arg.kind() == MessageRequest.ValueKind.TRUSTED_MARKUP
                    ? arg.value() : escapeTags(arg.value()));
        } else if (segment instanceof MessageSegment.Template template) {
            String value = template.source();
            for (MessageRequest.Argument arg : template.arguments()) {
                value = value.replace("<" + arg.name() + ">", arg.kind() == MessageRequest.ValueKind.TRUSTED_MARKUP
                        ? arg.value() : escapeTags(arg.value()));
            }
            out.append(value);
        } else if (segment instanceof MessageSegment.Interactive interactive) {
            appendSegment(out, interactive.content());
        }
    }

    private static String escapeTags(String value) {
        return value.replace("<", "‹").replace(">", "›");
    }

    static String translate(String input) { return legacy(input); }

    private static String legacy(String input) {
        String value = LegacyText.toMini(input == null ? "" : input);
        Matcher matcher = TAG.matcher(value);
        StringBuffer converted = new StringBuffer();
        while (matcher.find()) {
            String tag = matcher.group(1).toLowerCase(java.util.Locale.ROOT);
            String replacement = matcher.group().startsWith("</") ? "&r"
                    : tag.startsWith("#") ? hex(tag.substring(1)) : tagCode(tag);
            if (replacement == null) replacement = matcher.group();
            matcher.appendReplacement(converted, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(converted);
        return ChatColor.translateAlternateColorCodes('&', converted.toString());
    }

    private static String tagCode(String tag) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(tag)) return "&" + CODES[i];
        return null;
    }

    private static String hex(String hex) {
        StringBuilder out = new StringBuilder("§x");
        for (char c : hex.toCharArray()) out.append('§').append(c);
        return out.toString();
    }

    private static String strip(String input) {
        return ChatColor.stripColor(input);
    }
}
