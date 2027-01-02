package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.InventoryHolder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Spigot-native inventory surface. Titles are legacy strings and no Adventure
 * type is resolved while this adapter is loaded.
 */
final class SpigotGui implements InventoryHolder {
    private final SourceChat plugin;
    private final Player viewer;
    private final Consumer<SpigotGui> renderer;
    private final Inventory inventory;
    private final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
    private final List<Runnable> closers = new ArrayList<>();
    private ItemStack background;
    private ItemStack border;
    private boolean quiet;
    private String openSound;

    SpigotGui(SourceChat plugin, Player viewer, String title, int rows, Consumer<SpigotGui> renderer) {
        this(plugin, viewer, title, InventoryType.CHEST, rows, renderer);
    }

    SpigotGui(SourceChat plugin, Player viewer, String title, InventoryType type, int rows, Consumer<SpigotGui> renderer) {
        this.plugin = plugin;
        this.viewer = viewer;
        this.renderer = renderer;
        Inventory made;
        int size = Math.max(1, Math.min(6, rows)) * 9;
        if (type != null && type != InventoryType.CHEST && type.isCreatable()) {
            try { made = Bukkit.createInventory(this, type, SpigotMessageService.translate(title)); }
            catch (RuntimeException ex) { made = Bukkit.createInventory(this, size, SpigotMessageService.translate(title)); }
        } else made = Bukkit.createInventory(this, size, SpigotMessageService.translate(title));
        this.inventory = made;
    }

    Player viewer() { return viewer; }
    SpigotGui quiet() { quiet = true; return this; }
    SpigotGui onClose(Runnable action) { if (action != null) closers.add(action); return this; }
    void closed() {
        List<Runnable> copy = new ArrayList<>(closers);
        closers.clear();
        for (Runnable action : copy) try { action.run(); } catch (RuntimeException ex) {
            Bukkit.getLogger().warning("SourceChat Spigot menu close callback failed: " + ex.getMessage());
        }
    }
    SpigotGui background(Material material) { background = material == null ? null : SpigotItems.filler(material); return this; }
    SpigotGui border(Material material) { border = material == null ? null : SpigotItems.filler(material); return this; }
    SpigotGui openSound(String sound) { openSound = sound; return this; }
    SpigotGui set(int slot, ItemStack item, Consumer<ClickType> action) {
        if (slot < 0 || slot >= inventory.getSize()) return this;
        inventory.setItem(slot, item);
        if (action == null) actions.remove(slot); else actions.put(slot, action);
        return this;
    }
    void render() {
        inventory.clear();
        actions.clear();
        renderer.accept(this);
        int size = inventory.getSize();
        if (border != null && size % 9 == 0 && size >= 27) {
            int rows = size / 9;
            for (int slot = 0; slot < size; slot++) {
                int row = slot / 9, col = slot % 9;
                if ((row == 0 || row == rows - 1 || col == 0 || col == 8) && inventory.getItem(slot) == null)
                    inventory.setItem(slot, border);
            }
        }
        if (background != null) for (int slot = 0; slot < size; slot++)
            if (inventory.getItem(slot) == null) inventory.setItem(slot, background);
    }
    void open() {
        render();
        viewer.openInventory(inventory);
        if (openSound != null && !openSound.isBlank()) Sounds.raw(viewer, openSound);
        else if (!quiet && plugin.sounds() != null) plugin.sounds().play(viewer, "menu-open");
    }
    void click(int slot, ClickType click) {
        Consumer<ClickType> action = actions.get(slot);
        if (action != null) {
            if (!quiet && plugin.sounds() != null) plugin.sounds().play(viewer, "menu-click");
            action.accept(click);
        }
    }
    @Override public Inventory getInventory() { return inventory; }
}
