package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MessageRequestTest {

    @Test
    void requestIsImmutableAndKeepsArgumentKinds() {
        var source = new java.util.ArrayList<MessageRequest.Argument>();
        source.add(MessageRequest.Argument.literal("count", "3"));
        source.add(MessageRequest.Argument.untrustedText("player", "<red>not markup</red>"));

        var request = new MessageRequest("chat.notice", true, source);
        source.clear();

        assertEquals(2, request.arguments().size());
        assertEquals(MessageRequest.ValueKind.LITERAL, request.arguments().get(0).kind());
        assertEquals(MessageRequest.ValueKind.UNTRUSTED_TEXT, request.arguments().get(1).kind());
        assertTrue(request.prefixed());
        assertThrows(UnsupportedOperationException.class,
                () -> request.arguments().add(MessageRequest.Argument.literal("x", "y")));
    }

    @Test
    void trustedMarkupMustBeExplicit() {
        var request = MessageRequest.of("chat.notice")
                .with(MessageRequest.Argument.trustedMarkup("rank", "<gold>[VIP]</gold>"));

        assertEquals(MessageRequest.ValueKind.TRUSTED_MARKUP, request.arguments().get(0).kind());
    }

    @Test
    void mutedNoticeKeepsConfiguredTimeTrustedAndPlayerReasonUntrusted() {
        var request = MessageRequests.muted("<gold>Permanente</gold>", "<red>texto del jugador</red>");

        assertEquals("muted", request.key());
        assertTrue(request.prefixed());
        assertEquals(MessageRequest.ValueKind.TRUSTED_MARKUP, request.arguments().get(0).kind());
        assertEquals(MessageRequest.ValueKind.UNTRUSTED_TEXT, request.arguments().get(1).kind());
        assertEquals("<red>texto del jugador</red>", request.arguments().get(1).value());
    }

    @Test
    void rejectsInvalidAndDuplicateArgumentNames() {
        assertThrows(IllegalArgumentException.class,
                () -> MessageRequest.Argument.literal("bad name", "value"));
        assertThrows(IllegalArgumentException.class,
                () -> new MessageRequest("chat.notice", false, List.of(
                        MessageRequest.Argument.literal("name", "one"),
                        MessageRequest.Argument.literal("name", "two"))));
    }

    @Test
    void rejectsBlankKeysAndNullValues() {
        assertThrows(IllegalArgumentException.class, () -> MessageRequest.of(" "));
        assertThrows(NullPointerException.class,
                () -> MessageRequest.Argument.literal("name", null));
    }
}
