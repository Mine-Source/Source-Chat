package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;
import org.bukkit.command.CommandSender;

/** Utilidades de texto: MiniMessage completo (config) y MiniMessage restringido (jugadores). */
public final class Text {

    /** Para textos de la configuración (admin de confianza). */
    public static final MiniMessage MM = MiniMessage.miniMessage();

    /** Para texto escrito por jugadores: solo colores, estilos, degradados y arcoíris. Sin click/hover. */
    public static final MiniMessage SAFE = MiniMessage.builder()
            .tags(TagResolver.resolver(
                    StandardTags.color(),
                    StandardTags.decorations(),
                    StandardTags.gradient(),
                    StandardTags.rainbow(),
                    StandardTags.reset()))
            .build();

    private Text() {
    }

    /** Convierte el texto de un jugador a Component respetando su permiso sourcechat.minimessage. */
    public static Component user(CommandSender sender, String raw) {
        return sender.hasPermission("sourcechat.minimessage") ? SAFE.deserialize(raw) : Component.text(raw);
    }

    /** Convierte códigos legacy (&a, &#rrggbb, §a) a MiniMessage sin duplicar el parser. */
    public static String legacyToMini(String s) {
        return LegacyText.toMini(s);
    }
}
