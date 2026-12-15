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
        for (var component : MessageRequest.Argument.class.getRecordComponents()) {
            assertPlatformNeutral(component.getType().getName(), "MessageRequest.Argument." + component.getName());
        }
        assertPlatformNeutral(MessageRequest.ValueKind.class.getName(), "MessageRequest.ValueKind");

        assertTrue(Arrays.stream(MessageService.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().equals("sendDefault")
                        && Arrays.equals(method.getParameterTypes(),
                                new Class<?>[]{org.bukkit.command.CommandSender.class, MessageRequest.class})),
                "MessageService must support default-language delivery without exposing platform types");
        assertTrue(Arrays.stream(MessageService.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().equals("broadcastDefault")
                        && Arrays.equals(method.getParameterTypes(), new Class<?>[]{MessageRequest.class})),
                "MessageService must support neutral default-language broadcasts");

        assertTrue(Arrays.stream(MessageService.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().equals("sendActionBar")
                        && Arrays.equals(method.getParameterTypes(),
                                new Class<?>[]{org.bukkit.entity.Player.class, MessageRequest.class})
                        && method.getReturnType() == MessageService.InteractionResult.class),
                "MessageService must expose a neutral action-bar delivery contract");
        for (var component : MessageService.MessageInteraction.class.getRecordComponents()) {
            assertPlatformNeutral(component.getType().getName(), "MessageInteraction." + component.getName());
        }
    }

    @Test
    void publicPlatformApiDoesNotExposeAdventureOrPaperTypes() {
        for (Method method : SourceChatPlatformAPI.class.getDeclaredMethods()) {
            assertPlatformNeutral(method.getReturnType().getName(), "SourceChatPlatformAPI." + method.getName());
            for (Class<?> parameter : method.getParameterTypes()) {
                assertPlatformNeutral(parameter.getName(), "SourceChatPlatformAPI." + method.getName());
            }
        }
        for (var component : SourceChatPlatformAPI.ChannelInfo.class.getRecordComponents()) {
            assertPlatformNeutral(component.getType().getName(), "SourceChatPlatformAPI.ChannelInfo." + component.getName());
        }
        assertTrue(Arrays.stream(SourceChatPlatformAPI.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().equals("sendToChannel")
                        && Arrays.equals(method.getParameterTypes(),
                                new Class<?>[]{org.bukkit.entity.Player.class, String.class, String.class})),
                "Platform API must offer a literal-text channel publishing method");
        assertTrue(Arrays.stream(SourceChatPlatformAPI.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().equals("sendDocumentToChannel")
                        && Arrays.equals(method.getParameterTypes(),
                                new Class<?>[]{org.bukkit.entity.Player.class, String.class, MessageDocument.class})),
                "Platform API must offer a neutral document publishing method");
    }

    @Test
    void chatLogStorageDoesNotExposeAdventureOrPaperTypes() {
        for (var component : ChatLog.Entry.class.getRecordComponents()) {
            assertPlatformNeutral(component.getType().getName(), "ChatLog.Entry." + component.getName());
        }
        for (Method method : ChatLog.class.getDeclaredMethods()) {
            assertPlatformNeutral(method.getReturnType().getName(), "ChatLog." + method.getName());
            for (Class<?> parameter : method.getParameterTypes()) {
                assertPlatformNeutral(parameter.getName(), "ChatLog." + method.getName());
            }
        }
    }

    @Test
    void filterListenerAndVerdictBoundaryStayPlatformNeutral() {
        for (Method method : FilterListener.class.getDeclaredMethods()) {
            assertPlatformNeutral(method.getReturnType().getName(), "FilterListener." + method.getName());
            for (Class<?> parameter : method.getParameterTypes()) {
                assertPlatformNeutral(parameter.getName(), "FilterListener." + method.getName());
            }
        }
        for (var component : Filters.Verdict.class.getRecordComponents()) {
            assertPlatformNeutral(component.getType().getName(), "Filters.Verdict." + component.getName());
        }
    }

    @Test
    void documentAndSegmentModelStayPlatformNeutral() {
        assertTrue(MessageSegment.class.isSealed(), "MessageSegment must keep a closed set of neutral variants");
        for (Class<?> segmentType : MessageSegment.class.getPermittedSubclasses()) {
            assertPlatformNeutral(segmentType.getName(), "MessageSegment variant");
            if (segmentType.isRecord()) {
                for (var component : segmentType.getRecordComponents()) {
                    assertPlatformNeutral(component.getType().getName(),
                            segmentType.getSimpleName() + "." + component.getName());
                }
            }
        }
        for (var component : MessageDocument.class.getRecordComponents()) {
            assertPlatformNeutral(component.getType().getName(), "MessageDocument." + component.getName());
        }

        assertTrue(Arrays.stream(MessageService.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().equals("send")
                        && Arrays.equals(method.getParameterTypes(),
                                new Class<?>[]{org.bukkit.command.CommandSender.class, MessageDocument.class})),
                "MessageService must expose the neutral document send overload");
        assertTrue(Arrays.stream(MessageService.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().equals("plainText")
                        && Arrays.equals(method.getParameterTypes(),
                                new Class<?>[]{org.bukkit.command.CommandSender.class, MessageDocument.class})),
                "MessageService must expose neutral document plain-text conversion");
    }

    @Test
    void sharedContractUsesOnlyCommonBukkitSenderType() {
        var send = Arrays.stream(MessageService.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("send"))
                .findFirst().orElseThrow();
        assertTrue(send.getParameterTypes()[0] == org.bukkit.command.CommandSender.class);
    }

    @Test
    void typedArgumentsAreImmutableAndCannotBeDuplicated() {
        MessageRequest original = MessageRequest.prefixed("mail-sent");
        MessageRequest enriched = original.with(
                MessageRequest.Argument.untrustedText("recipient", "<red>Guest</red>"));

        assertTrue(original.arguments().isEmpty(), "with() must not mutate the original request");
        assertTrue(enriched.prefixed(), "adding arguments must preserve prefix behavior");
        assertEquals("mail-sent", enriched.key());
        assertEquals("recipient", enriched.arguments().getFirst().name());
        assertEquals(MessageRequest.ValueKind.UNTRUSTED_TEXT, enriched.arguments().getFirst().kind());
        assertEquals("<red>Guest</red>", enriched.arguments().getFirst().value());

        assertThrows(IllegalArgumentException.class, () -> enriched.with(
                MessageRequest.Argument.literal("recipient", "second value")));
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
