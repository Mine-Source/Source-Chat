package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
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
    private final List<Runnable> closers = new ArrayList<>();
    private boolean quiet;

    Gui(Player viewer, Component title, int rows, Consumer<Gui> renderer) {
        this.viewer = viewer;
        this.renderer = renderer;
        SourceHolder holder = new SourceHolder(SourceHolder.Kind.MENU, this);
        this.inv = Bukkit.createInventory(holder, rows * 9, title);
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
        if (background != null) {
            for (int i = 0; i < inv.getSize(); i++) {
                if (inv.getItem(i) == null) inv.setItem(i, background);
            }
        }
    }

    void open() {
        render();
        viewer.openInventory(inv);
        if (!quiet) org.bukkit.plugin.java.JavaPlugin.getPlugin(SourceChat.class).sounds().play(viewer, "menu-open");
    }

    void click(int slot, ClickType type) {
        Consumer<ClickType> a = actions.get(slot);
        if (a != null) {
            if (!quiet) org.bukkit.plugin.java.JavaPlugin.getPlugin(SourceChat.class).sounds().play(viewer, "menu-click");
            a.accept(type);
        }
    }
}
