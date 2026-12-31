package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MessageDocumentTest {

    @Test
    void preservesSegmentOrderAndDefensivelyCopiesInput() {
        var source = new ArrayList<MessageSegment>();
        source.add(new MessageSegment.Literal("Hello "));
        source.add(new MessageSegment.Literal("world"));

        var document = new MessageDocument(source);
        source.clear();

        assertEquals(2, document.segments().size());
        assertEquals("Hello ", ((MessageSegment.Literal) document.segments().get(0)).value());
        assertEquals("world", ((MessageSegment.Literal) document.segments().get(1)).value());
        assertThrows(UnsupportedOperationException.class,
                () -> document.segments().add(new MessageSegment.Literal("!")));
    }

    @Test
    void literalAndPlayerDisplayArePlainData() {
        var literal = new MessageSegment.Literal("<red>@player</red>");
        var player = new MessageSegment.Player(UUID.randomUUID(), "Player", "<gold>Player</gold>");

        assertEquals("<red>@player</red>", literal.value());
        assertEquals("<gold>Player</gold>", player.displayName());
        assertEquals("Player", new MessageSegment.Player(UUID.randomUUID(), "Player", null).displayName());
    }

    @Test
    void placeholderRetainsExplicitTrustClassification() {
        var trusted = new MessageSegment.Placeholder(
                MessageRequest.Argument.trustedMarkup("rank", "<gold>[VIP]</gold>"));
        var untrusted = new MessageSegment.Placeholder(
                MessageRequest.Argument.untrustedText("name", "<red>not markup</red>"));

        assertEquals(MessageRequest.ValueKind.TRUSTED_MARKUP, trusted.argument().kind());
        assertEquals(MessageRequest.ValueKind.UNTRUSTED_TEXT, untrusted.argument().kind());
    }

    @Test
    void interactionBelongsToItsOwnSegment() {
        var action = new MessageService.MessageInteraction(
                MessageService.Action.SUGGEST_COMMAND, "/msg Player ", "Suggest a private message");
        var segment = new MessageSegment.Interactive(new MessageSegment.Literal("Message player"), action);
        var document = MessageDocument.of(new MessageSegment.Literal("Click: "), segment,
                new MessageSegment.Literal(" for details"));

        assertEquals(3, document.segments().size());
        assertSame(segment, document.segments().get(1));
        assertSame(action, ((MessageSegment.Interactive) document.segments().get(1)).interaction());
    }

    @Test
    void rejectsNestedInteractiveSegmentsAndInvalidPlayerIdentity() {
        var action = new MessageService.MessageInteraction(
                MessageService.Action.RUN_COMMAND, "/help", "");
        var inner = new MessageSegment.Interactive(new MessageSegment.Literal("help"), action);

        assertThrows(IllegalArgumentException.class,
                () -> new MessageSegment.Interactive(inner, action));
        assertThrows(IllegalArgumentException.class,
                () -> new MessageSegment.Player(UUID.randomUUID(), " ", "name"));
        assertThrows(IllegalArgumentException.class,
                () -> new MessageSegment.Player(UUID.randomUUID(), "Player", " "));
        assertThrows(NullPointerException.class,
                () -> new MessageSegment.Player(null, "Player", "Player"));
    }

    @Test
    void appendReturnsANewDocumentWithoutChangingTheOriginal() {
        var original = MessageDocument.of(new MessageSegment.Literal("first"));
        var updated = original.append(new MessageSegment.Literal("second"));

        assertEquals(1, original.segments().size());
        assertEquals(2, updated.segments().size());
        assertThrows(NullPointerException.class, () -> original.append(null));
        assertThrows(NullPointerException.class,
                () -> new MessageDocument(Arrays.asList((MessageSegment) null)));
    }
}
