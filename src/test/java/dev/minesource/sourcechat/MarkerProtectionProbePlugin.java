package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Test-only companion plugin. Functional CI builds it as a separate temporary JAR.
 * It is never included in the SourceChat production artifact.
 */
public final class MarkerProtectionProbePlugin extends JavaPlugin {
    private NamespacedKey marker;

    @Override
    public void onEnable() {
        marker = new NamespacedKey("sourcechat", "mail-transaction");
        if (getCommand("markprobe") != null) getCommand("markprobe").setExecutor((sender, command, label, args) -> {
            if (!(sender instanceof Player player)) return true;
            try {
                List<String> passed = runProbes(player);
                player.sendMessage("MARKER_PROTECTION_PASS=" + String.join(",", passed));
                getLogger().info("MARKER_PROTECTION_PASS=" + String.join(",", passed));
            } catch (RuntimeException ex) {
                player.sendMessage("MARKER_PROTECTION_FAIL=" + ex.getMessage());
                getLogger().severe("MARKER_PROTECTION_FAIL=" + ex.getMessage());
                throw ex;
            }
            return true;
        });
    }

    private List<String> runProbes(Player player) {
        List<String> passed = new ArrayList<>();
        ItemStack originalCursor = player.getItemOnCursor();
        ItemStack originalMain = player.getInventory().getItemInMainHand();
        ItemStack originalOffhand = player.getInventory().getItemInOffHand();
        ItemStack originalHotbarZero = player.getInventory().getItem(0);
        ItemStack originalEnderZero = player.getEnderChest().getItem(0);

        ItemStack tagged = marked(Material.DIAMOND);
        Inventory chest = Bukkit.createInventory(player, InventoryType.CHEST);
        chest.setItem(0, tagged.clone());
        player.openInventory(chest);
        InventoryClickEvent shift = new InventoryClickEvent(player.getOpenInventory(),
                InventoryType.SlotType.CONTAINER, 0, ClickType.SHIFT_LEFT,
                InventoryAction.MOVE_TO_OTHER_INVENTORY);
        expectCancelled(shift, "shift-click");
        passed.add("shift-click");

        chest.clear();
        chest.setItem(0, new ItemStack(Material.PAPER));
        player.getInventory().setItem(0, tagged.clone());
        InventoryClickEvent numberKey = new InventoryClickEvent(player.getOpenInventory(),
                InventoryType.SlotType.CONTAINER, 0, ClickType.NUMBER_KEY,
                InventoryAction.HOTBAR_SWAP, 0);
        expectCancelled(numberKey, "number-key-hotbar");
        passed.add("number-key-hotbar");

        InventoryDragEvent drag = new InventoryDragEvent(player.getOpenInventory(),
                null, tagged.clone(), false, Map.of(1, tagged.clone()));
        expectCancelled(drag, "drag");
        passed.add("drag");

        Inventory ender = player.getEnderChest();
        ender.setItem(0, tagged.clone());
        player.openInventory(ender);
        InventoryClickEvent enderClick = new InventoryClickEvent(player.getOpenInventory(),
                InventoryType.SlotType.CONTAINER, 0, ClickType.SHIFT_LEFT,
                InventoryAction.MOVE_TO_OTHER_INVENTORY);
        expectCancelled(enderClick, "ender-chest");
        passed.add("ender-chest");

        Inventory source = Bukkit.createInventory(null, InventoryType.CHEST);
        Inventory hopper = Bukkit.createInventory(null, InventoryType.HOPPER);
        InventoryMoveItemEvent move = new InventoryMoveItemEvent(source, tagged.clone(), hopper, false);
        expectCancelled(move, "hopper-move");
        passed.add("hopper-move");

        Item dropped = player.getWorld().dropItem(player.getLocation(), tagged.clone());
        try {
            expectCancelled(new InventoryPickupItemEvent(hopper, dropped), "inventory-pickup");
            passed.add("inventory-pickup");
            expectCancelled(new EntityPickupItemEvent(player, dropped, 0), "entity-pickup");
            passed.add("entity-pickup");
            expectCancelled(new PlayerDropItemEvent(player, dropped), "player-drop");
            passed.add("player-drop");
        } finally {
            dropped.remove();
        }

        expectCancelled(new PlayerSwapHandItemsEvent(player, tagged.clone(), new ItemStack(Material.AIR)), "swap-hands");
        passed.add("swap-hands");

        expectCancelled(new PlayerInteractEvent(player, Action.RIGHT_CLICK_AIR, tagged.clone(),
                null, BlockFace.UP, EquipmentSlot.HAND), "interact");
        passed.add("interact");

        player.getInventory().setItemInMainHand(tagged.clone());
        ArmorStand stand = player.getWorld().spawn(player.getLocation(), ArmorStand.class);
        try {
            expectCancelled(new PlayerInteractEntityEvent(player, stand), "interact-entity");
            passed.add("interact-entity");
        } finally {
            stand.remove();
        }

        expectCancelled(new PlayerItemDamageEvent(player, tagged.clone(), 1, 1), "item-damage");
        passed.add("item-damage");
        expectCancelled(new PlayerItemConsumeEvent(player, tagged.clone(), EquipmentSlot.HAND), "consume");
        passed.add("consume");

        player.closeInventory();
        player.setItemOnCursor(originalCursor);
        player.getInventory().setItemInMainHand(originalMain);
        player.getInventory().setItemInOffHand(originalOffhand);
        player.getInventory().setItem(0, originalHotbarZero);
        ender.setItem(0, originalEnderZero);
        return List.copyOf(passed);
    }

    private ItemStack marked(Material material) {
        ItemStack item = new ItemStack(material);
        var meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(marker, PersistentDataType.STRING,
                "00000000-0000-0000-0000-000000000001");
        item.setItemMeta(meta);
        return item;
    }

    private void expectCancelled(Cancellable event, String name) {
        Bukkit.getPluginManager().callEvent((Event) event);
        if (!event.isCancelled()) throw new IllegalStateException(name + " was not cancelled by SourceMail");
    }
}
