package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.metadata.MetadataValue;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lector desacoplado de cosméticos publicados por otros plugins.
 *
 * Contrato: metadatos sourcecosmetics:prefix, :tag, :namecolor, :chatcolor,
 * :joinmsg y :quitmsg con texto MiniMessage restringido.
 *
 * Bukkit Metadata se lee en el hilo principal y se copia a una caché inmutable:
 * AsyncChatEvent puede consultar esta caché sin acceder a la API de metadata desde
 * su hilo asíncrono. Los cambios se sincronizan con /sourcechat refresh.
 */
final class Cosmo {

    static final String PREFIX = "prefix";
    static final String TAG = "tag";
    static final String NAMECOLOR = "namecolor";
    static final String CHATCOLOR = "chatcolor";
    static final String JOINMSG = "joinmsg";
    static final String QUITMSG = "quitmsg";
    static final String JOINTITLE = "jointitle";
    static final String JOINTITLE_SUBTITLE = "jointitle:subtitle";
    static final String JOINTITLE_AUDIENCE = "jointitle:audience";

    private static final String KEY = "sourcecosmetics:";
    private static final int MAX = 600;
    private static final String[] TYPES = {
            PREFIX, TAG, NAMECOLOR, CHATCOLOR, JOINMSG, QUITMSG,
            JOINTITLE, JOINTITLE_SUBTITLE, JOINTITLE_AUDIENCE
    };
    private static final Map<UUID, Map<String, String>> CACHE = new ConcurrentHashMap<>();

    private Cosmo() {
    }

    /** Actualiza los metadatos en el hilo principal y publica una instantánea segura para lectura concurrente. */
    static void refresh(Player p) {
        if (p == null || !Bukkit.isPrimaryThread()) return;
        Map<String, String> values = new HashMap<>();
        for (String type : TYPES) {
            try {
                for (MetadataValue value : p.getMetadata(KEY + type)) {
                    String text = value.asString();
                    if (text != null && !text.isBlank()) {
                        values.put(type, text.length() > MAX ? text.substring(0, MAX) : text);
                        break;
                    }
                }
            } catch (RuntimeException ignored) {
                // Un metadato inválido no debe romper el chat.
            }
        }
        UUID id = p.getUniqueId();
        if (values.isEmpty()) CACHE.remove(id);
        else CACHE.put(id, Map.copyOf(values));
    }

    static void refreshAll() {
        if (!Bukkit.isPrimaryThread()) return;
        for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
    }

    static void clear(Player p) {
        if (p != null) CACHE.remove(p.getUniqueId());
    }

    /** Solo lee una instantánea inmutable; no consulta Bukkit Metadata desde hilos asíncronos. */
    static String value(Player p, String type) {
        if (p == null || type == null) return null;
        Map<String, String> values = CACHE.get(p.getUniqueId());
        return values == null ? null : values.get(type);
    }

    static Component component(Player p, String type) {
        String v = value(p, type);
        if (v == null) return null;
        try {
            return Text.SAFE.deserialize(v);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** El cosmético seguido de un espacio, o vacío. */
    static Component slot(Player p, String type) {
        Component c = component(p, type);
        return c == null ? Component.empty() : c.append(Component.space());
    }

    record JoinTitle(String title, String subtitle, String audience) {}

    static JoinTitle joinTitle(Player p) {
        String title = value(p, JOINTITLE);
        if (title == null || title.isBlank()) return null;
        return new JoinTitle(title, value(p, JOINTITLE_SUBTITLE),
                java.util.Objects.toString(value(p, JOINTITLE_AUDIENCE), "self"));
    }

    static String chatStyle(Player p) {
        return value(p, CHATCOLOR);
    }

    static String nameStyle(Player p) {
        return value(p, NAMECOLOR);
    }

    /** Mensaje de entrada/salida personalizado, con el placeholder <player> resuelto de forma segura. */
    static Component message(Player p, String type, Component name) {
        String v = value(p, type);
        if (v == null) return null;
        try {
            return Text.SAFE.deserialize(v, Placeholder.component("player", name));
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
