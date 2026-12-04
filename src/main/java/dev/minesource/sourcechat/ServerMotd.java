package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerListPingEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * MOTD de la lista de servidores (lo que se ve en el menú de multijugador de Minecraft, ANTES de entrar).
 * Se configura en motd.yml. No tiene nada que ver con la bienvenida al entrar (joinquit/*.yml).
 */
final class ServerMotd implements Listener {

    private final SourceChat plugin;
    private volatile boolean enabled;
    private volatile boolean random;
    private volatile long rotateMs = 30_000L;
    private volatile int maxPlayers;
    private volatile List<List<String>> motds = List.of();

    ServerMotd(SourceChat plugin) {
        this.plugin = plugin;
    }

    void load() {
        YamlConfiguration y = Cfg.load(plugin, "motd.yml");
        enabled = y.getBoolean("enabled", false);
        random = y.getString("mode", "random").equalsIgnoreCase("random");
        rotateMs = Math.max(1, y.getInt("rotate-seconds", 30)) * 1000L;
        maxPlayers = Math.max(0, y.getInt("max-players", 0));
        List<List<String>> out = new ArrayList<>();
        for (Object o : y.getList("motds", List.of())) {
            List<String> lines = new ArrayList<>();
            if (o instanceof List<?> l) {
                for (Object x : l) if (lines.size() < 2) lines.add(String.valueOf(x));
            } else if (o != null) {
                lines.add(String.valueOf(o));
            }
            if (!lines.isEmpty()) out.add(List.copyOf(lines));
        }
        motds = List.copyOf(out);
    }

    @EventHandler
    public void onPing(ServerListPingEvent e) {
        if (!enabled) return;
        List<List<String>> m = motds;
        if (!m.isEmpty()) {
            int i = random ? ThreadLocalRandom.current().nextInt(m.size()) : (int) ((System.currentTimeMillis() / rotateMs) % m.size());
            var r = net.kyori.adventure.text.minimessage.tag.resolver.TagResolver.resolver(
                    Placeholder.unparsed("online", String.valueOf(e.getNumPlayers())),
                    Placeholder.unparsed("max", String.valueOf(maxPlayers > 0 ? maxPlayers : e.getMaxPlayers())));
            Component out = Component.empty();
            List<String> lines = m.get(i);
            for (int k = 0; k < lines.size(); k++) {
                if (k > 0) out = out.append(Component.newline());
                out = out.append(Text.MM.deserialize(Text.legacyToMini(lines.get(k)), r));
            }
            e.motd(out);
        }
        if (maxPlayers > 0) e.setMaxPlayers(maxPlayers);
    }
}
