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
        final Profile pr = plugin.profiles().of(p);
        pr.name = p.getName();
        Settings s = plugin.settings();
        // Devuelve una apuesta de arcade retenida si el servidor cayó a mitad de una mano.
        if (pr.arcadeStake > 0 && plugin.games() != null) {
            org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && plugin.games() != null && plugin.games().arcade() != null) plugin.games().arcade().recover(p);
            }, 40L);
        }

        Cosmetics cos = plugin.cosmetics();
        Component custom = null;
        if (cos != null) {
            try {
                cos.sanitize(p, pr);
                custom = cos.joinMessage(p, pr);
            } catch (RuntimeException ex) {
                plugin.failModule("cosmetics", ex);
            }
        }
        final Welcome w = plugin.welcome();
        final Welcome.Prof wp = w == null ? null : w.pick(p);
        if (s.module("joinquit")) {
            Component msg = custom;
            if (msg == null && w != null) msg = w.joinMessage(p, wp, !p.hasPlayedBefore());
            if (msg == null) {
                msg = s.fmt("join", Placeholder.unparsed("player", p.getName()),
                        Placeholder.component("displayname", plugin.names().name(p, pr)));
            }
            boolean avatar = custom == null && w != null && wp != null && w.hasImage(wp) && wp.image().everyone();
            if (avatar) {
                e.joinMessage(null);
                w.announceJoin(p, wp, msg);
            } else if (plugin.getConfig().getBoolean("joinquit.log-to-console", true)) {
                e.joinMessage(msg);
            } else {
                // Sin eco en la consola: el mensaje solo llega a los jugadores.
                e.joinMessage(null);
                final Component m = msg;
                for (Player o : Bukkit.getOnlinePlayers()) o.sendMessage(m);
            }
        }

        Discord dc = plugin.discord();
        if (dc != null) dc.event("joins", "**+** " + p.getName());
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            plugin.names().apply(p);
            Cosmetics c = plugin.cosmetics();
            if (c != null) {
                try {
                    c.joinTitle(p, pr);
                } catch (RuntimeException ex) {
                    plugin.failModule("cosmetics", ex);
                }
            }
            if (w != null) {
                try {
                    w.effects(p, wp);
                } catch (RuntimeException ex) {
                    plugin.failModule("joinquit", ex);
                }
            } else if (plugin.getConfig().getBoolean("welcome.enabled", true) && s.module("joinquit")) {
                p.sendMessage(s.fmt(p, "welcome-message", Placeholder.unparsed("player", p.getName())));
            }
        }, 10L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        Profile pr = plugin.profiles().of(p);
        pr.testing.clear();
        Discord dc = plugin.discord();
        if (dc != null) dc.event("joins", "**-** " + p.getName());
        Settings s = plugin.settings();
        if (s.module("joinquit")) {
            Component custom = null;
            Cosmetics cos = plugin.cosmetics();
            if (cos != null) {
                try {
                    custom = cos.quitMessage(p, pr);
                } catch (RuntimeException ex) {
                    plugin.failModule("cosmetics", ex);
                }
            }
            Welcome w = plugin.welcome();
            if (custom == null && w != null) custom = w.quitMessage(p, w.pick(p));
            Component qm = custom != null ? custom : s.fmt("quit",
                    Placeholder.unparsed("player", p.getName()),
                    Placeholder.component("displayname", plugin.names().name(p, pr)));
            if (plugin.getConfig().getBoolean("joinquit.log-to-console", true)) {
                e.quitMessage(qm);
            } else {
                e.quitMessage(null);
                for (Player o : Bukkit.getOnlinePlayers()) if (!o.equals(p)) o.sendMessage(qm);
            }
        }
        plugin.names().removeTeam(p);
        if (plugin.games() != null) plugin.games().forget(p.getUniqueId());
    }
}
