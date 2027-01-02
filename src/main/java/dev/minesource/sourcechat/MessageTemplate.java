package dev.minesource.sourcechat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compiles an administrator-authored message template into platform-neutral segments.
 *
 * <p>Markup outside placeholders is retained as an explicitly trusted template segment.
 * Placeholder values retain their declared trust kind and are never inferred from their
 * contents. Renderers are responsible for interpreting trusted template markup using
 * their native component system.</p>
 */
public final class MessageTemplate {
    private static final Pattern PLACEHOLDER = Pattern.compile("<([a-zA-Z][a-zA-Z0-9_-]{0,31})>");
    private static final int MAX_TEMPLATE_LENGTH = 16_384;
    private static final int MAX_PLACEHOLDERS = 128;

    private MessageTemplate() {
    }

    /**
     * Compiles a configured template. Only tags matching a supplied argument name are
     * treated as placeholders; all other tags remain part of the trusted template markup.
     */
    public static MessageDocument compile(String source, List<MessageRequest.Argument> arguments) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(arguments, "arguments");
        if (source.length() > MAX_TEMPLATE_LENGTH) {
            throw new IllegalArgumentException("Message template exceeds " + MAX_TEMPLATE_LENGTH + " characters");
        }
        if (arguments.size() > MAX_PLACEHOLDERS) {
            throw new IllegalArgumentException("Message template exceeds " + MAX_PLACEHOLDERS + " placeholders");
        }

        Map<String, MessageRequest.Argument> byName = new java.util.LinkedHashMap<>();
        for (MessageRequest.Argument argument : arguments) {
            Objects.requireNonNull(argument, "argument");
            if (byName.putIfAbsent(argument.name(), argument) != null) {
                throw new IllegalArgumentException("Duplicate message argument: " + argument.name());
            }
        }

        List<MessageSegment> segments = new ArrayList<>();
        Matcher matcher = PLACEHOLDER.matcher(source);
        int cursor = 0;
        while (matcher.find()) {
            MessageRequest.Argument argument = byName.get(matcher.group(1));
            if (argument == null) continue;
            if (matcher.start() > cursor) {
                segments.add(new MessageSegment.Markup(source.substring(cursor, matcher.start())));
            }
            segments.add(new MessageSegment.Placeholder(argument));
            cursor = matcher.end();
        }
        if (cursor < source.length()) {
            segments.add(new MessageSegment.Markup(source.substring(cursor)));
        }
        if (segments.isEmpty() && !source.isEmpty()) {
            segments.add(new MessageSegment.Markup(source));
        }
        return new MessageDocument(segments);
    }

    public static MessageDocument compile(String source, MessageRequest request) {
        Objects.requireNonNull(request, "request");
        return compile(source, request.arguments());
    }
}
