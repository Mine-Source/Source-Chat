package dev.minesource.sourcechat;

import java.util.List;
import java.util.Objects;

/**
 * Immutable ordered message content shared by platform renderers.
 *
 * <p>The document preserves segment boundaries so renderers can attach interactions to
 * individual pieces and safely degrade unsupported features without dropping plain text.</p>
 */
public record MessageDocument(List<MessageSegment> segments) {
    public MessageDocument {
        segments = List.copyOf(Objects.requireNonNull(segments, "segments"));
        if (segments.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Message segments must not contain null");
        }
    }

    public static MessageDocument empty() {
        return new MessageDocument(List.of());
    }

    public static MessageDocument of(MessageSegment... segments) {
        Objects.requireNonNull(segments, "segments");
        return new MessageDocument(List.of(segments));
    }

    /** Returns a new document with one segment appended; this instance remains unchanged. */
    public MessageDocument append(MessageSegment segment) {
        Objects.requireNonNull(segment, "segment");
        var copy = new java.util.ArrayList<>(segments);
        copy.add(segment);
        return new MessageDocument(copy);
    }
}
