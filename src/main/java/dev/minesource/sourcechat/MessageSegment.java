package dev.minesource.sourcechat;

import java.util.Objects;
import java.util.UUID;

/**
 * One platform-neutral piece of a rendered message.
 *
 * <p>Literal and player display values are always data, never markup. Trusted markup
 * is represented only by an explicitly typed MessageRequest.Argument. Interactive
 * behavior wraps the exact segment it belongs to instead of decorating an entire message.</p>
 */
public sealed interface MessageSegment
        permits MessageSegment.Literal, MessageSegment.Template, MessageSegment.Placeholder,
                MessageSegment.Player, MessageSegment.Interactive {

    /** Plain text that must never be parsed as MiniMessage or another markup language. */
    record Literal(String value) implements MessageSegment {
        public Literal {
            Objects.requireNonNull(value, "value");
        }
    }


    /**
     * Complete administrator-authored template with typed arguments. Keeping the
     * source intact lets each platform parser preserve formatting scopes across
     * placeholder boundaries while inserting untrusted values strictly as data.
     */
    record Template(String source, java.util.List<MessageRequest.Argument> arguments)
            implements MessageSegment {
        public Template {
            Objects.requireNonNull(source, "source");
            arguments = java.util.List.copyOf(Objects.requireNonNull(arguments, "arguments"));
            java.util.Set<String> names = new java.util.HashSet<>();
            for (MessageRequest.Argument argument : arguments) {
                Objects.requireNonNull(argument, "argument");
                if (!names.add(argument.name())) {
                    throw new IllegalArgumentException("Duplicate template argument: " + argument.name());
                }
            }
        }
    }

    /** A typed localized placeholder; trust classification is explicit in the argument. */
    record Placeholder(MessageRequest.Argument argument) implements MessageSegment {
        public Placeholder {
            Objects.requireNonNull(argument, "argument");
        }
    }

    /**
     * Dynamic player identity without exposing Bukkit Player, Adventure Component, or
     * Paper profile types. The display name is plain, untrusted text.
     */
    record Player(UUID uniqueId, String username, String displayName) implements MessageSegment {
        public Player {
            Objects.requireNonNull(uniqueId, "uniqueId");
            if (username == null || username.isBlank()) {
                throw new IllegalArgumentException("username must not be blank");
            }
            if (displayName == null) displayName = username;
            if (displayName.isBlank()) {
                throw new IllegalArgumentException("displayName must not be blank");
            }
        }
    }

    /** Associates a click/hover action with this segment only. */
    record Interactive(MessageSegment content, MessageService.MessageInteraction interaction)
            implements MessageSegment {
        public Interactive {
            Objects.requireNonNull(content, "content");
            Objects.requireNonNull(interaction, "interaction");
            if (content instanceof Interactive) {
                throw new IllegalArgumentException("Interactive segments cannot be nested");
            }
        }
    }
}
