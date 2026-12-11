package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ChatBotsSafetyTest {

    private static final Set<String> ALLOWED = Set.of("rules", "games", "mail", "sourcechat", "channel");

    @Test
    void allowsConfiguredPlayerCommandsAndArguments() {
        assertTrue(ChatBots.isSafeClickCommand("rules", ALLOWED));
        assertTrue(ChatBots.isSafeClickCommand("mail inbox", ALLOWED));
        assertTrue(ChatBots.isSafeClickCommand("games", ALLOWED));
    }

    @Test
    void rejectsCommandsOutsideAllowlist() {
        assertFalse(ChatBots.isSafeClickCommand("plugins", ALLOWED));
        assertFalse(ChatBots.isSafeClickCommand("op Steve", ALLOWED));
        assertFalse(ChatBots.isSafeClickCommand("stop", ALLOWED));
        assertFalse(ChatBots.isSafeClickCommand("rules extra", Set.of("rules")));
    }

    @Test
    void rejectsCommandInjectionAndNamespacedCommands() {
        assertFalse(ChatBots.isSafeClickCommand("rules;op Steve", ALLOWED));
        assertFalse(ChatBots.isSafeClickCommand("rules\nstop", ALLOWED));
        assertFalse(ChatBots.isSafeClickCommand("minecraft:kill", ALLOWED));
        assertFalse(ChatBots.isSafeClickCommand("/rules", ALLOWED));
        assertFalse(ChatBots.isSafeClickCommand("rules:reload", ALLOWED));
    }

    @Test
    void rejectsNullBlankAndOversizedCommands() {
        assertFalse(ChatBots.isSafeClickCommand(null, ALLOWED));
        assertFalse(ChatBots.isSafeClickCommand(" ", ALLOWED));
        assertFalse(ChatBots.isSafeClickCommand("rules " + "x".repeat(130), ALLOWED));
    }
}
