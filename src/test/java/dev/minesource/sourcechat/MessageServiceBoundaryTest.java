package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageServiceBoundaryTest {

    @Test
    void sharedMessageContractDoesNotExposeAdventureOrPaperTypes() {
        for (Method method : MessageService.class.getDeclaredMethods()) {
            assertPlatformNeutral(method.getReturnType().getName(), method.getName());
            for (Class<?> parameter : method.getParameterTypes()) {
                assertPlatformNeutral(parameter.getName(), method.getName());
            }
        }
        assertPlatformNeutral(MessageRequest.class.getName(), "MessageRequest");
        assertTrue(Arrays.stream(MessageRequest.class.getRecordComponents())
                .allMatch(component -> component.getType() == String.class
                        || component.getType() == boolean.class
                        || component.getType() == java.util.List.class),
                "MessageRequest record components must stay in the Java standard library");
        for (var component : MessageService.MessageInteraction.class.getRecordComponents()) {
            assertPlatformNeutral(component.getType().getName(), "MessageInteraction." + component.getName());
        }
    }

    @Test
    void sharedContractUsesOnlyCommonBukkitSenderType() {
        var send = Arrays.stream(MessageService.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("send"))
                .findFirst().orElseThrow();
        assertTrue(send.getParameterTypes()[0] == org.bukkit.command.CommandSender.class);
    }

    @Test
    void interactionRequiresAnActionAndNonBlankValue() {
        assertThrows(IllegalArgumentException.class,
                () -> new MessageService.MessageInteraction(null, "/help", ""));
        assertThrows(IllegalArgumentException.class,
                () -> new MessageService.MessageInteraction(MessageService.Action.RUN_COMMAND, " ", ""));
        assertEquals("", new MessageService.MessageInteraction(
                MessageService.Action.RUN_COMMAND, "/help", null).hoverText());
    }

    @Test
    void openUrlInteractionAcceptsOnlyAbsoluteHttpUrls() {
        assertEquals("https://example.com/path", new MessageService.MessageInteraction(
                MessageService.Action.OPEN_URL, "https://example.com/path", "").value());
        assertThrows(IllegalArgumentException.class, () -> new MessageService.MessageInteraction(
                MessageService.Action.OPEN_URL, "javascript:alert(1)", ""));
        assertThrows(IllegalArgumentException.class, () -> new MessageService.MessageInteraction(
                MessageService.Action.OPEN_URL, "/relative/path", ""));
        assertThrows(IllegalArgumentException.class, () -> new MessageService.MessageInteraction(
                MessageService.Action.OPEN_URL, "https://", ""));
        assertThrows(IllegalArgumentException.class, () -> new MessageService.MessageInteraction(
                MessageService.Action.OPEN_URL, "https://user:password@example.com/", ""));
    }

    private static void assertPlatformNeutral(String typeName, String member) {
        assertFalse(typeName.startsWith("net.kyori.adventure."),
                member + " must not expose Adventure types: " + typeName);
        assertFalse(typeName.startsWith("io.papermc.paper."),
                member + " must not expose Paper types: " + typeName);
        assertFalse(typeName.startsWith("com.destroystokyo.paper."),
                member + " must not expose legacy Paper types: " + typeName);
    }
}
