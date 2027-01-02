package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Imágenes dibujadas en el chat con caracteres de bloque coloreados: cabeza (skin) del jugador, una imagen de internet
 * o un archivo de la carpeta images/. Sirve PNG, JPG, BMP y GIF (el chat no se puede animar: de un GIF se muestra el
 * primer fotograma, uno elegido o uno al azar). Todo ocurre fuera del hilo principal, con caché, límite de tamaño,
 * tiempo máximo y protección contra direcciones internas; si algo falla el mensaje sale igualmente sin imagen.
 */
final class Pics {

    /** Cómo se obtiene y se dibuja una imagen junto a un texto. Se lee de una sección YAML (ver joinquit/default.yml). */
    record Spec(boolean enabled, String source, String value, boolean hat, int width, int height, String character,
                String transparent, String frame, boolean right, int gap, int textOffset, boolean everyone,
                List<String> text) {

        /** Lee la sección "image" (o la antigua "avatar"). null = sin imagen. */
        static Spec parse(ConfigurationSection x) {
            if (x == null) return null;
            String src = x.getString("source", "player").toLowerCase(Locale.ROOT).trim();
            if (!src.equals("player") && !src.equals("url") && !src.equals("file")) src = "player";
            return new Spec(x.getBoolean("enabled", false), src, x.getString("value", "").trim(), x.getBoolean("hat", true),
                    clamp(x.getInt("width", 8), 2, 48), clamp(x.getInt("height", src.equals("player") ? 8 : 0), 0, 40),
                    x.getString("character", "█").isEmpty() ? "█" : x.getString("character", "█"),
                    x.getString("transparent-color", "#1E1E1E"), x.getString("frame", "first").toLowerCase(Locale.ROOT).trim(),
                    x.getString("position", "left").equalsIgnoreCase("right"), clamp(x.getInt("gap", 2), 0, 8),
                    clamp(x.getInt("text-offset", 0), 0, 30), x.getString("show-to", "self").equalsIgnoreCase("everyone"),
                    List.copyOf(x.getStringList("text")));
        }

        /** Parte que identifica cómo se dibuja (para la caché). */
        String sig() {
            return width + "x" + height + "|" + character + "|" + transparent + "|" + hat + "|" + frame;
        }
    }

    private record Rendered(long time, List<List<Component>> frames) {
    }

    private static final int MAX_FRAMES = 60;
    private static final int IMAGE_QUEUE_CAPACITY = 128;
    private static final Set<String> EXT = Set.of("png", "jpg", "jpeg", "gif", "bmp");
    private static final Pattern SKIN_URL = Pattern.compile("\"url\"\\s*:\\s*\"([^\"]{1,300})\"");
    private static final Pattern FILE_NAME = Pattern.compile("[A-Za-z0-9._ -]{1,64}");

    private final SourceChat plugin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final ThreadPoolExecutor pool = newImageExecutor();
    private final AtomicBoolean warnedQueueFull = new AtomicBoolean();
    private final Map<String, Rendered> cache = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<Rendered>> inflight = new ConcurrentHashMap<>();

    static ThreadPoolExecutor newImageExecutor() {
        return new ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(IMAGE_QUEUE_CAPACITY), task -> {
                    Thread thread = new Thread(task, "SourceChat-Images");
                    thread.setDaemon(true);
                    return thread;
                }, new ThreadPoolExecutor.AbortPolicy());
    }

    Pics(SourceChat plugin) {
        this.plugin = plugin;
    }

    boolean enabled() {
        return plugin.getConfig().getBoolean("images.enabled", true);
    }

    void clear() {
        inflight.values().forEach(future -> future.cancel(true));
        inflight.clear();
        cache.clear();
    }

    void shutdown() {
        clear();
        pool.shutdownNow();
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    // ------------------------------------------------------------ API pública

    /**
     * Obtiene las filas de la imagen. El callback se ejecuta SIEMPRE en el hilo principal con las filas, o con null si no
     * se pudo obtener la imagen. "p" solo hace falta con source: player.
     */
    void get(Player p, Spec s, Consumer<List<Component>> cb) {
        if (s == null || !s.enabled() || !enabled()) {
            cb.accept(null);
            return;
        }
        final String key;
        final String skin;
        try {
            if (s.source().equals("player")) {
                if (p == null) {
                    cb.accept(null);
                    return;
                }
                skin = skinUrl(p);
                key = "p:" + (plugin.profiles().nameMode() ? p.getName().toLowerCase(Locale.ROOT) : p.getUniqueId().toString())
                        + "|" + (skin == null ? "-" : skin) + "|" + s.sig();
            } else if (s.source().equals("file")) {
                File f = resolveFile(s.value());
                if (f == null) {
                    plugin.getLogger().warning("Imagen: el archivo '" + s.value() + "' no existe o no es válido (usa un nombre simple dentro de plugins/SourceChat/images/).");
                    cb.accept(null);
                    return;
                }
                skin = null;
                key = "f:" + f.getName() + "|" + f.lastModified() + "|" + s.sig();
            } else {
                skin = null;
                key = "u:" + s.value() + "|" + s.sig();
            }
        } catch (RuntimeException ex) {
            cb.accept(null);
            return;
        }
        long ttl = Math.max(1, plugin.getConfig().getLong("images.cache-minutes", 60)) * 60_000L;
        Rendered hit = cache.get(key);
        if (hit != null && System.currentTimeMillis() - hit.time() < ttl) {
            cb.accept(pick(hit, s));
            return;
        }
        final String name = p == null ? "" : p.getName();
        final CompletableFuture<Rendered> f;
        try {
            f = inflight.computeIfAbsent(key, k -> CompletableFuture.supplyAsync(() -> load(s, name, skin), pool));
        } catch (RejectedExecutionException ex) {
            if (warnedQueueFull.compareAndSet(false, true)) {
                plugin.getLogger().warning("SourceChat: cola de imágenes llena; se omiten imágenes temporalmente para proteger el servidor.");
            }
            cb.accept(null);
            return;
        }
        long timeout = Math.max(500, plugin.getConfig().getLong("images.timeout-ms", 4000));
        f.orTimeout(timeout, TimeUnit.MILLISECONDS).whenComplete((res, err) -> {
            inflight.remove(key, f);
            if (cache.size() > 256) cache.clear();
            // Un fallo se recuerda solo 60 s para no insistir en cada entrada.
            cache.put(key, new Rendered(System.currentTimeMillis() - (res == null || err != null ? ttl - 60_000L : 0),
                    err == null && res != null ? res.frames() : List.<List<Component>>of()));
            final List<Component> rows = err == null && res != null ? pick(res, s) : null;
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> cb.accept(rows));
        });
    }

    private static List<Component> pick(Rendered r, Spec s) {
        List<List<Component>> fr = r.frames();
        if (fr.isEmpty()) return null;
        if (s.frame().equals("random")) return fr.get(ThreadLocalRandom.current().nextInt(fr.size()));
        return fr.get(0);
    }

    /** Une las filas de la imagen con las líneas de texto (cada una ya convertida a Component). */
    static Component compose(List<Component> rows, List<Component> text, Spec s, double padRatio) {
        int off = Math.min(s.textOffset(), 30);
        int n = Math.max(rows.size(), text.size() + off);
        String gap = " ".repeat(s.gap());
        String pad = " ".repeat((int) Math.max(1, Math.round(s.width() * Math.max(0.5, Math.min(3.0, padRatio)))));
        Component all = Component.empty();
        for (int i = 0; i < n; i++) {
            Component img = i < rows.size() ? rows.get(i) : Component.text(pad);
            int ti = i - off;
            Component tx = ti >= 0 && ti < text.size() ? text.get(ti) : Component.empty();
            Component row = s.right() ? tx.append(Component.text(gap)).append(img) : img.append(Component.text(gap)).append(tx);
            all = all.append(row);
            if (i < n - 1) all = all.append(Component.newline());
        }
        return all;
    }

    // ------------------------------------------------------------ obtención

    /** Hilo principal: dirección de la skin del jugador según su perfil (null si no tiene). */
    /**
     * Paper profile lookup is isolated in a class loaded by name. Spigot can load Pics
     * without resolving Paper's ProfileProperty type; missing bridge simply uses the
     * configured name-based skin provider.
     */
    private String skinUrl(Player p) {
        try {
            Class<?> bridge = Class.forName("dev.minesource.sourcechat.PaperSkinProfile");
            Object result = bridge.getMethod("skinUrl", Player.class).invoke(null, p);
            return result instanceof String url ? url : null;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            try {
                Class<?> bridge = Class.forName("dev.minesource.sourcechat.SpigotSkinProfile");
                Object result = bridge.getMethod("skinUrl", Player.class).invoke(null, p);
                return result instanceof String url ? url : null;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
                return null;
            }
        }
    }

    private File resolveFile(String name) {
        if (name == null || !FILE_NAME.matcher(name).matches() || name.contains("..")) return null;
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        if (!EXT.contains(ext)) return null;
        try {
            File dir = new File(plugin.getDataFolder(), "images").getCanonicalFile();
            File f = new File(dir, name).getCanonicalFile();
            if (!f.getPath().startsWith(dir.getPath() + File.separator) || !f.isFile()) return null;
            return f;
        } catch (IOException ex) {
            return null;
        }
    }

    /** Hilo asíncrono. null = no se pudo. */
    private Rendered load(Spec s, String playerName, String skin) {
        try {
            long max = Math.max(50, Math.min(4096, plugin.getConfig().getLong("images.max-kb", 1024))) * 1024L;
            if (s.source().equals("player")) {
                BufferedImage face = null;
                if (skin != null) {
                    byte[] data = download(skin, max);
                    List<BufferedImage> frames = decode(data, 1, false);
                    if (!frames.isEmpty()) face = face(frames.get(0), s.hat());
                }
                if (face != null) return new Rendered(System.currentTimeMillis(), List.of(rows(face, s, false)));
                String tpl = plugin.getConfig().getString("images.player-provider", "https://minotar.net/avatar/{name}/64.png");
                if (tpl == null || tpl.isBlank()) return null;
                String url = tpl.replace("{name}", URLEncoder.encode(playerName, StandardCharsets.UTF_8))
                        .replace("<name>", URLEncoder.encode(playerName, StandardCharsets.UTF_8));
                List<BufferedImage> frames = decode(download(url, max), 1, false);
                return frames.isEmpty() ? null : new Rendered(System.currentTimeMillis(), List.of(rows(frames.get(0), s, true)));
            }
            byte[] data;
            if (s.source().equals("file")) {
                File f = resolveFile(s.value());
                if (f == null || f.length() > max) return null;
                data = Files.readAllBytes(f.toPath());
            } else {
                if (!plugin.getConfig().getBoolean("images.allow-urls", true)) return null;
                data = download(s.value(), max);
            }
            boolean all = s.frame().equals("random");
            int want = all ? MAX_FRAMES : frameIndex(s.frame()) + 1;
            List<BufferedImage> frames = decode(data, want, all);
            if (frames.isEmpty()) return null;
            List<List<Component>> out = new ArrayList<>();
            if (all) {
                for (BufferedImage fr : frames) out.add(rows(fr, s, true));
            } else {
                out.add(rows(frames.get(Math.min(frames.size() - 1, frameIndex(s.frame()))), s, true));
            }
            return new Rendered(System.currentTimeMillis(), out);
        } catch (Exception | LinkageError | OutOfMemoryError ex) {
            return null;
        }
    }

    private static int frameIndex(String f) {
        if (f.equals("first") || f.equals("random")) return 0;
        try {
            return clamp(Integer.parseInt(f) - 1, 0, MAX_FRAMES - 1);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** Cara 8×8 de una skin 64×64 (o 64×32) con la capa de sombrero encima. */
    private static BufferedImage face(BufferedImage skin, boolean hat) {
        if (skin.getWidth() < 48 || skin.getHeight() < 16) return null;
        // Las skins HD (128×128...) escalan todas las medidas.
        int k = Math.max(1, skin.getWidth() / 64);
        BufferedImage out = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int base = skin.getRGB((8 + x) * k + k / 2, (8 + y) * k + k / 2) | 0xFF000000;
                int over = hat ? skin.getRGB((40 + x) * k + k / 2, (8 + y) * k + k / 2) : 0;
                out.setRGB(x, y, ((over >>> 24) & 0xFF) >= 128 ? over | 0xFF000000 : base);
            }
        }
        return out;
    }

    // ------------------------------------------------------------ descarga segura

    private byte[] download(String url, long max) throws IOException, InterruptedException {
        URI uri = URI.create(url.trim());
        for (int hop = 0; hop < 4; hop++) {
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http")) || uri.getHost() == null) {
                throw new IOException("dirección no válida");
            }
            checkHost(uri.getHost());
            HttpResponse<InputStream> res = http.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(4))
                    .header("User-Agent", "SourceChat").GET().build(), HttpResponse.BodyHandlers.ofInputStream());
            int code = res.statusCode();
            if (code >= 300 && code < 400) {
                try (InputStream ignored = res.body()) {
                    String loc = res.headers().firstValue("Location").orElse(null);
                    if (loc == null) throw new IOException("redirección sin destino");
                    uri = uri.resolve(loc);
                }
                continue;
            }
            try (InputStream in = res.body()) {
                if (code != 200) throw new IOException("HTTP " + code);
                long len = res.headers().firstValueAsLong("Content-Length").orElse(-1);
                if (len > max) throw new IOException("imagen demasiado grande");
                long deadline = System.nanoTime() + 8_000_000_000L;
                java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int n;
                while ((n = in.read(chunk)) > 0) {
                    buf.write(chunk, 0, n);
                    if (buf.size() > max) throw new IOException("imagen demasiado grande");
                    if (System.nanoTime() > deadline) throw new IOException("descarga demasiado lenta");
                }
                byte[] data = buf.toByteArray();
                if (data.length > max) throw new IOException("imagen demasiado grande");
                return data;
            }
        }
        throw new IOException("demasiadas redirecciones");
    }

    /** Rechaza direcciones internas (localhost, redes privadas, enlace local) para que nadie use el servidor de proxy. */
    private static void checkHost(String host) throws IOException {
        for (InetAddress a : InetAddress.getAllByName(host)) {
            byte[] b = a.getAddress();
            boolean ula = a instanceof Inet6Address && b.length == 16 && (b[0] & 0xFE) == 0xFC;
            if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress()
                    || a.isMulticastAddress() || ula) {
                throw new IOException("dirección interna no permitida");
            }
        }
    }

    // ------------------------------------------------------------ decodificación

    /** Primeros "want" fotogramas ya compuestos (para GIF) o la imagen única. */
    private static List<BufferedImage> decode(byte[] data, int want, boolean all) throws IOException {
        List<BufferedImage> out = new ArrayList<>();
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            if (in == null) return out;
            Iterator<ImageReader> it = ImageIO.getImageReaders(in);
            if (!it.hasNext()) return out;
            ImageReader r = it.next();
            try {
                r.setInput(in, false, false);
                if (r.getWidth(0) > 4096 || r.getHeight(0) > 4096 || (long) r.getWidth(0) * r.getHeight(0) > 4_000_000L) return out;
                boolean gif = r.getFormatName().equalsIgnoreCase("gif");
                if (!gif) {
                    out.add(r.read(0));
                    return out;
                }
                int count;
                try {
                    count = Math.min(MAX_FRAMES, r.getNumImages(true));
                } catch (IOException ex) {
                    count = 1;
                }
                count = Math.max(1, Math.min(count, Math.max(1, want)));
                int sw = r.getWidth(0), sh = r.getHeight(0);
                try {
                    IIOMetadata sm = r.getStreamMetadata();
                    Node root = sm == null ? null : sm.getAsTree("javax_imageio_gif_stream_1.0");
                    Node d = root == null ? null : child(root, "LogicalScreenDescriptor");
                    if (d != null) {
                        sw = Math.max(sw, attr(d, "logicalScreenWidth", sw));
                        sh = Math.max(sh, attr(d, "logicalScreenHeight", sh));
                    }
                } catch (RuntimeException | IOException ignored) {
                    // se usa el tamaño del primer fotograma
                }
                if (sw > 2048 || sh > 2048 || (long) sw * sh > 4_000_000L) return out;
                count = (int) Math.max(1, Math.min(count, 24_000_000L / ((long) sw * sh)));
                BufferedImage canvas = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB);
                for (int i = 0; i < count; i++) {
                    BufferedImage fr = r.read(i);
                    int left = 0, top = 0;
                    String dispose = "none";
                    try {
                        IIOMetadata im = r.getImageMetadata(i);
                        Node root = im == null ? null : im.getAsTree("javax_imageio_gif_image_1.0");
                        if (root != null) {
                            Node desc = child(root, "ImageDescriptor");
                            if (desc != null) {
                                left = attr(desc, "imageLeftPosition", 0);
                                top = attr(desc, "imageTopPosition", 0);
                            }
                            Node gce = child(root, "GraphicControlExtension");
                            if (gce != null && gce.getAttributes().getNamedItem("disposalMethod") != null) {
                                dispose = gce.getAttributes().getNamedItem("disposalMethod").getNodeValue();
                            }
                        }
                    } catch (RuntimeException | IOException ignored) {
                        // sin metadatos: el fotograma se pinta en 0,0
                    }
                    BufferedImage before = dispose.equals("restoreToPrevious") ? copy(canvas) : null;
                    Graphics2D g = canvas.createGraphics();
                    g.drawImage(fr, left, top, null);
                    g.dispose();
                    out.add(copy(canvas));
                    if (dispose.equals("restoreToBackgroundColor")) {
                        Graphics2D c = canvas.createGraphics();
                        c.setComposite(java.awt.AlphaComposite.Clear);
                        c.fillRect(left, top, fr.getWidth(), fr.getHeight());
                        c.dispose();
                    } else if (before != null) {
                        canvas = before;
                    }
                    if (!all && out.size() >= want) break;
                }
                return out;
            } finally {
                r.dispose();
            }
        }
    }

    private static BufferedImage copy(BufferedImage src) {
        BufferedImage c = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = c.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return c;
    }

    private static Node child(Node parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeName().equals(name)) return n;
        }
        return null;
    }

    private static int attr(Node n, String name, int def) {
        NamedNodeMap m = n.getAttributes();
        Node a = m == null ? null : m.getNamedItem(name);
        if (a == null) return def;
        try {
            return Integer.parseInt(a.getNodeValue());
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    // ------------------------------------------------------------ dibujo

    /** Escala la imagen al tamaño pedido y devuelve una fila de texto por línea. */
    private List<Component> rows(BufferedImage img, Spec s, boolean smooth) {
        int iw = img.getWidth(), ih = img.getHeight();
        int w = s.width();
        int h = s.height();
        if (h <= 0) {
            double aspect = Math.max(0.3, Math.min(1.5, plugin.getConfig().getDouble("images.char-aspect", 0.66)));
            h = clamp((int) Math.round(w * (double) ih / iw * aspect), 1, 40);
        }
        TextColor none = TextColor.fromHexString(s.transparent());
        if (none == null) none = TextColor.color(0x1E1E1E);
        String ch = s.character();
        List<Component> out = new ArrayList<>(h);
        for (int y = 0; y < h; y++) {
            Component row = Component.empty();
            TextColor run = null;
            int len = 0;
            for (int x = 0; x <= w; x++) {
                TextColor c = null;
                if (x < w) {
                    int argb = smooth ? average(img, x * iw / w, y * ih / h, Math.max(x * iw / w + 1, (x + 1) * iw / w),
                            Math.max(y * ih / h + 1, (y + 1) * ih / h))
                            : img.getRGB(Math.min(iw - 1, x * iw / w + iw / (2 * w)), Math.min(ih - 1, y * ih / h + ih / (2 * h)));
                    c = ((argb >>> 24) & 0xFF) < 128 ? none : TextColor.color(argb & 0xFFFFFF);
                }
                if (c != null && c.equals(run)) {
                    len++;
                    continue;
                }
                if (run != null) row = row.append(Component.text(ch.repeat(len), run));
                run = c;
                len = 1;
            }
            out.add(row);
        }
        return out;
    }

    /** Promedio de color de un bloque de la imagen original (ponderado por la transparencia). */
    private static int average(BufferedImage img, int x0, int y0, int x1, int y1) {
        x1 = Math.min(img.getWidth(), x1);
        y1 = Math.min(img.getHeight(), y1);
        long a = 0, r = 0, g = 0, b = 0, n = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int p = img.getRGB(x, y);
                int al = (p >>> 24) & 0xFF;
                a += al;
                r += (long) ((p >> 16) & 0xFF) * al;
                g += (long) ((p >> 8) & 0xFF) * al;
                b += (long) (p & 0xFF) * al;
                n++;
            }
        }
        if (n == 0 || a == 0) return 0;
        return (int) (a / n) << 24 | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a);
    }
}
