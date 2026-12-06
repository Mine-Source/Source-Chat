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
 * Perfiles de bienvenida y despedida (motd/*.yml). Gana el perfil de mayor prioridad cuyo permiso tenga el jugador.
 * Cada perfil puede tener mensajes aleatorios, primera conexión, título, actionbar, bossbar, sonido, comandos y avatar.
 */
final class Motd {

    record Prof(String id, int priority, String permission, List<String> join, List<String> first, List<String> quit,
                List<String> priv, Pics.Spec image, String title, String subtitle, int in, int stay,
                int out, String actionbar, String bossText, String bossColor, String bossOverlay, int bossSeconds,
                String sound, List<String> commands, String quitSound, String toastIcon, String toastFrame,
                String toastTitle, String toastDesc, Map<String, String> joinPlayers, Map<String, String> quitPlayers) {
    }

    private static final String[] DEFAULTS = {"default", "vip", "staff"};

    private final SourceChat plugin;
    private volatile List<Prof> profiles = List.of();

    Motd(SourceChat plugin) {
        this.plugin = plugin;
    }

    /** Ids de los perfiles cargados (nombre del archivo sin .yml). */
    List<String> ids() {
        List<String> out = new ArrayList<>();
        for (Prof p : profiles) out.add(p.id());
        return out;
    }

    Prof find(String id) {
        for (Prof p : profiles) if (p.id().equalsIgnoreCase(id)) return p;
        return null;
    }

    /** ¿Este perfil dibuja imagen junto al mensaje de entrada? */
    boolean hasImage(Prof pr) {
        return pr != null && pr.image() != null && pr.image().enabled() && !pr.image().text().isEmpty() && plugin.pics().enabled();
    }

    void load() {
        File dir = new File(plugin.getDataFolder(), "motd");
        if (!dir.exists() && !dir.mkdirs()) {
            plugin.getLogger().warning("No se pudo crear motd/: los mensajes de entrada quedan desactivados.");
            profiles = List.of();
            return;
        }
        migrateLegacyProfiles(dir);
        for (String d : DEFAULTS) {
            File target = new File(dir, d + ".yml");
            if (!target.exists() && plugin.getResource("motd/" + d + ".yml") != null) {
                plugin.saveResource("motd/" + d + ".yml", false);
            }
        }
        List<Prof> list = new ArrayList<>();
        File[] files = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files != null) {
            for (File f : files) {
                String id = f.getName().substring(0, f.getName().length() - 4);
                YamlConfiguration y = Cfg.load(plugin, "motd/" + f.getName());
                list.add(parse(id, y));
            }
        }
        list.sort((a, b) -> Integer.compare(b.priority(), a.priority()));
        profiles = List.copyOf(list);
        plugin.pics().clear();
    }

    /** Migra perfiles antiguos sin sobrescribir los nuevos ni borrar los originales. */
    private void migrateLegacyProfiles(File targetDir) {
        File legacy = new File(plugin.getDataFolder(), "joinquit");
        File[] oldFiles = legacy.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (oldFiles == null) return;
        for (File old : oldFiles) {
            File target = new File(targetDir, old.getName());
            if (target.exists()) continue;
            try {
                String legacyText = java.nio.file.Files.readString(old.toPath(), java.nio.charset.StandardCharsets.UTF_8);
                legacyText = legacyText.replace("sourcechat.welcome.vip", "sourcechat.motd.vip")
                        .replace("sourcechat.welcome.staff", "sourcechat.motd.staff");
                java.nio.file.Files.writeString(target.toPath(), legacyText, java.nio.charset.StandardCharsets.UTF_8);
                plugin.getLogger().info("Perfil migrado: joinquit/" + old.getName() + " -> motd/" + old.getName());
            } catch (java.io.IOException ex) {
                plugin.getLogger().log(java.util.logging.Level.WARNING,
                        "No se pudo migrar joinquit/" + old.getName() + "; el original se conservó.", ex);
            }
        }
    }

    private static Prof parse(String id, YamlConfiguration y) {
        // "join.image" es la sección actual; "join.avatar" (versión 3.0) se sigue entendiendo.
        ConfigurationSection img = y.getConfigurationSection("join.image");
        if (img == null) img = y.getConfigurationSection("join.avatar");
        return new Prof(id, y.getInt("priority", 0), y.getString("permission", ""),
                y.getStringList("join.messages"), y.getStringList("join.first-messages"), y.getStringList("quit.messages"),
                y.getStringList("join.private"), Pics.Spec.parse(img),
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
            // Keep permissions assigned before the MOTD rename working.
            if (pr.permission().equalsIgnoreCase("sourcechat.motd.vip") && p.hasPermission("sourcechat.welcome.vip")) return pr;
            if (pr.permission().equalsIgnoreCase("sourcechat.motd.staff") && p.hasPermission("sourcechat.welcome.staff")) return pr;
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

    private Component composed(Player p, Pics.Spec s, List<Component> rows) {
        List<Component> text = new ArrayList<>();
        for (String raw : s.text()) text.add(line(p, raw));
        return Pics.compose(rows, text, s, plugin.getConfig().getDouble("images.pad-ratio", 1.5));
    }

    /** Publica la entrada con imagen (si está disponible) o el mensaje normal. Solo para show-to: everyone. */
    void announceJoin(Player p, Prof pr, Component fallback) {
        if (!hasImage(pr)) {
            if (fallback != null) Bukkit.broadcast(fallback);
            return;
        }
        final Pics.Spec s = pr.image();
        plugin.pics().get(p, s, rows -> {
            if (!p.isOnline()) return;
            if (rows == null) {
                if (fallback != null) Bukkit.broadcast(fallback);
                return;
            }
            Bukkit.broadcast(composed(p, s, rows));
        });
    }

    /** Imagen + texto solo para quien entra (show-to: self). */
    private void showPrivateImage(Player p, Prof pr) {
        final Pics.Spec s = pr.image();
        plugin.pics().get(p, s, rows -> {
            if (rows != null && p.isOnline()) p.sendMessage(composed(p, s, rows));
        });
    }

    /** Vista previa para administradores: solo la ve quien ejecuta el comando; no ejecuta comandos de consola. */
    boolean preview(Player p, String id) {
        Prof pr = id == null ? pick(p) : find(id);
        if (pr == null) return false;
        Component msg = joinMessage(p, pr, false);
        if (hasImage(pr)) {
            final Pics.Spec s = pr.image();
            plugin.pics().get(p, s, rows -> {
                if (!p.isOnline()) return;
                if (rows != null) p.sendMessage(composed(p, s, rows));
                else {
                    p.sendMessage(plugin.settings().msg(p, "motd-preview-noimage"));
                    if (msg != null) p.sendMessage(msg);
                }
                effects(p, pr, false);
            });
        } else {
            if (msg != null) p.sendMessage(msg);
            effects(p, pr, false);
        }
        return true;
    }

    /** Efectos privados al jugador (título, actionbar, bossbar, sonido, mensajes, comandos). Hilo principal. */
    void effects(Player p, Prof pr) {
        effects(p, pr, true);
    }

    void effects(Player p, Prof pr, boolean runCommands) {
        if (pr == null || !p.isOnline()) return;
        if (runCommands && hasImage(pr) && !pr.image().everyone()) showPrivateImage(p, pr);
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
        if (!runCommands) return;
        for (String c : pr.commands()) {
            if (c.isBlank()) continue;
            // "[book] nombre" abre al jugador el libro de un comando de commands/ (ej. "[book] ayuda").
            if (c.trim().regionMatches(true, 0, "[book]", 0, 6)) {
                if (plugin.customCommands() != null) plugin.customCommands().openBook(p, c.trim().substring(6).trim());
                continue;
            }
            String cmd = c.replace("%player%", p.getName());
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.startsWith("/") ? cmd.substring(1) : cmd);
        }
    }
}
