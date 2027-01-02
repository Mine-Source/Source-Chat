package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * SourceMail: persistent offline mailbox. All state transitions are serialized on the
 * server thread and committed by atomic file replacement before success is reported.
 * Messages and optional item attachments are persisted with bounded, recoverable transactions.
 */
final class MailService implements TabExecutor, Listener {
    private record Mail(UUID id, UUID senderId, String sender, UUID recipientId, String recipient,
                        String subject, String body, long createdAt, boolean read, boolean senderDeleted) {
        Mail withRead(boolean value) {
            return new Mail(id, senderId, sender, recipientId, recipient, subject, body, createdAt, value, senderDeleted);
        }

        Mail withSenderDeleted(boolean value) {
            return new Mail(id, senderId, sender, recipientId, recipient, subject, body, createdAt, read, value);
        }
    }

    private final SourceChat plugin;
    private final Path file;
    private final List<Mail> messages = new ArrayList<>();
    private final Map<UUID, Long> lastSend = new HashMap<>();
    private final Map<UUID, String> attachments = new HashMap<>();
    private final Map<UUID, String> attachmentStates = new HashMap<>();
    private final NamespacedKey transactionMarker;
    private final PlayerDataCommitVerifier playerDataCommitVerifier;
    private final Set<UUID> blockedAttachmentPlayers = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private boolean storageHealthy = true;

    MailService(SourceChat plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("mail.yml");
        this.transactionMarker = new NamespacedKey(plugin, "mail-transaction");
        this.playerDataCommitVerifier = new PlayerDataCommitVerifier(plugin);
        load();
    }

    void reloadStorage() {
        messages.clear();
        attachments.clear();
        attachmentStates.clear();
        // Reloading storage must not reset live sender cooldowns; otherwise /sourcechat reload
        // becomes a trivial way to bypass the anti-flood protection.
        storageHealthy = true;
        load();
        if (storageHealthy) {
            for (Player player : org.bukkit.Bukkit.getOnlinePlayers()) recoverPendingTransactions(player);
        }
    }

    private void load() {
        if (!Files.exists(file)) return;
        List<Mail> loadedMessages = new ArrayList<>();
        Map<UUID, String> loadedAttachments = new HashMap<>();
        Map<UUID, String> loadedStates = new HashMap<>();
        try {
            if (!Files.isRegularFile(file)) {
                storageHealthy = false;
                plugin.getLogger().severe("mail.yml no es un archivo regular; SourceMail queda en solo lectura para preservar los datos.");
                return;
            }
            long fileSize = Files.size(file);
            if (!validSnapshotSize(fileSize)) {
                storageHealthy = false;
                plugin.getLogger().severe(fileSize == 0L
                        ? "mail.yml está vacío; SourceMail se desactiva para no interpretar una posible truncación como un buzón nuevo."
                        : "mail.yml supera 16 MiB; SourceMail se desactiva para evitar consumo excesivo de memoria.");
                return;
            }

            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
            Object rawMessages = yaml.get("messages");
            if (!validMessageRows(rawMessages)) {
                storageHealthy = false;
                plugin.getLogger().severe("mail.yml contiene filas inválidas, UUID ausentes/inválidos o IDs duplicados; SourceMail se desactiva para no sobrescribir datos posiblemente dañados.");
                return;
            }

            List<Map<?, ?>> root = yaml.getMapList("messages");
            Set<UUID> seenMessageIds = new HashSet<>();
            long totalAttachmentBytes = 0L;
            for (Map<?, ?> row : root) {
                try {
                    UUID id = UUID.fromString(String.valueOf(row.get("id")));
                    if (!seenMessageIds.add(id)) throw new IllegalArgumentException("ID de mensaje duplicado");

                    UUID from = UUID.fromString(String.valueOf(row.get("sender-id")));
                    UUID to = UUID.fromString(String.valueOf(row.get("recipient-id")));
                    String rawSender = row.get("sender") instanceof String value ? value : null;
                    String rawRecipient = row.get("recipient") instanceof String value ? value : null;
                    String rawSubject = row.get("subject") instanceof String value ? value : null;
                    String rawBody = row.get("body") instanceof String value ? value : null;
                    if (rawSender == null || rawRecipient == null || rawSubject == null || rawBody == null) {
                        throw new IllegalArgumentException("faltan campos de texto obligatorios");
                    }
                    String sender = bounded(rawSender, 16);
                    String recipient = bounded(rawRecipient, 16);
                    String subject = bounded(rawSubject, 64);
                    String body = bounded(rawBody, 1000);
                    if (!rawSender.equals(sender) || !rawRecipient.equals(recipient)
                            || !rawSubject.equals(subject) || !rawBody.equals(body)
                            || !validPlayerName(sender) || !validPlayerName(recipient)
                            || !validContent(subject, body, 1000)) {
                        throw new IllegalArgumentException("nombre, asunto o cuerpo inválido o fuera de límites");
                    }

                    Object createdValue = row.get("created-at");
                    if (!(createdValue instanceof Number) && !(createdValue instanceof String)) {
                        throw new IllegalArgumentException("created-at ausente o inválido");
                    }
                    long created = Long.parseLong(String.valueOf(createdValue));
                    if (created < 0L) throw new IllegalArgumentException("created-at negativo");

                    Object readValue = row.get("read");
                    if (!(readValue instanceof Boolean read)) {
                        throw new IllegalArgumentException("read ausente o inválido");
                    }
                    Object senderDeletedValue = row.get("sender-deleted");
                    boolean senderDeleted = false;
                    if (senderDeletedValue != null) {
                        if (!(senderDeletedValue instanceof Boolean value)) {
                            throw new IllegalArgumentException("sender-deleted inválido");
                        }
                        senderDeleted = value;
                    }

                    Object state = row.get("attachment-state");
                    if (state != null && !(state instanceof String)) {
                        throw new IllegalArgumentException("estado de adjunto inválido");
                    }
                    String status = state instanceof String value ? value : "";
                    Object attachment = row.get("attachment");
                    if (attachment != null) {
                        if (!(attachment instanceof String encoded) || encoded.isBlank()) {
                            throw new IllegalArgumentException("adjunto serializado inválido");
                        }
                        if (encoded.length() > 90_000) throw new IllegalArgumentException("adjunto supera el límite almacenado");
                        byte[] bytes = Base64.getDecoder().decode(encoded);
                        if (bytes.length > 65_536) throw new IllegalArgumentException("adjunto supera 64 KiB");
                        totalAttachmentBytes += bytes.length;
                        if (totalAttachmentBytes > maxTotalAttachmentBytes()) {
                            throw new IllegalArgumentException("el buzón supera mail.max-total-attachment-bytes");
                        }
                        ItemStack decodedAttachment = ItemStack.deserializeBytes(bytes);
                        if (!validAttachmentItem(decodedAttachment)) {
                            throw new IllegalArgumentException("adjunto vacío o inválido");
                        }
                        if (!List.of("prepared", "marked", "committed", "claim-prepared", "claim-added").contains(status)) {
                            throw new IllegalArgumentException("estado de adjunto inválido");
                        }
                        loadedAttachments.put(id, encoded);
                    } else if (!status.isBlank() && !status.equals("claimed") && !status.equals("aborted")) {
                        throw new IllegalArgumentException("transacción de adjunto sin objeto serializado");
                    }

                    loadedMessages.add(new Mail(id, from, sender, to, recipient, subject, body,
                            created, read, senderDeleted));
                    if (!status.isBlank()) loadedStates.put(id, status);
                } catch (RuntimeException ex) {
                    storageHealthy = false;
                    plugin.getLogger().severe("Mensaje dañado en mail.yml; SourceMail queda en solo lectura para preservar el buzón: " + ex.getMessage());
                    break;
                }
            }

            if (!storageHealthy) return;
            loadedMessages.sort(Comparator.comparingLong(Mail::createdAt));
            if (loadedMessages.size() > maxMessagesTotal()) {
                storageHealthy = false;
                plugin.getLogger().severe("mail.yml contiene más mensajes que mail.max-total; aumenta el límite para conservarlos. SourceMail queda en solo lectura.");
                return;
            }

            // Publish only after the entire snapshot passed validation; never expose partial mailbox data.
            messages.addAll(loadedMessages);
            attachments.putAll(loadedAttachments);
            attachmentStates.putAll(loadedStates);
        } catch (IOException | RuntimeException ex) {
            storageHealthy = false;
            plugin.getLogger().severe("SourceMail no puede leer mail.yml; el correo se desactiva para evitar sobrescribir datos: " + ex.getMessage());
        }
    }

    static boolean validAttachmentItem(ItemStack item) {
        return item != null && validAttachmentPayload(item.getType().name(), item.getAmount());
    }

    static boolean validAttachmentPayload(String materialName, int amount) {
        return materialName != null && !materialName.isBlank()
                && !materialName.equalsIgnoreCase("AIR")
                && !materialName.toUpperCase(java.util.Locale.ROOT).endsWith("_AIR")
                && amount > 0;
    }

    static boolean validSnapshotSize(long size) {
        return size > 0L && size <= 16L * 1024L * 1024L;
    }

    /** Reject malformed YAML list entries before getMapList can silently omit them. */
    static boolean validMessageRows(Object rawMessages) {
        if (!(rawMessages instanceof List<?> rows)) return false;
        java.util.Set<UUID> ids = new HashSet<>();
        for (Object row : rows) {
            if (!(row instanceof Map<?, ?> map)) return false;
            Object rawId = map.get("id");
            if (!(rawId instanceof String value)) return false;
            try {
                if (!ids.add(UUID.fromString(value))) return false;
            } catch (IllegalArgumentException ex) {
                return false;
            }
        }
        return true;
    }

    static boolean removeDeathDropForRecovery(String state) {
        return "marked".equals(state) || "committed".equals(state)
                || "claim-prepared".equals(state) || "claim-added".equals(state);
    }

    static String recoveryOutcome(String state, boolean markerFound) {
        if (state == null) return "invalid";
        return switch (state) {
            case "prepared" -> "abort";
            case "marked" -> markerFound ? "abort" : "committed";
            case "claim-prepared" -> markerFound ? "claimed" : "committed";
            // claim-added is only persisted after playerdata was verified with the transaction marker.
            // If that marker is absent, the inventory outcome is ambiguous: never re-offer the escrowed item.
            case "claim-added" -> markerFound ? "claimed" : "invalid";
            case "committed" -> markerFound ? "claimed" : "pending";
            case "claimed", "aborted" -> "clean";
            default -> "invalid";
        };
    }

    static boolean terminalAttachmentState(String state) {
        return "claimed".equals(state) || "aborted".equals(state);
    }

    private ItemStack marked(ItemStack source, UUID transactionId) {
        ItemStack copy = source.clone();
        var meta = copy.getItemMeta();
        if (meta == null) throw new IllegalArgumentException("El objeto no admite metadatos de transacción");
        meta.getPersistentDataContainer().set(transactionMarker, PersistentDataType.STRING, transactionId.toString());
        copy.setItemMeta(meta);
        return copy;
    }

    private String markerValue(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(transactionMarker, PersistentDataType.STRING);
    }

    private boolean hasTransactionMarker(ItemStack item) {
        return markerValue(item) != null;
    }

    static boolean blocksMarkedInventoryClick(boolean currentItemMarked, boolean cursorMarked,
                                               boolean hotbarItemMarked) {
        return currentItemMarked || cursorMarked || hotbarItemMarked;
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        ItemStack hotbar = event.getHotbarButton() >= 0
                ? player.getInventory().getItem(event.getHotbarButton()) : null;
        if (blocksMarkedInventoryClick(hasTransactionMarker(event.getCurrentItem()),
                hasTransactionMarker(event.getCursor()), hasTransactionMarker(hotbar))) event.setCancelled(true);
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (hasTransactionMarker(event.getOldCursor())) event.setCancelled(true);
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onInventoryMove(InventoryMoveItemEvent event) {
        if (hasTransactionMarker(event.getItem())) event.setCancelled(true);
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onInventoryPickup(InventoryPickupItemEvent event) {
        if (hasTransactionMarker(event.getItem().getItemStack())) event.setCancelled(true);
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onEntityPickup(EntityPickupItemEvent event) {
        if (hasTransactionMarker(event.getItem().getItemStack())) event.setCancelled(true);
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (hasTransactionMarker(event.getItemDrop().getItemStack())) event.setCancelled(true);
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (hasTransactionMarker(event.getMainHandItem()) || hasTransactionMarker(event.getOffHandItem()))
            event.setCancelled(true);
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        if (hasTransactionMarker(event.getItem())) event.setCancelled(true);
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        if (hasTransactionMarker(player.getInventory().getItemInMainHand())
                || hasTransactionMarker(player.getInventory().getItemInOffHand())) event.setCancelled(true);
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onShootBow(EntityShootBowEvent event) {
        if (event.getEntity() instanceof Player && hasTransactionMarker(event.getBow())) event.setCancelled(true);
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onItemDamage(PlayerItemDamageEvent event) {
        if (hasTransactionMarker(event.getItem())) event.setCancelled(true);
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (hasTransactionMarker(event.getItem())) event.setCancelled(true);
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        org.bukkit.Bukkit.getScheduler().runTask(plugin,
                () -> recoverPendingTransactions(event.getPlayer()));
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        var iterator = event.getDrops().iterator();
        while (iterator.hasNext()) {
            ItemStack drop = iterator.next();
            String raw = markerValue(drop);
            if (raw == null) continue;
            UUID transactionId;
            try { transactionId = UUID.fromString(raw); }
            catch (IllegalArgumentException ex) { continue; }
            String state = attachmentStates.get(transactionId);
            if (removeDeathDropForRecovery(state)) {
                iterator.remove();
            } else {
                var meta = drop.getItemMeta();
                meta.getPersistentDataContainer().remove(transactionMarker);
                drop.setItemMeta(meta);
            }
        }
    }

    private java.util.Set<UUID> orphanMarkerIds(Player player) {
        java.util.Set<UUID> orphaned = new java.util.HashSet<>();
        for (ItemStack item : player.getInventory().getStorageContents()) collectOrphanMarker(item, orphaned);
        for (ItemStack item : player.getInventory().getArmorContents()) collectOrphanMarker(item, orphaned);
        collectOrphanMarker(player.getInventory().getItemInOffHand(), orphaned);
        return orphaned;
    }

    private void collectOrphanMarker(ItemStack item, java.util.Set<UUID> orphaned) {
        String raw = markerValue(item);
        if (raw == null) return;
        try {
            UUID id = UUID.fromString(raw);
            if (!attachmentStates.containsKey(id)) orphaned.add(id);
        } catch (IllegalArgumentException ignored) {
            // Malformed markers are handled as an unverifiable playerdata snapshot.
        }
    }

    private boolean hasMarker(Player player, UUID transactionId) {
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (transactionId.toString().equals(markerValue(item))) return true;
        }
        for (ItemStack item : player.getInventory().getArmorContents()) {
            if (transactionId.toString().equals(markerValue(item))) return true;
        }
        return transactionId.toString().equals(markerValue(player.getInventory().getItemInOffHand()));
    }

    private void removeMarker(Player player, UUID transactionId) {
        ItemStack[] storage = player.getInventory().getStorageContents();
        for (int i = 0; i < storage.length; i++) {
            ItemStack item = storage[i];
            if (transactionId.toString().equals(markerValue(item))) {
                var meta = item.getItemMeta();
                meta.getPersistentDataContainer().remove(transactionMarker);
                item.setItemMeta(meta);
                storage[i] = item;
            }
        }
        player.getInventory().setStorageContents(storage);

        ItemStack[] armor = player.getInventory().getArmorContents();
        for (int i = 0; i < armor.length; i++) {
            ItemStack item = armor[i];
            if (transactionId.toString().equals(markerValue(item))) {
                var meta = item.getItemMeta();
                meta.getPersistentDataContainer().remove(transactionMarker);
                item.setItemMeta(meta);
                armor[i] = item;
            }
        }
        player.getInventory().setArmorContents(armor);

        ItemStack offhand = player.getInventory().getItemInOffHand();
        if (transactionId.toString().equals(markerValue(offhand))) {
            var meta = offhand.getItemMeta();
            meta.getPersistentDataContainer().remove(transactionMarker);
            offhand.setItemMeta(meta);
            player.getInventory().setItemInOffHand(offhand);
        }
    }

    private Map<UUID, Integer> currentMarkerExpectations(Player player) {
        Map<UUID, Integer> result = new HashMap<>();
        for (ItemStack item : player.getInventory().getStorageContents()) addMarkerExpectation(result, item);
        for (ItemStack item : player.getInventory().getArmorContents()) addMarkerExpectation(result, item);
        addMarkerExpectation(result, player.getInventory().getItemInOffHand());
        return result;
    }

    private boolean hasMalformedTransactionMarker(Player player) {
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (hasMalformedMarkerValue(item)) return true;
        }
        for (ItemStack item : player.getInventory().getArmorContents()) {
            if (hasMalformedMarkerValue(item)) return true;
        }
        return hasMalformedMarkerValue(player.getInventory().getItemInOffHand());
    }

    private boolean hasMalformedMarkerValue(ItemStack item) {
        String raw = markerValue(item);
        if (raw == null) return false;
        try {
            UUID.fromString(raw);
            return false;
        } catch (IllegalArgumentException ex) {
            return true;
        }
    }

    private void addMarkerExpectation(Map<UUID, Integer> expected, ItemStack item) {
        String raw = markerValue(item);
        if (raw == null) return;
        try {
            expected.putIfAbsent(UUID.fromString(raw), item.getAmount());
        } catch (IllegalArgumentException ex) {
            // The verifier rejects malformed marker UUIDs directly from the on-disk NBT.
        }
    }

    private void savePlayerDataVerified(Player player, Map<UUID, Integer> expectedMarkers,
                                        Map<Material, Long> expectedMaterialTotals) {
        PlayerDataCommitVerifier.Verification result = playerDataCommitVerifier.saveAndVerify(
                player, expectedMarkers, expectedMaterialTotals);
        UUID playerId = player.getUniqueId();
        if (!result.verified()) {
            blockedAttachmentPlayers.add(playerId);
            plugin.getLogger().severe("SourceMail no pudo verificar playerdata para " + playerId
                    + "; se bloquean nuevas transacciones de adjuntos para este jugador: " + result.reason());
            throw new IllegalStateException("No se pudo verificar el guardado de playerdata: " + result.reason());
        }
        blockedAttachmentPlayers.remove(playerId);
    }

    private static long inventoryMaterialCount(Player player, Material material) {
        long total = 0L;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item != null && item.getType() == material) total += item.getAmount();
        }
        for (ItemStack item : player.getInventory().getArmorContents()) {
            if (item != null && item.getType() == material) total += item.getAmount();
        }
        ItemStack offhand = player.getInventory().getItemInOffHand();
        if (offhand != null && offhand.getType() == material) total += offhand.getAmount();
        return total;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!storageHealthy) return;
        Player player = event.getPlayer();
        recoverPendingTransactions(player);
        if (!enabled() || !player.hasPermission("sourcechat.mail.use")) return;
        long unreadCount = unread(plugin.profiles().id(player));
        if (unreadCount > 0) tell(player, "mail-unread-on-join", Placeholder.unparsed("count", String.valueOf(unreadCount)));
    }

    /** Resolves interrupted sender escrow/recipient claims before the player can interact. */
    private void recoverPendingTransactions(Player player) {
        if (!storageHealthy) return;
        if (hasMalformedTransactionMarker(player)) {
            blockedAttachmentPlayers.add(player.getUniqueId());
            plugin.getLogger().severe("SourceMail encontró un marcador de transacción inválido en el inventario de "
                    + player.getUniqueId() + "; se bloquean las operaciones de adjuntos hasta una revisión segura.");
            return;
        }
        if (blockedAttachmentPlayers.contains(player.getUniqueId())) {
            try {
                savePlayerDataVerified(player, currentMarkerExpectations(player), Map.of());
            } catch (IllegalStateException ex) {
                plugin.getLogger().warning("SourceMail mantiene bloqueadas las transacciones de adjuntos para "
                        + player.getUniqueId() + " hasta poder verificar su playerdata.");
                return;
            }
        }
        java.util.Set<UUID> orphanMarkers = orphanMarkerIds(player);
        if (!orphanMarkers.isEmpty()) {
            for (UUID transactionId : orphanMarkers) removeMarker(player, transactionId);
            Map<UUID, Integer> expectedAbsent = new HashMap<>();
            orphanMarkers.forEach(id -> expectedAbsent.put(id, 0));
            try {
                savePlayerDataVerified(player, expectedAbsent, Map.of());
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("SourceMail no pudo confirmar la limpieza de marcadores huérfanos: " + ex.getMessage());
                return;
            }
        }
        if (attachmentStates.isEmpty()) return;
        boolean changed = false;
        java.util.Set<UUID> terminalToClear = new java.util.HashSet<>();
        List<Mail> committedNotifications = new ArrayList<>();
        for (var entry : new HashMap<>(attachmentStates).entrySet()) {
            UUID transactionId = entry.getKey();
            Mail mail = messages.stream().filter(m -> m.id().equals(transactionId)).findFirst().orElse(null);
            if (mail == null) {
                // No descartar el estado mientras otro jugador pueda conservar el marcador.
                if (hasMarker(player, transactionId)) {
                    attachments.remove(transactionId);
                    terminalToClear.add(transactionId);
                }
                continue;
            }
            String state = entry.getValue();
            UUID playerId = plugin.profiles().id(player);
            boolean senderTransaction = state.equals("prepared") || state.equals("marked") || state.equals("aborted");
            if (senderTransaction && !mail.senderId().equals(playerId)) continue;
            if (!senderTransaction && !mail.recipientId().equals(playerId)) continue;
            boolean marker = hasMarker(player, transactionId);
            String outcome = recoveryOutcome(state, marker);
            switch (outcome) {
                case "abort" -> {
                    attachments.remove(transactionId);
                    if (marker) {
                        // Persistir el estado terminal antes de quitar el marcador del playerdata.
                        attachmentStates.put(transactionId, "aborted");
                        terminalToClear.add(transactionId);
                    } else {
                        attachmentStates.remove(transactionId);
                    }
                    changed = true;
                }
                case "committed" -> {
                    attachmentStates.put(transactionId, "committed");
                    changed = true;
                    if (state.equals("marked")) committedNotifications.add(mail);
                }
                case "pending" -> {
                    // A committed attachment is waiting in the recipient mailbox; keep it claimable.
                }
                case "claimed" -> {
                    attachments.remove(transactionId);
                    attachmentStates.put(transactionId, "claimed");
                    terminalToClear.add(transactionId);
                    changed = true;
                }
                case "clean" -> {
                    if (terminalAttachmentState(state)) {
                        attachments.remove(transactionId);
                        terminalToClear.add(transactionId);
                    }
                }
                default -> {
                    storageHealthy = false;
                    plugin.getLogger().severe("Estado de transacción SourceMail desconocido para " + transactionId + ": " + state);
                }
            }
        }
        // Primero se confirma mail.yml. Si falla, los marcadores permanecen y la recuperación se puede repetir.
        if (changed) {
            try {
                save();
            } catch (IllegalStateException ex) {
                blockedAttachmentPlayers.add(player.getUniqueId());
                plugin.getLogger().severe("SourceMail no pudo guardar la recuperación de adjuntos; los marcadores se conservan para reintentar.");
                return;
            }
        }
        // Los eventos públicos se emiten solo después de que mail.yml confirmó la transacción.
        for (Mail mail : committedNotifications) {
            org.bukkit.Bukkit.getPluginManager().callEvent(new SourceMailReceivedEvent(
                    mail.senderId(), mail.sender(), mail.recipientId(), mail.recipient(),
                    mail.subject(), true));
            Player recipient = org.bukkit.Bukkit.getPlayer(mail.recipientId());
            if (enabled() && recipient != null) tell(recipient, "mail-new", Placeholder.unparsed("player", mail.sender()));
        }
        if (!terminalToClear.isEmpty()) {
            for (UUID transactionId : terminalToClear) removeMarker(player, transactionId);
            Map<UUID, Integer> expectedAbsent = new HashMap<>();
            terminalToClear.forEach(id -> expectedAbsent.put(id, 0));
            try {
                savePlayerDataVerified(player, expectedAbsent, Map.of());
            } catch (RuntimeException ex) {
                plugin.getLogger().severe("SourceMail no pudo confirmar la limpieza de marcadores; el estado terminal se conserva para reintentar: " + ex.getMessage());
                return;
            }
            for (UUID transactionId : terminalToClear) attachmentStates.remove(transactionId);
            try {
                save();
            } catch (IllegalStateException ex) {
                blockedAttachmentPlayers.add(player.getUniqueId());
                plugin.getLogger().severe("SourceMail no pudo cerrar los estados terminales; se limpiarán en la próxima recuperación.");
            }
        }
    }

    private ItemStack attachment(UUID id) {
        String encoded = attachments.get(id);
        if (encoded == null || !"committed".equals(attachmentStates.get(id))) return null;
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);
            if (bytes.length > 65_536) return null;
            ItemStack item = ItemStack.deserializeBytes(bytes);
            return validAttachmentItem(item) ? item : null;
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Adjunto dañado en SourceMail " + id + ": " + ex.getMessage());
            return null;
        }
    }

    private Component label(Player who, String key, TagResolver... tags) {
        return Text.MM.deserialize(plugin.settings().raw(who, key), TagResolver.resolver(tags));
    }

    private void tell(CommandSender who, String key, TagResolver... tags) {
        who.sendMessage(plugin.messages().msg(who, key, tags));
    }

    static String bounded(String value, int max) {
        if (value == null) return "";
        String clean = value.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", "").trim();
        return clean.length() > max ? clean.substring(0, max) : clean;
    }

    static boolean validContent(String subject, String body, int maxBodyLength) {
        return subject != null && !subject.isBlank() && subject.length() <= 64
                && body != null && !body.isBlank() && maxBodyLength >= 1 && body.length() <= maxBodyLength;
    }

    static boolean validPlayerName(String name) {
        return name != null && name.matches("[A-Za-z0-9_]{3,16}");
    }

    static int boundedLimit(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private boolean enabled() {
        return plugin.settings().module("mail");
    }

    private int maxPerPlayer() {
        return boundedLimit(plugin.getConfig().getInt("mail.max-per-player", 50), 5, 200);
    }

    private int maxMessagesTotal() {
        return boundedLimit(plugin.getConfig().getInt("mail.max-total", 5000), 100, 5000);
    }

    private int maxBody() {
        return boundedLimit(plugin.getConfig().getInt("mail.max-body-length", 500), 50, 1000);
    }

    static int boundedAttachmentLimit(int configured) {
        return boundedLimit(configured, 1024, 65_536);
    }

    static int boundedTotalAttachmentBytes(int configured) {
        return boundedLimit(configured, 65_536, 4_194_304);
    }

    private int maxTotalAttachmentBytes() {
        return boundedTotalAttachmentBytes(plugin.getConfig().getInt("mail.max-total-attachment-bytes", 4_194_304));
    }

    private long storedAttachmentBytes() {
        long total = 0L;
        for (String encoded : attachments.values()) {
            try { total += Base64.getDecoder().decode(encoded).length; }
            catch (IllegalArgumentException ex) { return Long.MAX_VALUE; }
        }
        return total;
    }

    /** Remaining cooldown using System.nanoTime semantics, including wrap-around-safe subtraction. */
    static long cooldownRemainingNanos(Long lastSendNanos, long nowNanos, long cooldownNanos) {
        if (lastSendNanos == null || cooldownNanos <= 0L) return 0L;
        long elapsed = nowNanos - lastSendNanos;
        if (elapsed < 0L) return cooldownNanos; // clock sample moved backwards or invalid interval
        return elapsed >= cooldownNanos ? 0L : cooldownNanos - elapsed;
    }

    private long cooldownNanos() {
        return boundedLimit(plugin.getConfig().getInt("mail.cooldown-seconds", 10), 0, 3600) * 1_000_000_000L;
    }

    private void save() {
        if (!storageHealthy) throw new IllegalStateException("Almacenamiento de SourceMail no disponible");
        YamlConfiguration yaml = new YamlConfiguration();
        List<java.util.Map<String, Object>> rows = new ArrayList<>();
        for (Mail m : messages) {
            java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("id", m.id().toString());
            row.put("sender-id", m.senderId().toString());
            row.put("sender", m.sender());
            row.put("recipient-id", m.recipientId().toString());
            row.put("recipient", m.recipient());
            row.put("subject", m.subject());
            row.put("body", m.body());
            row.put("created-at", m.createdAt());
            row.put("read", m.read());
            row.put("sender-deleted", m.senderDeleted());
            String attachment = attachments.get(m.id());
            if (attachment != null) row.put("attachment", attachment);
            String state = attachmentStates.get(m.id());
            if (state != null) row.put("attachment-state", state);
            rows.add(row);
        }
        yaml.set("messages", rows);
        Path tmp = file.resolveSibling("mail.yml.tmp");
        try {
            String serialized = yaml.saveToString();
            if (serialized.getBytes(StandardCharsets.UTF_8).length > 16L * 1024L * 1024L)
                throw new IOException("mail.yml superaría el límite seguro de 16 MiB");
            Files.createDirectories(file.getParent());
            writeAtomically(tmp, file, serialized.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            storageHealthy = false;
            try { Files.deleteIfExists(tmp); } catch (IOException ignored) { }
            plugin.getLogger().severe("SourceMail no pudo guardar mail.yml; se bloquean nuevas operaciones: " + ex.getMessage());
            throw new IllegalStateException("No se pudo guardar el correo. Se desactivaron las operaciones para proteger los datos.");
        }
    }

    /**
     * Write the complete snapshot to a sibling temp file, force its contents to stable storage,
     * then replace the live file. Directory forcing is best-effort because some platforms do not
     * expose directory handles through FileChannel.
     */
    @FunctionalInterface
    interface SnapshotObserver {
        void reached(String phase) throws IOException;
    }

    static void writeAtomically(Path temporary, Path destination, byte[] content) throws IOException {
        writeAtomically(temporary, destination, content, phase -> { });
    }

    /**
     * Observer overload is package-private so tests can terminate a child JVM at durable
     * transaction boundaries. Production callers use the no-op observer above.
     */
    static void writeAtomically(Path temporary, Path destination, byte[] content,
                                SnapshotObserver observer) throws IOException {
        Path parent = destination.toAbsolutePath().getParent();
        if (parent == null || !temporary.toAbsolutePath().getParent().equals(parent)) {
            throw new IOException("El archivo temporal debe estar junto al destino");
        }
        Files.createDirectories(parent);
        try (FileChannel channel = FileChannel.open(temporary,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            int split = content.length / 2;
            ByteBuffer firstHalf = ByteBuffer.wrap(content, 0, split);
            while (firstHalf.hasRemaining()) channel.write(firstHalf);
            observer.reached("TEMP_FILE_PARTIAL_WRITE");
            ByteBuffer secondHalf = ByteBuffer.wrap(content, split, content.length - split);
            while (secondHalf.hasRemaining()) channel.write(secondHalf);
            observer.reached("TEMP_FILE_WRITTEN");
            channel.force(true);
        }
        observer.reached("TEMP_FILE_FORCED");
        try {
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
            throw new IOException("El sistema de archivos no admite reemplazo atómico del buzón.", ex);
        }
        observer.reached("DESTINATION_REPLACED");
        try (FileChannel directory = FileChannel.open(parent, StandardOpenOption.READ)) {
            directory.force(true);
        } catch (IOException | UnsupportedOperationException ignored) {
            // File contents were forced before replacement; directory fsync is not portable.
        }
    }

    boolean sendFromApi(UUID senderId, String senderName, UUID recipientId, String recipientName,
                        String subject, String body) {
        if (!org.bukkit.Bukkit.isPrimaryThread()) throw new IllegalStateException("SourceMail API must be called on the server thread");
        if (!enabled() || !storageHealthy) return false;
        if (senderId == null || recipientId == null || senderId.equals(recipientId)
                || !validPlayerName(senderName) || !validPlayerName(recipientName)) return false;
        if (plugin.getConfig().getBoolean("mail.block-muted-senders", true)
                && plugin.profiles().get(senderId).muted()) return false;
        long now = System.nanoTime();
        long cooldown = cooldownNanos();
        long retention = Math.max(cooldown, 60_000_000_000L);
        lastSend.entrySet().removeIf(entry -> now - entry.getValue() >= retention);
        Long last = lastSend.get(senderId);
        if (cooldownRemainingNanos(last, now, cooldown) > 0L) return false;
        Profile recipientProfile = plugin.profiles().get(recipientId);
        if (!canReceive(recipientProfile.messages, recipientProfile.ignored.contains(senderId), false)) return false;
        String safeSubject = bounded(subject, 64);
        String safeBody = bounded(body, maxBody());
        if (safeSubject.isBlank() || subject == null || subject.length() > 64 || safeBody.isBlank() || body == null || body.length() > maxBody()) return false;
        if (messages.stream().filter(m -> m.recipientId().equals(recipientId)).count() >= maxPerPlayer()
                || messages.size() >= maxMessagesTotal()) return false;
        Mail mail = new Mail(UUID.randomUUID(), senderId, senderName, recipientId, recipientName,
                safeSubject, safeBody, System.currentTimeMillis(), false, false);
        messages.add(mail);
        try {
            save();
        } catch (IllegalStateException ex) {
            messages.remove(mail);
            return false;
        }
        lastSend.put(senderId, now);
        org.bukkit.entity.Player online = org.bukkit.Bukkit.getPlayer(recipientId);
        if (online != null) {
            tell(online, "mail-new", Placeholder.unparsed("player", senderName));
            online.playSound(online.getLocation(), "block.note_block.pling", 0.7f, 1.4f);
        }
        org.bukkit.Bukkit.getPluginManager().callEvent(new SourceMailReceivedEvent(
                senderId, senderName, recipientId, recipientName, safeSubject, false));
        return true;
    }

    boolean claimAttachmentFromApi(Player recipient, UUID mailId) {
        if (!org.bukkit.Bukkit.isPrimaryThread()) throw new IllegalStateException("SourceMail API must be called on the server thread");
        if (recipient == null || mailId == null || !enabled() || !storageHealthy
                || !recipient.hasPermission("sourcechat.mail.use")) return false;
        int index = indexOf(mailId);
        if (index < 0) return false;
        return claimAttachment(recipient, messages.get(index));
    }

    boolean sendAttachmentFromApi(Player sender, String recipientName, String subject, String body, ItemStack item) {
        if (!org.bukkit.Bukkit.isPrimaryThread()) throw new IllegalStateException("SourceMail API must be called on the server thread");
        if (!enabled() || !storageHealthy || sender == null || item == null || item.getType().isAir()
                || !sender.hasPermission("sourcechat.mail.use")
                || !sender.hasPermission("sourcechat.mail.attach")) return false;
        UUID senderId = plugin.profiles().id(sender);
        long before = messages.stream().filter(m -> m.senderId().equals(senderId)).count();
        send(sender, recipientName, subject, body, item);
        return messages.stream().filter(m -> m.senderId().equals(senderId)).count() > before;
    }

    static void requireApiReadThread(boolean primaryThread) {
        if (!primaryThread) throw new IllegalStateException("SourceMail API reads must run on the server thread");
    }

    long unreadCount(UUID recipientId) {
        requireApiReadThread(org.bukkit.Bukkit.isPrimaryThread());
        requireHealthyStorage();
        return recipientId == null ? 0L : unread(recipientId);
    }

    List<SourceMailAPI.Message> apiInbox(UUID recipientId) {
        requireApiReadThread(org.bukkit.Bukkit.isPrimaryThread());
        requireHealthyStorage();
        if (recipientId == null) return List.of();
        return inbox(recipientId).stream().map(m -> new SourceMailAPI.Message(m.id(), m.senderId(),
                m.sender(), m.recipientId(), m.recipient(), m.subject(), m.body(), m.createdAt(), m.read(), attachments.containsKey(m.id()))).toList();
    }

    private void requireHealthyStorage() {
        if (!storageHealthy) {
            throw new IllegalStateException("SourceMail está en solo lectura; no se puede consultar un snapshot fiable del buzón.");
        }
    }

    /** Revalidate GUI/command permission on every operation, not only when opening the inbox. */
    private boolean requireMailboxAccess(Player player) {
        if (player == null) return false;
        if (!player.hasPermission("sourcechat.mail.use")) {
            plugin.messageService().send(player, MessageRequest.prefixed("no-permission"));
            return false;
        }
        if (!enabled()) {
            tell(player, "mail-disabled");
            return false;
        }
        if (!storageHealthy) {
            tell(player, "mail-storage-disabled");
            return false;
        }
        return true;
    }

    private List<Mail> inbox(UUID id) {
        return messages.stream().filter(m -> m.recipientId().equals(id))
                .sorted(Comparator.comparingLong(Mail::createdAt).reversed()).toList();
    }

    private List<Mail> outbox(UUID id) {
        return messages.stream().filter(m -> m.senderId().equals(id) && !m.senderDeleted())
                .sorted(Comparator.comparingLong(Mail::createdAt).reversed()).toList();
    }

    private long unread(UUID id) {
        return messages.stream().filter(m -> m.recipientId().equals(id) && !m.read()).count();
    }

    private boolean send(Player sender, String targetName, String subject, String body) {
        return send(sender, targetName, subject, body, null);
    }

    private boolean send(Player sender, String targetName, String subject, String body, ItemStack heldItem) {
        if (!requireMailboxAccess(sender)) return true;
        if (!storageHealthy) {
            tell(sender, "mail-storage-disabled");
            return true;
        }
        if (!validPlayerName(targetName) || targetName.equalsIgnoreCase(sender.getName())) {
            tell(sender, "mail-invalid-recipient");
            return true;
        }
        ProfileStore.Target target = plugin.profiles().target(targetName);
        if (target == null) {
            tell(sender, "mail-unknown-recipient");
            return true;
        }
        Profile senderProfile = plugin.profiles().of(sender);
        if (senderProfile.muted() && plugin.getConfig().getBoolean("mail.block-muted-senders", true)) {
            String muteTime = senderProfile.muteUntil == Long.MAX_VALUE
                    ? plugin.settings().raw(sender, "time-permanent")
                    : Durations.format(senderProfile.muteUntil - System.currentTimeMillis());
            plugin.messageService().send(sender, MessageRequests.muted(muteTime, senderProfile.muteReason));
            return true;
        }
        Profile recipientProfile = plugin.profiles().get(target.id());
        if (!canReceive(recipientProfile.messages, recipientProfile.ignored.contains(plugin.profiles().id(sender)),
                sender.hasPermission("sourcechat.mail.bypass-ignore"))) {
            tell(sender, "mail-target-rejects");
            return true;
        }
        String safeSubject = bounded(subject, 64);
        String safeBody = bounded(body, maxBody());
        if (!validContent(safeSubject, safeBody, maxBody()) || subject.length() > 64 || body.length() > maxBody()) {
            tell(sender, "mail-invalid-content", Placeholder.unparsed("max", String.valueOf(maxBody())));
            return true;
        }
        Filters filters = plugin.filters();
        if (filters != null && !sender.hasPermission("sourcechat.bypass.filter")) {
            Filters.Verdict subjectVerdict = filters.checkPrivateContent(sender, safeSubject);
            if (subjectVerdict.blocked()) {
                if (subjectVerdict.message() != null) plugin.messageService().send(sender, subjectVerdict.message());
                else plugin.messageService().send(sender, MessageRequest.prefixed("blocked"));
                return true;
            }
            Filters.Verdict bodyVerdict = filters.checkPrivateContent(sender, safeBody);
            if (bodyVerdict.blocked()) {
                if (bodyVerdict.message() != null) plugin.messageService().send(sender, bodyVerdict.message());
                else plugin.messageService().send(sender, MessageRequest.prefixed("blocked"));
                return true;
            }
            safeSubject = subjectVerdict.text();
            safeBody = bodyVerdict.text();
            if (safeSubject.isBlank() || safeBody.isBlank()) {
                tell(sender, "mail-invalid-content", Placeholder.unparsed("max", String.valueOf(maxBody())));
                return true;
            }
        }
        long now = System.nanoTime();
        long cooldown = cooldownNanos();
        long retention = Math.max(cooldown, 60_000_000_000L);
        lastSend.entrySet().removeIf(entry -> now - entry.getValue() >= retention);
        Long last = lastSend.get(plugin.profiles().id(sender));
        long remainingCooldown = cooldownRemainingNanos(last, now, cooldown);
        if (!sender.hasPermission("sourcechat.mail.bypass-cooldown") && remainingCooldown > 0L) {
            long remain = Math.max(1L, (remainingCooldown + 999_999_999L) / 1_000_000_000L);
            tell(sender, "mail-cooldown", Placeholder.unparsed("seconds", String.valueOf(remain)));
            return true;
        }
        UUID senderId = plugin.profiles().id(sender);
        long received = messages.stream().filter(m -> m.recipientId().equals(target.id())).count();
        if (received >= maxPerPlayer()) {
            tell(sender, "mail-inbox-full");
            return true;
        }
        if (messages.size() >= maxMessagesTotal()) {
            tell(sender, "mail-server-full");
            return true;
        }
        ItemStack originalItem = null;
        long originalMaterialTotal = -1L;
        if (heldItem != null) {
            if (heldItem.getType().isAir() || heldItem.getAmount() < 1) {
                tell(sender, "mail-attachment-empty");
                return true;
            }
            if (heldItem.hasItemMeta() && heldItem.getItemMeta().getPersistentDataContainer().has(transactionMarker, PersistentDataType.STRING)) {
                tell(sender, "mail-attachment-changed");
                return true;
            }
            if (blockedAttachmentPlayers.contains(sender.getUniqueId())) {
                tell(sender, "mail-attachment-pending");
                return true;
            }
            originalItem = heldItem.clone();
            originalMaterialTotal = inventoryMaterialCount(sender, originalItem.getType());
            byte[] serialized;
            try {
                serialized = originalItem.serializeAsBytes();
            } catch (RuntimeException ex) {
                tell(sender, "mail-attachment-unavailable");
                return true;
            }
            int attachmentLimit = boundedAttachmentLimit(plugin.getConfig().getInt("mail.max-attachment-bytes", 65536));
            if (serialized.length > attachmentLimit) {
                tell(sender, "mail-attachment-too-large");
                return true;
            }
            if (storedAttachmentBytes() + serialized.length > maxTotalAttachmentBytes()) {
                tell(sender, "mail-attachment-storage-full");
                return true;
            }
            if (!sender.getInventory().getItemInMainHand().isSimilar(originalItem)
                    || sender.getInventory().getItemInMainHand().getAmount() != originalItem.getAmount()) {
                tell(sender, "mail-attachment-changed");
                return true;
            }
        }
        Mail mail = new Mail(UUID.randomUUID(), senderId, sender.getName(), target.id(), target.name(),
                safeSubject, safeBody, System.currentTimeMillis(), false, false);
        if (originalItem != null) {
            attachments.put(mail.id(), Base64.getEncoder().encodeToString(originalItem.serializeAsBytes()));
            attachmentStates.put(mail.id(), "prepared");
        }
        messages.add(mail);
        try {
            save();
        } catch (IllegalStateException ex) {
            messages.remove(mail);
            attachments.remove(mail.id());
            attachmentStates.remove(mail.id());
            tell(sender, "mail-save-failed");
            return true;
        }
        // Rate-limit from the first durable mailbox commit, even when escrow needs recovery.
        // This prevents a failed/crashed attachment transfer from bypassing the sender cooldown.
        lastSend.put(senderId, now);
        if (originalItem != null) {
            try {
                sender.getInventory().setItemInMainHand(marked(originalItem, mail.id()));
                savePlayerDataVerified(sender, Map.of(mail.id(), originalItem.getAmount()),
                        Map.of(originalItem.getType(), originalMaterialTotal));
                attachmentStates.put(mail.id(), "marked");
                save();
                sender.getInventory().setItemInMainHand(null);
                savePlayerDataVerified(sender, Map.of(mail.id(), 0),
                        Map.of(originalItem.getType(), originalMaterialTotal - originalItem.getAmount()));
                attachmentStates.put(mail.id(), "committed");
                save();
            } catch (RuntimeException ex) {
                // Never guess whether playerdata or mail.yml reached disk. Keep the marker/state
                // for deterministic recovery on join/reload rather than risking a duplicate item.
                blockedAttachmentPlayers.add(sender.getUniqueId());
                tell(sender, "mail-attachment-pending");
                return true;
            }
        }
        org.bukkit.Bukkit.getPluginManager().callEvent(new SourceMailReceivedEvent(
                senderId, sender.getName(), target.id(), target.name(), safeSubject, originalItem != null));
        tell(sender, "mail-sent", Placeholder.unparsed("player", target.name()));
        if (target.online() != null) {
            tell(target.online(), "mail-new", Placeholder.unparsed("player", sender.getName()));
            target.online().playSound(target.online().getLocation(), "block.note_block.pling", 0.7f, 1.4f);
        }
        return true;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!enabled()) {
            tell(sender, "mail-disabled");
            return true;
        }
        if (!storageHealthy) {
            tell(sender, "mail-storage-disabled");
            return true;
        }
        if (!(sender instanceof Player player)) {
            plugin.messageService().send(sender, MessageRequest.prefixed("mail-only-players"));
            return true;
        }
        if (!player.hasPermission("sourcechat.mail.use")) {
            plugin.messageService().send(player, MessageRequest.prefixed("no-permission"));
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("inbox")) {
            openList(player, false, 0);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "outbox", "sent" -> openList(player, true, 0);
            case "send" -> {
                if (args.length < 4) {
                    tell(player, "mail-usage-send");
                    return true;
                }
                String joined = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
                int sep = joined.indexOf('|');
                if (sep < 1 || sep == joined.length() - 1) {
                    tell(player, "mail-usage-separator");
                    return true;
                }
                return send(player, args[1], joined.substring(0, sep).trim(), joined.substring(sep + 1).trim());
            }
            case "attach" -> {
                if (!player.hasPermission("sourcechat.mail.attach")) {
                    plugin.messageService().send(player, MessageRequest.prefixed("no-permission"));
                    return true;
                }
                if (args.length < 4) {
                    tell(player, "mail-usage-attach");
                    return true;
                }
                String joined = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
                int sep = joined.indexOf('|');
                if (sep < 1 || sep == joined.length() - 1) {
                    tell(player, "mail-usage-separator");
                    return true;
                }
                return send(player, args[1], joined.substring(0, sep).trim(), joined.substring(sep + 1).trim(),
                        player.getInventory().getItemInMainHand().clone());
            }
            case "read" -> {
                if (args.length < 2) tell(player, "mail-usage-read");
                else read(player, args[1]);
            }
            case "delete" -> {
                if (args.length < 2) tell(player, "mail-usage-delete");
                else delete(player, args[1]);
            }
            case "help" -> tell(player, "mail-help");
            default -> tell(player, "mail-help-hint");
        }
        return true;
    }

    private void read(Player player, String rawId) {
        UUID id;
        try { id = UUID.fromString(rawId); } catch (IllegalArgumentException ex) {
            tell(player, "mail-invalid-id"); return;
        }
        int index = indexOf(id);
        if (index < 0 || !messages.get(index).recipientId().equals(plugin.profiles().id(player))) {
            tell(player, "mail-not-found-inbox"); return;
        }
        Mail old = messages.get(index);
        if (!old.read()) {
            messages.set(index, old.withRead(true));
            try { save(); } catch (IllegalStateException ex) {
                messages.set(index, old);
                tell(player, "mail-read-save-failed");
                return;
            }
        }
        showDetail(player, messages.get(index), false);
    }

    private void markRead(Player player, UUID id) {
        if (!requireMailboxAccess(player)) return;
        int index = indexOf(id);
        if (index < 0) return;
        Mail old = messages.get(index);
        if (old.read()) return;
        messages.set(index, old.withRead(true));
        try { save(); } catch (IllegalStateException ex) {
            messages.set(index, old);
            tell(player, "mail-read-save-failed");
        }
    }

    static boolean canReceive(boolean messagesEnabled, boolean ignoresSender, boolean bypassIgnore) {
        return messagesEnabled && (!ignoresSender || bypassIgnore);
    }

    static boolean canDelete(boolean isRecipient) {
        return isRecipient;
    }

    static boolean canDelete(boolean isRecipient, boolean isSender) {
        return isRecipient || isSender;
    }

    private int indexOf(UUID id) {
        for (int i = 0; i < messages.size(); i++) if (messages.get(i).id().equals(id)) return i;
        return -1;
    }

    private void delete(Player player, String rawId) {
        if (!requireMailboxAccess(player)) return;
        UUID id;
        try { id = UUID.fromString(rawId); } catch (IllegalArgumentException ex) {
            tell(player, "mail-invalid-id"); return;
        }
        int index = indexOf(id);
        if (index < 0) {
            tell(player, "mail-not-found"); return;
        }
        Mail mail = messages.get(index);
        UUID viewerId = plugin.profiles().id(player);
        boolean recipientOwner = mail.recipientId().equals(viewerId);
        boolean senderOwner = mail.senderId().equals(viewerId);
        if (!canDelete(recipientOwner, senderOwner)) {
            tell(player, "mail-delete-forbidden"); return;
        }
        if (senderOwner && !recipientOwner) {
            if (mail.senderDeleted()) {
                tell(player, "mail-not-found");
                return;
            }
            Mail updated = mail.withSenderDeleted(true);
            messages.set(index, updated);
            try {
                save();
            } catch (IllegalStateException ex) {
                messages.set(index, mail);
                tell(player, "mail-delete-save-failed");
                return;
            }
            tell(player, "mail-deleted");
            openList(player, true, 0);
            return;
        }
        if (attachments.containsKey(mail.id())) {
            tell(player, "mail-attachment-must-claim");
            return;
        }
        if (terminalAttachmentState(attachmentStates.get(mail.id()))) {
            tell(player, "mail-attachment-pending");
            return;
        }
        String oldState = attachmentStates.remove(mail.id());
        messages.remove(index);
        try { save(); } catch (IllegalStateException ex) {
            messages.add(index, mail);
            if (oldState != null) attachmentStates.put(mail.id(), oldState);
            tell(player, "mail-delete-save-failed");
            return;
        }
        tell(player, "mail-deleted");
        openList(player, mail.senderId().equals(plugin.profiles().id(player)), 0);
    }

    private void confirmDeleteSent(Player player, Mail mail) {
        if (!requireMailboxAccess(player)) return;
        if (!mail.senderId().equals(plugin.profiles().id(player)) || mail.senderDeleted()) {
            tell(player, "mail-not-found");
            openList(player, true, 0);
            return;
        }
        Gui confirmation = new Gui(player, label(player, "mail-delete-confirm-title"), 3, g -> {
            g.set(13, Items.of(Material.BOOK, label(player, "mail-delete-confirm-title"), List.of(label(player, "mail-delete-lore"))), null);
            g.set(11, Items.of(Material.LIME_DYE, label(player, "mail-delete-confirm"), List.of()),
                    click -> delete(player, mail.id().toString()));
            g.set(15, Items.of(Material.ARROW, label(player, "mail-delete-cancel"), List.of()),
                    click -> showDetail(player, mail, true));
        }).background(Material.BLACK_STAINED_GLASS_PANE).border(Material.PURPLE_STAINED_GLASS_PANE)
                .openSound("ui.button.click 0.7 1.0");
        confirmation.open();
    }

    private boolean claimAttachment(Player player, Mail mail) {
        if (!requireMailboxAccess(player)) return false;
        if (blockedAttachmentPlayers.contains(player.getUniqueId())) {
            tell(player, "mail-attachment-pending");
            return false;
        }
        if (!mail.recipientId().equals(plugin.profiles().id(player))) {
            tell(player, "mail-attachment-not-yours");
            return false;
        }
        ItemStack item = attachment(mail.id());
        if (item == null) {
            tell(player, "mail-attachment-unavailable");
            return false;
        }
        if (player.getInventory().firstEmpty() < 0) {
            tell(player, "mail-attachment-inventory-full");
            return false;
        }
        ItemStack tagged;
        try {
            tagged = marked(item, mail.id());
        } catch (RuntimeException ex) {
            tell(player, "mail-attachment-unavailable");
            return false;
        }
        attachmentStates.put(mail.id(), "claim-prepared");
        try {
            save();
        } catch (IllegalStateException ex) {
            attachmentStates.put(mail.id(), "committed");
            tell(player, "mail-save-failed");
            return false;
        }
        int freeSlot = player.getInventory().firstEmpty();
        if (freeSlot < 0) {
            attachmentStates.put(mail.id(), "committed");
            try { save(); } catch (IllegalStateException ignored) { }
            tell(player, "mail-attachment-inventory-full");
            return false;
        }
        long materialTotalBefore = inventoryMaterialCount(player, item.getType());
        long materialTotalAfter = materialTotalBefore + item.getAmount();
        try {
            player.getInventory().setItem(freeSlot, tagged);
            savePlayerDataVerified(player, Map.of(mail.id(), item.getAmount()),
                    Map.of(item.getType(), materialTotalAfter));
            attachmentStates.put(mail.id(), "claim-added");
            save();
            attachments.remove(mail.id());
            attachmentStates.put(mail.id(), "claimed");
            save();
            removeMarker(player, mail.id());
            savePlayerDataVerified(player, Map.of(mail.id(), 0),
                    Map.of(item.getType(), materialTotalAfter));
            attachmentStates.remove(mail.id());
            save();
            tell(player, "mail-attachment-claimed");
            return true;
        } catch (RuntimeException ex) {
            blockedAttachmentPlayers.add(player.getUniqueId());
            tell(player, "mail-attachment-pending");
            return false;
        }
    }

    private void showDetail(Player player, Mail mail, boolean sent) {
        if (!requireMailboxAccess(player)) return;
        Gui gui = new Gui(player, label(player, "mail-detail-title", Placeholder.unparsed("subject", mail.subject())), 3, g -> {
            g.set(4, Items.of(Material.WRITTEN_BOOK, label(player, "mail-detail-title", Placeholder.unparsed("subject", mail.subject())), List.of()), null);
            g.set(10, Items.of(Material.PLAYER_HEAD, label(player, "mail-from-label", Placeholder.unparsed("player", mail.sender())),
                    List.of(label(player, "mail-to-label", Placeholder.unparsed("player", mail.recipient())), Component.text(java.time.Instant.ofEpochMilli(mail.createdAt()).toString()))), null);
            g.set(13, Items.of(Material.WRITTEN_BOOK, Component.text(mail.subject()),
                    List.of(Component.text(mail.body()))), null);
            ItemStack attachment = attachment(mail.id());
            if (attachment != null) {
                g.set(15, attachment, null);
                if (!sent) g.set(16, Items.of(Material.HOPPER, label(player, "mail-claim-button"), List.of()),
                        click -> claimAttachment(player, mail));
            } else if (attachments.containsKey(mail.id()) && !sent) {
                g.set(16, Items.of(Material.CLOCK, label(player, "mail-attachment-pending-label"), List.of()), null);
            } else if (!sent) {
                g.set(16, Items.of(Material.BARRIER, label(player, "mail-delete-button"), List.of(label(player, "mail-delete-lore"))),
                        click -> delete(player, mail.id().toString()));
            }
            if (sent) {
                g.set(16, Items.of(Material.BARRIER, label(player, "mail-delete-button"),
                                List.of(label(player, "mail-delete-lore"))),
                        click -> confirmDeleteSent(player, mail));
            }
            g.set(22, Items.of(Material.ARROW, label(player, "mail-back-button"), List.of()),
                    click -> openList(player, sent, 0));
        }).background(Material.BLACK_STAINED_GLASS_PANE).border(Material.PURPLE_STAINED_GLASS_PANE)
                .openSound("ui.button.click 0.7 1.0");
        gui.open();
    }

    private void openList(Player player, boolean sent, int page) {
        if (!requireMailboxAccess(player)) return;
        List<Mail> list = sent ? outbox(plugin.profiles().id(player)) : inbox(plugin.profiles().id(player));
        int pages = Math.max(1, (list.size() + 20) / 21);
        int current = boundedLimit(page, 0, pages - 1);
        Gui gui = new Gui(player, Text.MM.deserialize(plugin.settings().raw(player, sent ? "mail-outbox-title" : "mail-inbox-title")), 6, g -> {
            List<Component> summary = sent ? List.of(label(player, "mail-page-label", Placeholder.unparsed("page", String.valueOf(current + 1)), Placeholder.unparsed("pages", String.valueOf(pages))))
                    : List.of(label(player, "mail-unread-count", Placeholder.unparsed("count", String.valueOf(unread(plugin.profiles().id(player))))));
            g.set(4, Items.of(sent ? Material.WRITABLE_BOOK : Material.BARREL,
                    label(player, sent ? "mail-outbox-title" : "mail-inbox-title"), summary), null);
            int start = current * 21;
            for (int slot = 0; slot < 21 && start + slot < list.size(); slot++) {
                Mail mail = list.get(start + slot);
                boolean unread = !mail.read() && !sent;
                ItemStack icon = Items.of(unread ? Material.WRITABLE_BOOK : Material.BOOK,
                        label(player, unread ? "mail-unread-subject" : "mail-read-subject", Placeholder.unparsed("subject", mail.subject())),
                        List.of(label(player, sent ? "mail-to-label" : "mail-from-label", Placeholder.unparsed("player", sent ? mail.recipient() : mail.sender())),
                                label(player, "mail-id-label", Placeholder.unparsed("id", mail.id().toString())),
                                Component.text(java.time.Instant.ofEpochMilli(mail.createdAt()).toString()),
                                label(player, "mail-open-hint")));
                g.set(slot + 10, icon, click -> {
                    if (!sent) markRead(player, mail.id());
                    showDetail(player, mail, sent);
                });
            }
            g.set(45, Items.of(Material.ARROW, label(player, "mail-prev-button"), List.of()), click -> openList(player, sent, current - 1));
            g.set(49,
                    Items.of(Material.PAPER,
                            label(player, "mail-page-label", Placeholder.unparsed("page", String.valueOf(current + 1)), Placeholder.unparsed("pages", String.valueOf(pages))),
                            List.of(label(player, "mail-unread-count", Placeholder.unparsed("count", String.valueOf(unread(plugin.profiles().id(player))))))),
                    null);
            g.set(53, Items.of(Material.ARROW, label(player, "mail-next-button"), List.of()), click -> openList(player, sent, current + 1));
            g.set(48, Items.of(Material.BARREL, label(player, "mail-inbox-button"), List.of()), click -> openList(player, false, 0));
            g.set(50, Items.of(Material.HOPPER, label(player, "mail-outbox-button"), List.of()), click -> openList(player, true, 0));
        }).background(Material.BLACK_STAINED_GLASS_PANE).border(Material.PURPLE_STAINED_GLASS_PANE)
                .openSound("ui.button.click 0.7 1.0");
        gui.open();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("inbox", "outbox", "send", "attach", "read", "delete", "help").stream()
                .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        if (args.length == 2 && args[0].equalsIgnoreCase("send")) {
            return org.bukkit.Bukkit.getOnlinePlayers().stream().map(Player::getName)
                    .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        }
        return List.of();
    }
}
