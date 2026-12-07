package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandOwnershipTest {

    private static boolean declaresCommand(String descriptor, String name) {
        return Pattern.compile("(?m)^  " + Pattern.quote(name) + ":\\s*$").matcher(descriptor).find();
    }

    @Test
    void administrativeCommandsRemainExclusiveToSourceAdmin() throws Exception {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("plugin.yml")) {
            assertNotNull(input, "plugin.yml must be packaged");
            String descriptor = new String(input.readAllBytes(), StandardCharsets.UTF_8);

            assertFalse(declaresCommand(descriptor, "helpop"));
            assertFalse(declaresCommand(descriptor, "staffchat"));
            assertFalse(declaresCommand(descriptor, "mute"));
            assertFalse(declaresCommand(descriptor, "unmute"));
            assertTrue(declaresCommand(descriptor, "chatmute"));
            assertTrue(declaresCommand(descriptor, "chatunmute"));
        }
    }
}
