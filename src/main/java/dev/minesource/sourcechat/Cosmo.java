package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.metadata.MetadataValue;

import java.util.List;

/**
 * Lector de cosméticos de otros plugins. SourceChat no tiene tienda: si instalas SourceCosmetics (o cualquier plugin que
 * publique los mismos metadatos), esos cosméticos se ven en el chat, el tab y los mensajes de entrada/salida.
 * <p>
 * Contrato (sin depender de ningún .jar): metadatos del jugador <code>sourcecosmetics:prefix</code>, <code>:tag</code>,
 * <code>:namecolor</code>, <code>:chatcolor</code>, <code>:joinmsg</code> y <code>:quitmsg</code> con texto MiniMessage.
 * Todo se interpreta con MiniMessage restringido (solo colores y estilos): un metadato nunca puede ejecutar comandos.
 * Si no hay ninguno, todo funciona igual sin cosméticos.
 */
final class Cosmo {

    static final String PREFIX = "prefix";
    static final String TAG = "tag";
    static final String NAMECOLOR = "namecolor";
    static final String CHATCOLOR = "chatcolor";
    static final String JOINMSG = "joinmsg";
    static final String QUITMSG = "quitmsg";

    private static final String KEY = "sourcecosmetics:";
    private static final int MAX = 600;

    private Cosmo() {
    }

    /** Valor MiniMessage del cosmético o null. Seguro desde cualquier hilo. */
    static String value(Player p, String type) {
        if (p == null) return null;
        try {
            List<MetadataValue> list = p.getMetadata(KEY + type);
            for (MetadataValue v : list) {
                String s = v.asString();
                if (s != null && !s.isBlank()) return s.length() > MAX ? s.substring(0, MAX) : s;
            }
        } catch (RuntimeException ignored) {
            // metadato raro de otro plugin: se ignora
        }
        return null;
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

    /** Estilo MiniMessage de color de chat (null = ninguno). */
    static String chatStyle(Player p) {
        return value(p, CHATCOLOR);
    }

    /** Estilo MiniMessage de color de nombre (null = ninguno). */
    static String nameStyle(Player p) {
        return value(p, NAMECOLOR);
    }

    /** Mensaje de entrada/salida personalizado, con &lt;player&gt; ya resuelto (null = ninguno). */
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
