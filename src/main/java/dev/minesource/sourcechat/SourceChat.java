package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.List;
import java.util.logging.Level;

/**
 * SourceChat: chat moderno, interactivo y configurable para Paper.
 * Los módulos opcionales (cosméticos, nombres/tab, juegos, anuncios, Discord) se activan y desactivan
 * desde config.yml o el panel de administración; si uno falla se apaga solo y el chat sigue funcionando.
 */
public final class SourceChat extends JavaPlugin {

    static final List<String> MODULES = List.of("cosmetics", "namesync", "games", "announcements", "discord",
            "tokens", "mentions", "joinquit", "filters");

    private Lang lang;
    private Settings settings;
    private ProfileStore profiles;
    private Eco eco;
    private Prompts prompts;
    private TokenService tokens;
    private Menus menus;
    private MenuFile menuFile;
    private Pics pics;
    private Names names;
    private Sounds sounds;
    private ChatState state;
    private boolean papi;

    // Módulos opcionales (null = desactivado)
    private Cosmetics cosmetics;
    private QuickSetup quick;
    private GameManager games;
    private Announcer announcer;
    private Discord discord;
    private Filters filters;
    private Welcome welcome;
    private ChatLog chatLog;
    private ModLog modLog;
    private Commands commands;
    private Logs logs;
    private Deaths deaths;
    private Extras extras;
    private CustomCommands customCommands;
    private Doctor doctor;
    private ServerMotd serverMotd;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Cfg.migrate(this);
        defaultImages();
        state = new ChatState();
        sounds = new Sounds(this);
        sounds.load();
        lang = new Lang(this);
        lang.load();
        settings = new Settings(this);
        profiles = new ProfileStore(this);
        profiles.load();
        profiles.start();
        eco = new Eco(this);
        prompts = new Prompts(this);
        tokens = new TokenService(this);
        tokens.start();
        pics = new Pics(this);
        menus = new Menus(this);
        menuFile = new MenuFile(this);
        menuFile.load();
        names = new Names(this);
        chatLog = new ChatLog(this);
        modLog = new ModLog(this);

        papi = getServer().getPluginManager().isPluginEnabled("PlaceholderAPI");
        if (papi) {
            try {
                new SourceExpansion(this).register();
                getLogger().info("PlaceholderAPI detectado: placeholders activados.");
            } catch (Throwable t) {
                papi = false;
                getLogger().log(Level.WARNING, "No se pudo registrar la expansión de PlaceholderAPI", t);
            }
        }

        startModules();
        getServer().getScheduler().runTask(this, () -> {
            if (doctor != null) doctor.logSummary();
        });

        logs = new Logs(this);
        logs.load();
        deaths = new Deaths(this);
        deaths.load();
        extras = new Extras(this);
        extras.load();
        customCommands = new CustomCommands(this);
        customCommands.load();
        serverMotd = new ServerMotd(this);
        serverMotd.load();
        doctor = new Doctor(this);
        getServer().getPluginManager().registerEvents(customCommands, this);
        getServer().getPluginManager().registerEvents(serverMotd, this);
        getServer().getPluginManager().registerEvents(logs, this);
        getServer().getPluginManager().registerEvents(deaths, this);
        getServer().getPluginManager().registerEvents(extras, this);
        getServer().getPluginManager().registerEvents(new ChatListener(this), this);
        getServer().getPluginManager().registerEvents(new JoinListener(this), this);
        getServer().getPluginManager().registerEvents(new MenuListener(this), this);

        bind(new AdminCommand(this), "sourcechat");
        commands = new Commands(this);
        bind(commands, "msg", "reply", "ignore", "togglemsg", "helpop", "conv");
        bind(new ModCommands(this), "mute", "unmute", "clearchat", "lockchat", "slowmode", "chatspy", "channel",
                "broadcast", "staffchat", "announce", "chatgame", "channelmute", "channelunmute");
        bind(extras, "rules", "ping", "players", "staff");
        bind(new CosmeticCommands(this), "cosmetics", "chatcolor", "namecolor", "prefix", "tag", "joinmsg",
                "quitmsg", "jointitle", "nick", "realname", "coins", "pay", "lang");

        getLogger().info("SourceChat " + getPluginMeta().getVersion() + " listo · identidad: "
                + (profiles.nameMode() ? "nombre (servidor no premium)" : "UUID") + " · idiomas: " + lang.codes());
    }

    /** Crea la carpeta images/ con dos imágenes de ejemplo solo si todavía no existe (nunca pisa las del usuario). */
    private void defaultImages() {
        File dir = new File(getDataFolder(), "images");
        if (dir.exists()) return;
        if (!dir.mkdirs()) {
            getLogger().warning("No se pudo crear la carpeta images/");
            return;
        }
        for (String n : new String[]{"logo.png", "ejemplo.gif"}) {
            if (getResource("images/" + n) != null) saveResource("images/" + n, false);
        }
    }

    private <T extends CommandExecutor & TabCompleter> void bind(T handler, String... commandNames) {
        for (String name : commandNames) {
            PluginCommand cmd = getCommand(name);
            if (cmd != null) {
                cmd.setExecutor(handler);
                cmd.setTabCompleter(handler);
            }
        }
    }

    public ChatLog chatLog() { return chatLog; }

    public ModLog modlog() { return modLog; }

    Commands commands() { return commands; }

    @Override
    public void onDisable() {
        stopModules();
        if (logs != null) logs.stop();
        if (customCommands != null) customCommands.stop();
        if (pics != null) pics.shutdown();
        if (tokens != null) tokens.stop();
        if (profiles != null) profiles.saveNow();
    }

    // ------------------------------------------------------------ módulos

    private void startModules() {
        stopModules();
        if (settings.module("cosmetics")) {
            try {
                cosmetics = new Cosmetics(this);
                cosmetics.load();
                quick = new QuickSetup(this);
                quick.start();
            } catch (Throwable t) {
                failModule("cosmetics", t);
            }
        }
        if (settings.module("games")) {
            try {
                games = new GameManager(this);
                games.start();
            } catch (Throwable t) {
                failModule("games", t);
            }
        }
        if (settings.module("announcements")) {
            try {
                announcer = new Announcer(this);
                announcer.start();
            } catch (Throwable t) {
                failModule("announcements", t);
            }
        }
        if (settings.module("discord")) {
            try {
                discord = new Discord(this);
                discord.start();
            } catch (Throwable t) {
                failModule("discord", t);
            }
        }
        if (settings.module("filters")) {
            try {
                filters = new Filters(this);
                filters.start();
            } catch (Throwable t) {
                failModule("filters", t);
            }
        }
        if (settings.module("joinquit")) {
            try {
                welcome = new Welcome(this);
                welcome.load();
            } catch (Throwable t) {
                failModule("joinquit", t);
            }
        }
        if (settings.module("namesync")) {
            try {
                names.applyAll();
            } catch (Throwable t) {
                failModule("namesync", t);
            }
        }
    }

    private void stopModules() {
        if (games != null) games.stop();
        games = null;
        if (announcer != null) announcer.stop();
        announcer = null;
        if (discord != null) discord.stop();
        discord = null;
        if (quick != null) quick.stop();
        quick = null;
        cosmetics = null;
        if (filters != null) filters.stop();
        filters = null;
        if (pics != null) pics.clear();
        welcome = null;
        if (names != null) names.resetAll();
    }

    /** Apaga un módulo que falló (sin guardar en config) para que el resto siga funcionando. */
    void failModule(String module, Throwable t) {
        if (!Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTask(this, () -> failModule(module, t));
            return;
        }
        getLogger().log(Level.SEVERE, "El módulo '" + module + "' falló y fue desactivado; el chat sigue funcionando.", t);
        getConfig().set("modules." + module, false);
        settings.reload();
        switch (module) {
            case "cosmetics" -> {
                if (quick != null) quick.stop();
                quick = null;
                cosmetics = null;
            }
            case "games" -> {
                if (games != null) games.stop();
                games = null;
            }
            case "announcements" -> {
                if (announcer != null) announcer.stop();
                announcer = null;
            }
            case "discord" -> {
                if (discord != null) discord.stop();
                discord = null;
            }
            case "namesync" -> names.resetAll();
            case "filters" -> {
                if (filters != null) filters.stop();
                filters = null;
            }
            case "joinquit" -> welcome = null;
            default -> {
            }
        }
    }

    /** Activa o desactiva un módulo y lo guarda en config.yml. */
    void setModule(String module, boolean on) {
        getConfig().set("modules." + module, on);
        saveConfig();
        settings.reload();
        startModules();
    }

    void reloadAll() {
        reloadConfig();
        settings.reload();
        lang.load();
        sounds.load();
        menuFile.load();
        pics.clear();
        if (logs != null) logs.load();
        if (deaths != null) deaths.load();
        if (extras != null) extras.load();
        if (customCommands != null) customCommands.load();
        if (serverMotd != null) serverMotd.load();
        if (doctor != null) doctor.logSummary();
        startModules();
    }

    Logs logs() { return logs; }
    CustomCommands customCommands() { return customCommands; }
    Doctor doctor() { return doctor; }
    Extras extras() { return extras; }
    Lang lang() { return lang; }
    Settings settings() { return settings; }
    ProfileStore profiles() { return profiles; }
    Eco eco() { return eco; }
    Prompts prompts() { return prompts; }
    TokenService tokens() { return tokens; }
    Menus menus() { return menus; }
    MenuFile menuFile() { return menuFile; }
    Pics pics() { return pics; }
    Names names() { return names; }
    Sounds sounds() { return sounds; }
    Filters filters() { return filters; }
    Welcome welcome() { return welcome; }
    ChatState state() { return state; }
    Cosmetics cosmetics() { return cosmetics; }
    QuickSetup quick() { return quick; }
    GameManager games() { return games; }
    Announcer announcer() { return announcer; }
    Discord discord() { return discord; }
    boolean papi() { return papi; }
}
