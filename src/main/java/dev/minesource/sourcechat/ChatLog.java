package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Historial reciente del chat para dos herramientas de staff:
 * 1) eliminar mensajes (con la firma del chat si existe y el servidor la admite; si no, borrando y reenviando el historial,
 *    que funciona también en servidores no premium) y 2) consultar quién dijo qué con /sourcechat chatlog.
 */
final class ChatLog {

    record Entry(long id, long time, UUID sender, String name, String channel, String text, MessageDocument line,
                 Set<UUID> viewers, Consumer<Player> deleteSignature, boolean restricted) {
        Entry {
            viewers = Set.copyOf(viewers);
        }
    }

    private final SourceChat plugin;
    private final AtomicLong seq = new AtomicLong();
    private final ArrayDeque<Entry> ring = new ArrayDeque<>();
    private final Set<Long> deleted = new HashSet<>();
    private volatile int maxEntries = 300;

    ChatLog(SourceChat plugin) {
        this.plugin = plugin;
        reload();
    }

    /** Refreshes bounded hot-path settings on the main thread during startup/reload. */
    void reload() {
        maxEntries = boundedLogSize(plugin.getConfig().getInt("chat.log-size", 300));
    }

    long nextId() {
        return seq.incrementAndGet();
    }

    /** Seguro desde el hilo asíncrono del chat. */
    void add(Entry e) {
        synchronized (ring) {
            ring.addLast(e);
            while (ring.size() > maxEntries) {
                Entry old = ring.removeFirst();
                deleted.remove(old.id());
            }
        }
    }

    Entry get(long id) {
        synchronized (ring) {
            for (Entry e : ring) if (e.id() == id) return e;
        }
        return null;
    }

    static int boundedLogSize(int configured) {
        return Math.max(30, Math.min(5000, configured));
    }

    static boolean canAccess(boolean restricted, boolean includeRestricted) {
        return !restricted || includeRestricted;
    }

    static boolean canShowDeleteButton(boolean restricted, boolean canDelete, boolean canDeleteRestricted) {
        return canDelete && (!restricted || canDeleteRestricted);
    }

    static String auditText(boolean restricted, String text) {
        return restricted ? "[contenido omitido: canal restringido]" : text;
    }

    /** Últimos mensajes (los más recientes al final), de un jugador o de todos. */
    List<Entry> last(int n, String player, boolean includeRestricted) {
        List<Entry> out = new ArrayList<>();
        synchronized (ring) {
            for (Entry e : ring) {
                if (deleted.contains(e.id()) || !canAccess(e.restricted(), includeRestricted)) continue;
                if (player == null || e.name().equalsIgnoreCase(player)) out.add(e);
            }
        }
        int from = Math.max(0, out.size() - Math.max(1, n));
        return new ArrayList<>(out.subList(from, out.size()));
    }

    Entry lastOf(String player, boolean includeRestricted) {
        List<Entry> l = last(1, player, includeRestricted);
        return l.isEmpty() ? null : l.get(0);
    }

    /** Elimina un mensaje para todos. Hilo principal. Devuelve false si ya no existe. */
    boolean delete(long id, String by, boolean includeRestricted) {
        Entry target;
        synchronized (ring) {
            target = null;
            for (Entry e : ring) if (e.id() == id) target = e;
            if (target == null || !canAccess(target.restricted(), includeRestricted) || !deleted.add(id)) return false;
        }
        String mode = plugin.getConfig().getString("chat.delete.mode", "auto").toLowerCase(Locale.ROOT);
        boolean viaSignature = false;
        if ((mode.equals("signature") || mode.equals("auto")) && target.deleteSignature() != null) {
            try {
                for (UUID u : target.viewers()) {
                    Player viewer = Bukkit.getPlayer(u);
                    if (viewer != null) target.deleteSignature().accept(viewer);
                }
                Player self = Bukkit.getPlayer(target.sender());
                if (self != null && !target.viewers().contains(self.getUniqueId())) {
                    target.deleteSignature().accept(self);
                }
                viaSignature = true;
            } catch (RuntimeException exception) {
                viaSignature = false;
            }
        }
        if (!viaSignature) {
            if (mode.equals("signature")) {
                // Signature-only mode must not mark a message deleted when the server
                // cannot actually remove it; leave the audit/history state truthful.
                synchronized (ring) {
                    deleted.remove(id);
                }
                return false;
            }
            resend(target);
        }
        plugin.modlog().record(by, "delete-message", target.name(), auditText(target.restricted(), target.text()));
        MessageRequest notice = MessageRequest.prefixed("delete-done")
                .with(MessageRequest.Argument.untrustedText("player", target.name()))
                .with(MessageRequest.Argument.untrustedText("by", by));
        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.hasPermission("sourcechat.delete")) {
                plugin.messageService().send(staff, notice);
            }
        }
        return true;
    }

    /** Limpia el chat de quienes lo vieron y reenvía el historial reciente sin los mensajes eliminados. */
    private void resend(Entry removed) {
        int blank = Math.max(20, Math.min(200, plugin.getConfig().getInt("chat.delete.blank-lines", 100)));
        int replay = Math.max(5, Math.min(100, plugin.getConfig().getInt("chat.delete.replay", 40)));
        MessageDocument blanks = MessageDocument.of(new MessageSegment.Literal("\n".repeat(blank)));
        List<Entry> history;
        synchronized (ring) {
            history = new ArrayList<>(ring);
        }
        int from = Math.max(0, history.size() - replay);
        for (UUID uuid : removed.viewers()) {
            Player viewer = Bukkit.getPlayer(uuid);
            if (viewer == null) continue;
            plugin.messageService().send(viewer, blanks);
            boolean staff = viewer.hasPermission("sourcechat.delete");
            boolean restrictedDelete = viewer.hasPermission("sourcechat.delete.restricted");
            for (int i = from; i < history.size(); i++) {
                Entry entry = history.get(i);
                if (!entry.viewers().contains(uuid)) continue;
                boolean gone;
                synchronized (ring) {
                    gone = deleted.contains(entry.id());
                }
                if (gone) continue;
                boolean showDelete = canShowDeleteButton(entry.restricted(), staff, restrictedDelete);
                MessageDocument line = entry.line();
                if (showDelete) {
                    MessageSegment button = new MessageSegment.Interactive(
                            new MessageSegment.Placeholder(MessageRequest.Argument.trustedMarkup("button", "<red> ✖</red>")),
                            new MessageService.MessageInteraction(
                                    MessageService.Action.RUN_COMMAND,
                                    "/" + plugin.getConfig().getString("chat.delete.command", "sourcechat")
                                            + " delmsg " + entry.id(),
                                    plugin.messageService().plainText(viewer, MessageRequest.of("delete-hover"))));
                    line = line.append(button);
                }
                plugin.messageService().send(viewer, line);
            }
        }
    }
}
