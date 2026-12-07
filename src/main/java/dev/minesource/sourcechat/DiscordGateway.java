package dev.minesource.sourcechat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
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
    private final Map<String, String> channels = new HashMap<>();
    private final HttpClient http = HttpClient.newHttpClient();
    private final ScheduledExecutorService sched = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "SourceChat-DiscordGateway");
        t.setDaemon(true);
        return t;
    });
    private final StringBuilder buf = new StringBuilder();
    private final AtomicBoolean reconnecting = new AtomicBoolean();
    private volatile boolean stopped;
    private volatile WebSocket ws;
    private volatile long seq = -1;
    private volatile int backoff = 5;
    private volatile ScheduledFuture<?> heartbeat;
    private volatile boolean heartbeatPending;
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

    DiscordGateway(SourceChat plugin, String token, ConfigurationSection ch) {
        this.plugin = plugin;
        this.token = token;
        for (String id : ch.getKeys(false)) channels.put(id, ch.getString(id, id));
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
                    else ws = w;
                });
    }

    private void retry() {
        if (stopped || !reconnecting.compareAndSet(false, true)) return;
        if (heartbeat != null) heartbeat.cancel(false);
        heartbeat = null;
        heartbeatPending = false;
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
        w.request(1);
    }

    @Override
    public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
        buf.append(data);
        if (buf.length() > 2_000_000) buf.setLength(0);
        if (last) {
            String s = buf.toString();
            buf.setLength(0);
            try {
                handle(w, JsonParser.parseString(s).getAsJsonObject());
            } catch (RuntimeException ex) {
                // mensaje malformado: se ignora
            }
        }
        w.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket w, int code, String reason) {
        retry();
        return null;
    }

    @Override
    public void onError(WebSocket w, Throwable error) {
        retry();
    }

    private void handle(WebSocket w, JsonObject o) {
        JsonElement s = o.get("s");
        if (s != null && !s.isJsonNull()) seq = s.getAsLong();
        int op = o.get("op").getAsInt();
        switch (op) {
            case 10 -> {
                long interval = o.getAsJsonObject("d").get("heartbeat_interval").getAsLong();
                if (heartbeat != null) heartbeat.cancel(false);
                heartbeatPending = false;
                long initialDelay = java.util.concurrent.ThreadLocalRandom.current().nextLong(Math.max(1L, interval));
                heartbeat = sched.scheduleAtFixedRate(() -> heartbeatTick(w), initialDelay, interval, TimeUnit.MILLISECONDS);
                w.sendText("{\"op\":2,\"d\":{\"token\":" + Discord.quote(token) + ",\"intents\":" + INTENTS
                        + ",\"properties\":{\"os\":\"linux\",\"browser\":\"sourcechat\",\"device\":\"sourcechat\"}}}", true);
            }
            case 1 -> beat(w);
            case 7, 9 -> w.sendClose(4000, "reconnect");
            case 11 -> heartbeatPending = false;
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
        if (stopped || (ws != null && ws != w)) return;
        if (heartbeatPending) {
            retry();
            w.abort();
            return;
        }
        heartbeatPending = true;
        beat(w);
    }

    private void beat(WebSocket w) {
        heartbeatPending = true;
        w.sendText("{\"op\":1,\"d\":" + (seq < 0 ? "null" : String.valueOf(seq)) + "}", true);
    }

    private void message(JsonObject d) {
        String label = channels.get(str(d, "channel_id"));
        if (label == null) return;
        if (d.has("webhook_id") && !d.get("webhook_id").isJsonNull()) return;
        JsonObject author = d.getAsJsonObject("author");
        if (author == null || (author.has("bot") && author.get("bot").getAsBoolean())) return;
        String name = clean(!str(author, "global_name").isEmpty() ? str(author, "global_name") : str(author, "username"), 32);
        String text = clean(str(d, "content"), 256);
        if (text.isEmpty() || name.isEmpty()) return;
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
            Settings st = plugin.settings();
            String key = fReply.isEmpty() ? "discord-in" : "discord-in-reply";
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendMessage(st.fmt(p, key, Placeholder.unparsed("author", name), Placeholder.unparsed("message", text),
                        Placeholder.unparsed("channel", label), Placeholder.unparsed("reply", fReply)));
            }
            Bukkit.getConsoleSender().sendMessage(st.fmt(key, Placeholder.unparsed("author", name),
                    Placeholder.unparsed("message", text), Placeholder.unparsed("channel", label),
                    Placeholder.unparsed("reply", fReply)));
        });
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    private static String clean(String s, int max) {
        String t = s.replaceAll("<@[!&]?\\d+>|<#\\d+>|@everyone|@here", "").replaceAll("[\\p{Cc}\\u202A-\\u202E\\u2066-\\u2069\\u200B-\\u200F]", " ")
                .replaceAll("\\s+", " ").trim();
        return t.length() > max ? t.substring(0, max) : t;
    }
}
