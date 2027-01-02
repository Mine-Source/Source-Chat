package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Confirms that Bukkit/Paper actually wrote a specific player's inventory snapshot.
 *
 * Player.saveData() is void and Paper can swallow storage errors; a unique nonce in the
 * player's own PDC gives the caller a read-after-write signal from the authoritative .dat file.
 */
final class PlayerDataCommitVerifier {
    private static final String PLAYER_PDC_ROOT = "BukkitValues";
    private static final String ITEM_PDC_ROOT = "PublicBukkitValues";
    private static final String ITEM_CUSTOM_DATA = "minecraft:custom_data";

    private final NamespacedKey probeKey;
    private final String probeNbtKey;
    private final String transactionNbtKey;

    record Verification(boolean verified, String reason) {
        static Verification success() { return new Verification(true, ""); }
        static Verification failure(String reason) { return new Verification(false, reason); }
    }

    PlayerDataCommitVerifier(SourceChat plugin) {
        this.probeKey = new NamespacedKey(plugin, "mail-save-probe");
        this.probeNbtKey = probeKey.toString();
        this.transactionNbtKey = new NamespacedKey(plugin, "mail-transaction").toString();
    }

    Verification saveAndVerify(Player player, Map<UUID, Integer> expectedMarkers,
                               Map<Material, Long> expectedMaterialTotals) {
        if (player == null || !player.isOnline()) return Verification.failure("el jugador ya no está conectado");
        String nonce = UUID.randomUUID().toString();
        Path dataFile;
        try {
            dataFile = locatePlayerData(player);
            verifyExistingSnapshotIfPresent(dataFile);
        } catch (IOException | RuntimeException ex) {
            return Verification.failure("no se pudo validar el playerdata anterior: " + safeMessage(ex));
        }

        try {
            player.getPersistentDataContainer().set(probeKey, PersistentDataType.STRING, nonce);
            // Paper's save may return normally even when playerdata saving is disabled or failed.
            player.saveData();
            Map<String, Object> snapshot = PlayerDataNbtReader.read(dataFile);
            Verification result = verifySnapshot(snapshot, nonce, probeNbtKey, transactionNbtKey,
                    expectedMarkers, expectedMaterialTotals);
            if (!result.verified()) return result;
            return Verification.success();
        } catch (IOException | RuntimeException ex) {
            return Verification.failure("no se pudo confirmar el playerdata escrito: " + safeMessage(ex));
        } finally {
            // The probe is internal bookkeeping, not persistent user state. Its last on-disk
            // value is harmless and is replaced by the next verification/save cycle.
            player.getPersistentDataContainer().remove(probeKey);
        }
    }

    private static void verifyExistingSnapshotIfPresent(Path dataFile) throws IOException {
        Path backup = dataFile.resolveSibling(dataFile.getFileName() + "_old");
        if (Files.exists(dataFile)) {
            Map<String, Object> previous = PlayerDataNbtReader.read(dataFile);
            if (!(previous.get("Inventory") instanceof List<?>)) {
                throw new IOException("el playerdata existente no contiene Inventory");
            }
            return;
        }
        if (Files.exists(backup)) {
            Map<String, Object> previous = PlayerDataNbtReader.read(backup);
            if (!(previous.get("Inventory") instanceof List<?>)) {
                throw new IOException("el backup de playerdata no contiene Inventory");
            }
        }
    }

    private static Path locatePlayerData(Player player) throws IOException {
        if (Bukkit.getWorlds().isEmpty()) throw new IOException("no hay un mundo cargado para localizar playerdata");
        String fileName = player.getUniqueId() + ".dat";
        Set<Path> candidates = new LinkedHashSet<>();
        for (World world : Bukkit.getWorlds()) {
            Path candidate = world.getWorldFolder().toPath().toAbsolutePath().normalize()
                    .resolve("playerdata").resolve(fileName);
            Path backup = candidate.resolveSibling(candidate.getFileName() + "_old");
            if (Files.exists(candidate) || Files.exists(backup)) candidates.add(candidate);
        }
        if (candidates.size() > 1) throw new IOException("hay varias ubicaciones de playerdata para el mismo UUID");
        if (candidates.size() == 1) return candidates.iterator().next();
        return Bukkit.getWorlds().get(0).getWorldFolder().toPath().toAbsolutePath().normalize()
                .resolve("playerdata").resolve(fileName);
    }

    static Verification verifySnapshot(Map<String, Object> root, String expectedNonce,
                                       String playerProbeKey, String transactionMarkerKey,
                                       Map<UUID, Integer> expectedMarkers,
                                       Map<Material, Long> expectedMaterialTotals) {
        if (root == null) return Verification.failure("playerdata no contiene una raíz NBT");
        Map<String, Object> playerPdc = PlayerDataNbtReader.compound(root.get(PLAYER_PDC_ROOT));
        Object actualNonce = playerPdc.get(playerProbeKey);
        if (!expectedNonce.equals(actualNonce)) {
            return Verification.failure("Paper no confirmó el nonce de guardado en playerdata");
        }

        Object rawInventory = root.get("Inventory");
        if (!(rawInventory instanceof List<?> inventory)) {
            return Verification.failure("playerdata no contiene una lista Inventory válida");
        }

        Map<UUID, List<Integer>> foundMarkers = new HashMap<>();
        Map<String, Long> foundMaterialTotals = new HashMap<>();
        for (Object rawItem : inventory) {
            if (!(rawItem instanceof Map<?, ?> rawMap)) {
                return Verification.failure("playerdata contiene una entrada de inventario inválida");
            }
            Map<String, Object> item = PlayerDataNbtReader.compound(rawMap);
            Object rawId = item.get("id");
            Object rawCount = item.containsKey("count") ? item.get("count") : item.get("Count");
            if (!(rawId instanceof String materialId) || !(rawCount instanceof Number amountValue)) {
                return Verification.failure("playerdata contiene un objeto sin id o count válido");
            }
            long amount = amountValue.longValue();
            if (amount < 1L || amount > 127L) {
                return Verification.failure("playerdata contiene una cantidad de objeto inválida");
            }
            foundMaterialTotals.merge(materialId, amount, Long::sum);

            Object rawMarker = itemMarker(item, transactionMarkerKey);
            if (rawMarker != null) {
                if (!(rawMarker instanceof String markerText)) {
                    return Verification.failure("playerdata contiene un marcador SourceMail con tipo inválido");
                }
                try {
                    UUID markerId = UUID.fromString(markerText);
                    foundMarkers.computeIfAbsent(markerId, ignored -> new ArrayList<>()).add((int) amount);
                } catch (IllegalArgumentException ex) {
                    return Verification.failure("playerdata contiene un marcador SourceMail inválido");
                }
            }
        }

        for (Map.Entry<UUID, Integer> expectation : expectedMarkers.entrySet()) {
            List<Integer> stacks = foundMarkers.getOrDefault(expectation.getKey(), List.of());
            int wanted = expectation.getValue();
            if (wanted == 0) {
                if (!stacks.isEmpty()) return Verification.failure("el marcador de transacción aún existe en playerdata");
            } else if (stacks.size() != 1 || stacks.get(0) != wanted) {
                return Verification.failure("el objeto marcado no aparece exactamente una vez con la cantidad esperada");
            }
        }

        for (Map.Entry<Material, Long> expectation : expectedMaterialTotals.entrySet()) {
            String materialId = expectation.getKey().getKey().toString();
            long actual = foundMaterialTotals.getOrDefault(materialId, 0L);
            if (actual != expectation.getValue()) {
                return Verification.failure("la cantidad total del objeto no coincide con el inventario esperado");
            }
        }
        return Verification.success();
    }

    private static Object itemMarker(Map<String, Object> item, String markerKey) {
        Map<String, Object> components = PlayerDataNbtReader.compound(item.get("components"));
        Map<String, Object> customData = PlayerDataNbtReader.compound(components.get(ITEM_CUSTOM_DATA));
        Map<String, Object> pdc = PlayerDataNbtReader.compound(customData.get(ITEM_PDC_ROOT));
        Object marker = pdc.get(markerKey);
        if (marker != null) return marker;

        // Read legacy item NBT as well, so old playerdata can still be diagnosed safely.
        Map<String, Object> legacyTag = PlayerDataNbtReader.compound(item.get("tag"));
        Map<String, Object> legacyPdc = PlayerDataNbtReader.compound(legacyTag.get(ITEM_PDC_ROOT));
        return legacyPdc.get(markerKey);
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) return error.getClass().getSimpleName();
        return message.length() > 240 ? message.substring(0, 240) : message;
    }
}
