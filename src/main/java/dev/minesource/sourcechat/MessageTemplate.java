package dev.minesource.sourcechat;

import java.util.List;
import java.util.Objects;

/**
 * Compiles an administrator-authored localized template into a platform-neutral segment.
 *
 * <p>The original template is intentionally preserved as one unit. Splitting formatting
 * tags into independent fragments would lose cross-placeholder scopes such as
 * {@code <gray>hello <player></gray>}. Each renderer parses the complete template and
 * inserts typed arguments according to their explicit trust classification.</p>
 */
public final class MessageTemplate {
    private static final int MAX_TEMPLATE_LENGTH = 16_384;
    private static final int MAX_PLACEHOLDERS = 128;

    private MessageTemplate() {
    }

    public static MessageDocument compile(String source, List<MessageRequest.Argument> arguments) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(arguments, "arguments");
        if (source.length() > MAX_TEMPLATE_LENGTH) {
            throw new IllegalArgumentException("Message template exceeds " + MAX_TEMPLATE_LENGTH + " characters");
        }
        if (arguments.size() > MAX_PLACEHOLDERS) {
            throw new IllegalArgumentException("Message template exceeds " + MAX_PLACEHOLDERS + " placeholders");
        }
        return MessageDocument.of(new MessageSegment.Template(source, arguments));
    }

    public static MessageDocument compile(String source, MessageRequest request) {
        Objects.requireNonNull(request, "request");
        return compile(source, request.arguments());
    }
}
