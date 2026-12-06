package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Autocomprobación (Poka-Yoke): revisa la configuración y avisa de los errores típicos ANTES de que den problemas
 * (sonidos mal escritos, imágenes que no existen, mundos mal nombrados, opciones peligrosas...). /sourcechat check.
 * Solo lee archivos y la configuración: no modifica nada.
 */
final class Doctor {

    private static final Pattern PAPI = Pattern.compile("%[a-zA-Z0-9]+_[^%\\s]+%");
    private static final Set<String> DEATH_KEYS = Set.of("player", "mob", "entity_attack", "default", "fall", "drowning", "fire",
            "lava", "void", "explosion", "starvation", "suffocation", "lightning", "poison", "wither", "contact", "freeze", "suicide",
            "magic", "projectile", "thorns", "fly_into_wall", "falling_block", "hot_floor", "cramming", "dragon_breath", "melting",
            "sonic_boom", "kill", "world_border", "custom", "dryout");

    private final SourceChat plugin;

    Doctor(SourceChat plugin) {
        this.plugin = plugin;
    }

    List<String> run() {
        List<String> out = new ArrayList<>();
        var c = plugin.getConfig();
        File base = plugin.getDataFolder();

        // Chat por mundo y canales
        if (c.getBoolean("world-chat.enabled", false)) {
            ConfigurationSection gs = c.getConfigurationSection("world-chat.groups");
            if (gs == null || gs.getKeys(false).isEmpty()) {
                out.add("world-chat está activado pero no tiene grupos: cada mundo hablará solo consigo mismo.");
            } else {
                for (String g : gs.getKeys(false)) {
                    for (String w : gs.getStringList(g)) {
                        if (Bukkit.getWorld(w) == null) {
                            out.add("world-chat.groups." + g + ": el mundo '" + w + "' no existe (revisa mayúsculas; si carga más tarde, ignóralo).");
                        }
                    }
                }
            }
        }
        String jc = c.getString("channels.join-channel", "");
        if (!jc.isEmpty() && !plugin.settings().channels().containsKey(jc.toLowerCase(Locale.ROOT))) {
            out.add("channels.join-channel: el canal '" + jc + "' no existe (canales: " + plugin.settings().channels().keySet() + ").");
        }
        for (Channel ch : plugin.settings().channels().values()) {
            for (String w : ch.worlds()) {
                if (Bukkit.getWorld(w) == null) out.add("Canal '" + ch.id() + "': el mundo '" + w + "' no existe.");
            }
        }

        // Opciones delicadas
        if (c.getBoolean("custom-commands.allow-console-actions", false)) {
            out.add("custom-commands.allow-console-actions está en true: quien edite commands/ puede ejecutar comandos de consola. Déjalo en false si no lo necesitas.");
        }
        if (c.getBoolean("antibot.enabled", false)) {
            for (String n : new String[]{"AuthMe", "nLogin", "LoginSecurity", "AuthMeReReloaded", "FastLogin"}) {
                if (Bukkit.getPluginManager().getPlugin(n) != null) {
                    out.add("antibot está activo y tienes " + n + ": comprueba que sus comandos (login, register) estén en antibot.allowed-commands.");
                    break;
                }
            }
        }
        if (c.getBoolean("logs.enabled", true) && c.getInt("logs.keep-days", 30) == 0) {
            out.add("logs.keep-days es 0: los registros diarios nunca se borran y el disco puede llenarse.");
        }
        if (c.getBoolean("newbie.enabled", false) && c.getBoolean("antibot.enabled", false) && c.getInt("newbie.minutes", 10) > 30) {
            out.add("newbie.minutes es muy alto (" + c.getInt("newbie.minutes", 10) + "): los jugadores nuevos pasarán mucho tiempo sin poder hablar.");
        }

        // Join/Quit: anuncios públicos y primera entrada.
        ConfigurationSection joinProfiles = c.getConfigurationSection("joinquit.profiles");
        if (joinProfiles != null) {
            for (String id : joinProfiles.getKeys(false)) {
                ConfigurationSection profile = joinProfiles.getConfigurationSection(id);
                if (profile == null) continue;
                String where = "config.yml → joinquit.profiles." + id;
                if (profile.getStringList("join.first-messages").size() > 1)
                    out.add(where + ".join.first-messages tiene varias líneas; es un anuncio público, mejor deja una sola.");
            }
        }

        // MOTD: bienvenida privada. Ya no se leen perfiles externos en carpetas.
        ConfigurationSection motdProfiles = c.getConfigurationSection("motd.profiles");
        if (motdProfiles == null || motdProfiles.getKeys(false).isEmpty()) {
            if (c.getBoolean("modules.motd", true)) out.add("motd.profiles está vacío: no se mostrará la bienvenida privada.");
        } else {
            for (String id : motdProfiles.getKeys(false)) {
                ConfigurationSection profile = motdProfiles.getConfigurationSection(id);
                if (profile == null) continue;
                String where = "config.yml → motd.profiles." + id;
                ConfigurationSection img = profile.getConfigurationSection("image");
                if (img != null && img.getBoolean("enabled", false)) {
                    String src = img.getString("source", "player");
                    String val = img.getString("value", "");
                    if (src.equalsIgnoreCase("file") && (val.isBlank() || !new File(base, "images/" + val).isFile()))
                        out.add(where + ".image: no existe images/" + val + "; se mostrará el texto sin imagen.");
                    if (src.equalsIgnoreCase("url") && !c.getBoolean("images.allow-urls", false))
                        out.add(where + ".image usa source: url pero images.allow-urls está en false.");
                    if (img.getString("show-to", "self").equalsIgnoreCase("everyone"))
                        out.add(where + ".image.show-to: everyone se ignora: el MOTD es privado y solo lo recibe quien entra.");
                }
                String sound = profile.getString("sound", "");
                if (!Suggest.soundOk(sound)) out.add(where + ".sound '" + sound + "' no es un sonido válido.");
                for (String command : profile.getStringList("commands")) {
                    String value = command.trim().toLowerCase(Locale.ROOT);
                    if (value.startsWith("[book]")) {
                        String book = value.substring(6).trim();
                        if (plugin.customCommands() == null || !plugin.customCommands().hasBook(book))
                            out.add(where + ".commands '[book] " + book + "': no existe un comando con libro llamado así en commands/.");
                    }
                }
                papi(out, where, profile);
            }
        }

        // Comandos propios (avisos que dejó la carga)
        if (plugin.customCommands() != null) out.addAll(plugin.customCommands().issues());

        // Muertes
        YamlConfiguration dy = new YamlConfiguration();
        File df = new File(base, "deaths.yml");
        if (df.isFile()) {
            try {
                dy.load(df);
                ConfigurationSection ms = dy.getConfigurationSection("messages");
                if (ms != null) {
                    for (String k : ms.getKeys(false)) {
                        if (!DEATH_KEYS.contains(k.toLowerCase(Locale.ROOT))) {
                            String s = Suggest.closest(k, DEATH_KEYS);
                            out.add("deaths.yml: la causa '" + k + "' no existe" + (s != null ? " (¿quisiste decir '" + s + "'?)" : "") + ".");
                        }
                    }
                }
            } catch (Exception ex) {
                out.add("deaths.yml: YAML inválido (" + firstLine(ex.getMessage()) + ").");
            }
        }

        // Reglas
        File rf = new File(base, "rules.yml");
        if (rf.isFile()) {
            YamlConfiguration ry = YamlConfiguration.loadConfiguration(rf);
            if (ry.getList("pages", List.of()).isEmpty()) out.add("rules.yml no tiene páginas: /rules dirá que no hay reglas.");
            papi(out, "rules.yml", ry);
        }
        return out;
    }

    /** Avisa si un archivo usa %variables% de PlaceholderAPI y PlaceholderAPI no está instalado. */
    private void papi(List<String> out, String where, ConfigurationSection y) {
        if (plugin.papi()) return;
        for (String k : y.getKeys(true)) {
            Object v = y.get(k);
            boolean hit = false;
            if (v instanceof String s) hit = PAPI.matcher(s).find();
            else if (v instanceof List<?> l) for (Object o : l) if (o instanceof String s2 && PAPI.matcher(s2).find()) hit = true;
            if (hit) {
                out.add(where + ": usa %variables% de PlaceholderAPI (en '" + k + "') pero PlaceholderAPI no está instalado: saldrán tal cual.");
                return;
            }
        }
    }

    private static String firstLine(String s) {
        if (s == null) return "?";
        int i = s.indexOf('\n');
        return i > 0 ? s.substring(0, i) : s;
    }

    /** Escribe el resumen en la consola (al arrancar y al recargar). Máximo 12 líneas. */
    void logSummary() {
        List<String> l = run();
        if (l.isEmpty()) return;
        plugin.getLogger().warning("Autocomprobación: " + l.size() + " aviso(s). Detalle completo: /sourcechat check");
        for (int i = 0; i < Math.min(12, l.size()); i++) plugin.getLogger().warning(" - " + l.get(i));
        if (l.size() > 12) plugin.getLogger().warning(" ... y " + (l.size() - 12) + " más.");
    }
}
