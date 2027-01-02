package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MessageTemplateTest {

    @Test
    void preservesWholeFormattingScopeAndTypedArguments() {
        var args = List.of(
                MessageRequest.Argument.untrustedText("player", "<red>Guest</red>"),
                MessageRequest.Argument.trustedMarkup("rank", "<gold>[VIP]</gold>"));

        MessageDocument document = MessageTemplate.compile(
                "<gray><player></gray> <rank> <hover:show_text:'info'>details</hover>", args);

        assertEquals(1, document.segments().size());
        var template = (MessageSegment.Template) document.segments().getFirst();
        assertEquals("<gray><player></gray> <rank> <hover:show_text:'info'>details</hover>", template.source());
        assertEquals(MessageRequest.ValueKind.UNTRUSTED_TEXT, template.arguments().get(0).kind());
        assertEquals(MessageRequest.ValueKind.TRUSTED_MARKUP, template.arguments().get(1).kind());
    }

    @Test
    void doesNotSplitMarkupScopesAtPlaceholderBoundaries() {
        var document = MessageTemplate.compile("<gradient:red:blue>Hello <name></gradient>",
                List.of(MessageRequest.Argument.literal("name", "Alex")));

        var template = (MessageSegment.Template) document.segments().getFirst();
        assertEquals("<gradient:red:blue>Hello <name></gradient>", template.source());
        assertEquals("name", template.arguments().getFirst().name());
    }

    @Test
    void compilationIsImmutableAndRejectsInvalidInput() {
        var args = List.of(MessageRequest.Argument.literal("name", "Alex"));
        var document = MessageTemplate.compile("Hello <name>", args);

        var template = (MessageSegment.Template) document.segments().getFirst();
        assertEquals("Hello <name>", template.source());
        assertThrows(UnsupportedOperationException.class,
                () -> template.arguments().add(MessageRequest.Argument.literal("other", "value")));
        assertThrows(NullPointerException.class, () -> MessageTemplate.compile(null, args));
        assertThrows(NullPointerException.class, () -> MessageTemplate.compile("hello", (List<MessageRequest.Argument>) null));
        assertThrows(IllegalArgumentException.class,
                () -> MessageTemplate.compile("x".repeat(16_385), List.of()));
        assertThrows(IllegalArgumentException.class, () -> MessageTemplate.compile("x",
                java.util.Collections.nCopies(129, MessageRequest.Argument.literal("name", "a"))));
        assertThrows(IllegalArgumentException.class,
                () -> MessageTemplate.compile("x", List.of(
                        MessageRequest.Argument.literal("name", "a"),
                        MessageRequest.Argument.literal("name", "b"))));
    }

    @Test
    void requestOverloadUsesItsTypedArguments() {
        var request = MessageRequest.of("welcome")
                .with(MessageRequest.Argument.untrustedText("player", "Alex"));

        var document = MessageTemplate.compile("<green>Welcome <player></green>", request);
        var template = (MessageSegment.Template) document.segments().getFirst();

        assertEquals(MessageRequest.ValueKind.UNTRUSTED_TEXT, template.arguments().getFirst().kind());
    }
}
