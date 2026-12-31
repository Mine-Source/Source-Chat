package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.server.TabCompleteEvent;
import org.bukkit.inventory.meta.BookMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Eventos protegidos por el módulo de filtros: comandos (spam, restringidos, SocialSpy de comandos), carteles,
 * libros, yunque y tab-complete. Solo existe registrado mientras el módulo "filters" está activo.
 * No intercepta mensajes que otros plugins envíen directamente (Bukkit no lo permite de forma fiable).
 */
final class FilterListener implements Listener {

    private final SourceChat plugin;
    private final Filters filters;
    private final Set<String> warnedFailures = ConcurrentHashMap.newKeySet();

    FilterListener(SourceChat plugin, Filters filters) {
        this.plugin = plugin;
        this.filters = filters;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (!filters.enabled("security") && !filters.enabled("user") && plugin.state().cmdSpies.isEmpty()) return;
        String msg = e.getMessage();
        MessageDocument deny = safeCommandCheck(p, msg);
        if (deny != null) {
            e.setCancelled(true);
            plugin.messageService().send(p, deny);
            return;
        }
        if (safeSpyIgnored(msg)) return;
        Settings st = plugin.settings();
        for (UUID u : plugin.state().cmdSpies) {
            Player s = Bukkit.getPlayer(u);
            if (s == null || s.equals(p) || !s.hasPermission("sourcechat.spy.commands")) continue;
            MessageRequest notice = MessageRequest.of("spy-cmd")
                    .with(MessageRequest.Argument.untrustedText("player", p.getName()))
                    .with(MessageRequest.Argument.untrustedText("command", msg));
            plugin.messageService().send(s, notice);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSign(SignChangeEvent e) {
        Player p = e.getPlayer();
        if (!safeHasContentWork(p)) return;
        String[] lines = e.getLines();
        StringBuilder signText = new StringBuilder();
        for (String rawLine : lines) {
            String content = plain(rawLine);
            if (content.isBlank()) continue;
            if (signText.length() > 0) signText.append(" | ");
            signText.append(content);
        }
        if (signText.length() > 0) safeSpyContent("sign", p, signText.toString());
        if (p.hasPermission("sourcechat.bypass.filter")) return;
        for (int i = 0; i < lines.length; i++) {
            String t = plain(lines[i]);
            if (t.isBlank()) continue;
            Filters.Verdict v = safeContentCheck(p, t);
            if (v.blocked()) {
                e.setCancelled(true);
                sendVerdict(p, v);
                return;
            }
            if (!v.text().equals(t)) e.setLine(i, v.text());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBook(PlayerEditBookEvent e) {
        Player p = e.getPlayer();
        if (!safeHasContentWork(p)) return;
        BookMeta meta = e.getNewBookMeta();
        List<String> pages = meta.getPages();
        if (pages.size() > 100) {
            e.setCancelled(true);
            return;
        }
        StringBuilder bookText = new StringBuilder();
        for (String rawPage : pages) {
            String content = plain(rawPage);
            if (content.isBlank()) continue;
            if (bookText.length() > 0) bookText.append(" | ");
            int remaining = 512 - bookText.length();
            if (remaining <= 0) break;
            bookText.append(Filters.truncateUtf16(content, remaining));
        }
        if (bookText.length() > 0) safeSpyContent("book", p, bookText.toString());
        if (p.hasPermission("sourcechat.bypass.filter")) return;
        List<String> out = new ArrayList<>();
        boolean changed = false;
        for (String page : pages) {
            String t = plain(page);
            Filters.Verdict v = t.isBlank() ? null : safeContentCheck(p, t);
            if (v != null && v.blocked()) {
                e.setCancelled(true);
                sendVerdict(p, v);
                return;
            }
            if (v != null && !v.text().equals(t)) {
                out.add(v.text());
                changed = true;
            } else {
                out.add(page);
            }
        }
        if (changed) {
            meta.setPages(out);
            e.setNewBookMeta(meta);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAnvil(PrepareAnvilEvent e) {
        if (!(e.getView().getPlayer() instanceof Player p)) return;
        if (!safeHasContentWork(p)) return;
        String name = e.getView().getRenameText();
        if (name == null || name.isBlank()) return;
        safeSpyContent("anvil", p, name);
        if (p.hasPermission("sourcechat.bypass.filter")) return;
        Filters.Verdict v = safeAnvilCheck(p, name);
        if (v.blocked() || !v.text().equals(name)) e.setResult(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCommandSend(PlayerCommandSendEvent e) {
        if (!filters.enabled("security")) return;
        Player player = e.getPlayer();
        if (player.hasPermission("sourcechat.bypass.tab")) return;
        try {
            filters.filterCommandTree(player, e.getCommands());
        } catch (RuntimeException ex) {
            reportFailure("command-tree", ex);
            e.getCommands().clear();
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTab(TabCompleteEvent e) {
        if (!filters.enabled("security")) return;
        if (!(e.getSender() instanceof Player player) || !e.isCommand()) return;
        String buffer = e.getBuffer();
        try {
            if (filters.dangerousBuffer(buffer)) {
                e.setCancelled(true);
                return;
            }
            if (!player.hasPermission("sourcechat.bypass.tab")) {
                List<String> completions = new ArrayList<>(e.getCompletions());
                filters.filterTabCompletions(player, buffer, completions);
                e.setCompletions(completions);
            }
        } catch (RuntimeException ex) {
            reportFailure("tab-completion", ex);
            e.setCompletions(List.of());
        }
    }

    private boolean safeSpyIgnored(String command) {
        try {
            return filters.spyIgnored(command);
        } catch (RuntimeException ex) {
            reportFailure("command-spy", ex);
            return true;
        }
    }

    private void safeSpyContent(String type, Player player, String text) {
        try {
            filters.spyContent(type, player, text);
        } catch (RuntimeException ex) {
            reportFailure("content-spy", ex);
        }
    }

    private boolean safeHasContentWork(Player player) {
        try {
            return filters.hasContentWork(player);
        } catch (RuntimeException ex) {
            reportFailure("content-check", ex);
            return true;
        }
    }

    private Filters.Verdict safeContentCheck(Player player, String text) {
        try {
            return filters.checkContent(player, text);
        } catch (RuntimeException ex) {
            reportFailure("content-check", ex);
            return new Filters.Verdict(true, text, blockedMessage(player));
        }
    }

    private Filters.Verdict safeAnvilCheck(Player player, String text) {
        try {
            return filters.checkAnvilContent(player, text);
        } catch (RuntimeException ex) {
            reportFailure("anvil-check", ex);
            return new Filters.Verdict(true, text, blockedMessage(player));
        }
    }

    private MessageDocument safeCommandCheck(Player player, String command) {
        try {
            return filters.checkCommand(player, command);
        } catch (RuntimeException ex) {
            reportFailure("command-check", ex);
            return blockedMessage(player);
        }
    }

    private MessageDocument blockedMessage(Player player) {
        try {
            return MessageDocument.of(new MessageSegment.Literal(
                    plugin.messageService().plainText(player, MessageRequest.prefixed("blocked"))));
        } catch (RuntimeException ignored) {
            return MessageDocument.of(new MessageSegment.Literal("Este contenido o comando no está permitido."));
        }
    }

    private static String plain(String input) {
        String stripped = ChatColor.stripColor(input);
        return stripped == null ? "" : stripped;
    }

    private void sendVerdict(Player player, Filters.Verdict verdict) {
        if (verdict.message() != null) plugin.messageService().send(player, verdict.message());
        else plugin.messageService().send(player, MessageRequest.prefixed("blocked"));
    }

    private void reportFailure(String area, RuntimeException ex) {
        if (warnedFailures.add(area)) {
            plugin.getLogger().log(Level.SEVERE, "SourceChat no pudo evaluar " + area + "; esta acción se bloqueó por seguridad.", ex);
        }
    }
}
