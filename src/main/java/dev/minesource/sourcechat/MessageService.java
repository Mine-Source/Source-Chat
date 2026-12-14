package dev.minesource.sourcechat;

import org.bukkit.command.CommandSender;

/**
 * Common Bukkit-facing message contract shared by Paper and Spigot adapters.
 * No Adventure, MiniMessage, or Paper types may appear in this API.
 */
public interface MessageService {

    /** Sends a localized message using the recipient's language and typed arguments. */
    void send(CommandSender recipient, MessageRequest request);

    /** Produces plain text suitable for logs, Discord, and console fallbacks. */
    String plainText(CommandSender recipient, MessageRequest request);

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
