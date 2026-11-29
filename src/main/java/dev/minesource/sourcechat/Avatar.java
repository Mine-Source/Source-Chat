package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Avatar del jugador dibujado en el chat con bloques de color (sin mods ni recursos del cliente, compatible con
 * cualquier versión). Se descarga de forma asíncrona desde un proveedor configurable, se guarda en caché,
 * no repite solicitudes y si falla el mensaje sale igualmente sin avatar. Sin dependencia obligatoria de ningún servicio:
 * si el proveedor no responde (o está vacío) simplemente no hay avatar.
 */
final class Avatar {

    private record Entry(long time, List<Component> rows) {
    }

    private static final int MAX_BYTES = 100_000;

    private final SourceChat plugin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<List<Component>>> inflight = new ConcurrentHashMap<>();

    Avatar(SourceChat plugin) {
        this.plugin = plugin;
    }

    boolean enabled() {
        var c = plugin.getConfig();
        return c.getBoolean("avatar.enabled", true) && !c.getString("avatar.url", "").isBlank();
    }

    /** Llama al callback en el hilo principal con las filas del avatar, o null si no hay avatar disponible. */
    void get(Player p, Consumer<List<Component>> cb) {
        String key = key(p);
        long ttl = Math.max(1, plugin.getConfig().getLong("avatar.cache-minutes", 60)) * 60_000L;
        Entry e = cache.get(key);
        if (e != null && System.currentTimeMillis() - e.time() < ttl) {
            cb.accept(e.rows());
            return;
        }
        CompletableFuture<List<Component>> f = inflight.computeIfAbsent(key, k -> CompletableFuture.supplyAsync(() -> fetch(p, k)));
        long timeout = Math.max(500, plugin.getConfig().getLong("avatar.timeout-ms", 3000));
        f.orTimeout(timeout, java.util.concurrent.TimeUnit.MILLISECONDS).whenComplete((rows, err) -> {
            inflight.remove(key);
            List<Component> res = err == null ? rows : null;
            cache.put(key, new Entry(System.currentTimeMillis() - (res == null ? ttl - 60_000L : 0), res));
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> cb.accept(res));
        });
    }

    void clear() {
        cache.clear();
        inflight.clear();
    }

    private String key(Player p) {
        return plugin.profiles().nameMode() ? "n:" + p.getName().toLowerCase() : "u:" + p.getUniqueId();
    }

    private List<Component> fetch(Player p, String key) {
        try {
            String id = plugin.profiles().nameMode() ? URLEncoder.encode(p.getName(), StandardCharsets.UTF_8)
                    : p.getUniqueId().toString().replace("-", "");
            String url = plugin.getConfig().getString("avatar.url", "")
                    .replace("{id}", id).replace("{uuid}", p.getUniqueId().toString().replace("-", ""))
                    .replace("{name}", URLEncoder.encode(p.getName(), StandardCharsets.UTF_8));
            URI uri = URI.create(url);
            if (uri.getScheme() == null || !(uri.getScheme().equals("https") || uri.getScheme().equals("http"))) return null;
            HttpResponse<InputStream> res = http.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(4)).GET().build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            if (res.statusCode() != 200) return null;
            byte[] data;
            try (InputStream in = res.body()) {
                data = in.readNBytes(MAX_BYTES + 1);
            }
            if (data.length > MAX_BYTES) return null;
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(data));
            if (img == null || img.getWidth() > 1024 || img.getHeight() > 1024) return null;
            return rows(img);
        } catch (Exception ex) {
            return null;
        }
    }

    private List<Component> rows(BufferedImage img) {
        int size = Math.max(4, Math.min(16, plugin.getConfig().getInt("avatar.size", 8)));
        String ch = plugin.getConfig().getString("avatar.character", "█");
        if (ch.isEmpty()) ch = "█";
        List<Component> out = new ArrayList<>();
        for (int y = 0; y < size; y++) {
            Component row = Component.empty();
            for (int x = 0; x < size; x++) {
                int px = Math.min(img.getWidth() - 1, x * img.getWidth() / size + img.getWidth() / (size * 2));
                int py = Math.min(img.getHeight() - 1, y * img.getHeight() / size + img.getHeight() / (size * 2));
                int argb = img.getRGB(px, py);
                TextColor c = ((argb >>> 24) & 0xFF) < 128 ? NamedTextColor.DARK_GRAY : TextColor.color(argb & 0xFFFFFF);
                row = row.append(Component.text(ch, c));
            }
            out.add(row);
        }
        return out;
    }
}
