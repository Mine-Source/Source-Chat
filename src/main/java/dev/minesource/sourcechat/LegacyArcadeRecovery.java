package dev.minesource.sourcechat;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;

/**
 * Compatibilidad de actualización: devuelve apuestas retenidas por el antiguo Arcade
 * de SourceChat. No contiene ni inicia minijuegos.
 */
final class LegacyArcadeRecovery {
    private LegacyArcadeRecovery() {
    }

    static void recoverPending(SourceChat plugin, Player player) {
        Profile profile = plugin.profiles().of(player);
        long pending = profile.arcadeStake;
        if (pending <= 0) return;
        if (!plugin.eco().deposit(player, pending)) {
            plugin.getLogger().severe("No se pudo devolver el saldo pendiente del Arcade a " + player.getName()
                    + " (" + pending + "). Se conserva en data.yml para reintentar.");
            player.sendMessage(plugin.settings().msg(player, "arcade-refund-failed",
                    Placeholder.unparsed("coins", plugin.eco().fmt(pending))));
            return;
        }
        profile.arcadeStake = 0;
        plugin.profiles().touch();
        plugin.profiles().flush();
        player.sendMessage(plugin.settings().msg(player, "arcade-refund",
                Placeholder.unparsed("coins", plugin.eco().fmt(pending))));
    }
}
