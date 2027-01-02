package dev.minesource.sourcechat;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ChatBotFlowStorageTest {
    @TempDir
    Path directory;

    private static final long NOW = 1_800_000_000_000L;
    private static final UUID PLAYER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Map<String, Set<String>> FLOWS = Map.of("support", Set.of("question", "finish"));

    @Test
    void roundTripsPersistentSessionsAndVariablesWithUtf8() throws Exception {
        Path file = directory.resolve("chat-bot-data.yml");
        var sessions = Map.of(PLAYER, new ChatBotFlowStorage.StoredSession(
                "support", "question", Map.of("topic", "Panamá 😀 Привет"), NOW));
        var variables = Map.of(PLAYER, new ChatBotFlowStorage.StoredVariables(
                Map.of("topic", "Panamá 😀 Привет"), NOW));
        ChatBotFlowStorage.write(file, sessions, variables);
        ChatBotFlowStorage.LoadResult loaded = ChatBotFlowStorage.read(file, FLOWS, NOW, 30);
        assertTrue(loaded.healthy(), loaded.problem());
        assertEquals(sessions, loaded.snapshot().sessions());
        assertEquals(variables, loaded.snapshot().variables());
        assertFalse(Files.exists(file.resolveSibling("chat-bot-data.yml.tmp")));
    }

    @Test
    void expiresOldProfilesAndSessionsWithoutTreatingThemAsCorruption() throws Exception {
        Path file = directory.resolve("chat-bot-data.yml");
        long expired = NOW - 2L * 24L * 60L * 60L * 1000L;
        var sessions = Map.of(PLAYER, new ChatBotFlowStorage.StoredSession("support", "question", Map.of("topic", "old"), expired));
        var variables = Map.of(PLAYER, new ChatBotFlowStorage.StoredVariables(Map.of("topic", "old"), expired));
        ChatBotFlowStorage.write(file, sessions, variables);
        ChatBotFlowStorage.LoadResult loaded = ChatBotFlowStorage.read(file, FLOWS, NOW, 1);
        assertTrue(loaded.healthy(), loaded.problem());
        assertTrue(loaded.snapshot().sessions().isEmpty());
        assertTrue(loaded.snapshot().variables().isEmpty());
    }

    @Test
    void discardsSessionsForRemovedFlowsOrStepsAsStaleData() throws Exception {
        Path file = directory.resolve("chat-bot-data.yml");
        var sessions = Map.of(PLAYER, new ChatBotFlowStorage.StoredSession(
                "removed-flow", "missing-step", Map.of("topic", "old"), NOW));
        ChatBotFlowStorage.write(file, sessions, Map.of());
        ChatBotFlowStorage.LoadResult loaded = ChatBotFlowStorage.read(file, FLOWS, NOW, 30);
        assertTrue(loaded.healthy(), loaded.problem());
        assertTrue(loaded.snapshot().sessions().isEmpty());
        assertTrue(loaded.snapshot().variables().isEmpty());
    }

    @Test
    void corruptYamlIsRejectedAndTheOriginalFileIsPreserved() throws Exception {
        Path file = directory.resolve("chat-bot-data.yml");
        String corrupt = "players: [\n";
        Files.writeString(file, corrupt);
        ChatBotFlowStorage.LoadResult loaded = ChatBotFlowStorage.read(file, FLOWS, NOW, 30);
        assertFalse(loaded.healthy());
        assertTrue(loaded.problem().contains("dañado"));
        assertEquals(corrupt, Files.readString(file));
    }

    @Test
    void rejectsInvalidRootAndTooManyVariablesWithoutPublishingPartialState() throws Exception {
        Path file = directory.resolve("chat-bot-data.yml");
        Files.writeString(file, "players: []\n");
        assertFalse(ChatBotFlowStorage.read(file, FLOWS, NOW, 30).healthy());
        YamlConfiguration yaml = new YamlConfiguration();
        String player = "players." + PLAYER;
        yaml.set(player + ".updated-at", NOW);
        for (int i = 0; i < ChatBotFlowStorage.MAX_VARIABLES + 1; i++) {
            yaml.set(player + ".variables.var" + i, "value");
        }
        Files.writeString(file, yaml.saveToString());
        ChatBotFlowStorage.LoadResult tooMany = ChatBotFlowStorage.read(file, FLOWS, NOW, 30);
        assertFalse(tooMany.healthy());
        assertTrue(tooMany.problem().contains("variables"));
        assertTrue(tooMany.snapshot().variables().isEmpty());
    }

    @Test
    void rejectsInvalidVariableTypesAndFutureTimestamps() throws Exception {
        Path file = directory.resolve("chat-bot-data.yml");
        YamlConfiguration yaml = new YamlConfiguration();
        String player = "players." + PLAYER;
        yaml.set(player + ".updated-at", NOW);
        yaml.set(player + ".variables.topic", true);
        Files.writeString(file, yaml.saveToString());
        assertFalse(ChatBotFlowStorage.read(file, FLOWS, NOW, 30).healthy());
        yaml = new YamlConfiguration();
        yaml.set(player + ".updated-at", NOW + 6L * 60L * 1000L);
        yaml.set(player + ".variables.topic", "value");
        Files.writeString(file, yaml.saveToString());
        assertFalse(ChatBotFlowStorage.read(file, FLOWS, NOW, 30).healthy());
        yaml = new YamlConfiguration();
        yaml.set(player + ".updated-at", NOW);
        yaml.set(player + ".variables.topic", "v".repeat(ChatBotFlowStorage.MAX_VALUE_LENGTH + 1));
        Files.writeString(file, yaml.saveToString());
        assertFalse(ChatBotFlowStorage.read(file, FLOWS, NOW, 30).healthy());
    }

    @Test
    void rejectsOversizedFilesBeforeParsingThem() throws Exception {
        Path file = directory.resolve("chat-bot-data.yml");
        Files.write(file, new byte[(int) ChatBotFlowStorage.MAX_DATA_BYTES + 1]);
        ChatBotFlowStorage.LoadResult loaded = ChatBotFlowStorage.read(file, FLOWS, NOW, 30);
        assertFalse(loaded.healthy());
        assertTrue(loaded.problem().contains("2 MiB"));
        assertEquals(ChatBotFlowStorage.MAX_DATA_BYTES + 1, Files.size(file));
    }

    @Test
    void atomicReplacementKeepsTheLastKnownGoodSnapshotWhenTheTempPathFails() throws Exception {
        Path file = directory.resolve("chat-bot-data.yml");
        Path temporary = file.resolveSibling("chat-bot-data.yml.tmp");
        Files.writeString(file, "last-known-good");
        Files.createDirectory(temporary);
        assertThrows(IOException.class, () -> ChatBotFlowStorage.writeAtomically(file,
                "replacement".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertEquals("last-known-good", Files.readString(file));
        assertFalse(Files.exists(temporary));
    }

    @Test
    void rejectsMoreThanOneThousandPersistentProfiles() throws Exception {
        Path file = directory.resolve("chat-bot-data.yml");
        YamlConfiguration yaml = new YamlConfiguration();
        for (int i = 0; i <= ChatBotFlowStorage.MAX_SESSIONS; i++) {
            UUID id = new UUID(0L, i + 1L);
            String player = "players." + id;
            yaml.set(player + ".updated-at", NOW);
            yaml.set(player + ".variables.topic", "value");
        }
        Files.writeString(file, yaml.saveToString());
        ChatBotFlowStorage.LoadResult loaded = ChatBotFlowStorage.read(file, FLOWS, NOW, 30);
        assertFalse(loaded.healthy());
        assertTrue(loaded.problem().contains("máximo"));
    }
}
