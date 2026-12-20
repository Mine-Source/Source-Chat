package dev.minesource.sourcechat;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Platform-neutral description of a localized message.
 *
 * <p>Values are deliberately classified so renderers never need to guess whether
 * user-controlled text should be parsed as markup.</p>
 */
public record MessageRequest(String key, boolean prefixed, List<Argument> arguments) {
    private static final Pattern NAME = Pattern.compile("[a-zA-Z][a-zA-Z0-9_-]{0,31}");

    public MessageRequest {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Message key must not be blank");
        }
        arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        Set<String> names = new HashSet<>();
        for (Argument argument : arguments) {
            Objects.requireNonNull(argument, "argument");
            if (!names.add(argument.name())) {
                throw new IllegalArgumentException("Duplicate message argument: " + argument.name());
            }
        }
    }

    public static MessageRequest of(String key) {
        return new MessageRequest(key, false, List.of());
    }

    public static MessageRequest prefixed(String key) {
        return new MessageRequest(key, true, List.of());
    }

    public MessageRequest with(Argument argument) {
        Objects.requireNonNull(argument, "argument");
        if (arguments.stream().anyMatch(existing -> existing.name().equals(argument.name()))) {
            throw new IllegalArgumentException("Duplicate message argument: " + argument.name());
        }
        var copy = new java.util.ArrayList<>(arguments);
        copy.add(argument);
        return new MessageRequest(key, prefixed, copy);
    }

    public record Argument(String name, ValueKind kind, String value) {
        public Argument {
            if (name == null || !NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("Invalid message argument name: " + name);
            }
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(value, "value");
        }

        public static Argument literal(String name, String value) {
            return new Argument(name, ValueKind.LITERAL, value);
        }

        /** Trusted administrator-authored markup only; never use for player input. */
        public static Argument trustedMarkup(String name, String value) {
            return new Argument(name, ValueKind.TRUSTED_MARKUP, value);
        }

        /** Untrusted content is always inserted as text, never parsed as markup. */
        public static Argument untrustedText(String name, String value) {
            return new Argument(name, ValueKind.UNTRUSTED_TEXT, value);
        }
    }

    public enum ValueKind {
        LITERAL,
        TRUSTED_MARKUP,
        UNTRUSTED_TEXT
    }
}
