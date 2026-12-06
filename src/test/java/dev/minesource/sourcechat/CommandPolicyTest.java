package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CommandPolicyTest {

    @Test
    void blocklistAllowsUnlistedCommandsAndBlocksListedCommandsCaseInsensitively() {
        assertTrue(Filters.isCommandDenied("blocklist", Set.of("stop", "reload"), Set.of(), "STOP"));
        assertFalse(Filters.isCommandDenied("blocklist", Set.of("stop", "reload"), Set.of(), "help"));
    }

    @Test
    void allowlistBlocksEverythingExceptExplicitlyAllowedCommands() {
        assertFalse(Filters.isCommandDenied("allowlist", Set.of(), Set.of("help", "msg"), "MSG"));
        assertTrue(Filters.isCommandDenied("allowlist", Set.of(), Set.of("help", "msg"), "plugins"));
    }

    @Test
    void hiddenTabCommandsCanBeHiddenWithoutBlockingExecution() {
        assertFalse(Filters.isCommandDenied("blocklist", Set.of(), Set.of(), "plugins"));
        assertTrue(Filters.shouldHideTab(false, false, Set.of("plugins"), "plugins"));
    }

    @Test
    void blockedCommandsCanBeHiddenFromTabIndependently() {
        assertTrue(Filters.shouldHideTab(true, true, Set.of(), "stop"));
        assertFalse(Filters.shouldHideTab(false, true, Set.of(), "stop"));
    }

    @Test
    void emptyCommandNamesAreNeverDeniedOrHidden() {
        assertFalse(Filters.isCommandDenied("allowlist", Set.of(), Set.of(), ""));
        assertFalse(Filters.shouldHideTab(true, true, Set.of("stop"), ""));
    }
}
