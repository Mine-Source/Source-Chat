package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.profile.PlayerProfile;
import org.bukkit.profile.PlayerTextures;

import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/** Item metadata helpers using only the Bukkit API available on Spigot. */
final class SpigotItems {
    private SpigotItems() {}

    static ItemStack of(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material == null ? Material.PAPER : material);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;
        if (name != null) meta.setDisplayName(SpigotMessageService.translate(name));
        if (lore != null && !lore.isEmpty())
            meta.setLore(lore.stream().map(SpigotMessageService::translate).toList());
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
        return item;
    }

    static ItemStack glow(ItemStack item, boolean enabled) {
        if (item == null || !enabled) return item;
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.addEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            item.setItemMeta(meta);
        }
        return item;
    }

    static ItemStack filler(Material material) {
        ItemStack item = new ItemStack(material == null ? Material.GRAY_STAINED_GLASS_PANE : material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(" ");
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Accepts a textures.minecraft.net hash, URL or Mojang texture property. */
    static ItemStack head(String texture, String name, List<String> lore) {
        ItemStack item = of(Material.PLAYER_HEAD, name, lore);
        String url = textureUrl(texture);
        if (url == null) return item;
        try {
            URL skin = new URL(url);
            PlayerProfile profile = Bukkit.createPlayerProfile(
                    UUID.nameUUIDFromBytes(url.getBytes(StandardCharsets.UTF_8)), "SourceChat");
            PlayerTextures textures = profile.getTextures();
            textures.setSkin(skin);
            profile.setTextures(textures);
            SkullMeta meta = (SkullMeta) item.getItemMeta();
            if (meta != null) {
                meta.setOwnerProfile(profile);
                item.setItemMeta(meta);
            }
        } catch (IllegalArgumentException | MalformedURLException | LinkageError ignored) {
            // Unsupported profile implementation: retain the normal player head.
        }
        return item;
    }

    private static String textureUrl(String value) {
        if (value == null || value.isBlank()) return null;
        String raw = value.trim();
        try {
            if (raw.startsWith("eyJ")) {
                String json = new String(Base64.getDecoder().decode(raw), StandardCharsets.UTF_8);
                java.util.regex.Matcher matcher = java.util.regex.Pattern
                        .compile("\\\"url\\\"\\s*:\\s*\\\"(https://textures\\.minecraft\\.net/[^\\\"]{1,300})\\\"")
                        .matcher(json);
                return matcher.find() ? matcher.group(1) : null;
            }
            String url = raw.startsWith("http://") || raw.startsWith("https://")
                    ? raw : "https://textures.minecraft.net/texture/" + raw;
            URL parsed = new URL(url);
            return "textures.minecraft.net".equalsIgnoreCase(parsed.getHost()) ? "https://textures.minecraft.net" + parsed.getPath() : null;
        } catch (IllegalArgumentException | MalformedURLException ex) { return null; }
    }
}
