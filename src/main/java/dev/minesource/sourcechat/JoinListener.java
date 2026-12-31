package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.time.Duration;

/** Coordina anuncios públicos Join/Quit, MOTD privado, cosméticos y sincronización de nombres. */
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
        // Devuelve cualquier apuesta heredada pendiente del antiguo Arcade, sin volver a iniciar ese sistema.
        if (pr.arcadeStake > 0) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) LegacyArcadeRecovery.recoverPending(plugin, p);
            }, 40L);
        }

        // Anuncio público de entrada: independiente del MOTD privado.
        JoinQuit joinQuit = plugin.joinQuit();
        JoinQuit.Prof joinProfile = joinQuit == null ? null : joinQuit.pick(p);
        if (s.module("joinquit")) {
            Component message = Cosmo.message(p, Cosmo.JOINMSG, plugin.names().name(p, pr));
            if (message == null && joinQuit != null) message = joinQuit.joinMessage(p, joinProfile, !p.hasPlayedBefore());
            if (message == null) {
                message = plugin.messages().fmt("join", Placeholder.unparsed("player", p.getName()),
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
            // A cosmetic title takes precedence over the MOTD title. SourceCosmetics
            // delegates rendering here whenever SourceChat is installed, so only one
            // plugin sends the final title packet.
            showCosmeticJoinTitle(p);
        }, delay);
    }

    private void showCosmeticJoinTitle(Player player) {
        Cosmo.JoinTitle cosmetic = Cosmo.joinTitle(player);
        if (cosmetic == null) return;
        Component title = Text.SAFE.deserialize(cosmetic.title(),
                Placeholder.unparsed("player", player.getName()));
        String rawSubtitle = cosmetic.subtitle();
        Component subtitle = rawSubtitle == null || rawSubtitle.isBlank()
                ? Component.empty()
                : Text.SAFE.deserialize(rawSubtitle, Placeholder.unparsed("player", player.getName()));
        Title.Times times = Title.Times.times(Duration.ofMillis(500), Duration.ofMillis(3000),
                Duration.ofMillis(800));
        Title packet = Title.title(title, subtitle, times);
        if ("all".equalsIgnoreCase(cosmetic.audience())) {
            for (Player viewer : Bukkit.getOnlinePlayers()) viewer.showTitle(packet);
        } else {
            player.showTitle(packet);
        }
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
            Component custom = Cosmo.message(p, Cosmo.QUITMSG, plugin.names().name(p, pr));
            JoinQuit jq = plugin.joinQuit();
            Component message = custom != null ? custom : jq == null ? null : jq.quitMessage(p, jq.pick(p));
            if (message == null) {
                message = plugin.messages().fmt("quit", Placeholder.unparsed("player", p.getName()),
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
