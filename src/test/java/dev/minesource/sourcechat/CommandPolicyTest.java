package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CommandPolicyTest {

    @Test
    void selectsHighestPriorityGrantedGroupAndUsesDefaultOnlyAsFallback() {
        var groups = java.util.Map.of(
                "default", group("default", "", 0, "default"),
                "vip", group("vip", "sourcechat.commands.vip", 10, "default"),
                "staff", group("staff", "sourcechat.commands.staff", 50, "vip"));

        assertEquals("default", Filters.selectCommandGroup(groups, Set.of()).id());
        assertEquals("vip", Filters.selectCommandGroup(groups, Set.of("sourcechat.commands.vip")).id());
        assertEquals("staff", Filters.selectCommandGroup(groups,
                Set.of("sourcechat.commands.vip", "sourcechat.commands.staff")).id());
    }

    @Test
    void breaksEqualPriorityCommandGroupTiesDeterministically() {
        var groups = java.util.Map.of(
                "default", group("default", "", 0, "default"),
                "zeta", group("zeta", "group.zeta", 20, "default"),
                "alpha", group("alpha", "group.alpha", 20, "default"));

        assertEquals("alpha", Filters.selectCommandGroup(groups, Set.of("group.alpha", "group.zeta")).id());
    }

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
        return group(id, "", 0, parent);
    }

    private static Filters.CommandGroup group(String id, String permission, int priority, String parent) {
        return new Filters.CommandGroup(id, permission, priority, parent, "",
                Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                null, "", -1.0, java.util.List.of(), null, null, "", "");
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
        assertFalse(Filters.isCommandDenied("allowlist", Set.of(), Set.of("help", "msg", "mail", "correo", "mailbox"), "mail"));
        assertTrue(Filters.isCommandDenied("allowlist", Set.of(), Set.of("help", "msg"), "plugins"));
    }

    @Test
    void commandPoliciesSupportExactAndPrefixWildcardPatterns() {
        assertTrue(Filters.isCommandDenied("blocklist", Set.of("plugin.*", "admin*"), Set.of(), "plugin.reload"));
        assertTrue(Filters.isCommandDenied("blocklist", Set.of("plugin.*", "admin*"), Set.of(), "adminpanel"));
        assertFalse(Filters.isCommandDenied("blocklist", Set.of("plugin.*", "admin*"), Set.of(), "plugins"));
        assertFalse(Filters.isCommandDenied("allowlist", Set.of(), Set.of("help", "source.*"), "source.home"));
        assertTrue(Filters.isCommandDenied("allowlist", Set.of(), Set.of("help", "source.*"), "stop"));
        assertFalse(Filters.isCommandDenied("allowlist", Set.of(), Set.of("*"), "anything"));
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
    @Test
    void documentedCommandBypassAlsoBypassesCommandSpamWithoutChangingOtherBypasses() {
        assertTrue(Filters.commandSpamBypassed(true, false, false));
        assertTrue(Filters.commandSpamBypassed(false, true, false));
        assertTrue(Filters.commandSpamBypassed(false, false, true));
        assertFalse(Filters.commandSpamBypassed(false, false, false));
    }

    @Test
    void commandSpyNeverCapturesPrivateMessagePayloadsOrAuthenticationCommands() {
        Set<String> ignored = Set.of("login", "register", "msg", "m", "w", "tell",
                "whisper", "reply", "r", "conv", "mail", "correo", "mailbox");

        assertTrue(Filters.isCommandSpyIgnored(ignored, "/msg Steve my private password"));
        assertTrue(Filters.isCommandSpyIgnored(ignored, "/minecraft:msg Steve private text"));
        assertTrue(Filters.isCommandSpyIgnored(ignored, "/r private reply"));
        assertTrue(Filters.isCommandSpyIgnored(ignored, "/conv Steve"));
        assertTrue(Filters.isCommandSpyIgnored(ignored, "/mail send Alex Subject | private content"));
        assertTrue(Filters.isCommandSpyIgnored(ignored, "/source:mail attach Alex Subject | private content"));
        assertTrue(Filters.isCommandSpyIgnored(ignored, "/correo send Alex Asunto | contenido privado"));
        assertTrue(Filters.isCommandSpyIgnored(ignored, "/login super-secret"));
        assertFalse(Filters.isCommandSpyIgnored(ignored, "/home"));
        assertFalse(Filters.isCommandSpyIgnored(ignored, "/message Steve hello"));
        assertTrue(Filters.isCommandSpyIgnored(null, "/msg Steve private text"), "Private-message commands must remain excluded even without a custom ignore list.");
    }

}
