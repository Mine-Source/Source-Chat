package dev.minesource.sourcechat;

import org.bukkit.entity.Player;

import java.util.List;

/**
 * Canal de chat.
 *
 * @param display    texto MiniMessage del placeholder &lt;channel&gt; del formato
 * @param permission permiso para escribir y ver el canal ("" = todos)
 * @param radius     radio en bloques (-1 = sin límite)
 * @param worldOnly  solo jugadores del mismo mundo que quien escribe
 * @param shortcut   prefijo para escribir rápido en el canal (ej. "!"), "" = ninguno
 * @param format     formato propio del canal ("" = usa los formatos generales)
 * @param worlds     mundos donde se puede usar el canal (vacío = todos)
 * @param cooldown   segundos extra entre mensajes en este canal (0 = ninguno)
 */
record Channel(String id, String display, String permission, int radius, boolean worldOnly,
               String shortcut, String format, List<String> worlds, int cooldown) {

    boolean canUse(Player who) {
        if (!permission.isEmpty() && !who.hasPermission(permission)) return false;
        return worlds.isEmpty() || worlds.contains(who.getWorld().getName());
    }
}
