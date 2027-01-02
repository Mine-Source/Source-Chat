package dev.minesource.sourcechat;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class PlayerDataNbtReaderTest {
    @TempDir
    Path directory;

    private static final String PROBE_KEY = "sourcechat:mail-save-probe";
    private static final String ITEM_MARKER_KEY = "sourcechat:mail-transaction";
    private static final String NONCE = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final UUID TRANSACTION = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

    @Test
    void readsCompressedPaperStylePlayerDataAndItemPersistentData() throws Exception {
        Path file = directory.resolve("player.dat");
        Files.write(file, fixture(NONCE, TRANSACTION.toString(), 3, 4));

        Map<String, Object> root = PlayerDataNbtReader.read(file);

        assertEquals(NONCE, PlayerDataNbtReader.compound(root.get("BukkitValues")).get(PROBE_KEY));
        var inventory = (List<?>) root.get("Inventory");
        assertEquals(2, inventory.size());
        var item = PlayerDataNbtReader.compound(inventory.get(0));
        var components = PlayerDataNbtReader.compound(item.get("components"));
        var customData = PlayerDataNbtReader.compound(components.get("minecraft:custom_data"));
        var pdc = PlayerDataNbtReader.compound(customData.get("PublicBukkitValues"));
        assertEquals(TRANSACTION.toString(), pdc.get(ITEM_MARKER_KEY));
    }

    @Test
    void rejectsCorruptAndNonGzipPlayerdataWithoutWritingToIt() throws Exception {
        Path file = directory.resolve("player.dat");
        byte[] corrupt = "not-an-nbt-file".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Files.write(file, corrupt);

        assertThrows(IOException.class, () -> PlayerDataNbtReader.read(file));
        assertArrayEquals(corrupt, Files.readAllBytes(file));
    }

    @Test
    void rejectsOversizedCompressedPlayerdata() throws Exception {
        Path file = directory.resolve("player.dat");
        Files.write(file, new byte[32 * 1024 * 1024 + 1]);
        assertThrows(IOException.class, () -> PlayerDataNbtReader.read(file));
    }

    @Test
    void verifiesFreshSaveNonceMarkerAndExactMaterialCount() throws Exception {
        Map<String, Object> root = PlayerDataNbtReader.read(writeFixture("player.dat",
                NONCE, TRANSACTION.toString(), 3, 4));
        var result = PlayerDataCommitVerifier.verifySnapshot(root, NONCE, PROBE_KEY, ITEM_MARKER_KEY,
                Map.of(TRANSACTION, 3), Map.of(Material.DIAMOND, 4L));
        assertTrue(result.verified(), result.reason());
    }

    @Test
    void rejectsStaleSaveNonceEvenWhenPreviousInventoryLooksCorrect() throws Exception {
        Map<String, Object> root = PlayerDataNbtReader.read(writeFixture("player.dat",
                NONCE, TRANSACTION.toString(), 3, 4));
        var result = PlayerDataCommitVerifier.verifySnapshot(root, "cccccccc-cccc-cccc-cccc-cccccccccccc",
                PROBE_KEY, ITEM_MARKER_KEY, Map.of(TRANSACTION, 3), Map.of(Material.DIAMOND, 4L));
        assertFalse(result.verified());
        assertTrue(result.reason().contains("nonce"));
    }

    @Test
    void rejectsMissingDuplicateOrWrongAmountTransactionMarkers() throws Exception {
        Map<String, Object> missing = PlayerDataNbtReader.read(writeFixture("missing.dat", NONCE, null, 0, 4));
        assertFalse(PlayerDataCommitVerifier.verifySnapshot(missing, NONCE, PROBE_KEY, ITEM_MARKER_KEY,
                Map.of(TRANSACTION, 3), Map.of(Material.DIAMOND, 4L)).verified());

        Map<String, Object> wrongAmount = PlayerDataNbtReader.read(writeFixture("wrong.dat",
                NONCE, TRANSACTION.toString(), 2, 4));
        assertFalse(PlayerDataCommitVerifier.verifySnapshot(wrongAmount, NONCE, PROBE_KEY, ITEM_MARKER_KEY,
                Map.of(TRANSACTION, 3), Map.of(Material.DIAMOND, 4L)).verified());

        Map<String, Object> duplicate = PlayerDataNbtReader.read(writeFixture("duplicate.dat",
                NONCE, TRANSACTION.toString(), 3, 4, true));
        assertFalse(PlayerDataCommitVerifier.verifySnapshot(duplicate, NONCE, PROBE_KEY, ITEM_MARKER_KEY,
                Map.of(TRANSACTION, 3), Map.of(Material.DIAMOND, 4L)).verified());
    }

    @Test
    void verifiesTheMarkerWasRemovedOnlyWhenTheExpectedMaterialTotalRemains() throws Exception {
        Map<String, Object> root = PlayerDataNbtReader.read(writeFixture("player.dat", NONCE, null, 0, 7));
        var success = PlayerDataCommitVerifier.verifySnapshot(root, NONCE, PROBE_KEY, ITEM_MARKER_KEY,
                Map.of(TRANSACTION, 0), Map.of(Material.DIAMOND, 7L));
        assertTrue(success.verified(), success.reason());

        var loss = PlayerDataCommitVerifier.verifySnapshot(root, NONCE, PROBE_KEY, ITEM_MARKER_KEY,
                Map.of(TRANSACTION, 0), Map.of(Material.DIAMOND, 8L));
        assertFalse(loss.verified());
        assertTrue(loss.reason().contains("cantidad total"));
    }

    @Test
    void rejectsInvalidInventoryAndMalformedMarkerData() throws Exception {
        Map<String, Object> root = PlayerDataNbtReader.read(writeFixture("player.dat",
                NONCE, "not-a-uuid", 1, 1));
        var result = PlayerDataCommitVerifier.verifySnapshot(root, NONCE, PROBE_KEY, ITEM_MARKER_KEY,
                Map.of(TRANSACTION, 0), Map.of());
        assertFalse(result.verified());
        assertTrue(result.reason().contains("marcador"));
    }

    private Path writeFixture(String name, String nonce, String marker, int markerCount, int diamondTotal) throws Exception {
        Path file = directory.resolve(name);
        Files.write(file, fixture(nonce, marker, markerCount, diamondTotal));
        return file;
    }

    private Path writeFixture(String name, String nonce, String marker, int markerCount,
                              int diamondTotal, boolean duplicate) throws Exception {
        Path file = directory.resolve(name);
        Files.write(file, fixture(nonce, marker, markerCount, diamondTotal, duplicate));
        return file;
    }

    private static byte[] fixture(String nonce, String marker, int markerCount, int diamondTotal) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes))) {
            out.writeByte(10); out.writeUTF("");
            writeCompoundStart(out, "BukkitValues");
            if (nonce != null) writeString(out, PROBE_KEY, nonce);
            out.writeByte(0);

            out.writeByte(9); out.writeUTF("Inventory");
            out.writeByte(10);
            int unmarked = Math.max(0, diamondTotal - markerCount);
            int entries = (marker != null && markerCount > 0 ? 1 : 0) + (unmarked > 0 ? 1 : 0);
            out.writeInt(entries);
            if (marker != null && markerCount > 0) writeItem(out, marker, markerCount);
            if (unmarked > 0) writeItem(out, null, unmarked);
            out.writeByte(0);
        }
        return bytes.toByteArray();
    }

    private static byte[] fixture(String nonce, String marker, int markerCount, int diamondTotal, boolean duplicate) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes))) {
            out.writeByte(10); out.writeUTF("");
            writeCompoundStart(out, "BukkitValues");
            writeString(out, PROBE_KEY, nonce);
            out.writeByte(0);
            out.writeByte(9); out.writeUTF("Inventory");
            out.writeByte(10); out.writeInt(duplicate ? 2 : 1);
            writeItem(out, marker, markerCount);
            if (duplicate) writeItem(out, marker, 1);
            out.writeByte(0);
        }
        return bytes.toByteArray();
    }

    private static void writeItem(DataOutputStream out, String marker, int count) throws IOException {
        writeString(out, "id", "minecraft:diamond");
        writeInt(out, "count", count);
        writeCompoundStart(out, "components");
        writeCompoundStart(out, "minecraft:custom_data");
        writeCompoundStart(out, "PublicBukkitValues");
        if (marker != null) writeString(out, ITEM_MARKER_KEY, marker);
        out.writeByte(0); // PublicBukkitValues
        out.writeByte(0); // minecraft:custom_data
        out.writeByte(0); // components
        out.writeByte(0); // item
    }

    private static void writeCompoundStart(DataOutputStream out, String name) throws IOException {
        out.writeByte(10);
        out.writeUTF(name);
    }

    private static void writeString(DataOutputStream out, String name, String value) throws IOException {
        out.writeByte(8);
        out.writeUTF(name);
        out.writeUTF(value);
    }

    private static void writeInt(DataOutputStream out, String name, int value) throws IOException {
        out.writeByte(3);
        out.writeUTF(name);
        out.writeInt(value);
    }
}
