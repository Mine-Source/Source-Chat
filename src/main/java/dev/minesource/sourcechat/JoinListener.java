package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Entrada y salida: mensajes de bienvenida (cosméticos), títulos, mensaje de bienvenida y sincronización de nombres. */
final class JoinListener implements Listener {

    private final SourceChat plugin;

    JoinListener(SourceChat plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        final Player p = e.getPlayer();
        Cosmo.refresh(p);
        final Profile pr = plugin.profiles().of(p);
        pr.name = p.getName();
        Settings s = plugin.settings();
        // Devuelve una apuesta de arcade retenida si el servidor cayó a mitad de una mano.
        if (pr.arcadeStake > 0 && plugin.games() != null) {
            org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && plugin.games() != null && plugin.games().arcade() != null) plugin.games().arcade().recover(p);
            }, 40L);
        }

        // Anuncio público de entrada: independiente del MOTD privado.
        JoinQuit joinQuit = plugin.joinQuit();
        JoinQuit.Prof joinProfile = joinQuit == null ? null : joinQuit.pick(p);
        if (s.module("joinquit")) {
            Component message = Cosmo.message(p, Cosmo.JOINMSG, plugin.names().name(p, pr));
            if (message == null && joinQuit != null) message = joinQuit.joinMessage(p, joinProfile, !p.hasPlayedBefore());
            if (message == null) {
                message = s.fmt("join", Placeholder.unparsed("player", p.getName()),
                        Placeholder.component("displayname", plugin.names().name(p, pr)));
            }
            e.joinMessage(message);
            if (joinQuit != null && !joinQuit.logToConsole()) {
                e.joinMessage(null);
                Component outgoing = message;
                for (Player online : Bukkit.getOnlinePlayers()) online.sendMessage(outgoing);
            }
        }

        Discord dc = plugin.discord();
        if (dc != null) dc.event("joins", "**+** " + p.getName());
        int delay = Math.max(0, Math.min(200, plugin.getConfig().getInt("motd.delay-ticks", 10)));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            plugin.names().apply(p);
            if (s.module("motd") && plugin.motd() != null) {
                try {
                    plugin.motd().effects(p, plugin.motd().pick(p));
                } catch (RuntimeException ex) {
                    plugin.failModule("motd", ex);
                }
            }
        }, delay);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        Profile pr = plugin.profiles().of(p);
        pr.testing.clear();
        if (plugin.commands() != null) plugin.commands().forgetHelpop(p.getUniqueId());
        Discord dc = plugin.discord();
        if (dc != null) dc.event("joins", "**-** " + p.getName());
        Settings s = plugin.settings();
        if (s.module("joinquit")) {
            Component custom = Cosmo.message(p, Cosmo.QUITMSG, plugin.names().name(p, pr));
            JoinQuit jq = plugin.joinQuit();
            Component message = custom != null ? custom : jq == null ? null : jq.quitMessage(p, jq.pick(p));
            if (message == null) {
                message = s.fmt("quit", Placeholder.unparsed("player", p.getName()),
                        Placeholder.component("displayname", plugin.names().name(p, pr)));
            }
            if (jq == null || jq.logToConsole()) {
                e.quitMessage(message);
            } else {
                e.quitMessage(null);
                for (Player online : Bukkit.getOnlinePlayers()) if (!online.equals(p)) online.sendMessage(message);
            }
        }
        plugin.names().removeTeam(p);
        if (plugin.games() != null) plugin.games().forget(p.getUniqueId());
        Cosmo.clear(p);
    }
}
