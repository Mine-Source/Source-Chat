package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PaperMessageServiceTest {

    @Test
    void rendersOrderedLiteralAndDynamicPlayerSegmentsAsPlainText() {
        var document = MessageDocument.of(
                new MessageSegment.Literal("Hello "),
                new MessageSegment.Player(UUID.randomUUID(), "Player", "<red>Player</red>"),
                new MessageSegment.Literal("!"));

        Component rendered = PaperMessageService.renderDocument(document);

        assertEquals("Hello <red>Player</red>!", PlainTextComponentSerializer.plainText().serialize(rendered));
    }

    @Test
    void parsesOnlyExplicitlyTrustedMarkupPlaceholders() {
        var document = MessageDocument.of(
                new MessageSegment.Placeholder(
                        MessageRequest.Argument.untrustedText("name", "<red>unsafe</red>")),
                new MessageSegment.Literal(" "),
                new MessageSegment.Placeholder(
                        MessageRequest.Argument.trustedMarkup("rank", "<gold>VIP</gold>")));

        Component rendered = PaperMessageService.renderDocument(document);

        assertEquals("<red>unsafe</red> VIP", PlainTextComponentSerializer.plainText().serialize(rendered));
        assertNotNull(rendered);
    }

    @Test
    void rendersCompleteTemplatesWithoutParsingUntrustedPlaceholderMarkup() {
        var request = MessageRequest.of("template")
                .with(MessageRequest.Argument.untrustedText("player", "<red>Guest</red>"))
                .with(MessageRequest.Argument.trustedMarkup("rank", "<gold>[VIP]</gold>"));
        var document = MessageTemplate.compile("<gray><player></gray> <rank>", request);

        Component rendered = PaperMessageService.renderDocument(document);

        assertEquals("<red>Guest</red> [VIP]",
                PlainTextComponentSerializer.plainText().serialize(rendered));
        assertTrue(containsColor(rendered, net.kyori.adventure.text.format.NamedTextColor.GRAY),
                "The complete template must preserve its gray formatting scope");
    }

    @Test
    void attachesClickBehaviorOnlyToTheWrappedSegment() {
        var action = new MessageService.MessageInteraction(
                MessageService.Action.SUGGEST_COMMAND, "/msg Player ", "Send a private message");
        var document = MessageDocument.of(
                new MessageSegment.Literal("Prefix "),
                new MessageSegment.Interactive(new MessageSegment.Literal("click here"), action),
                new MessageSegment.Literal(" suffix"));

        Component rendered = PaperMessageService.renderDocument(document);

        assertEquals(3, rendered.children().size());
        assertNull(rendered.children().get(0).style().clickEvent());
        assertEquals(ClickEvent.suggestCommand("/msg Player "),
                rendered.children().get(1).style().clickEvent());
        assertNull(rendered.children().get(2).style().clickEvent());
    }

    private static boolean containsColor(Component component, net.kyori.adventure.text.format.TextColor color) {
        if (color.equals(component.style().color())) return true;
        for (Component child : component.children()) {
            if (containsColor(child, color)) return true;
        }
        return false;
    }

    @Test
    void preservesBaseTextForEmptyAndNonInteractiveDocuments() {
        assertEquals("", PlainTextComponentSerializer.plainText().serialize(
                PaperMessageService.renderDocument(MessageDocument.empty())));
        assertEquals("plain", PlainTextComponentSerializer.plainText().serialize(
                PaperMessageService.renderDocument(MessageDocument.of(new MessageSegment.Literal("plain")))));
    }
}
