package dev.minesource.sourcechat;

import org.bukkit.command.CommandSender;

import java.net.URI;

/**
 * Common Bukkit-facing message contract shared by Paper and Spigot adapters.
 * No Adventure, MiniMessage, or Paper types may appear in this API.
 */
public interface MessageService {

    /** Sends a localized message using the recipient's language and typed arguments. */
    void send(CommandSender recipient, MessageRequest request);

    /** Sends a localized message using the configured default language, not the recipient's language. */
    void sendDefault(CommandSender recipient, MessageRequest request);

    /** Sends a localized message in the player's action bar without exposing Adventure types. */
    InteractionResult sendActionBar(org.bukkit.entity.Player recipient, MessageRequest request);

    /** Broadcasts a default-language message to the same Bukkit audience as a server broadcast. */
    void broadcastDefault(MessageRequest request);

    /** Sends ordered, typed content without exposing a platform component type. */
    void send(CommandSender recipient, MessageDocument document);

    /** Produces plain text suitable for logs, Discord, and console fallbacks. */
    String plainText(CommandSender recipient, MessageRequest request);

    /** Produces plain text from a platform-neutral message document. */
    String plainText(CommandSender recipient, MessageDocument document);

    /**
     * Sends one explicitly interactive message. Implementations must report degradation
     * rather than silently pretending unsupported click/hover behavior was delivered.
     */
    InteractionResult sendInteractive(CommandSender recipient, MessageRequest request,
                                       MessageInteraction interaction);

    enum InteractionResult {
        DELIVERED,
        DEGRADED_TO_PLAIN_TEXT,
        UNSUPPORTED
    }

    record MessageInteraction(Action action, String value, String hoverText) {
        public MessageInteraction {
            if (action == null) throw new IllegalArgumentException("action must not be null");
            if (value == null || value.isBlank()) throw new IllegalArgumentException("value must not be blank");
            if (action == Action.OPEN_URL) {
                URI uri;
                try {
                    uri = URI.create(value);
                } catch (IllegalArgumentException exception) {
                    throw new IllegalArgumentException("OPEN_URL requires a valid absolute HTTP(S) URL", exception);
                }
                String scheme = uri.getScheme();
                if (!uri.isAbsolute() || scheme == null
                        || !(scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))
                        || uri.getHost() == null || uri.getHost().isBlank() || uri.getRawUserInfo() != null) {
                    throw new IllegalArgumentException("OPEN_URL requires a valid absolute HTTP(S) URL");
                }
            }
            hoverText = hoverText == null ? "" : hoverText;
        }
    }

    enum Action {
        RUN_COMMAND,
        SUGGEST_COMMAND,
        OPEN_URL,
        COPY_TO_CLIPBOARD
    }
}
