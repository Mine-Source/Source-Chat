package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PersistenceAndHistoryTest {

    @Test
    void profileSnapshotIsForcedThenAtomicallyReplacesThePreviousFile() throws Exception {
        Path directory = Files.createTempDirectory("sourcechat-profile-atomic");
        Path destination = directory.resolve("data.yml");
        Path temporary = directory.resolve("data.yml.tmp.9");
        try {
            Files.writeString(destination, "last-known-good");
            ProfileStore.writeTemporarySnapshot(temporary, "players: {}\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertEquals("players: {}\n", Files.readString(temporary));
            ProfileStore.replaceSnapshotAtomically(temporary, destination);
            assertEquals("players: {}\n", Files.readString(destination));
            assertFalse(Files.exists(temporary));
        } finally {
            Files.deleteIfExists(temporary);
            Files.deleteIfExists(destination);
            Files.deleteIfExists(directory);
        }
    }

    @Test
    void profileSnapshotRejectsTemporaryFilesOutsideTheDestinationDirectory() throws Exception {
        Path directory = Files.createTempDirectory("sourcechat-profile-dest");
        Path other = Files.createTempDirectory("sourcechat-profile-other");
        Path destination = directory.resolve("data.yml");
        Path temporary = other.resolve("data.yml.tmp.1");
        try {
            Files.writeString(destination, "last-known-good");
            Files.writeString(temporary, "replacement");
            assertThrows(java.io.IOException.class, () -> ProfileStore.replaceSnapshotAtomically(temporary, destination));
            assertEquals("last-known-good", Files.readString(destination));
        } finally {
            Files.deleteIfExists(temporary);
            Files.deleteIfExists(destination);
            Files.deleteIfExists(directory);
            Files.deleteIfExists(other);
        }
    }

    @Test
    void failedProfileSnapshotReplacementPreservesTheLastKnownGoodFile() throws Exception {
        Path directory = Files.createTempDirectory("sourcechat-profile-failure");
        Path destination = directory.resolve("data.yml");
        Path temporary = directory.resolve("data.yml.tmp.2");
        try {
            Files.writeString(destination, "last-known-good");
            Files.createDirectory(temporary);
            assertThrows(java.io.IOException.class, () -> ProfileStore.replaceSnapshotAtomically(temporary, destination));
            assertEquals("last-known-good", Files.readString(destination));
            assertTrue(Files.isDirectory(temporary));
        } finally {
            Files.deleteIfExists(temporary);
            Files.deleteIfExists(destination);
            Files.deleteIfExists(directory);
        }
    }

    @Test
    void profileSnapshotUsesUniqueTemporaryPathPerRevision() {
        Path file = Path.of("plugins", "SourceChat", "data.yml");
        assertNotEquals(ProfileStore.temporaryPath(file, 1), ProfileStore.temporaryPath(file, 2));
    }

    @Test
    void sensitiveAndNamespacedPrivateCommandsNeverEnterLogs() {
        for (String command : Set.of("/login secret", "/minecraft:msg Player private text",
                "/bukkit:mail Player private body", "/sourcechat:chatspy", "/2fa 123456")) {
            assertTrue(Logs.isExcludedCommand(Set.of(), command), command);
        }
        assertFalse(Logs.isExcludedCommand(Set.of("warp"), "/spawn home"));
        assertTrue(Logs.isExcludedCommand(Set.of("warp"), "/warp home"));
        assertTrue(Logs.isExcludedCommand(Set.of("warp"), "/minecraft:warp home"));
    }

    @Test
    void logSanitizationRemovesControlsAndBoundsPersistedContent() {
        String malicious = "hello" + (char) 0 + "world" + (char) 0x202E + "!";
        String clean = Logs.sanitizeText(malicious);
        assertEquals(-1, clean.indexOf(0));
        assertEquals(-1, clean.indexOf((char) 0x202E));
        assertTrue(clean.startsWith("hello world"));
        assertEquals(600, Logs.sanitizeText("x".repeat(2500)).length());
        assertEquals("", Logs.sanitizeText(null));
    }

    @Test
    void restrictedChatIsExcludedUnlessTheDedicatedSettingIsEnabled() {
        assertFalse(Logs.shouldLogChat(true, false, true));
        assertTrue(Logs.shouldLogChat(true, true, true));
        assertTrue(Logs.shouldLogChat(true, false, false));
        assertFalse(Logs.shouldLogChat(false, true, false));
    }

    @Test
    void chatHistoryNeverExposesRestrictedEntriesWithoutExplicitAccess() {
        assertFalse(ChatLog.canAccess(true, false));
        assertTrue(ChatLog.canAccess(true, true));
        assertTrue(ChatLog.canAccess(false, false));
        assertEquals("[contenido omitido: canal restringido]", ChatLog.auditText(true, "staff-only message"));
        assertEquals("public message", ChatLog.auditText(false, "public message"));
    }

    @Test
    void restrictedMessageDeleteControlsRequireTheDedicatedPermission() {
        assertFalse(ChatLog.canShowDeleteButton(true, true, false));
        assertTrue(ChatLog.canShowDeleteButton(true, true, true));
        assertTrue(ChatLog.canShowDeleteButton(false, true, false));
        assertFalse(ChatLog.canShowDeleteButton(false, false, true));
    }

    @Test
    void logWriterDrainsQueuedEntriesAfterStopButDoesNotPollForever() {
        assertTrue(Logs.shouldContinueWriter(false, false, true));
        assertFalse(Logs.shouldContinueWriter(false, false, false));
        assertTrue(Logs.shouldContinueWriter(true, true, false));
        assertFalse(Logs.shouldContinueWriter(true, false, false));
    }

    @Test
    void mailRecoveryMatrixDoesNotDuplicateOrLoseAnAttachment() {
        assertEquals("abort", MailService.recoveryOutcome("prepared", false));
        assertEquals("abort", MailService.recoveryOutcome("marked", true));
        assertEquals("committed", MailService.recoveryOutcome("marked", false));
        assertEquals("committed", MailService.recoveryOutcome("claim-prepared", false));
        assertEquals("claimed", MailService.recoveryOutcome("claim-prepared", true));
        assertEquals("claimed", MailService.recoveryOutcome("claim-added", true));
        assertEquals("pending", MailService.recoveryOutcome("committed", false));
        assertEquals("claimed", MailService.recoveryOutcome("committed", true));
        assertEquals("clean", MailService.recoveryOutcome("claimed", false));
        assertEquals("invalid", MailService.recoveryOutcome("unknown", false));
    }

    @Test
    void transactionMarkersAreNeverDroppedFromDeathRecoveryStates() {
        assertTrue(MailService.removeDeathDropForRecovery("marked"));
        assertTrue(MailService.removeDeathDropForRecovery("committed"));
        assertTrue(MailService.removeDeathDropForRecovery("claim-prepared"));
        assertTrue(MailService.removeDeathDropForRecovery("claim-added"));
        assertFalse(MailService.removeDeathDropForRecovery("claimed"));
        assertFalse(MailService.removeDeathDropForRecovery("aborted"));
    }

    @Test
    void chatLogCapacityIsClamped() {
        assertEquals(30, ChatLog.boundedLogSize(0));
        assertEquals(300, ChatLog.boundedLogSize(300));
        assertEquals(5000, ChatLog.boundedLogSize(Integer.MAX_VALUE));
    }
}
