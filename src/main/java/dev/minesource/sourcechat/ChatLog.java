package dev.minesource.sourcechat;

import net.kyori.adventure.chat.SignedMessage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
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

/**
 * Historial reciente del chat para dos herramientas de staff:
 * 1) eliminar mensajes (con la firma del chat si existe y el servidor la admite; si no, borrando y reenviando el historial,
 *    que funciona también en servidores no premium) y 2) consultar quién dijo qué con /sourcechat chatlog.
 */
final class ChatLog {

    record Entry(long id, long time, UUID sender, String name, String channel, String text, Component line,
                 Set<UUID> viewers, SignedMessage.Signature signature, boolean restricted) {
    }

    private final SourceChat plugin;
    private final AtomicLong seq = new AtomicLong();
    private final ArrayDeque<Entry> ring = new ArrayDeque<>();
    private final Set<Long> deleted = new HashSet<>();

    ChatLog(SourceChat plugin) {
        this.plugin = plugin;
    }

    long nextId() {
        return seq.incrementAndGet();
    }

    /** Seguro desde el hilo asíncrono del chat. */
    void add(Entry e) {
        synchronized (ring) {
            ring.addLast(e);
            int max = boundedLogSize(plugin.getConfig().getInt("chat.log-size", 300));
            while (ring.size() > max) {
                Entry old = ring.removeFirst();
                deleted.remove(old.id());
            }
        }
    }

    /** Botón [✖] que ven los usuarios con sourcechat.delete al final de cada mensaje. */
    Component button(long id, Player viewer) {
        return Component.text(" ✖", NamedTextColor.RED)
                .hoverEvent(HoverEvent.showText(plugin.messages().fmt(viewer, "delete-hover")))
                .clickEvent(ClickEvent.runCommand("/" + plugin.getConfig().getString("chat.delete.command", "sourcechat") + " delmsg " + id));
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
        if ((mode.equals("signature") || mode.equals("auto")) && target.signature() != null) {
            try {
                for (UUID u : target.viewers()) {
                    Player v = Bukkit.getPlayer(u);
                    if (v != null) v.deleteMessage(target.signature());
                }
                Player self = Bukkit.getPlayer(target.sender());
                if (self != null && !target.viewers().contains(self.getUniqueId())) self.deleteMessage(target.signature());
                viaSignature = true;
            } catch (Throwable t) {
                viaSignature = false;
            }
        }
        if (!viaSignature && !mode.equals("signature")) resend(target);
        plugin.modlog().record(by, "delete-message", target.name(), auditText(target.restricted(), target.text()));
        MessageRequest notice = MessageRequest.prefixed("delete-done")
                .with(MessageRequest.Argument.untrustedText("player", target.name()))
                .with(MessageRequest.Argument.untrustedText("by", by));
        for (Player st : Bukkit.getOnlinePlayers()) {
            if (st.hasPermission("sourcechat.delete")) {
                plugin.messageService().send(st, notice);
            }
        }
        return true;
    }

    /** Limpia el chat de quienes lo vieron y reenvía el historial reciente sin los mensajes eliminados. */
    private void resend(Entry removed) {
        int blank = Math.max(20, Math.min(200, plugin.getConfig().getInt("chat.delete.blank-lines", 100)));
        int replay = Math.max(5, Math.min(100, plugin.getConfig().getInt("chat.delete.replay", 40)));
        Component blanks = Component.text("\n".repeat(blank));
        List<Entry> hist;
        synchronized (ring) {
            hist = new ArrayList<>(ring);
        }
        int from = Math.max(0, hist.size() - replay);
        for (UUID u : removed.viewers()) {
            Player v = Bukkit.getPlayer(u);
            if (v == null) continue;
            v.sendMessage(blanks);
            boolean staff = v.hasPermission("sourcechat.delete");
            boolean restrictedDelete = v.hasPermission("sourcechat.delete.restricted");
            for (int i = from; i < hist.size(); i++) {
                Entry e = hist.get(i);
                if (!e.viewers().contains(u)) continue;
                boolean gone;
                synchronized (ring) {
                    gone = deleted.contains(e.id());
                }
                if (gone) continue;
                boolean showDelete = canShowDeleteButton(e.restricted(), staff, restrictedDelete);
                v.sendMessage(showDelete ? e.line().append(button(e.id(), v)) : e.line());
            }
        }
    }
}
