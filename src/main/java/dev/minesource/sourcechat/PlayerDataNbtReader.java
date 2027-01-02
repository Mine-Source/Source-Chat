package dev.minesource.sourcechat;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Bounded, read-only reader for the gzip-compressed NBT used by Paper playerdata.
 *
 * This deliberately implements only NBT decoding. It never writes or repairs player files.
 */
final class PlayerDataNbtReader {
    private static final long MAX_COMPRESSED_BYTES = 32L * 1024L * 1024L;
    private static final long MAX_DECOMPRESSED_BYTES = 64L * 1024L * 1024L;
    private static final int MAX_DEPTH = 64;
    private static final int MAX_NODES = 1_000_000;
    private static final int MAX_COLLECTION_LENGTH = 1_000_000;
    private static final int MAX_ARRAY_LENGTH = 16 * 1024 * 1024;

    private PlayerDataNbtReader() { }

    static Map<String, Object> read(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("playerdata no es un archivo regular");
        }
        long size = Files.size(file);
        if (size <= 0L || size > MAX_COMPRESSED_BYTES) {
            throw new IOException("tamaño de playerdata vacío o fuera del límite");
        }

        try (InputStream raw = Files.newInputStream(file);
             GZIPInputStream gzip = new GZIPInputStream(raw);
             DataInputStream input = new DataInputStream(
                     new BufferedInputStream(new LimitedInputStream(gzip, MAX_DECOMPRESSED_BYTES)))) {
            int type = input.readUnsignedByte();
            if (type != 10) throw new IOException("la raíz NBT de playerdata no es TAG_Compound");
            input.readUTF(); // root name; the name is not semantically relevant
            Object root = payload(input, type, 0, new Budget());
            if (!(root instanceof Map<?, ?> compound)) throw new IOException("raíz NBT no válida");
            if (input.read() != -1) throw new IOException("datos adicionales después de la raíz NBT");
            return stringMap(compound);
        } catch (OutOfMemoryError error) {
            throw new IOException("playerdata excede los recursos seguros de lectura", error);
        } catch (java.util.zip.ZipException ex) {
            throw new IOException("playerdata no contiene un NBT gzip válido", ex);
        }
    }

    private static Object payload(DataInputStream input, int type, int depth, Budget budget) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("profundidad NBT excedida");
        if (++budget.nodes > MAX_NODES) throw new IOException("demasiados nodos NBT");
        return switch (type) {
            case 1 -> input.readByte();
            case 2 -> input.readShort();
            case 3 -> input.readInt();
            case 4 -> input.readLong();
            case 5 -> input.readFloat();
            case 6 -> input.readDouble();
            case 7 -> readByteArray(input);
            case 8 -> input.readUTF();
            case 9 -> readList(input, depth, budget);
            case 10 -> readCompound(input, depth, budget);
            case 11 -> readIntArray(input);
            case 12 -> readLongArray(input);
            default -> throw new IOException("tipo NBT desconocido: " + type);
        };
    }

    private static List<Object> readList(DataInputStream input, int depth, Budget budget) throws IOException {
        int childType = input.readUnsignedByte();
        int length = input.readInt();
        checkLength(length);
        if (childType < 0 || childType > 12 || childType == 0 && length != 0) {
            throw new IOException("lista NBT con tipo o longitud inválidos");
        }
        List<Object> result = new ArrayList<>(length);
        for (int i = 0; i < length; i++) result.add(payload(input, childType, depth + 1, budget));
        return Collections.unmodifiableList(result);
    }

    private static Map<String, Object> readCompound(DataInputStream input, int depth, Budget budget) throws IOException {
        Map<String, Object> result = new LinkedHashMap<>();
        while (true) {
            int childType = input.readUnsignedByte();
            if (childType == 0) break;
            if (childType < 1 || childType > 12) throw new IOException("tipo NBT de compound inválido");
            String name = input.readUTF();
            if (result.containsKey(name)) throw new IOException("clave NBT duplicada");
            result.put(name, payload(input, childType, depth + 1, budget));
            if (result.size() > MAX_NODES) throw new IOException("compound NBT excesivamente grande");
        }
        return Collections.unmodifiableMap(result);
    }

    private static byte[] readByteArray(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > MAX_ARRAY_LENGTH) throw new IOException("byte array NBT fuera del límite");
        byte[] value = new byte[length];
        input.readFully(value);
        return value;
    }

    private static int[] readIntArray(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > MAX_ARRAY_LENGTH / Integer.BYTES) throw new IOException("int array NBT fuera del límite");
        int[] value = new int[length];
        for (int i = 0; i < length; i++) value[i] = input.readInt();
        return value;
    }

    private static long[] readLongArray(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > MAX_ARRAY_LENGTH / Long.BYTES) throw new IOException("long array NBT fuera del límite");
        long[] value = new long[length];
        for (int i = 0; i < length; i++) value[i] = input.readLong();
        return value;
    }

    private static void checkLength(int length) throws IOException {
        if (length < 0 || length > MAX_COLLECTION_LENGTH) throw new IOException("colección NBT fuera del límite");
    }

    private static Map<String, Object> stringMap(Map<?, ?> source) throws IOException {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (!(entry.getKey() instanceof String key)) throw new IOException("clave NBT no textual");
            result.put(key, entry.getValue());
        }
        return Collections.unmodifiableMap(result);
    }

    static Map<String, Object> compound(Object value) {
        if (!(value instanceof Map<?, ?> map)) return Map.of();
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() instanceof String key) result.put(key, entry.getValue());
        }
        return result;
    }

    private static final class Budget {
        private int nodes;
    }

    private static final class LimitedInputStream extends FilterInputStream {
        private final long limit;
        private long read;

        private LimitedInputStream(InputStream input, long limit) {
            super(input);
            this.limit = limit;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) increment(1);
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int count = super.read(buffer, offset, length);
            if (count > 0) increment(count);
            return count;
        }

        private void increment(int amount) throws IOException {
            read += amount;
            if (read > limit) throw new IOException("NBT playerdata descomprimido supera 64 MiB");
        }
    }
}
