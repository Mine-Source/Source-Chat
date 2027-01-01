package dev.minesource.sourcechat;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * Discord. Saliente: webhook (chat, alertas de moderación/seguridad y eventos) con nombre, avatar, colores, pie y miniatura
 * configurables. Entrante: bot opcional por Gateway (mensajes y respuestas de Discord dentro del juego).
 * Nunca bloquea el hilo principal y nunca escribe la URL del webhook ni el token en los registros.
 */
final class Discord {

    private final SourceChat plugin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final BlockingDeque<String> queue = new LinkedBlockingDeque<>(300);
    private final BlockingQueue<String> embeds = new LinkedBlockingQueue<>(60);
    private final AtomicBoolean busy = new AtomicBoolean();
    private final AtomicLong dropped = new AtomicLong();
    private volatile long retryAfterNanos;
    private volatile boolean retryScheduled;
    private final AtomicLong consecutiveFailures = new AtomicLong();
    private volatile boolean stopped;
    private volatile BukkitTask task;
    private volatile BukkitTask statsTask;
    private volatile int onlinePlayers;
    private volatile int maxPlayers;
    private volatile String serverName = "server";
    private volatile URI uri;
    private String username = "Source Chat";
    private String avatarUrl = "";
    private String chatFormat = "**{player}** › {message}";
    private int color = 0x8B5CF6;
    private String footer = "";
    private String thumbnail = "";
    private String titleFormat = "{title}";
    private java.util.List<java.util.Map<?, ?>> fields = java.util.List.of();
    private Set<String> events = Set.of("chat", "alerts");
    private DiscordGateway gateway;

    Discord(SourceChat plugin) {
        this.plugin = plugin;
    }

    void start() {
        stopped = false;
        uri = null;
        retryScheduled = false;
        consecutiveFailures.set(0L);
        FileConfiguration c = plugin.getConfig();
        String url = bounded(System.getenv("SOURCECHAT_DISCORD_WEBHOOK"), 2048, "").trim();
        String legacyUrl = bounded(c.getString("discord.webhook-url", ""), 2048, "").trim();
        if (!legacyUrl.isEmpty()) {
            plugin.getLogger().severe("Discord: se ignora discord.webhook-url porque contiene una credencial en texto plano. Define SOURCECHAT_DISCORD_WEBHOOK en el entorno del proceso y elimina la URL del archivo.");
        }
        if (!url.isEmpty()) {
            try {
                URI u = URI.create(url);
                if (isDiscordWebhook(u)) {
                    uri = u;
                } else {
                    plugin.getLogger().warning("SOURCECHAT_DISCORD_WEBHOOK debe ser una URL https de discord.com; webhook desactivado.");
                }
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("discord.webhook-url no es una URL válida.");
            }
        }
        username = bounded(c.getString("discord.username", "Source Chat"), 80, "Source Chat");
        avatarUrl = safeHttpsUrl(c.getString("discord.avatar-url", ""));
        chatFormat = bounded(c.getString("discord.chat-format", "**{player}** › {message}"), 500, "**{player}** › {message}");
        footer = bounded(c.getString("discord.embed.footer", ""), 200, "");
        thumbnail = safeHttpsUrl(c.getString("discord.embed.thumbnail-url", ""));
        titleFormat = bounded(c.getString("discord.embed.title", "{title}"), 200, "{title}");
        fields = c.getMapList("discord.embed.fields").stream().limit(10).toList();
        try {
            color = Integer.parseInt(c.getString("discord.embed.color", "#8B5CF6").replace("#", ""), 16) & 0xFFFFFF;
        } catch (NumberFormatException ex) {
            color = 0x8B5CF6;
        }
        Set<String> configuredEvents = new java.util.HashSet<>(c.getStringList("discord.events").stream()
                .limit(20).map(s -> s.toLowerCase(Locale.ROOT))
                .filter(s -> Set.of("chat", "alerts", "joins", "commands").contains(s)).collect(Collectors.toSet()));
        if (c.getBoolean("discord.command-logs.enabled", false)) configuredEvents.add("commands");
        else configuredEvents.remove("commands");
        events = Set.copyOf(configuredEvents);
        if (uri != null) {
            refreshServerFields();
            task = plugin.getServer().getScheduler().runTaskTimerAsynchronously(plugin, this::drain, 40L, 30L);
            statsTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::refreshServerFields, 20L, 20L);
        }

        if (c.getBoolean("discord.inbound.enabled", false)) {
            String token = System.getenv("SOURCECHAT_DISCORD_TOKEN");
            if (token != null) token = token.trim();
            if (token == null || token.isBlank()) {
                String legacyToken = c.getString("discord.inbound.bot-token", "").trim();
                if (!legacyToken.isEmpty()) {
                    plugin.getLogger().severe("Discord entrante: se ignora discord.inbound.bot-token por seguridad. Define SOURCECHAT_DISCORD_TOKEN en el entorno del proceso y elimina el token del archivo de configuración.");
                }
                token = "";
            }
            var ch = c.getConfigurationSection("discord.inbound.channels");
            if (token.isEmpty() || token.length() > 256 || token.chars().anyMatch(Character::isWhitespace)
                    || ch == null || ch.getKeys(false).isEmpty()) {
                plugin.getLogger().warning("Discord entrante activado pero falta el token o discord.inbound.channels; no se inicia.");
            } else {
                gateway = new DiscordGateway(plugin, token, ch);
                gateway.start();
            }
        }
    }

    void stop() {
        stopped = true;
        if (task != null) task.cancel();
        task = null;
        if (statsTask != null) statsTask.cancel();
        statsTask = null;
        if (gateway != null) gateway.stop();
        gateway = null;
        uri = null;
        long pending = queue.size() + embeds.size();
        if (busy.get()) plugin.getLogger().warning("Discord: se está cerrando con una solicitud HTTP en curso; no se programarán reintentos nuevos.");
        long lost = dropped.getAndSet(0L);
        if (pending > 0 || lost > 0) plugin.getLogger().warning("Discord: " + pending + " eventos pendientes y " + lost + " eventos descartados no se conservaron al detener el módulo.");
        queue.clear();
        embeds.clear();
    }

    private void refreshServerFields() {
        onlinePlayers = Bukkit.getOnlinePlayers().size();
        maxPlayers = Bukkit.getMaxPlayers();
        serverName = Bukkit.getName();
    }

    /** Mensaje de chat hacia Discord. Seguro desde cualquier hilo. */
    void send(String player, String text) {
        if (stopped || task == null || !events.contains("chat")) return;
        if (!queue.offer(chatFormat.replace("{player}", escape(player)).replace("{message}", escape(text)))) dropped.incrementAndGet();
    }

    /** Evento (entrada/salida, etc.). */
    void event(String type, String text) {
        if (stopped || task == null || !events.contains(type)) return;
        if (!queue.offer(escape(text))) dropped.incrementAndGet();
    }

    /** Alerta (moderación/seguridad) como embed. */
    void alert(String title, String description) {
        if (stopped || task == null || !events.contains("alerts")) return;
        String safeTitle = title == null ? "" : title;
        String safeDescription = description == null ? "" : description;
        String embedTitle = cut(titleFormat.replace("{title}", safeTitle), 200);
        String embedDescription = cut(safeDescription, 1800);
        String embedFooter = cut(footer, 200);
        int remainingEmbedChars = Math.max(0, 6000 - embedTitle.length() - embedDescription.length() - embedFooter.length());
        StringBuilder sb = new StringBuilder("{");
        boolean hasProperty = false;
        if (!embedTitle.isBlank()) {
            sb.append("\"title\":").append(quote(embedTitle));
            hasProperty = true;
        }
        if (!embedDescription.isBlank()) {
            if (hasProperty) sb.append(',');
            sb.append("\"description\":").append(quote(embedDescription));
            hasProperty = true;
        }
        if (hasProperty) sb.append(',');
        sb.append("\"color\":").append(color)
                .append(",\"timestamp\":").append(quote(Instant.now().toString()));
        if (!fields.isEmpty() && remainingEmbedChars > 1) {
            sb.append(",\"fields\":[");
            int n = 0;
            for (java.util.Map<?, ?> f : fields) {
                if (n >= 10 || remainingEmbedChars < 2) break;
                Object nm = f.get("name"), val = f.get("value");
                if (nm == null || val == null) continue;
                String v = String.valueOf(val).replace("{online}", String.valueOf(onlinePlayers))
                        .replace("{max}", String.valueOf(maxPlayers)).replace("{server}", serverName);
                String fieldName = cut(String.valueOf(nm), Math.min(250, remainingEmbedChars - 1));
                int valueBudget = Math.min(1000, remainingEmbedChars - fieldName.length());
                if (fieldName.isBlank() || valueBudget < 1) break;
                String fieldValue = cut(v, valueBudget);
                if (fieldValue.isBlank()) continue;
                if (n++ > 0) sb.append(',');
                sb.append("{\"name\":").append(quote(fieldName)).append(",\"value\":")
                        .append(quote(fieldValue)).append(",\"inline\":")
                        .append(Boolean.TRUE.equals(f.get("inline")) ? "true" : "false").append('}');
                remainingEmbedChars -= fieldName.length() + fieldValue.length();
            }
            sb.append(']');
        }
        if (!embedFooter.isEmpty()) sb.append(",\"footer\":{\"text\":").append(quote(embedFooter)).append('}');
        if (!thumbnail.isEmpty()) sb.append(",\"thumbnail\":{\"url\":").append(quote(thumbnail)).append('}');
        if (!embeds.offer(sb.append('}').toString())) dropped.incrementAndGet();
    }

    static boolean isDiscordWebhook(URI uri) {
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null || uri.getUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)) return false;
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        // No aceptar cualquier subdominio: solo los hosts oficiales conocidos de Discord.
        boolean discordHost = Set.of("discord.com", "canary.discord.com", "ptb.discord.com",
                "discordapp.com", "canary.discordapp.com", "ptb.discordapp.com").contains(host);
        String path = uri.getPath();
        return discordHost && uri.getFragment() == null && path != null
                && path.matches("^/api/webhooks/[0-9]{15,22}/[A-Za-z0-9._-]{20,160}/?$");
    }

    private static String bounded(String value, int max, String fallback) {
        if (value == null) return fallback;
        String clean = value.replaceAll("[\\p{Cc}\\p{Cf}]", "").trim();
        return clean.length() > max ? clean.substring(0, max) : clean;
    }

    private static String safeHttpsUrl(String value) {
        if (value == null || value.isBlank() || value.length() > 2048) return "";
        try {
            URI parsed = URI.create(value.trim());
            if (!"https".equalsIgnoreCase(parsed.getScheme()) || parsed.getHost() == null
                    || parsed.getUserInfo() != null || (parsed.getPort() != -1 && parsed.getPort() != 443)
                    || parsed.getFragment() != null) return "";
            return parsed.toASCIIString();
        } catch (IllegalArgumentException ex) {
            return "";
        }
    }

    private static String cut(String s, int max) {
        if (s == null || s.isEmpty()) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }

    static String escape(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder out = new StringBuilder(Math.min(s.length(), 1024));
        String markdown = "\\\\`*_{}[]()#+-.!|>~";
        for (int i = 0; i < s.length();) {
            int codePoint = s.codePointAt(i);
            i += Character.charCount(codePoint);
            // Do not emit an unpaired UTF-16 surrogate if the input is malformed.
            if (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE) {
                codePoint = 0xFFFD;
            }
            if (codePoint == '\n' || codePoint == '\r') codePoint = ' ';
            boolean escapeMarkdown = codePoint <= 0x7F && markdown.indexOf((char) codePoint) >= 0;
            int required = Character.charCount(codePoint) + (escapeMarkdown ? 1 : 0);
            if (out.length() + required > 1024) break;
            if (escapeMarkdown) out.append('\\');
            out.appendCodePoint(codePoint);
        }
        return out.toString();
    }

    private String base() {
        StringBuilder sb = new StringBuilder("{\"username\":").append(quote(username));
        if (!avatarUrl.isEmpty()) sb.append(",\"avatar_url\":").append(quote(avatarUrl));
        return sb.toString();
    }

    private void drain() {
        if (stopped || (retryScheduled && System.nanoTime() - retryAfterNanos < 0L) || !busy.compareAndSet(false, true)) return;
        List<String> pendingBatch = List.of();
        String pendingEmbed = null;
        try {
            pendingBatch = drainBatch();
            if (!pendingBatch.isEmpty()) {
                String content = String.join("\n", pendingBatch);
                if (!post(base() + ",\"content\":" + quote(cut(content, 1900)) + ",\"allowed_mentions\":{\"parse\":[]}}")) {
                    if (!stopped) requeue(pendingBatch);
                    pendingBatch = List.of();
                    return;
                }
                pendingBatch = List.of();
            }
            for (int i = 0; i < 2; i++) {
                pendingEmbed = embeds.poll();
                if (pendingEmbed == null) break;
                if (!post(base() + ",\"embeds\":[" + pendingEmbed + "],\"allowed_mentions\":{\"parse\":[]}}")) {
                    if (!stopped && !embeds.offer(pendingEmbed)) plugin.getLogger().warning("Se descartó una alerta de Discord porque la cola de reintento está llena.");
                    pendingEmbed = null;
                    break;
                }
                pendingEmbed = null;
            }
        } catch (InterruptedException ex) {
            if (!stopped && !pendingBatch.isEmpty()) requeue(pendingBatch);
            if (!stopped && pendingEmbed != null && !embeds.offer(pendingEmbed)) {
                plugin.getLogger().warning("Se descartó una alerta de Discord interrumpida porque la cola está llena.");
            }
            Thread.currentThread().interrupt();
        } finally {
            long lost = dropped.getAndSet(0);
            if (lost > 0) plugin.getLogger().warning("Discord: se descartaron " + lost + " eventos porque las colas alcanzaron su capacidad máxima.");
            busy.set(false);
        }
    }

    /** Extrae hasta 15 mensajes sin truncar el lote completo al superar el límite de Discord. */
    private List<String> drainBatch() {
        List<String> batch = new ArrayList<>(15);
        int length = 0;
        while (batch.size() < 15) {
            String next = queue.pollFirst();
            if (next == null) break;
            int separator = batch.isEmpty() ? 0 : 1;
            if (!batch.isEmpty() && length + separator + next.length() > 1800) {
                if (!queue.offerFirst(next)) plugin.getLogger().warning("Discord: no se pudo reencolar un mensaje que excedía el tamaño del lote.");
                break;
            }
            if (next.length() > 1800) next = cut(next, 1800);
            batch.add(next);
            length += separator + next.length();
        }
        return batch;
    }

    private void requeue(List<String> batch) {
        int dropped = 0;
        for (int i = batch.size() - 1; i >= 0; i--) {
            if (!queue.offerFirst(batch.get(i))) dropped++;
        }
        if (dropped > 0) plugin.getLogger().warning("Discord: se descartaron " + dropped + " mensajes al reintentar; la cola está llena.");
    }

    private boolean post(String json) throws InterruptedException {
        try {
            HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json)).build();
            HttpResponse<Void> res = http.send(req, HttpResponse.BodyHandlers.discarding());
            int status = res.statusCode();
            if (status == 429) {
                scheduleRetry(retryDelayNanos(res.headers().firstValue("Retry-After").orElse(null)));
                return false;
            }
            if (status >= 500) {
                scheduleRetry(backoffDelayNanos());
                plugin.getLogger().warning("Discord respondió HTTP " + status + "; se reintentará.");
                return false;
            }
            if (status == 401 || status == 403 || status == 404 || status == 410) {
                disableOutgoing(status);
                return true;
            }
            if (status >= 300) {
                plugin.getLogger().warning("Discord respondió HTTP " + status + "; el evento actual no se reintentará.");
            } else {
                consecutiveFailures.set(0);
                retryScheduled = false;
                plugin.getLogger().info("Discord webhook: evento entregado (HTTP " + status + ").");
            }
            return true;
        } catch (IOException ex) {
            scheduleRetry(backoffDelayNanos());
            // sin URL ni detalles: el mensaje de la excepción podría contener el webhook
            plugin.getLogger().warning("No se pudo enviar a Discord (" + ex.getClass().getSimpleName() + "); se reintentará.");
            return false;
        }
    }

    private void disableOutgoing(int status) {
        uri = null;
        BukkitTask current = task;
        task = null;
        if (current != null) current.cancel();
        BukkitTask stats = statsTask;
        statsTask = null;
        if (stats != null) stats.cancel();
        long pending = queue.size() + embeds.size();
        queue.clear();
        embeds.clear();
        plugin.getLogger().severe("Discord webhook rechazado con HTTP " + status + "; se desactivó el envío saliente. Pendientes descartados: " + pending + ".");
    }

    private void scheduleRetry(long delayNanos) {
        retryAfterNanos = System.nanoTime() + Math.max(TimeUnit.SECONDS.toNanos(1), delayNanos);
        retryScheduled = true;
    }

    private long backoffDelayNanos() {
        long failures = Math.min(6, consecutiveFailures.incrementAndGet());
        return TimeUnit.SECONDS.toNanos(Math.min(60, 1L << failures));
    }

    static long retryDelayNanos(String retryAfter) {
        if (retryAfter == null || retryAfter.isBlank()) return TimeUnit.SECONDS.toNanos(2);
        String value = retryAfter.trim();
        try {
            double seconds = Double.parseDouble(value);
            if (!Double.isFinite(seconds)) return TimeUnit.SECONDS.toNanos(2);
            long boundedSeconds = (long) Math.ceil(Math.max(1.0, Math.min(60.0, seconds)));
            return TimeUnit.SECONDS.toNanos(boundedSeconds);
        } catch (NumberFormatException ignored) {
            try {
                Instant retryAt = java.time.ZonedDateTime.parse(value,
                        java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                long millis = Duration.between(Instant.now(), retryAt).toMillis();
                return TimeUnit.MILLISECONDS.toNanos(Math.max(1000L, Math.min(60_000L, millis)));
            } catch (java.time.format.DateTimeParseException ex) {
                return TimeUnit.SECONDS.toNanos(2);
            }
        }
    }

    static String quote(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.append('"').toString();
    }
}
