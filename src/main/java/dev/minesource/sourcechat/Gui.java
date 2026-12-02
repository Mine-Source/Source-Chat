package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Menú genérico: un renderer rellena los ítems y asigna acciones; render() lo repinta sin reabrir. */
final class Gui {

    final Player viewer;
    private final Inventory inv;
    private final Consumer<Gui> renderer;
    private final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
    private ItemStack background;
    private ItemStack border;
    private String openSound;
    private final List<Runnable> closers = new ArrayList<>();
    private boolean quiet;

    Gui(Player viewer, Component title, int rows, Consumer<Gui> renderer) {
        this(viewer, title, InventoryType.CHEST, rows, renderer);
    }

    /**
     * type = CHEST usa "rows" filas (1-6); cualquier otro tipo (HOPPER, WORKBENCH, DROPPER...) tiene su tamaño fijo.
     * Si el tipo no se puede crear en este servidor se usa un cofre.
     */
    Gui(Player viewer, Component title, InventoryType type, int rows, Consumer<Gui> renderer) {
        this.viewer = viewer;
        this.renderer = renderer;
        SourceHolder holder = new SourceHolder(SourceHolder.Kind.MENU, this);
        Inventory made;
        if (type != null && type != InventoryType.CHEST && type.isCreatable()) {
            try {
                made = Bukkit.createInventory(holder, type, title);
            } catch (RuntimeException ex) {
                made = Bukkit.createInventory(holder, Math.max(1, Math.min(6, rows)) * 9, title);
            }
        } else {
            made = Bukkit.createInventory(holder, Math.max(1, Math.min(6, rows)) * 9, title);
        }
        this.inv = made;
        holder.inventory(inv);
    }

    /** Sin sonidos automáticos de apertura/click (los juegos ponen los suyos). */
    Gui quiet() {
        this.quiet = true;
        return this;
    }

    /** Se ejecuta una sola vez cuando el jugador cierra este menú (o se le abre otro encima). */
    Gui onClose(Runnable r) {
        closers.add(r);
        return this;
    }

    void closed() {
        List<Runnable> copy = new ArrayList<>(closers);
        closers.clear();
        for (Runnable r : copy) {
            try {
                r.run();
            } catch (RuntimeException ex) {
                org.bukkit.plugin.java.JavaPlugin.getPlugin(SourceChat.class).getLogger().warning("Error al cerrar un menú: " + ex);
            }
        }
    }

    Inventory inventory() {
        return inv;
    }

    int size() {
        return inv.getSize();
    }

    Gui background(Material m) {
        this.background = m == null ? null : Items.filler(m);
        return this;
    }

    /** Marco de relleno (solo menús con filas de 9: cofres, barriles, cofres de ender...). */
    Gui border(Material m) {
        this.border = m == null ? null : Items.filler(m);
        return this;
    }

    /** Sonido propio al abrir ("clave vol pitch"); vacío = el sonido de menú predeterminado. */
    Gui openSound(String spec) {
        this.openSound = spec;
        return this;
    }

    Gui set(int slot, ItemStack it, Consumer<ClickType> action) {
        if (slot < 0 || slot >= inv.getSize()) return this;
        inv.setItem(slot, it);
        if (action != null) actions.put(slot, action);
        else actions.remove(slot);
        return this;
    }

    void render() {
        inv.clear();
        actions.clear();
        renderer.accept(this);
        int size = inv.getSize();
        if (border != null && size % 9 == 0 && size >= 27) {
            int rows = size / 9;
            for (int i = 0; i < size; i++) {
                int r = i / 9, c = i % 9;
                if ((r == 0 || r == rows - 1 || c == 0 || c == 8) && inv.getItem(i) == null) inv.setItem(i, border);
            }
        }
        if (background != null) {
            for (int i = 0; i < inv.getSize(); i++) {
                if (inv.getItem(i) == null) inv.setItem(i, background);
            }
        }
    }

    void open() {
        render();
        viewer.openInventory(inv);
        if (openSound != null && !openSound.isBlank()) Sounds.raw(viewer, openSound);
        else if (!quiet) org.bukkit.plugin.java.JavaPlugin.getPlugin(SourceChat.class).sounds().play(viewer, "menu-open");
    }

    void click(int slot, ClickType type) {
        Consumer<ClickType> a = actions.get(slot);
        if (a != null) {
            if (!quiet) org.bukkit.plugin.java.JavaPlugin.getPlugin(SourceChat.class).sounds().play(viewer, "menu-click");
            a.accept(type);
        }
    }
}
