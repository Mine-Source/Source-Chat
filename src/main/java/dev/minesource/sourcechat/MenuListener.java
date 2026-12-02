package dev.minesource.sourcechat;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.util.Locale;

/** Protege los inventarios de SourceChat y enruta los clicks a su menú. */
final class MenuListener implements Listener {

    private final SourceChat plugin;

    MenuListener(SourceChat plugin) {
        this.plugin = plugin;
    }

    /**
     * Comandos propios de los menús (open-command en menus/*.yml). Solo se atienden si ese comando no existe ya en el
     * servidor, para no tapar comandos de otros plugins.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onMenuCommand(PlayerCommandPreprocessEvent e) {
        MenuFile mf = plugin.menuFile();
        if (mf == null) return;
        String msg = e.getMessage();
        if (msg.length() < 2 || msg.charAt(0) != '/') return;
        int sp = msg.indexOf(' ');
        String label = (sp < 0 ? msg.substring(1) : msg.substring(1, sp)).toLowerCase(Locale.ROOT);
        if (label.indexOf(':') >= 0) return;
        String menu = mf.byCommand(label);
        if (menu == null || org.bukkit.Bukkit.getCommandMap().getCommand(label) != null) return;
        e.setCancelled(true);
        mf.open(e.getPlayer(), menu);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof SourceHolder h)) return;
        e.setCancelled(true);
        if (h.gui != null && e.getWhoClicked() instanceof Player
                && e.getClickedInventory() == e.getView().getTopInventory()) {
            h.gui.click(e.getSlot(), e.getClick());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof SourceHolder) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder(false) instanceof SourceHolder h && h.gui != null) h.gui.closed();
    }
}
