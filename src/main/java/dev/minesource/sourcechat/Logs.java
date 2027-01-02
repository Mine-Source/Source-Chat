package dev.minesource.sourcechat;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;

/**
 * Registros en archivo: chat, comandos y carteles (logs/chat-AAAA-MM-DD.log, commands-..., signs-...).
 * Un solo hilo escribe en disco (el servidor nunca espera), la cola tiene tope y los archivos viejos se borran solos.
 * Los registros de publicidad e insultos los escribe el módulo de filtros (logs/filters.log) y las acciones de staff
 * están en logs/actions.log.
 */
final class Logs implements Listener {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Set<String> KINDS = Set.of("chat", "commands", "signs");
    // Never persist commands that commonly carry credentials, recovery tokens, private messages or mail bodies.
    // Namespaced aliases are normalized by isExcludedCommand() before this set is checked.
    private static final Set<String> SENSITIVE_COMMANDS = Set.of(
            "login", "l", "log", "logout", "register", "reg", "unregister",
            "auth", "authme", "nlogin", "loginsecurity", "librelogin", "xauth", "advancedlogin", "fastlogin", "loginplugin",
            "password", "changepassword", "changepass", "changepw", "setpassword", "setpw", "resetpassword", "resetpw", "passwd", "pass", "pw",
            "premium", "cracked", "2fa", "totp", "otp", "pin", "captcha", "verify", "verification", "recovery", "recover",
            "email", "changeemail", "setemail", "verifyemail", "emailverify", "msg", "m", "w", "tell", "whisper", "reply", "r", "conv", "mail", "correo", "mailbox",
            "helpop", "staffchat", "sc", "chatspy", "spy");

    private record Line(String kind, String date, String text) {
    }

    private final SourceChat plugin;
    private final File dir;
    private final BlockingQueue<Line> queue = new ArrayBlockingQueue<>(5000);
    private final AtomicLong dropped = new AtomicLong();
    private final Object writerLock = new Object();
    private volatile Thread writer;
    private BukkitTask cleaner;
    private volatile boolean running;

    private volatile boolean chat;
    private volatile boolean chatRestricted;
    private volatile boolean commands;
    private volatile boolean signs;
    private volatile Set<String> excluded = Set.of();
    private volatile int keepDays;

    Logs(SourceChat plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "logs");
    }

    /** Lee la configuración (logs:) y arranca el hilo de escritura. Seguro de llamar tras /sourcechat reload. */
    void load() {
        var c = plugin.getConfig();
        boolean on = c.getBoolean("logs.enabled", true);
        chat = on && c.getBoolean("logs.chat", true);
        chatRestricted = on && c.getBoolean("logs.chat-restricted", false);
        commands = on && c.getBoolean("logs.commands", true);
        signs = on && c.getBoolean("logs.signs", true);
        keepDays = Math.max(0, Math.min(3650, c.getInt("logs.keep-days", 30)));
        Set<String> ex = new HashSet<>();
        for (String s : c.getStringList("logs.excluded-commands").stream().limit(1000).toList()) {
            String t = s.trim().toLowerCase(Locale.ROOT);
            if (t.startsWith("/")) t = t.substring(1);
            if (!t.isEmpty()) ex.add(t);
        }
        ex.addAll(SENSITIVE_COMMANDS); // nunca enviar credenciales a archivos ni a Discord, aunque se edite la lista YAML
        excluded = Set.copyOf(ex);
        if (!on) {
            stop();
            return;
        }
        if (!dir.exists() && !dir.mkdirs()) plugin.getLogger().warning("No se pudo crear la carpeta logs/");
        synchronized (writerLock) {
            running = true;
            if (writer == null || !writer.isAlive()) startWriterLocked();
        }
        if (cleaner != null) cleaner.cancel();
        // Limpieza al arrancar y cada 6 horas (asíncrona).
        cleaner = plugin.getServer().getScheduler().runTaskTimerAsynchronously(plugin, this::cleanup, 100L, 20L * 60 * 60 * 6);
    }

    void stop() {
        Thread w;
        synchronized (writerLock) {
            running = false;
            w = writer;
        }
        if (cleaner != null) cleaner.cancel();
        cleaner = null;
        if (w != null) {
            // Wake the writer so it can finish draining on its own thread; never perform disk I/O here.
            w.interrupt();
            try {
                w.join(2000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            if (w.isAlive()) {
                plugin.getLogger().warning("Logs: el escritor sigue vaciando la cola en segundo plano; el hilo principal no esperará más.");
            } else {
                synchronized (writerLock) {
                    if (writer == w) writer = null;
                }
            }
        }
    }

    // ------------------------------------------------------------ API

    static boolean shouldLogChat(boolean enabled, boolean includeRestricted, boolean restricted) {
        return enabled && (!restricted || includeRestricted);
    }

    /** Bounds log records and removes control/bidi characters before any disk or Discord sink. */
    static String sanitizeText(String text) {
        if (text == null || text.isEmpty()) return "";
        String bounded = text.length() > 2000 ? text.substring(0, 2000) : text;
        String clean = bounded.replaceAll("[\\p{Cc}\\u202A-\\u202E\\u2066-\\u2069]", " ");
        return clean.length() > 600 ? clean.substring(0, 600) : clean;
    }

    void chat(Player p, String channel, String text, boolean restricted) {
        if (!shouldLogChat(chat, chatRestricted, restricted)) return;
        add("chat", p.getWorld().getName() + " | " + channel + " | " + p.getName() + " | " + text);
    }

    private static String commandRoot(String message) {
        if (message == null || message.isBlank()) return "";
        String command = message.stripLeading();
        while (command.startsWith("/")) command = command.substring(1);
        int end = 0;
        while (end < command.length() && !Character.isWhitespace(command.charAt(end))) end++;
        String root = command.substring(0, end).toLowerCase(Locale.ROOT);
        int namespace = root.lastIndexOf(':');
        return namespace >= 0 ? root.substring(namespace + 1) : root;
    }

    static boolean isExcludedCommand(Set<String> excludedCommands, String message) {
        if (message == null || message.isBlank()) return false;
        String root = commandRoot(message);
        String raw = message.stripLeading().replaceFirst("^/+", "");
        String first = raw.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        return SENSITIVE_COMMANDS.contains(root)
                || (excludedCommands != null && (excludedCommands.contains(root) || excludedCommands.contains(first)));
    }

    // ------------------------------------------------------------ eventos

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        String msg = e.getMessage();
        if (isExcludedCommand(excluded, msg)) return;
        Player p = e.getPlayer();
        Discord dc = plugin.discord();
        if (dc != null) dc.event("commands", p.getName() + " ejecutó: "
                + (msg.length() > 180 ? msg.substring(0, 180) : msg));
        if (commands) add("commands", p.getWorld().getName() + " | " + p.getName() + " | " + msg);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSign(SignChangeEvent e) {
        if (!signs) return;
        StringBuilder sb = new StringBuilder();
        for (String line : e.getLines()) {
            if (sb.length() > 0) sb.append(" / ");
            String plain = org.bukkit.ChatColor.stripColor(line);
            sb.append(plain == null ? "" : plain);
        }
        if (sb.toString().replace("/", "").isBlank()) return;
        var b = e.getBlock();
        add("signs", b.getWorld().getName() + " " + b.getX() + "," + b.getY() + "," + b.getZ() + " | " + e.getPlayer().getName()
                + " | " + sb);
    }

    // ------------------------------------------------------------ escritura

    private void add(String kind, String text) {
        String clean = sanitizeText(text);
        Line line = new Line(kind, LocalDate.now().toString(), LocalDateTime.now().format(TIME) + " | " + clean);
        boolean direct;
        synchronized (writerLock) {
            direct = !running;
            if (!direct) {
                if (writer == null || !writer.isAlive()) startWriterLocked();
                if (!queue.offer(line)) dropped.incrementAndGet();
            }
        }
        if (direct) write(line);
    }

    static boolean shouldContinueWriter(boolean enabled, boolean ownsWriter, boolean queueHasEntries) {
        return (enabled && ownsWriter) || queueHasEntries;
    }

    private void startWriterLocked() {
        Thread next = new Thread(() -> loop(Thread.currentThread()), "SourceChat-logs");
        next.setDaemon(true);
        writer = next;
        next.start();
    }

    private void loop(Thread owner) {
        try {
            while (shouldContinueWriter(running, writer == owner, !queue.isEmpty())) {
                try {
                    Line line = queue.poll(250, java.util.concurrent.TimeUnit.MILLISECONDS);
                    if (line != null) write(line);
                } catch (InterruptedException ignored) {
                    // stop()/reload() despierta el poll; la cola se vacía antes de salir.
                }
            }
        } finally {
            long d = dropped.getAndSet(0);
            if (d > 0) plugin.getLogger().warning("Logs: se descartaron " + d + " líneas por exceso de actividad.");
            synchronized (writerLock) {
                if (writer == owner) writer = null;
                // load() pudo reactivarlo justo cuando el hilo estaba terminando.
                if (running && (writer == null || !writer.isAlive())) startWriterLocked();
            }
        }
    }

    // stop() puede tener que drenar la cola tras el timeout del join; serializa ese drenaje con el writer.
    private synchronized void write(Line l) {
        if (!KINDS.contains(l.kind())) return;
        File f = new File(dir, l.kind() + "-" + l.date() + ".log");
        try {
            Files.writeString(f.toPath(), l.text() + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | SecurityException ex) {
            plugin.getLogger().log(Level.WARNING, "No se pudo escribir " + f.getName() + ": " + ex.getMessage());
        }
    }

    /** Borra los archivos chat-/commands-/signs- con más de keep-days días (0 = nunca borra). */
    private void cleanup() {
        if (keepDays <= 0) return;
        File[] files = dir.listFiles((d, n) -> n.endsWith(".log"));
        if (files == null) return;
        LocalDate limit = LocalDate.now().minusDays(keepDays);
        for (File f : files) {
            String n = f.getName();
            for (String k : KINDS) {
                if (!n.startsWith(k + "-")) continue;
                String date = n.substring(k.length() + 1, Math.max(k.length() + 1, n.length() - 4));
                try {
                    if (LocalDate.parse(date).isBefore(limit) && !f.delete()) {
                        plugin.getLogger().warning("No se pudo borrar el log antiguo " + n);
                    }
                } catch (java.time.format.DateTimeParseException ignored) {
                    // no es un log nuestro: se deja
                } catch (SecurityException ex) {
                    plugin.getLogger().warning("No se pudo limpiar el log antiguo " + n + ": " + ex.getMessage());
                }
            }
        }
    }
}
