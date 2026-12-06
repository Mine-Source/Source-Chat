package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CommandPolicyTest {

    @Test
    void resolvesCommandGroupsFromChildToParentInDeterministicOrder() {
        var groups = java.util.Map.of(
                "default", group("default", "default"),
                "vip", group("vip", "default"),
                "staff", group("staff", "vip"));

        var chain = Filters.commandGroupChain(groups, "staff");

        assertNotNull(chain);
        assertEquals(java.util.List.of("staff", "vip", "default"),
                chain.stream().map(Filters.CommandGroup::id).toList());
    }

    @Test
    void rejectsMissingParentsAndInheritanceCycles() {
        var missing = java.util.Map.of("vip", group("vip", "missing"));
        assertNull(Filters.commandGroupChain(missing, "vip"));

        var cycle = java.util.Map.of(
                "vip", group("vip", "staff"),
                "staff", group("staff", "vip"));
        assertNull(Filters.commandGroupChain(cycle, "vip"));
    }

    @Test
    void rejectsInheritanceDeeperThanSixteenLevels() {
        var groups = new java.util.HashMap<String, Filters.CommandGroup>();
        for (int i = 0; i < 17; i++) {
            groups.put("g" + i, group("g" + i, i == 16 ? "default" : "g" + (i + 1)));
        }
        assertNull(Filters.commandGroupChain(groups, "g0"));
    }

    private static Filters.CommandGroup group(String id, String parent) {
        return new Filters.CommandGroup(id, "", 0, parent, "",
                Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                null, "", -1.0, java.util.List.of(), null);
    }

    @Test
    void commandRootNormalizesNamespacesAndRepeatedLeadingSlashes() {
        assertEquals("op", Filters.commandRoot("/op"));
        assertEquals("op", Filters.commandRoot("//op"));
        assertEquals("op", Filters.commandRoot("/minecraft:op"));
        assertEquals("op", Filters.commandRoot("  ///minecraft:op Steve"));
        assertEquals("", Filters.commandRoot("///"));
    }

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
