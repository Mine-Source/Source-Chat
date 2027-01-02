package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MessageTemplateTest {

    @Test
    void compilesKnownPlaceholdersAndPreservesUnmatchedMarkup() {
        var args = List.of(
                MessageRequest.Argument.untrustedText("player", "<red>Guest</red>"),
                MessageRequest.Argument.trustedMarkup("rank", "<gold>[VIP]</gold>"));

        MessageDocument document = MessageTemplate.compile(
                "<gray><player></gray> <rank> <hover:show_text:'info'>details</hover>", args);

        assertEquals(5, document.segments().size());
        assertEquals("<gray>", ((MessageSegment.Markup) document.segments().get(0)).value());
        assertEquals(MessageRequest.ValueKind.UNTRUSTED_TEXT,
                ((MessageSegment.Placeholder) document.segments().get(1)).argument().kind());
        assertEquals("</gray> ", ((MessageSegment.Markup) document.segments().get(2)).value());
        assertEquals(MessageRequest.ValueKind.TRUSTED_MARKUP,
                ((MessageSegment.Placeholder) document.segments().get(3)).argument().kind());
        assertEquals(" <hover:show_text:'info'>details</hover>",
                ((MessageSegment.Markup) document.segments().get(4)).value());
    }

    @Test
    void unknownTagsRemainTrustedTemplateMarkupAndAreNotTreatedAsArguments() {
        var document = MessageTemplate.compile("<red>hello</red> <unknown>", List.of());

        assertEquals(1, document.segments().size());
        assertEquals("<red>hello</red> <unknown>",
                ((MessageSegment.Markup) document.segments().getFirst()).value());
    }

    @Test
    void templateCompilationIsImmutableAndRejectsInvalidInput() {
        var args = List.of(MessageRequest.Argument.literal("name", "Alex"));
        var document = MessageTemplate.compile("Hello <name>", args);

        assertEquals("Hello ", ((MessageSegment.Markup) document.segments().getFirst()).value());
        assertEquals("Alex", ((MessageSegment.Placeholder) document.segments().getLast())
                .argument().value());
        assertThrows(NullPointerException.class, () -> MessageTemplate.compile(null, args));
        assertThrows(NullPointerException.class, () -> MessageTemplate.compile("hello", null));
        assertThrows(IllegalArgumentException.class,
                () -> MessageTemplate.compile("x".repeat(16_385), List.of()));
        assertThrows(IllegalArgumentException.class, () -> MessageTemplate.compile("x",
                List.of(MessageRequest.Argument.literal("name", "a"),
                        MessageRequest.Argument.literal("name", "b"))));
    }

    @Test
    void requestOverloadUsesItsTypedArguments() {
        var request = MessageRequest.of("welcome")
                .with(MessageRequest.Argument.untrustedText("player", "Alex"));

        var document = MessageTemplate.compile("<green>Welcome <player></green>", request);

        assertEquals(3, document.segments().size());
        assertEquals(MessageRequest.ValueKind.UNTRUSTED_TEXT,
                ((MessageSegment.Placeholder) document.segments().get(1)).argument().kind());
    }
}
