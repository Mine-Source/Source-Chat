package dev.minesource.sourcechat;

import org.bukkit.Material;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.function.Consumer;

/**
 * Complete Bukkit-only surface for Spigot-facing UI consumers. It deliberately
 * exposes no Paper or Adventure types, so a platform-neutral module can build
 * inventories, items, player heads and effects without linking Paper classes.
 */
final class SpigotPlatform {
    private final SourceChat plugin;

    SpigotPlatform(SourceChat plugin) {
        this.plugin = plugin;
    }

    SpigotGui chest(Player viewer, String title, int rows, Consumer<SpigotGui> renderer) {
        return new SpigotGui(plugin, viewer, title, rows, renderer);
    }

    SpigotGui inventory(Player viewer, String title, InventoryType type, int rows,
                        Consumer<SpigotGui> renderer) {
        return new SpigotGui(plugin, viewer, title, type, rows, renderer);
    }

    ItemStack item(Material material, String name, List<String> lore) {
        return SpigotItems.of(material, name, lore);
    }

    ItemStack head(String texture, String name, List<String> lore) {
        return SpigotItems.head(texture, name, lore);
    }

    ItemStack glow(ItemStack item, boolean enabled) {
        return SpigotItems.glow(item, enabled);
    }

    String skinUrl(Player player) {
        return SpigotSkinProfile.skinUrl(player);
    }

    void title(Player player, String title, String subtitle, int fadeIn, int stay, int fadeOut) {
        SpigotFx.title(plugin, player, title, subtitle, fadeIn, stay, fadeOut);
    }

    void actionbar(Player player, String template) {
        SpigotFx.actionbar(plugin, player, template);
    }

    void bossbar(Player player, String text, BarColor color, BarStyle style, int seconds) {
        SpigotFx.bossbar(plugin, player, text, color, style, seconds);
    }

    void toast(Player player, String text) {
        SpigotFx.toast(player, text);
    }
}
