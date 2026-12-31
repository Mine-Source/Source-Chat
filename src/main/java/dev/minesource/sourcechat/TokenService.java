package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitTask;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.ToLongFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tokens interactivos del chat: [item], [inv], [ender], [pos]. */
final class TokenService {

    static final int MAX_SNAPSHOTS = 512;
    private static final Pattern TOKEN = Pattern.compile("\\[(item|inv|ender|pos)]", Pattern.CASE_INSENSITIVE);

    private record Snapshot(Component title, ItemStack[] items, boolean playerInv, long expires) {
    }

    private record Data(ItemStack hand, ItemStack[] inv, ItemStack[] ender, Location loc) {
    }

    record Needs(boolean item, boolean inv, boolean ender, boolean pos) {
        boolean any() {
            return item || inv || ender || pos;
        }
    }

    private final SourceChat plugin;
    private final Map<String, Snapshot> snapshots = new ConcurrentHashMap<>();
    private BukkitTask cleaner;

    TokenService(SourceChat plugin) {
        this.plugin = plugin;
    }

    static boolean shouldStartCleaner(boolean moduleEnabled, boolean taskRunning) {
        return moduleEnabled && !taskRunning;
    }

    void start() {
        boolean running = cleaner != null && !cleaner.isCancelled();
        if (!shouldStartCleaner(plugin.settings().module("tokens"), running)) return;
        cleaner = plugin.getServer().getScheduler().runTaskTimerAsynchronously(plugin, () -> {
            long now = System.currentTimeMillis();
            snapshots.values().removeIf(s -> s.expires() < now);
        }, 1200L, 1200L);
    }

    void stop() {
        if (cleaner != null) cleaner.cancel();
        cleaner = null;
        snapshots.clear();
    }

    /** Reemplaza los tokens por componentes interactivos. Se llama desde el hilo asíncrono del chat. */
    Component process(Player p, Component msg, String plain) {
        if (!plugin.settings().module("tokens")) return msg;
        if (!Bukkit.isPrimaryThread()) {
            final Future<Component> future;
            try {
                future = Bukkit.getScheduler().callSyncMethod(plugin, () -> process(p, msg, plain));
            } catch (RuntimeException ex) {
                return msg;
            }
            try {
                return future.get(2, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                future.cancel(false);
                Thread.currentThread().interrupt();
                return msg;
            } catch (ExecutionException ex) {
                return msg;
            } catch (TimeoutException ex) {
                future.cancel(false);
                return msg;
            }
        }
        Needs needs = needs(plain);
        if (!needs.any()) return msg;
        boolean allowItem = needs.item() && p.hasPermission("sourcechat.token.item");
        boolean allowInv = needs.inv() && p.hasPermission("sourcechat.token.inv");
        boolean allowEnder = needs.ender() && p.hasPermission("sourcechat.token.ender");
        boolean allowPos = needs.pos() && p.hasPermission("sourcechat.token.pos");
        if (!allowItem && !allowInv && !allowEnder && !allowPos) return msg;

        Data d = capture(p, allowItem, allowInv, allowEnder, allowPos);
        Settings s = plugin.settings();
        String playerName = p.getName();
        Map<String, Component> rendered = new HashMap<>();
        return msg.replaceText(TextReplacementConfig.builder().match(TOKEN).replacement((mr, b) -> {
            String token = mr.group(1).toLowerCase(Locale.ROOT);
            boolean allowed = switch (token) {
                case "item" -> allowItem;
                case "inv" -> allowInv;
                case "ender" -> allowEnder;
                case "pos" -> allowPos;
                default -> false;
            };
            if (!allowed) return b;
            return rendered.computeIfAbsent(token, key -> switch (key) {
                case "item" -> item(d.hand());
                case "inv" -> view(plugin.messages().fmt("token-inv", Placeholder.unparsed("player", playerName)),
                        plugin.messages().fmt("view-title-inv", Placeholder.unparsed("player", playerName)), d.inv(), true);
                case "ender" -> view(plugin.messages().fmt("token-ender", Placeholder.unparsed("player", playerName)),
                        plugin.messages().fmt("view-title-ender", Placeholder.unparsed("player", playerName)), d.ender(), false);
                default -> pos(s, d.loc());
            });
        }).build());
    }

    static Needs needs(String plain) {
        boolean item = false, inv = false, ender = false, pos = false;
        Matcher matcher = TOKEN.matcher(plain == null ? "" : plain);
        while (matcher.find()) {
            switch (matcher.group(1).toLowerCase(Locale.ROOT)) {
                case "item" -> item = true;
                case "inv" -> inv = true;
                case "ender" -> ender = true;
                case "pos" -> pos = true;
                default -> { }
            }
        }
        return new Needs(item, inv, ender, pos);
    }

    private static Data capture(Player p, boolean hand, boolean inv, boolean ender, boolean pos) {
        return new Data(
                hand ? p.getInventory().getItemInMainHand().clone() : null,
                inv ? copy(p.getInventory().getContents()) : null,
                ender ? copy(p.getEnderChest().getContents()) : null,
                pos ? p.getLocation() : null);
    }

    private Component item(ItemStack stack) {
        if (stack.getType().isAir()) {
            return plugin.messages().fmt("token-empty-hand");
        }
        Component c = stack.displayName();
        if (stack.getAmount() > 1) {
            c = c.append(Component.text(" x" + stack.getAmount(), NamedTextColor.GRAY));
        }
        return c;
    }

    static <T> void makeSnapshotRoom(Map<String, T> entries, int limit, long now, ToLongFunction<T> expiresAt) {
        if (entries == null || expiresAt == null || limit < 1) return;
        entries.entrySet().removeIf(entry -> expiresAt.applyAsLong(entry.getValue()) < now);
        while (entries.size() >= limit) {
            Map.Entry<String, T> oldest = entries.entrySet().stream()
                    .min(Comparator.comparingLong(entry -> expiresAt.applyAsLong(entry.getValue())))
                    .orElse(null);
            if (oldest == null) break;
            entries.remove(oldest.getKey(), oldest.getValue());
        }
    }

    static String newSnapshotId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private Component view(Component label, Component title, ItemStack[] items, boolean playerInv) {
        long now = System.currentTimeMillis();
        makeSnapshotRoom(snapshots, MAX_SNAPSHOTS, now, Snapshot::expires);
        String id = newSnapshotId();
        snapshots.put(id, new Snapshot(title, items, playerInv, now + plugin.settings().snapshotMs()));
        return label
                .hoverEvent(HoverEvent.showText(plugin.messages().fmt("token-hover")))
                .clickEvent(ClickEvent.runCommand("/sourcechat view " + id));
    }

    private Component pos(Settings s, Location l) {
        String coords = l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ();
        return plugin.messages().fmt("token-pos",
                        Placeholder.unparsed("x", String.valueOf(l.getBlockX())),
                        Placeholder.unparsed("y", String.valueOf(l.getBlockY())),
                        Placeholder.unparsed("z", String.valueOf(l.getBlockZ())),
                        Placeholder.unparsed("world", l.getWorld() == null ? "?" : l.getWorld().getName()))
                .hoverEvent(HoverEvent.showText(plugin.messages().fmt("token-pos-hover")))
                .clickEvent(ClickEvent.copyToClipboard(coords));
    }

    /** Abre la vista de solo lectura de un snapshot. Hilo principal. */
    void open(Player viewer, String id) {
        if (!plugin.settings().module("tokens")) {
            plugin.messageService().send(viewer, MessageRequest.prefixed("module-disabled"));
            return;
        }
        Snapshot s = snapshots.get(id);
        if (s == null || s.expires() < System.currentTimeMillis()) {
            plugin.messageService().sendDefault(viewer, MessageRequest.prefixed("view-expired"));
            return;
        }
        SourceHolder holder = new SourceHolder(SourceHolder.Kind.VIEW);
        Inventory inv;
        if (s.playerInv()) {
            inv = Bukkit.createInventory(holder, 54, s.title());
            ItemStack[] it = s.items();
            for (int i = 0; i < 27; i++) inv.setItem(i, at(it, 9 + i));
            for (int i = 0; i < 9; i++) inv.setItem(27 + i, at(it, i));
            ItemStack filler = filler();
            for (int i = 36; i < 54; i++) inv.setItem(i, filler);
            inv.setItem(45, at(it, 39)); // casco
            inv.setItem(46, at(it, 38)); // pechera
            inv.setItem(47, at(it, 37)); // pantalones
            inv.setItem(48, at(it, 36)); // botas
            inv.setItem(49, at(it, 40)); // mano secundaria
        } else {
            inv = Bukkit.createInventory(holder, 27, s.title());
            for (int i = 0; i < 27; i++) inv.setItem(i, at(s.items(), i));
        }
        holder.inventory(inv);
        viewer.openInventory(inv);
    }

    private static ItemStack at(ItemStack[] a, int i) {
        return i < a.length ? a[i] : null;
    }

    private static ItemStack filler() {
        ItemStack it = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta m = it.getItemMeta();
        m.setHideTooltip(true);
        it.setItemMeta(m);
        return it;
    }

    private static ItemStack[] copy(ItemStack[] a) {
        ItemStack[] out = new ItemStack[a.length];
        for (int i = 0; i < a.length; i++) out[i] = a[i] == null ? null : a[i].clone();
        return out;
    }
}
