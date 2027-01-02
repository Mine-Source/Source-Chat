package dev.minesource.sourcechat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Discord → Minecraft con un bot propio (Gateway WebSocket del JDK, sin librerías): los mensajes y respuestas de los
 * canales configurados se muestran en el juego. Ignora bots y webhooks (evita bucles con el webhook saliente), limpia
 * menciones y caracteres de control, y el texto nunca se interpreta como formato ni como comando.
 * Requiere activar "Message Content Intent" del bot en el portal de desarrolladores de Discord.
 */
final class DiscordGateway implements WebSocket.Listener {

    private static final int INTENTS = (1 << 9) | (1 << 15); // GUILD_MESSAGES + MESSAGE_CONTENT
    private static final URI GATEWAY = URI.create("wss://gateway.discord.gg/?v=10&encoding=json");

    private final SourceChat plugin;
    private final String token;
    private record ChannelRoute(String label, String permission, boolean console, boolean trusted, boolean allowUnmoderated) { }
    private final Map<String, ChannelRoute> channels = new HashMap<>();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ScheduledExecutorService sched = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "SourceChat-DiscordGateway");
        t.setDaemon(true);
        return t;
    });
    private final FrameAccumulator frames = new FrameAccumulator(2_000_000);

    /** Bounds fragmented Gateway payloads without retaining oversized frames. */
    static final class FrameAccumulator {
        private final int maxChars;
        private final StringBuilder buffer = new StringBuilder();
        private boolean discarding;

        FrameAccumulator(int maxChars) {
            this.maxChars = Math.max(1, maxChars);
        }

        synchronized String append(CharSequence fragment, boolean last) {
            if (discarding) {
                if (last) discarding = false;
                return null;
            }
            if (fragment != null) buffer.append(fragment);
            if (buffer.length() > maxChars) {
                buffer.setLength(0);
                discarding = !last;
                return null;
            }
            if (!last) return null;
            String complete = buffer.toString();
            buffer.setLength(0);
            return complete;
        }

        synchronized void reset() {
            buffer.setLength(0);
            discarding = false;
        }
    }

    private final AtomicBoolean reconnecting = new AtomicBoolean();
    private volatile boolean stopped;
    private volatile WebSocket ws;
    private volatile long seq = -1;
    private volatile int backoff = 5;
    private volatile ScheduledFuture<?> heartbeat;
    private volatile boolean heartbeatPending;
    private volatile long heartbeatPendingSinceNanos;
    private volatile long heartbeatIntervalNanos;
    private final SlidingWindowLimiter inboundLimiter = new SlidingWindowLimiter(5, TimeUnit.SECONDS.toNanos(10));

    static final class SlidingWindowLimiter {
        private final int maxEvents;
        private final long windowNanos;
        private final Deque<Long> events = new ArrayDeque<>();

        SlidingWindowLimiter(int maxEvents, long windowNanos) {
            this.maxEvents = Math.max(1, maxEvents);
            this.windowNanos = Math.max(1L, windowNanos);
        }

        synchronized boolean allow(long now) {
            while (!events.isEmpty() && now - events.peekFirst() >= windowNanos) events.removeFirst();
            if (events.size() >= maxEvents) return false;
            events.addLast(now);
            return true;
        }
    }

    static boolean hasValidChannelRoutes(ConfigurationSection ch) {
        if (ch == null) return false;
        int inspected = 0;
        for (String id : ch.getKeys(false)) {
            if (inspected++ >= 100) break;
            if (!id.matches("[0-9]{15,22}")) continue;
            ConfigurationSection route = ch.getConfigurationSection(id);
            if (route == null) {
                if (!clean(ch.getString(id, id), 48).isEmpty()) return true;
                continue;
            }
            String label = clean(route.getString("label", id), 48);
            String permission = java.util.Objects.requireNonNullElse(route.getString("permission", ""), "").trim();
            if (!label.isEmpty() && permission.length() <= 128) return true;
        }
        return false;
    }

    DiscordGateway(SourceChat plugin, String token, ConfigurationSection ch) {
        this.plugin = plugin;
        this.token = token;
        for (String id : ch.getKeys(false)) {
            if (channels.size() >= 100) {
                plugin.getLogger().warning("Discord entrante: máximo 100 canales configurados; los restantes se ignoran.");
                break;
            }
            if (!id.matches("[0-9]{15,22}")) {
                plugin.getLogger().warning("Discord entrante: se ignora un ID de canal no válido.");
                continue;
            }
            ConfigurationSection route = ch.getConfigurationSection(id);
            if (route == null) {
                String label = clean(ch.getString(id, id), 48);
                if (!label.isEmpty()) channels.put(id, new ChannelRoute(label, "", true, false, false));
                continue;
            }
            String label = clean(route.getString("label", id), 48);
            String permission = java.util.Objects.requireNonNullElse(route.getString("permission", ""), "").trim();
            boolean console = consoleEnabled(route);
            boolean trusted = route.getBoolean("trusted", false);
            // Emergency fallback only: with Filters available, external messages are always moderated.
            boolean allowUnmoderated = route.getBoolean("allow-unmoderated", false);
            if (!label.isEmpty() && permission.length() <= 128) {
                channels.put(id, new ChannelRoute(label, permission, console, trusted, allowUnmoderated));
            }
        }
    }

    void start() {
        connect();
    }

    void stop() {
        stopped = true;
        if (heartbeat != null) heartbeat.cancel(false);
        WebSocket w = ws;
        if (w != null) w.abort();
        sched.shutdownNow();
    }

    private void connect() {
        if (stopped) return;
        http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10)).buildAsync(GATEWAY, this)
                .whenComplete((w, ex) -> {
                    if (ex != null) retry();
                    else {
                        synchronized (frames) {
                            if (stopped || (ws != null && ws != w)) w.abort();
                            else ws = w;
                        }
                    }
                });
    }

    private void retry() {
        if (stopped || !reconnecting.compareAndSet(false, true)) return;
        if (heartbeat != null) heartbeat.cancel(false);
        heartbeat = null;
        heartbeatPending = false;
        heartbeatPendingSinceNanos = 0L;
        heartbeatIntervalNanos = 0L;
        frames.reset();
        ws = null;
        int wait = backoff;
        backoff = Math.min(backoff * 2, 120);
        try {
            sched.schedule(() -> {
                reconnecting.set(false);
                connect();
            }, wait, TimeUnit.SECONDS);
        } catch (RuntimeException ex) {
            // el planificador ya está apagado
        }
    }

    @Override
    public void onOpen(WebSocket w) {
        if (stopped) {
            w.abort();
            return;
        }
        synchronized (frames) {
            if (stopped || (ws != null && ws != w)) {
                w.abort();
                return;
            }
            ws = w;
            frames.reset();
        }
        w.request(1);
    }

    @Override
    public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
        String payload;
        synchronized (frames) {
            if (stopped || ws != w) {
                w.request(1);
                return null;
            }
            payload = frames.append(data, last);
        }
        if (payload != null && !payload.isEmpty()) {
            try {
                handle(w, JsonParser.parseString(payload).getAsJsonObject());
            } catch (RuntimeException ex) {
                // paquete malformado: se ignora sin registrar contenido ni credenciales
            }
        }
        w.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket w, int code, String reason) {
        if (ws != w) return null;
        if (code == 4004 || code == 4010 || code == 4011 || code == 4012 || code == 4013 || code == 4014) {
            stopped = true;
            if (heartbeat != null) heartbeat.cancel(false);
            sched.shutdownNow();
            plugin.getLogger().warning("Discord entrante: el Gateway rechazó la autenticación, versión o intents; revisa el token y los intents del bot. No se reintentará automáticamente.");
        } else {
            retry();
        }
        return null;
    }

    @Override
    public void onError(WebSocket w, Throwable error) {
        if (ws == w) retry();
    }

    private void handle(WebSocket w, JsonObject o) {
        JsonElement s = o.get("s");
        if (s != null && !s.isJsonNull()) seq = s.getAsLong();
        int op = o.get("op").getAsInt();
        switch (op) {
            case 10 -> {
                long interval = o.getAsJsonObject("d").get("heartbeat_interval").getAsLong();
                if (interval < 1000L || interval > 120_000L) {
                    retry();
                    w.abort();
                    break;
                }
                if (heartbeat != null) heartbeat.cancel(false);
                heartbeatIntervalNanos = TimeUnit.MILLISECONDS.toNanos(interval);
                heartbeatPending = false;
                heartbeatPendingSinceNanos = 0L;
                long initialDelay = java.util.concurrent.ThreadLocalRandom.current().nextLong(Math.max(1L, interval));
                heartbeat = sched.scheduleAtFixedRate(() -> heartbeatTick(w), initialDelay, interval, TimeUnit.MILLISECONDS);
                w.sendText("{\"op\":2,\"d\":{\"token\":" + Discord.quote(token) + ",\"intents\":" + INTENTS
                        + ",\"properties\":{\"os\":\"linux\",\"browser\":\"sourcechat\",\"device\":\"sourcechat\"}}}", true);
            }
            case 1 -> beat(w);
            case 7, 9 -> w.sendClose(4000, "reconnect");
            case 11 -> {
                heartbeatPending = false;
                heartbeatPendingSinceNanos = 0L;
            }
            case 0 -> {
                String t = o.get("t").getAsString();
                if (t.equals("READY")) {
                    backoff = 5;
                    plugin.getLogger().info("Discord entrante conectado.");
                } else if (t.equals("MESSAGE_CREATE")) {
                    message(o.getAsJsonObject("d"));
                }
            }
            default -> {
            }
        }
    }

    private void heartbeatTick(WebSocket w) {
        if (stopped || ws != w) return;
        if (heartbeatPending) {
            long timeout = Math.max(TimeUnit.SECONDS.toNanos(2), heartbeatIntervalNanos * 2L);
            if (System.nanoTime() - heartbeatPendingSinceNanos >= timeout) {
                retry();
                w.abort();
            }
            return;
        }
        beat(w);
    }

    private void beat(WebSocket w) {
        heartbeatPending = true;
        heartbeatPendingSinceNanos = System.nanoTime();
        w.sendText("{\"op\":1,\"d\":" + (seq < 0 ? "null" : String.valueOf(seq)) + "}", true);
    }

    private void message(JsonObject d) {
        ChannelRoute route = channels.get(str(d, "channel_id"));
        if (route == null) return;
        if (d.has("webhook_id") && !d.get("webhook_id").isJsonNull()) return;
        JsonObject author = d.getAsJsonObject("author");
        if (author == null || (author.has("bot") && author.get("bot").getAsBoolean())) return;
        String name = clean(!str(author, "global_name").isEmpty() ? str(author, "global_name") : str(author, "username"), 32);
        String text = clean(str(d, "content"), 2000);
        boolean allowedAuthor = author != null && (!author.has("bot") || !author.get("bot").getAsBoolean());
        if (!shouldQueueInbound(route.trusted(), !text.isEmpty() && !name.isEmpty(), allowedAuthor)) return;
        String reply = "";
        if (d.has("referenced_message") && d.get("referenced_message").isJsonObject()) {
            JsonObject ref = d.getAsJsonObject("referenced_message");
            JsonObject ra = ref.getAsJsonObject("author");
            if (ra != null) reply = clean(!str(ra, "global_name").isEmpty() ? str(ra, "global_name") : str(ra, "username"), 32);
        }
        // Límite global real de ventana deslizante: hasta 5 mensajes en cualquier periodo de 10 s.
        if (!inboundLimiter.allow(System.nanoTime())) return;

        final String fReply = reply;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (stopped || !plugin.isEnabled()) return;
            String deliveryText = text;
            Filters inboundFilters = plugin.filters();
            if (inboundFilters != null) {
                Filters.Verdict verdict = inboundFilters.checkExternalContent(text);
                if (verdict == null) return;
                if (verdict.blocked()) {
                    inboundFilters.alertExternalContent(name, route.label(), verdict);
                    return;
                }
                deliveryText = verdict.text();
            } else if (!route.allowUnmoderated()) {
                return;
            }
            String key = fReply.isEmpty() ? "discord-in" : "discord-in-reply";
            MessageRequest request = MessageRequest.of(key)
                    .with(MessageRequest.Argument.untrustedText("author", name))
                    .with(MessageRequest.Argument.untrustedText("message", deliveryText))
                    .with(MessageRequest.Argument.untrustedText("channel", route.label()))
                    .with(MessageRequest.Argument.untrustedText("reply", fReply));
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!route.permission().isBlank() && !p.hasPermission(route.permission())) continue;
                plugin.messageService().send(p, request);
            }
            if (route.console()) {
                plugin.messageService().send(Bukkit.getConsoleSender(), request);
            }
        });
    }

    /** Console delivery is opt-in; an empty permission must never imply public console visibility. */
    static boolean consoleEnabled(ConfigurationSection route) {
        return route != null && route.getBoolean("console", false);
    }

    static boolean shouldDeliverInbound(boolean trusted, boolean allowUnmoderated, boolean hasContent, boolean allowedAuthor) {
        return trusted && allowUnmoderated && hasContent && allowedAuthor;
    }

    static boolean shouldQueueInbound(boolean trusted, boolean hasContent, boolean allowedAuthor) {
        return trusted && hasContent && allowedAuthor;
    }

    static boolean shouldAcceptInbound(boolean trusted, boolean allowUnmoderated, boolean hasContent,
                                       boolean allowedAuthor, boolean filtersAvailable) {
        return trusted && hasContent && allowedAuthor && (filtersAvailable || allowUnmoderated);
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    static String clean(String s, int max) {
        if (s == null || s.isEmpty() || max <= 0) return "";
        int preLimit = max > Integer.MAX_VALUE / 4 ? Integer.MAX_VALUE : max * 4;
        String bounded = truncateCodePoints(s, preLimit);
        String t = bounded.replaceAll("<@[!&]?\\d+>|<#\\d+>|@everyone|@here", "")
                .replaceAll("[\\p{Cc}\\u202A-\\u202E\\u2066-\\u2069\\u200B-\\u200C\\u200E-\\u200F\\uFEFF]", " ")
                .replaceAll("\\s+", " ").trim();
        return truncateCodePoints(t, max);
    }

    private static String truncateCodePoints(String value, int maxCodePoints) {
        int count = value.codePointCount(0, value.length());
        if (count <= maxCodePoints) return value;
        return value.substring(0, value.offsetByCodePoints(0, maxCodePoints));
    }
}
