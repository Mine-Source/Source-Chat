package dev.minesource.sourcechat;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Server-independent, bounded persistence boundary for conversational-flow state. */
final class ChatBotFlowStorage {
    static final int MAX_SESSIONS = 1_000;
    static final int MAX_VARIABLES = 12;
    static final int MAX_VALUE_LENGTH = 256;
    static final long MAX_DATA_BYTES = 2L * 1024L * 1024L;

    record StoredSession(String flow, String step, Map<String, String> variables, long updatedAt) {
        StoredSession { variables = Map.copyOf(variables); }
    }

    record StoredVariables(Map<String, String> values, long updatedAt) {
        StoredVariables { values = Map.copyOf(values); }
    }

    record Snapshot(Map<UUID, StoredSession> sessions, Map<UUID, StoredVariables> variables) {
        Snapshot {
            sessions = Map.copyOf(sessions);
            variables = Map.copyOf(variables);
        }
        static Snapshot empty() { return new Snapshot(Map.of(), Map.of()); }
    }

    record LoadResult(boolean healthy, Snapshot snapshot, String problem) {
        static LoadResult success(Snapshot snapshot) { return new LoadResult(true, snapshot, ""); }
        static LoadResult failure(String problem) { return new LoadResult(false, Snapshot.empty(), problem); }
    }

    private ChatBotFlowStorage() { }

    static LoadResult read(Path file, Map<String, Set<String>> persistentFlowSteps,
                           long nowMillis, int maxAgeDays) {
        try {
            if (!Files.exists(file)) return LoadResult.success(Snapshot.empty());
            if (!Files.isRegularFile(file)) {
                return LoadResult.failure("ChatBots: chat-bot-data.yml no es un archivo regular; se conserva y se desactiva su escritura.");
            }
            if (Files.size(file) > MAX_DATA_BYTES) {
                return LoadResult.failure("ChatBots: chat-bot-data.yml supera 2 MiB; se conserva y se desactiva su escritura.");
            }

            YamlConfiguration yaml = new YamlConfiguration();
            try {
                yaml.load(file.toFile());
            } catch (IOException | InvalidConfigurationException ex) {
                return LoadResult.failure("ChatBots: chat-bot-data.yml está dañado; se conserva sin sobrescribir: " + ex.getMessage());
            }

            Object rawPlayers = yaml.get("players");
            Object rawSessions = yaml.get("sessions");
            if ((rawPlayers != null && yaml.getConfigurationSection("players") == null)
                    || (rawSessions != null && yaml.getConfigurationSection("sessions") == null)) {
                return LoadResult.failure("ChatBots: chat-bot-data.yml contiene raíces inválidas; se conserva sin sobrescribir.");
            }
            if (yaml.getKeys(false).isEmpty()) return LoadResult.success(Snapshot.empty());
            if (rawPlayers == null && rawSessions == null) {
                return LoadResult.failure("ChatBots: chat-bot-data.yml no contiene las secciones players/sessions; se conserva sin sobrescribir.");
            }

            long cutoff = nowMillis - TimeUnit.DAYS.toMillis(Math.max(1, Math.min(365, maxAgeDays)));
            Map<UUID, StoredVariables> loadedVariables = new HashMap<>();
            Map<UUID, StoredSession> loadedSessions = new HashMap<>();

            ConfigurationSection playerRoot = yaml.getConfigurationSection("players");
            if (playerRoot != null) {
                if (playerRoot.getKeys(false).size() > MAX_SESSIONS) {
                    return LoadResult.failure("ChatBots: chat-bot-data.yml supera el máximo de perfiles persistentes; se conserva sin truncar.");
                }
                for (String rawId : playerRoot.getKeys(false)) {
                    UUID uuid;
                    try {
                        uuid = UUID.fromString(rawId);
                    } catch (IllegalArgumentException ex) {
                        return LoadResult.failure("ChatBots: chat-bot-data.yml contiene un UUID inválido en players; se conserva sin sobrescribir.");
                    }
                    ConfigurationSection player = playerRoot.getConfigurationSection(rawId);
                    if (player == null || !hasValidTimestamp(player, nowMillis)) {
                        return LoadResult.failure("ChatBots: chat-bot-data.yml contiene un perfil persistente inválido; se conserva sin sobrescribir.");
                    }
                    long updated = player.getLong("updated-at");
                    Map<String, String> values = readVariablesStrict(player.getConfigurationSection("variables"));
                    if (values == null) {
                        return LoadResult.failure("ChatBots: chat-bot-data.yml contiene variables persistentes inválidas; se conserva sin sobrescribir.");
                    }
                    if (updated >= cutoff && !values.isEmpty()) loadedVariables.put(uuid, new StoredVariables(values, updated));
                }
            }

            ConfigurationSection sessionRoot = yaml.getConfigurationSection("sessions");
            if (sessionRoot != null) {
                if (sessionRoot.getKeys(false).size() > MAX_SESSIONS) {
                    return LoadResult.failure("ChatBots: chat-bot-data.yml supera el máximo de sesiones persistentes; se conserva sin truncar.");
                }
                for (String rawId : sessionRoot.getKeys(false)) {
                    UUID uuid;
                    try {
                        uuid = UUID.fromString(rawId);
                    } catch (IllegalArgumentException ex) {
                        return LoadResult.failure("ChatBots: chat-bot-data.yml contiene un UUID inválido en sessions; se conserva sin sobrescribir.");
                    }
                    ConfigurationSection session = sessionRoot.getConfigurationSection(rawId);
                    if (session == null || !hasValidTimestamp(session, nowMillis)) {
                        return LoadResult.failure("ChatBots: chat-bot-data.yml contiene una sesión persistente inválida; se conserva sin sobrescribir.");
                    }
                    String flowId = bounded(session.getString("flow", ""), 64).toLowerCase(java.util.Locale.ROOT);
                    String stepId = bounded(session.getString("step", ""), 48).toLowerCase(java.util.Locale.ROOT);
                    long updated = session.getLong("updated-at");
                    Map<String, String> variables = readVariablesStrict(session.getConfigurationSection("variables"));
                    if (variables == null || flowId.isBlank() || stepId.isBlank()) {
                        return LoadResult.failure("ChatBots: chat-bot-data.yml contiene campos de sesión o variables inválidos; se conserva sin sobrescribir.");
                    }
                    if (updated < cutoff) continue;
                    Set<String> validSteps = persistentFlowSteps.get(flowId);
                    // A removed or intentionally disabled flow is stale, not a corrupt snapshot.
                    if (validSteps == null || !validSteps.contains(stepId)) continue;
                    loadedSessions.put(uuid, new StoredSession(flowId, stepId, variables, updated));
                    if (!variables.isEmpty()) loadedVariables.putIfAbsent(uuid, new StoredVariables(variables, updated));
                }
            }
            return LoadResult.success(new Snapshot(loadedSessions, loadedVariables));
        } catch (IOException | RuntimeException ex) {
            return LoadResult.failure("ChatBots: no se pudo leer chat-bot-data.yml; se conserva sin sobrescribir: " + ex.getMessage());
        }
    }

    private static boolean hasValidTimestamp(ConfigurationSection section, long nowMillis) {
        Object raw = section.get("updated-at");
        if (!(raw instanceof Number) && !(raw instanceof String)) return false;
        try {
            long updated = Long.parseLong(String.valueOf(raw));
            return updated >= 0L && updated <= nowMillis + TimeUnit.MINUTES.toMillis(5);
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static Map<String, String> readVariablesStrict(ConfigurationSection section) {
        if (section == null || section.getKeys(false).size() > MAX_VARIABLES) return null;
        Map<String, String> values = new HashMap<>();
        for (String key : section.getKeys(false)) {
            String safe = safeKey(key);
            Object raw = section.get(key);
            if (!key.equals(safe) || !(raw instanceof String value) || value.length() > MAX_VALUE_LENGTH
                    || values.putIfAbsent(safe, value) != null) return null;
        }
        return Map.copyOf(values);
    }

    private static String safeKey(String key) {
        if (key == null) return "";
        String normalized = key.trim().toLowerCase(java.util.Locale.ROOT);
        return normalized.matches("[a-z0-9_]{1,24}") ? normalized : "";
    }

    private static String bounded(String value, int max) {
        if (value == null) return "";
        String result = value.trim();
        return result.length() > max ? result.substring(0, max) : result;
    }

    static void write(Path file, Map<UUID, StoredSession> sessions,
                      Map<UUID, StoredVariables> variables) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, StoredVariables> entry : variables.entrySet()) {
            String path = "players." + entry.getKey();
            yaml.set(path + ".updated-at", entry.getValue().updatedAt());
            yaml.createSection(path + ".variables", entry.getValue().values());
        }
        for (Map.Entry<UUID, StoredSession> entry : sessions.entrySet()) {
            StoredSession session = entry.getValue();
            String path = "sessions." + entry.getKey();
            yaml.set(path + ".flow", session.flow());
            yaml.set(path + ".step", session.step());
            yaml.set(path + ".updated-at", session.updatedAt());
            yaml.createSection(path + ".variables", session.variables());
        }
        byte[] bytes = yaml.saveToString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (bytes.length > MAX_DATA_BYTES) throw new IOException("El archivo de sesiones superaría 2 MiB.");
        writeAtomically(file, bytes);
    }

    static void writeAtomically(Path file, byte[] bytes) throws IOException {
        Path destination = file.toAbsolutePath().normalize();
        Path parent = destination.getParent();
        if (parent == null) throw new IOException("No se pudo resolver la carpeta de datos.");
        Path temporary = destination.resolveSibling(destination.getFileName() + ".tmp");
        try {
            Files.createDirectories(parent);
            try (FileChannel channel = FileChannel.open(temporary,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            try {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                throw new IOException("El sistema de archivos no admite reemplazo atómico de las sesiones.", ex);
            }
            try (FileChannel directory = FileChannel.open(parent, StandardOpenOption.READ)) {
                directory.force(true);
            } catch (IOException | UnsupportedOperationException ignored) {
                // Directory fsync is not portable; the file itself was forced before replacement.
            }
        } catch (IOException | RuntimeException ex) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException ignored) {
                // Preserve the original failure and leave evidence if cleanup cannot complete.
            }
            if (ex instanceof IOException io) throw io;
            throw new IOException("No se pudo escribir el snapshot de conversaciones.", ex);
        }
    }
}
