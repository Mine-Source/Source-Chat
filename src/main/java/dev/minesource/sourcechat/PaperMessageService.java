package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Paper-only implementation of the neutral message contract.
 *
 * <p>Keep this implementation behind the Paper adapter boundary. Spigot must
 * never load this class because its method bodies link Adventure classes.</p>
 */
final class PaperMessageService implements MessageService {

    private final SourceChat plugin;

    PaperMessageService(SourceChat plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    @Override
    public void send(CommandSender recipient, MessageRequest request) {
        recipient.sendMessage(render(recipient, request));
    }

    @Override
    public String plainText(CommandSender recipient, MessageRequest request) {
        return PlainTextComponentSerializer.plainText().serialize(render(recipient, request));
    }

    @Override
    public InteractionResult sendInteractive(CommandSender recipient, MessageRequest request,
                                              List<MessageInteraction> interactions) {
        Objects.requireNonNull(interactions, "interactions");
        if (interactions.isEmpty()) {
            send(recipient, request);
            return InteractionResult.DELIVERED;
        }

        Component component = render(recipient, request);
        for (MessageInteraction interaction : interactions) {
            component = apply(component, interaction);
        }
        recipient.sendMessage(component);
        return InteractionResult.DELIVERED;
    }

    private Component render(CommandSender recipient, MessageRequest request) {
        Objects.requireNonNull(recipient, "recipient");
        Objects.requireNonNull(request, "request");

        List<TagResolver> resolvers = new ArrayList<>();
        for (MessageRequest.Argument argument : request.arguments()) {
            TagResolver resolver = switch (argument.kind()) {
                case LITERAL, UNTRUSTED_TEXT -> Placeholder.unparsed(argument.name(), argument.value());
                case TRUSTED_MARKUP -> Placeholder.parsed(argument.name(), argument.value());
            };
            resolvers.add(resolver);
        }

        String raw = plugin.settings().raw(recipient, request.key());
        if (request.prefixed()) {
            String prefix = plugin.getConfig().getString("prefix", "");
            resolvers.add(Placeholder.parsed("prefix", prefix));
            raw = "<prefix>" + raw;
        }
        return Text.MM.deserialize(raw, TagResolver.resolver(resolvers));
    }

    private static Component apply(Component component, MessageInteraction interaction) {
        ClickEvent click = switch (interaction.action()) {
            case RUN_COMMAND -> ClickEvent.runCommand(interaction.value());
            case SUGGEST_COMMAND -> ClickEvent.suggestCommand(interaction.value());
            case OPEN_URL -> ClickEvent.openUrl(URI.create(interaction.value()));
            case COPY_TO_CLIPBOARD -> ClickEvent.copyToClipboard(interaction.value());
        };
        Component decorated = component.clickEvent(click);
        if (!interaction.hoverText().isBlank()) {
            decorated = decorated.hoverEvent(HoverEvent.showText(Component.text(interaction.hoverText())));
        }
        return decorated;
    }
}
