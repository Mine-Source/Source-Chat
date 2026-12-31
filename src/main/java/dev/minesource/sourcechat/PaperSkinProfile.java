package dev.minesource.sourcechat;

import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.entity.Player;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Paper-only bridge. Keep this class out of static references from shared code:
 * Spigot can then load the image renderer and fall back to the configured provider.
 */
public final class PaperSkinProfile {
    private static final Pattern SKIN_URL = Pattern.compile("\\\"url\\\"\\s*:\\s*\\\"([^\\\"]{1,300})\\\"");

    private PaperSkinProfile() {
    }

    public static String skinUrl(Player player) {
        try {
            for (ProfileProperty property : player.getPlayerProfile().getProperties()) {
                if (!property.getName().equals("textures")) continue;
                String json = new String(Base64.getDecoder().decode(property.getValue()), StandardCharsets.UTF_8);
                Matcher matcher = SKIN_URL.matcher(json);
                if (!matcher.find()) continue;
                URI uri = URI.create(matcher.group(1));
                if ("textures.minecraft.net".equalsIgnoreCase(uri.getHost())) {
                    return "https://textures.minecraft.net" + uri.getRawPath();
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Perfil sin texturas o API no disponible: se usa el proveedor por nombre.
        }
        return null;
    }
}
