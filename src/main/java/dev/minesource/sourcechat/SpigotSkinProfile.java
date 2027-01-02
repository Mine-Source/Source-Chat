package dev.minesource.sourcechat;

import org.bukkit.entity.Player;
import org.bukkit.profile.PlayerProfile;
import org.bukkit.profile.PlayerTextures;

import java.net.URL;

/** Bukkit-profile skin lookup for Spigot; never references Paper profile classes. */
final class SpigotSkinProfile {
    private SpigotSkinProfile() {}

    static String skinUrl(Player player) {
        try {
            PlayerProfile profile = player.getPlayerProfile();
            PlayerTextures textures = profile.getTextures();
            URL skin = textures.getSkin();
            if (skin == null || !"textures.minecraft.net".equalsIgnoreCase(skin.getHost())) return null;
            return "https://textures.minecraft.net" + skin.getPath();
        } catch (RuntimeException | LinkageError ignored) {
            return null;
        }
    }
}
