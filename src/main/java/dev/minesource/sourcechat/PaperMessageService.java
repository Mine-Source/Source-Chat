package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Paper-only implementation of the neutral message contract.
 * Keep this class behind the Paper adapter boundary; Spigot must never load it.
 */
final class PaperMessageService implements MessageService {

    private final SourceChat plugin;

    PaperMessageService(SourceChat plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    @Override
    public void send(CommandSender recipient, MessageRequest request) {
        Objects.requireNonNull(recipient, "recipient").sendMessage(render(recipient, request));
    }

    @Override
    public void sendDefault(CommandSender recipient, MessageRequest request) {
        Objects.requireNonNull(recipient, "recipient").sendMessage(renderDefault(request));
    }

    @Override
    public InteractionResult sendActionBar(org.bukkit.entity.Player recipient, MessageRequest request) {
        Objects.requireNonNull(recipient, "recipient").sendActionBar(render(recipient, request));
        return InteractionResult.DELIVERED;
    }

    @Override
    public void broadcastDefault(MessageRequest request) {
        Bukkit.broadcast(renderDefault(request));
    }

    @Override
    public void send(CommandSender recipient, MessageDocument document) {
        Objects.requireNonNull(recipient, "recipient").sendMessage(renderDocument(document));
    }

    @Override
    public String plainText(CommandSender recipient, MessageRequest request) {
        return PlainTextComponentSerializer.plainText().serialize(render(recipient, request));
    }

    @Override
    public String plainText(CommandSender recipient, MessageDocument document) {
        Objects.requireNonNull(recipient, "recipient");
        return PlainTextComponentSerializer.plainText().serialize(renderDocument(document));
    }

    @Override
    public InteractionResult sendInteractive(CommandSender recipient, MessageRequest request,
                                              MessageInteraction interaction) {
        Objects.requireNonNull(interaction, "interaction");
        Component component = render(recipient, request);
        recipient.sendMessage(apply(component, interaction));
        return InteractionResult.DELIVERED;
    }

    private Component render(CommandSender recipient, MessageRequest request) {
        Objects.requireNonNull(recipient, "recipient");
        Objects.requireNonNull(request, "request");
        return render(request, plugin.settings().raw(recipient, request.key()));
    }

    private Component renderDefault(MessageRequest request) {
        Objects.requireNonNull(request, "request");
        return render(request, plugin.settings().raw(request.key()));
    }

    private Component render(MessageRequest request, String raw) {
        List<TagResolver> resolvers = new ArrayList<>();
        for (MessageRequest.Argument argument : request.arguments()) {
            TagResolver resolver = switch (argument.kind()) {
                case LITERAL, UNTRUSTED_TEXT -> Placeholder.unparsed(argument.name(), argument.value());
                case TRUSTED_MARKUP -> Placeholder.parsed(argument.name(), argument.value());
            };
            resolvers.add(resolver);
        }

        if (request.prefixed()) {
            String prefix = plugin.getConfig().getString("prefix", "");
            resolvers.add(Placeholder.parsed("prefix", prefix));
            raw = "<prefix>" + raw;
        }
        return Text.MM.deserialize(raw, TagResolver.resolver(resolvers));
    }

    /** Package-visible for deterministic renderer tests; does not require a live server. */
    static Component renderDocument(MessageDocument document) {
        Objects.requireNonNull(document, "document");
        Component rendered = Component.empty();
        for (MessageSegment segment : document.segments()) {
            rendered = rendered.append(renderSegment(segment));
        }
        return rendered;
    }

    private static Component renderSegment(MessageSegment segment) {
        if (segment instanceof MessageSegment.Literal literal) {
            return Component.text(literal.value());
        }
        if (segment instanceof MessageSegment.Template template) {
            List<TagResolver> resolvers = new ArrayList<>();
            for (MessageRequest.Argument argument : template.arguments()) {
                resolvers.add(switch (argument.kind()) {
                    case LITERAL, UNTRUSTED_TEXT -> Placeholder.unparsed(argument.name(), argument.value());
                    case TRUSTED_MARKUP -> Placeholder.parsed(argument.name(), argument.value());
                });
            }
            return Text.MM.deserialize(template.source(), TagResolver.resolver(resolvers));
        }
        if (segment instanceof MessageSegment.Placeholder placeholder) {
            MessageRequest.Argument argument = placeholder.argument();
            return switch (argument.kind()) {
                case TRUSTED_MARKUP -> Text.MM.deserialize(argument.value());
                case LITERAL, UNTRUSTED_TEXT -> Component.text(argument.value());
            };
        }
        if (segment instanceof MessageSegment.Player player) {
            return Component.text(player.displayName());
        }
        if (segment instanceof MessageSegment.Interactive interactive) {
            return apply(renderSegment(interactive.content()), interactive.interaction());
        }
        throw new IllegalArgumentException("Unsupported message segment: " + segment.getClass().getName());
    }

    private static Component apply(Component component, MessageInteraction interaction) {
        ClickEvent click = switch (interaction.action()) {
            case RUN_COMMAND -> ClickEvent.runCommand(interaction.value());
            case SUGGEST_COMMAND -> ClickEvent.suggestCommand(interaction.value());
            case OPEN_URL -> {
                URI uri = URI.create(interaction.value());
                String scheme = uri.getScheme();
                if (!uri.isAbsolute() || scheme == null
                        || !(scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))
                        || uri.getHost() == null || uri.getHost().isBlank() || uri.getRawUserInfo() != null) {
                    throw new IllegalArgumentException("OPEN_URL requires a valid absolute HTTP(S) URL");
                }
                yield ClickEvent.openUrl(uri.toASCIIString());
            }
            case COPY_TO_CLIPBOARD -> ClickEvent.copyToClipboard(interaction.value());
        };
        Component decorated = component.clickEvent(click);
        if (!interaction.hoverText().isBlank()) {
            decorated = decorated.hoverEvent(HoverEvent.showText(Component.text(interaction.hoverText())));
        }
        return decorated;
    }
}
