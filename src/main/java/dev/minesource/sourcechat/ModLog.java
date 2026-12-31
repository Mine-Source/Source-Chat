package dev.minesource.sourcechat;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** Registro de acciones de moderación: memoria (consultable en el juego) + archivo logs/actions.log. */
final class ModLog {

    record Entry(long time, String actor, String action, String target, String detail) {
    }

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SourceChat plugin;
    private final ArrayDeque<Entry> ring = new ArrayDeque<>();
    private final File file;
    private final BlockingQueue<String> queue = new ArrayBlockingQueue<>(2048);
    private final AtomicLong dropped = new AtomicLong();
    private volatile boolean running = true;
    private final Thread writer;
    private volatile int memoryLimit;
    private volatile boolean logToFile;
    private volatile long maxFileBytes;

    ModLog(SourceChat plugin) {
        this.plugin = plugin;
        File dir = new File(plugin.getDataFolder(), "logs");
        if (!dir.exists() && !dir.mkdirs()) plugin.getLogger().warning("No se pudo crear la carpeta logs/");
        this.file = new File(dir, "actions.log");
        reload();
        writer = new Thread(this::writeLoop, "SourceChat-moderation-log");
        writer.setDaemon(true);
        writer.start();
    }

    static int boundedMemory(int configured) {
        return Math.max(50, Math.min(5000, configured));
    }

    void reload() {
        memoryLimit = boundedMemory(plugin.getConfig().getInt("moderation.log-memory", 300));
        logToFile = plugin.getConfig().getBoolean("moderation.log-to-file", true);
        maxFileBytes = Math.max(1L, Math.min(2048L, plugin.getConfig().getLong("logs.max-file-mb", 20L))) * 1024L * 1024L;
    }

    /** Registra una acción. Seguro desde cualquier hilo. */
    void record(String actor, String action, String target, String detail) {
        Entry e = new Entry(System.currentTimeMillis(), clean(actor), clean(action), clean(target), clean(detail));
        synchronized (ring) {
            ring.addLast(e);
            while (ring.size() > memoryLimit) ring.removeFirst();
        }
        if (plugin.discord() != null && java.util.Set.of("channel-mute", "channel-unmute", "delete-message", "lockchat-on", "lockchat-off",
                "clearchat").contains(e.action())) {
            plugin.discord().alert("Moderación · " + e.action(), "**" + Discord.escape(e.actor()) + "** → " + Discord.escape(e.target()) + " " + Discord.escape(e.detail()));
        }
        if (!logToFile) return;
        final String line = FMT.format(LocalDateTime.now()) + " | " + e.actor() + " | " + e.action() + " | " + e.target()
                + " | " + e.detail();
        if (!running || !plugin.isEnabled()) {
            write(line);
        } else if (!queue.offer(line)) {
            dropped.incrementAndGet();
        }
    }

    private void writeLoop() {
        while (running || !queue.isEmpty()) {
            try {
                String line = queue.poll(250, TimeUnit.MILLISECONDS);
                if (line != null) write(line);
            } catch (InterruptedException ignored) {
                // stop() despierta al escritor; se vacía la cola antes de salir.
            }
        }
        long lost = dropped.getAndSet(0L);
        if (lost > 0L) plugin.getLogger().warning("ModLog: se descartaron " + lost + " acciones porque la cola alcanzó su capacidad.");
    }

    void stop() {
        running = false;
        writer.interrupt();
        try {
            writer.join(2000L);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        if (writer.isAlive()) {
            plugin.getLogger().warning("ModLog: el escritor sigue vaciando la cola en segundo plano.");
        }
    }

    private synchronized void write(String line) {
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new IOException("no se pudo crear logs/");
            }
            if (file.isFile() && file.length() > maxFileBytes) {
                File rotated = new File(parent, "actions.old.log");
                try {
                    Files.move(file.toPath(), rotated.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                    Files.move(file.toPath(), rotated.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
            Files.writeString(file.toPath(), line + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | SecurityException ex) {
            plugin.getLogger().warning("No se pudo escribir logs/actions.log: " + ex.getMessage());
        }
    }

    /** Últimas n acciones (más recientes al final), opcionalmente filtradas por jugador (actor u objetivo). */
    List<Entry> last(int n, String player) {
        List<Entry> out = new ArrayList<>();
        synchronized (ring) {
            for (Entry e : ring) {
                if (player == null || e.actor().equalsIgnoreCase(player) || e.target().equalsIgnoreCase(player)) out.add(e);
            }
        }
        int from = Math.max(0, out.size() - Math.max(1, n));
        return new ArrayList<>(out.subList(from, out.size()));
    }

    static String time(long ms) {
        return FMT.format(LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ms), java.time.ZoneId.systemDefault()));
    }

    private static String clean(String s) {
        if (s == null) return "";
        String bounded = s.length() > 800 ? s.substring(0, 800) : s;
        String t = bounded.replaceAll("[\\p{Cc}\\u202A-\\u202E\\u2066-\\u2069]", " ").replace('|', '/');
        return t.length() > 200 ? t.substring(0, 200) : t;
    }
}
