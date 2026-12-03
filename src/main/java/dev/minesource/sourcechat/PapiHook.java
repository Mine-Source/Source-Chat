package dev.minesource.sourcechat;

import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.entity.Player;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Aislado en su propia clase: solo se carga si PlaceholderAPI está instalado. */
final class PapiHook {

    private static final Pattern TOKEN = Pattern.compile("%[^%\\s<>]{1,80}%");

    private PapiHook() {
    }

    static String apply(Player player, String text) {
        return PlaceholderAPI.setPlaceholders(player, text);
    }

    /**
     * Resuelve placeholders de PlaceholderAPI uno a uno y escapa las etiquetas MiniMessage del resultado:
     * un valor controlado por un jugador (apodo, nombre de mundo...) nunca puede inyectar click/hover.
     * Los códigos legacy (&amp;a, &amp;#rrggbb) siguen funcionando porque se convierten después.
     */
    static String safe(Player player, String text) {
        if (text == null || text.indexOf('%') < 0) return text;
        Matcher m = TOKEN.matcher(text);
        StringBuilder sb = new StringBuilder(text.length() + 16);
        while (m.find()) {
            String token = m.group();
            String res = PlaceholderAPI.setPlaceholders(player, token);
            if (res == null || res.equals(token)) res = token;
            else res = Text.MM.escapeTags(res);
            m.appendReplacement(sb, Matcher.quoteReplacement(res));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
