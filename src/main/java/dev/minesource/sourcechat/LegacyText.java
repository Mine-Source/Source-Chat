package dev.minesource.sourcechat;

import java.util.regex.Pattern;

/**
 * Conversión pura de códigos legacy a etiquetas MiniMessage.
 * No depende de Bukkit ni Adventure; puede reutilizarse desde adaptadores de plataforma.
 */
final class LegacyText {

    private static final Pattern HEX = Pattern.compile("&#([A-Fa-f0-9]{6})");

    private LegacyText() {
    }

    static String toMini(String input) {
        if (input == null || (input.indexOf('&') < 0 && input.indexOf('§') < 0)) return input;
        String value = input.replace('§', '&');
        value = HEX.matcher(value).replaceAll("<#$1>");
        StringBuilder out = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            if (current == '&' && i + 1 < value.length()) {
                String tag = tag(Character.toLowerCase(value.charAt(i + 1)));
                if (tag != null) {
                    out.append(tag);
                    i++;
                    continue;
                }
            }
            out.append(current);
        }
        return out.toString();
    }

    private static String tag(char code) {
        return switch (code) {
            case '0' -> "<black>";
            case '1' -> "<dark_blue>";
            case '2' -> "<dark_green>";
            case '3' -> "<dark_aqua>";
            case '4' -> "<dark_red>";
            case '5' -> "<dark_purple>";
            case '6' -> "<gold>";
            case '7' -> "<gray>";
            case '8' -> "<dark_gray>";
            case '9' -> "<blue>";
            case 'a' -> "<green>";
            case 'b' -> "<aqua>";
            case 'c' -> "<red>";
            case 'd' -> "<light_purple>";
            case 'e' -> "<yellow>";
            case 'f' -> "<white>";
            case 'k' -> "<obfuscated>";
            case 'l' -> "<bold>";
            case 'm' -> "<strikethrough>";
            case 'n' -> "<underlined>";
            case 'o' -> "<italic>";
            case 'r' -> "<reset>";
            default -> null;
        };
    }
}
