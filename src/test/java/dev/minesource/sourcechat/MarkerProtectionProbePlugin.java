package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.Plugin;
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

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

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
                runDeathDropProbes(player, passed);
                scheduleRespawnProbe(player, passed);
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

    private void runDeathDropProbes(Player player, List<String> passed) {
        try {
            Map<UUID, String> states = attachmentStates();
            UUID transaction = UUID.fromString("00000000-0000-0000-0000-000000000001");
            states.put(transaction, "marked");
            List<ItemStack> activeDrops = new ArrayList<>();
            activeDrops.add(marked(Material.DIAMOND));
            PlayerDeathEvent activeDeath = new PlayerDeathEvent(player,
                    DamageSource.builder(DamageType.GENERIC).build(), activeDrops, 0, null, true);
            Bukkit.getPluginManager().callEvent(activeDeath);
            if (!activeDeath.getDrops().isEmpty()) {
                throw new IllegalStateException("death-drop-active-transaction was not removed");
            }
            passed.add("death-drop-active-transaction");

            states.put(transaction, "claimed");
            List<ItemStack> terminalDrops = new ArrayList<>();
            terminalDrops.add(marked(Material.DIAMOND));
            PlayerDeathEvent terminalDeath = new PlayerDeathEvent(player,
                    DamageSource.builder(DamageType.GENERIC).build(), terminalDrops, 0, null, true);
            Bukkit.getPluginManager().callEvent(terminalDeath);
            if (terminalDeath.getDrops().size() != 1 || markerValue(terminalDeath.getDrops().get(0)) != null) {
                throw new IllegalStateException("death-drop-terminal-marker was not stripped");
            }
            passed.add("death-drop-terminal-marker");
            states.remove(transaction);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("could not inspect SourceMail transaction state for death probes", ex);
        }
    }

    private void scheduleRespawnProbe(Player player, List<String> passed) {
        try {
            Set<UUID> blocked = blockedAttachmentPlayers();
            blocked.remove(player.getUniqueId());
            player.getInventory().setItemInMainHand(marked(Material.DIAMOND));
            PlayerRespawnEvent respawn = new PlayerRespawnEvent(player, player.getLocation(),
                    false, false, false, PlayerRespawnEvent.RespawnReason.PLUGIN);
            Bukkit.getPluginManager().callEvent(respawn);
            Bukkit.getScheduler().runTaskLater(this, () -> {
                try {
                    if (markerValue(player.getInventory().getItemInMainHand()) != null) {
                        throw new IllegalStateException("respawn did not remove an orphan marker from the inventory");
                    }
                    if (blocked.contains(player.getUniqueId())) {
                        throw new IllegalStateException("respawn did not verify the repaired playerdata snapshot");
                    }
                    passed.add("respawn-orphan-marker-recovery");
                    String result = String.join(",", passed);
                    player.sendMessage("MARKER_PROTECTION_PASS=" + result);
                    getLogger().info("MARKER_PROTECTION_PASS=" + result);
                } catch (RuntimeException ex) {
                    player.sendMessage("MARKER_PROTECTION_FAIL=" + ex.getMessage());
                    getLogger().severe("MARKER_PROTECTION_FAIL=" + ex.getMessage());
                }
            }, 10L);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("could not inspect SourceMail state for respawn probe", ex);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<UUID, String> attachmentStates() throws ReflectiveOperationException {
        Object mail = sourceMailService();
        Field field = mail.getClass().getDeclaredField("attachmentStates");
        field.setAccessible(true);
        return (Map<UUID, String>) field.get(mail);
    }

    @SuppressWarnings("unchecked")
    private Set<UUID> blockedAttachmentPlayers() throws ReflectiveOperationException {
        Object mail = sourceMailService();
        Field field = mail.getClass().getDeclaredField("blockedAttachmentPlayers");
        field.setAccessible(true);
        return (Set<UUID>) field.get(mail);
    }

    private Object sourceMailService() throws ReflectiveOperationException {
        Plugin sourceChat = Bukkit.getPluginManager().getPlugin("SourceChat");
        if (sourceChat == null) throw new IllegalStateException("SourceChat plugin is not loaded");
        Method getter = sourceChat.getClass().getDeclaredMethod("mail");
        getter.setAccessible(true);
        return getter.invoke(sourceChat);
    }

    private String markerValue(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(marker, PersistentDataType.STRING);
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
