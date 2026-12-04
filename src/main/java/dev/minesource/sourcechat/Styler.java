package dev.minesource.sourcechat;

import java.text.Normalizer;
import java.util.Locale;

/** Utilidades de texto: quitar etiquetas MiniMessage y crear ids seguros. */
final class Styler {

    private Styler() {
    }

    /** Texto visible sin etiquetas MiniMessage, recortado. */
    static String plain(String s, int max) {
        String t = s.replaceAll("<[^>]*>", "").trim();
        return t.length() > max ? t.substring(0, max).trim() : t;
    }

    static String slug(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (n.length() > 24) n = n.substring(0, 24).replaceAll("-+$", "");
        return n.isEmpty() ? "item" : n;
    }
}
