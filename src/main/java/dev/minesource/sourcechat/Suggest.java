package dev.minesource.sourcechat;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;

import java.util.Collection;
import java.util.Locale;

/** Ayudas anti-errores: "¿quisiste decir...?" para claves mal escritas y comprobación de sonidos. */
final class Suggest {

    private Suggest() {
    }

    /** La opción más parecida (distancia ≤ 2) o null. */
    static String closest(String typed, Collection<String> options) {
        String t = typed.toLowerCase(Locale.ROOT);
        String best = null;
        int bestD = 3;
        for (String o : options) {
            int d = distance(t, o.toLowerCase(Locale.ROOT));
            if (d < bestD) {
                bestD = d;
                best = o;
            }
        }
        return best;
    }

    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int c = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + c);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    /**
     * ¿Es un sonido válido? Acepta "clave vol tono". Los sonidos de resource packs (con otro espacio de nombres)
     * se dan por buenos porque no se pueden comprobar.
     */
    static boolean soundOk(String spec) {
        if (spec == null || spec.isBlank() || spec.equalsIgnoreCase("none")) return true;
        String[] a = spec.trim().split("\\s+");
        try {
            if (a.length > 1) Float.parseFloat(a[1]);
            if (a.length > 2) Float.parseFloat(a[2]);
        } catch (NumberFormatException ex) {
            return false;
        }
        NamespacedKey k = NamespacedKey.fromString(a[0].toLowerCase(Locale.ROOT));
        if (k == null) return false;
        if (!k.getNamespace().equals(NamespacedKey.MINECRAFT)) return true;
        return Registry.SOUNDS.get(k) != null;
    }
}
