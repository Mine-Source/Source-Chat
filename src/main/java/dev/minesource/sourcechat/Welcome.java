package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Perfiles de bienvenida y despedida (joinquit/*.yml). Gana el perfil de mayor prioridad cuyo permiso tenga el jugador.
 * Cada perfil puede tener mensajes aleatorios, primera conexión, título, actionbar, bossbar, sonido, comandos y avatar.
 */
final class Welcome {

    record Prof(String id, int priority, String permission, List<String> join, List<String> first, List<String> quit,
                List<String> priv, List<String> avatarText, boolean avatar, String title, String subtitle, int in, int stay,
                int out, String actionbar, String bossText, String bossColor, String bossOverlay, int bossSeconds,
                String sound, List<String> commands, String quitSound, String toastIcon, String toastFrame,
                String toastTitle, String toastDesc, Map<String, String> joinPlayers, Map<String, String> quitPlayers) {
    }

    private static final String[] DEFAULTS = {"default", "vip", "staff"};

    private final SourceChat plugin;
    private volatile List<Prof> profiles = List.of();
    private final Avatar avatar;

    Welcome(SourceChat plugin) {
        this.plugin = plugin;
        this.avatar = new Avatar(plugin);
    }

    Avatar avatar() {
        return avatar;
    }

    void load() {
        File dir = new File(plugin.getDataFolder(), "joinquit");
        if (!dir.exists()) {
            dir.mkdirs();
            for (String d : DEFAULTS) {
                if (plugin.getResource("joinquit/" + d + ".yml") != null) plugin.saveResource("joinquit/" + d + ".yml", false);
            }
        }
        List<Prof> list = new ArrayList<>();
        File[] files = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files != null) {
            for (File f : files) {
                String id = f.getName().substring(0, f.getName().length() - 4);
                YamlConfiguration y = Cfg.load(plugin, "joinquit/" + f.getName());
                list.add(parse(id, y));
            }
        }
        list.sort((a, b) -> Integer.compare(b.priority(), a.priority()));
        profiles = List.copyOf(list);
        avatar.clear();
    }

    private static Prof parse(String id, YamlConfiguration y) {
        return new Prof(id, y.getInt("priority", 0), y.getString("permission", ""),
                y.getStringList("join.messages"), y.getStringList("join.first-messages"), y.getStringList("quit.messages"),
                y.getStringList("join.private"), y.getStringList("join.avatar.text"), y.getBoolean("join.avatar.enabled", false),
                y.getString("join.title.title", ""), y.getString("join.title.subtitle", ""),
                y.getInt("join.title.fade-in", 10), y.getInt("join.title.stay", 50), y.getInt("join.title.fade-out", 20),
                y.getString("join.actionbar", ""), y.getString("join.bossbar.text", ""), y.getString("join.bossbar.color", "PURPLE"),
                y.getString("join.bossbar.overlay", "PROGRESS"), y.getInt("join.bossbar.seconds", 6),
                y.getString("join.sound", ""), y.getStringList("join.commands"), y.getString("quit.sound", ""),
                y.getString("join.toast.icon", "PLAYER_HEAD"), y.getString("join.toast.frame", "goal"),
                y.getString("join.toast.title", ""), y.getString("join.toast.description", ""),
                players(y.getConfigurationSection("join.players")), players(y.getConfigurationSection("quit.players")));
    }

    /** Mensajes propios por jugador (nombre en minúsculas -> texto). */
    private static Map<String, String> players(ConfigurationSection cs) {
        Map<String, String> m = new HashMap<>();
        if (cs != null) {
            for (String k : cs.getKeys(false)) {
                String v = cs.getString(k);
                if (v != null && !v.isBlank()) m.put(k.toLowerCase(Locale.ROOT), v);
            }
        }
        return m;
    }

    Prof pick(Player p) {
        for (Prof pr : profiles) {
            if (pr.permission().isEmpty() || p.hasPermission(pr.permission())) return pr;
        }
        return null;
    }

    private Component line(Player p, String raw, TagResolver... extra) {
        return build(p, resolve(p, raw), extra);
    }

    /** PlaceholderAPI se resuelve una sola vez (seguro contra inyección); las animaciones solo cambian {phase}. */
    private String resolve(Player p, String raw) {
        return plugin.papi() ? PapiHook.safe(p, raw) : raw;
    }

    private Component build(Player p, String resolved, TagResolver... extra) {
        String t = Text.legacyToMini(resolved);
        TagResolver[] all = new TagResolver[extra.length + 3];
        System.arraycopy(extra, 0, all, 0, extra.length);
        all[extra.length] = Placeholder.unparsed("player", p.getName());
        all[extra.length + 1] = Placeholder.unparsed("online", String.valueOf(Bukkit.getOnlinePlayers().size()));
        all[extra.length + 2] = Placeholder.component("displayname", plugin.names().name(p, plugin.profiles().of(p)));
        return Text.MM.deserialize(t, all);
    }

    private static String random(List<String> l) {
        return l.isEmpty() ? null : l.get(ThreadLocalRandom.current().nextInt(l.size()));
    }

    /** Mensaje público de entrada (aleatorio; distinto en la primera conexión). null = usar el de idioma. */
    Component joinMessage(Player p, Prof pr, boolean first) {
        if (pr == null) return null;
        String own = pr.joinPlayers().get(p.getName().toLowerCase(Locale.ROOT));
        String raw = own != null ? own : first && !pr.first().isEmpty() ? random(pr.first()) : random(pr.join());
        return raw == null ? null : line(p, raw);
    }

    Component quitMessage(Player p, Prof pr) {
        if (pr == null) return null;
        String own = pr.quitPlayers().get(p.getName().toLowerCase(Locale.ROOT));
        String raw = own != null ? own : random(pr.quit());
        return raw == null ? null : line(p, raw);
    }

    /** Publica la entrada con avatar (si está disponible) o el mensaje normal. */
    void announceJoin(Player p, Prof pr, Component fallback) {
        if (pr == null || !pr.avatar() || pr.avatarText().isEmpty() || !avatar.enabled()) {
            if (fallback != null) Bukkit.broadcast(fallback);
            return;
        }
        avatar.get(p, rows -> {
            if (rows == null) {
                if (fallback != null) Bukkit.broadcast(fallback);
                return;
            }
            Component all = Component.empty();
            int n = Math.max(rows.size(), pr.avatarText().size());
            for (int i = 0; i < n; i++) {
                Component row = i < rows.size() ? rows.get(i) : Component.text("        ");
                Component txt = i < pr.avatarText().size() ? line(p, pr.avatarText().get(i)) : Component.empty();
                all = all.append(row).append(Component.text("  ")).append(txt);
                if (i < n - 1) all = all.append(Component.newline());
            }
            Bukkit.broadcast(all);
        });
    }

    /** Efectos privados al jugador (título, actionbar, bossbar, sonido, mensajes, comandos). Hilo principal. */
    void effects(Player p, Prof pr) {
        if (pr == null || !p.isOnline()) return;
        if (!pr.title().isEmpty() || !pr.subtitle().isEmpty()) {
            if (Fx.animated(pr.title()) || Fx.animated(pr.subtitle())) {
                Fx.title(plugin, p, resolve(p, pr.title()), resolve(p, pr.subtitle()), pr.in(), pr.stay(), pr.out(),
                        t -> build(p, t));
            } else {
                Fx.title(p, line(p, pr.title()), line(p, pr.subtitle()), pr.in(), pr.stay(), pr.out());
            }
        }
        if (!pr.actionbar().isEmpty()) {
            if (Fx.animated(pr.actionbar())) Fx.actionbar(plugin, p, resolve(p, pr.actionbar()), t -> build(p, t));
            else p.sendActionBar(line(p, pr.actionbar()));
        }
        if (!pr.toastTitle().isEmpty() && Toast.enabled(plugin)) {
            Toast.send(plugin, p, pr.toastIcon(), pr.toastFrame(), line(p, pr.toastTitle()), line(p, pr.toastDesc()));
        }
        if (!pr.bossText().isEmpty()) {
            Fx.bossbar(plugin, p, line(p, pr.bossText()), Fx.color(pr.bossColor(), net.kyori.adventure.bossbar.BossBar.Color.PURPLE),
                    Fx.overlay(pr.bossOverlay()), pr.bossSeconds());
        }
        for (String l : pr.priv()) p.sendMessage(line(p, l));
        if (!pr.sound().isEmpty()) Sounds.raw(p, pr.sound());
        for (String c : pr.commands()) {
            if (c.isBlank()) continue;
            String cmd = c.replace("%player%", p.getName());
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.startsWith("/") ? cmd.substring(1) : cmd);
        }
    }
}
