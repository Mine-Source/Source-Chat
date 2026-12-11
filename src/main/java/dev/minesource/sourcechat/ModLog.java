package dev.minesource.sourcechat;

import org.bukkit.Bukkit;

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

/** Registro de acciones de moderación: memoria (consultable en el juego) + archivo logs/actions.log. */
final class ModLog {

    record Entry(long time, String actor, String action, String target, String detail) {
    }

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SourceChat plugin;
    private final ArrayDeque<Entry> ring = new ArrayDeque<>();
    private final File file;

    ModLog(SourceChat plugin) {
        this.plugin = plugin;
        File dir = new File(plugin.getDataFolder(), "logs");
        if (!dir.exists() && !dir.mkdirs()) plugin.getLogger().warning("No se pudo crear la carpeta logs/");
        this.file = new File(dir, "actions.log");
    }

    static int boundedMemory(int configured) {
        return Math.max(50, Math.min(5000, configured));
    }

    /** Registra una acción. Seguro desde cualquier hilo. */
    void record(String actor, String action, String target, String detail) {
        Entry e = new Entry(System.currentTimeMillis(), clean(actor), clean(action), clean(target), clean(detail));
        synchronized (ring) {
            ring.addLast(e);
            int max = boundedMemory(plugin.getConfig().getInt("moderation.log-memory", 300));
            while (ring.size() > max) ring.removeFirst();
        }
        if (plugin.discord() != null && java.util.Set.of("channel-mute", "channel-unmute", "delete-message", "lockchat-on", "lockchat-off",
                "clearchat").contains(e.action())) {
            plugin.discord().alert("Moderación · " + e.action(), "**" + Discord.escape(e.actor()) + "** → " + Discord.escape(e.target()) + " " + Discord.escape(e.detail()));
        }
        if (!plugin.getConfig().getBoolean("moderation.log-to-file", true)) return;
        final String line = FMT.format(LocalDateTime.now()) + " | " + e.actor() + " | " + e.action() + " | " + e.target()
                + " | " + e.detail() + System.lineSeparator();
        if (!plugin.isEnabled()) {
            write(line);
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> write(line));
    }

    private synchronized void write(String line) {
        try {
            Files.writeString(file.toPath(), line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ex) {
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
        String t = s.replace('\n', ' ').replace('\r', ' ').replace('|', '/');
        return t.length() > 200 ? t.substring(0, 200) : t;
    }
}
