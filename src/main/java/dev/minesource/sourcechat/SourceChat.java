package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.List;
import java.util.logging.Level;

/**
 * SourceChat: chat moderno, interactivo y configurable para Paper.
 * Los módulos opcionales (nombres/tab, juegos, anuncios, Join/Quit, MOTD y Discord) se activan y desactivan
 * desde config.yml o el panel de administración; si uno falla se apaga solo y el chat sigue funcionando.
 */
public final class SourceChat extends JavaPlugin {

    static final List<String> MODULES = List.of("namesync", "games", "announcements", "discord",
            "tokens", "mentions", "joinquit", "motd", "filters", "mail", "chatbots");

    private Lang lang;
    private Settings settings;
    private PaperMessages messages;
    private MessageService messageService;
    private SpigotPlatform spigotPlatform;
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
    private SourceExpansion sourceExpansion;

    // Módulos opcionales (null = desactivado)
    private GameManager games;
    private Announcer announcer;
    private volatile Discord discord;
    private Filters filters;
    private Motd motd;
    private JoinQuit joinQuit;
    private ChatLog chatLog;
    private ModLog modLog;
    private Commands commands;
    private MailService mail;
    private SourceMailAPI mailApi;
    private SourceChatAPI chatApi;
    private SourceChatPlatformAPI platformApi;
    private Logs logs;
    private Deaths deaths;
    private Extras extras;
    private CustomCommands customCommands;
    private ChatBots chatBots;
    private Doctor doctor;
    private final ChatPipelineMetrics chatPipelineMetrics = new ChatPipelineMetrics();
    private volatile ChatRuleExecutor chatRuleExecutor;

    @Override
    public void onEnable() {
        // Select the backend before constructing platform-specific consumers.
        // Paper gets the full Adventure pipeline; Spigot gets the isolated Bukkit/Bungee
        // bootstrap and never initializes Paper-only modules.
        if (!PlatformRuntime.supportsPaperRuntime(getClass().getClassLoader())) {
            enableSpigotRuntime();
            return;
        }

        chatRuleExecutor = new ChatRuleExecutor(chatPipelineMetrics);
        saveDefaultConfig();
        Cfg.migrate(this);
        defaultImages();
        state = new ChatState();
        sounds = new Sounds(this);
        sounds.load();
        lang = new Lang(this);
        lang.load();
        settings = new Settings(this);
        messages = new PaperMessages(this);
        messageService = new PaperMessageService(this);
        profiles = new ProfileStore(this);
        profiles.load();
        profiles.start();
        eco = new Eco(this);
        prompts = new Prompts(this);
        tokens = new TokenService(this);
        pics = new Pics(this);
        menus = new Menus(this);
        menuFile = new MenuFile(this);
        menuFile.load();
        names = new Names(this);
        chatLog = new ChatLog(this);
        modLog = new ModLog(this);
        mail = new MailService(this);
        mailApi = new SourceMailAPI(mail);
        chatApi = new SourceChatAPI(this);
        platformApi = new SourceChatPlatformAPI(this);
        getServer().getServicesManager().register(SourceChatAPI.class, chatApi, this, ServicePriority.Normal);
        getServer().getServicesManager().register(SourceChatPlatformAPI.class, platformApi, this, ServicePriority.Normal);
        getServer().getServicesManager().register(SourceMailAPI.class, mailApi, this, ServicePriority.Normal);

        papi = getServer().getPluginManager().isPluginEnabled("PlaceholderAPI");
        if (papi) {
            try {
                sourceExpansion = new SourceExpansion(this);
                if (sourceExpansion.register()) {
                    getLogger().info("PlaceholderAPI detectado: placeholders activados.");
                } else {
                    sourceExpansion = null;
                    papi = false;
                    getLogger().warning("PlaceholderAPI está instalado, pero no se pudo registrar %sourcechat_*%; se desactiva el puente para evitar placeholders obsoletos o duplicados.");
                }
            } catch (Throwable t) {
                sourceExpansion = null;
                papi = false;
                getLogger().log(Level.WARNING, "No se pudo registrar la expansión de PlaceholderAPI", t);
            }
        }

        // Copia metadatos de cosméticos al cache principal antes de que AsyncChatEvent los consulte.
        Cosmo.refreshAll();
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
        chatBots = new ChatBots(this);
        chatBots.load();
        doctor = new Doctor(this);
        getServer().getPluginManager().registerEvents(customCommands, this);
        getServer().getPluginManager().registerEvents(logs, this);
        getServer().getPluginManager().registerEvents(deaths, this);
        getServer().getPluginManager().registerEvents(extras, this);
        if (!registerPaperChatListener()) {
            getLogger().severe("No se pudo inicializar el adaptador de chat obligatorio; SourceChat se desactivará para evitar un servidor parcialmente funcional.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getServer().getPluginManager().registerEvents(new JoinListener(this), this);
        getServer().getPluginManager().registerEvents(new MenuListener(this), this);
        getServer().getPluginManager().registerEvents(mail, this);

        bind(new AdminCommand(this), "sourcechat");
        commands = new Commands(this);
        bind(commands, "msg", "reply", "ignore", "togglemsg", "conv");
        bind(mail, "mail");
        bind(new ModCommands(this), "chatmute", "chatunmute", "clearchat", "lockchat", "slowmode", "chatspy", "channel",
                "broadcast", "announce", "chatgame", "channelmute", "channelunmute");
        bind(extras, "players", "staff");
        bind(new ProfileCommands(this), "nick", "realname", "lang");

        getLogger().info("SourceChat " + getDescription().getVersion() + " listo · identidad: "
                + (profiles.nameMode() ? "nombre (servidor no premium)" : "UUID") + " · idiomas: " + lang.codes());
    }


    /**
     * Minimal native-Spigot bootstrap. Paper-only consumers are deliberately not
     * constructed here: their Adventure/Paper method descriptors must never be
     * reached by a Spigot classloader. The neutral channel API, profile persistence,
     * audit log and native chat pipeline remain available.
     */
    private void enableSpigotRuntime() {
        getLogger().info("Adventure no detectado: iniciando backend Bukkit/Bungee nativo para Spigot.");
        saveDefaultConfig();
        Cfg.migrate(this);
        state = new ChatState();
        lang = new Lang(this);
        lang.load();
        settings = new Settings(this);
        messageService = new SpigotMessageService(this);
        spigotPlatform = new SpigotPlatform(this);
        profiles = new ProfileStore(this);
        profiles.load();
        profiles.start();
        chatLog = new ChatLog(this);
        modLog = new ModLog(this);
        logs = new Logs(this);
        logs.load();
        platformApi = new SourceChatPlatformAPI(this);
        getServer().getServicesManager().register(SourceChatPlatformAPI.class, platformApi,
                this, ServicePriority.Normal);
        getServer().getPluginManager().registerEvents(logs, this);
        getServer().getPluginManager().registerEvents(new SpigotMenuListener(), this);
        bind(new SpigotMenuCommand(this), "sourcechat");
        bind(new SpigotModCommands(this), "chatmute", "chatunmute");
        if (!registerSpigotChatListener()) {
            getLogger().severe("No se pudo cargar el listener nativo Spigot; se desactiva SourceChat.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getLogger().info("SourceChat " + getDescription().getVersion()
                + " iniciado en modo Spigot: chat, canales, perfiles, API neutral e historial activos. "
                + "Los módulos que requieren Adventure/Paper no se inicializan en este runtime.");
    }

    private boolean registerSpigotChatListener() {
        try {
            Class<?> adapter = Class.forName("dev.minesource.sourcechat.SpigotChatListener");
            Object instance = adapter.getDeclaredConstructor(SourceChat.class).newInstance(this);
            if (!(instance instanceof org.bukkit.event.Listener listener)) {
                throw new IllegalStateException("SpigotChatListener no implementa Listener");
            }
            getServer().getPluginManager().registerEvents(listener, this);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            getLogger().log(Level.SEVERE, "No se pudo cargar el adaptador nativo Spigot.", ex);
            return false;
        }
    }

    /**
     * Loads the Paper chat adapter only when the runtime provides its API.
     * Keeping the Paper event class behind reflection prevents SourceChat's main
     * plugin class from eagerly resolving AsyncChatEvent on non-Paper servers.
     * A missing adapter is reported explicitly; this is not a Spigot chat fallback.
     */
    private boolean registerPaperChatListener() {
        try {
            Class<?> adapter = Class.forName("dev.minesource.sourcechat.PaperChatListener");
            Object instance = adapter.getDeclaredConstructor(SourceChat.class).newInstance(this);
            if (!(instance instanceof org.bukkit.event.Listener listener)) {
                throw new IllegalStateException("PaperChatListener no implementa Listener");
            }
            getServer().getPluginManager().registerEvents(listener, this);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            getLogger().log(Level.SEVERE,
                    "No se pudo cargar o registrar el adaptador de chat Paper. SourceChat no puede continuar sin el pipeline de chat.", ex);
            return false;
        }
    }

    /** Añade imágenes de ejemplo que falten sin sobrescribir archivos personalizados. */
    private void defaultImages() {
        File dir = new File(getDataFolder(), "images");
        if (!dir.exists() && !dir.mkdirs()) {
            getLogger().warning("No se pudo crear la carpeta images/");
            return;
        }
        for (String n : new String[]{"logo.png", "ejemplo.gif"}) {
            File target = new File(dir, n);
            if (!target.exists() && getResource("images/" + n) != null) {
                saveResource("images/" + n, false);
            }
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

    MailService mail() { return mail; }

    /** Public API for other plugins that integrate with SourceMail. */
    public SourceMailAPI mailApi() { return mailApi; }

    /** Public, versioned API for trusted integrations with SourceChat channels. */
    public SourceChatAPI api() { return chatApi; }

    /** Platform-neutral, versioned API for integrations that must not depend on Adventure. */
    public SourceChatPlatformAPI platformApi() { return platformApi; }

    /** Bukkit-only UI/effects facade; non-null only on native Spigot. */
    SpigotPlatform spigotPlatform() { return spigotPlatform; }

    Commands commands() { return commands; }

    @Override
    public void onDisable() {
        boolean nativeSpigot = spigotPlatform != null;
        // Rechaza trabajo nuevo y detiene workers antes de desmontar filtros/servicios.
        if (chatRuleExecutor != null) {
            chatRuleExecutor.close();
            chatRuleExecutor = null;
        }
        // Las expansiones internas persisten a /papi reload; hay que liberarlas al descargar SourceChat
        // para que un /reload del servidor no retenga esta instancia ni su classloader.
        if (sourceExpansion != null && getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            try {
                sourceExpansion.unregister();
            } catch (RuntimeException ex) {
                getLogger().log(Level.WARNING, "No se pudo desregistrar la expansión PlaceholderAPI de SourceChat", ex);
            }
        }
        sourceExpansion = null;
        papi = false;
        getServer().getServicesManager().unregisterAll(this);
        chatApi = null;
        platformApi = null;
        spigotPlatform = null;
        if (nativeSpigot) {
            if (logs != null) logs.stop();
            if (profiles != null) profiles.saveNow();
            return;
        }
        stopModules();
        if (logs != null) logs.stop();
        if (modLog != null) modLog.stop();
        if (customCommands != null) customCommands.stop();
        if (chatBots != null) chatBots.stop();
        if (pics != null) pics.shutdown();
        if (tokens != null) tokens.stop();
        if (profiles != null) profiles.saveNow();
    }

    // ------------------------------------------------------------ módulos

    private void startModules() {
        stopModules();
        if (settings.module("tokens")) {
            try {
                tokens.start();
            } catch (Throwable t) {
                failModule("tokens", t);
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
                joinQuit = new JoinQuit(this);
                joinQuit.load();
            } catch (Throwable t) {
                failModule("joinquit", t);
            }
        }
        if (settings.module("motd")) {
            try {
                motd = new Motd(this);
                motd.load();
            } catch (Throwable t) {
                failModule("motd", t);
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
        if (tokens != null) tokens.stop();
        if (games != null) games.stop();
        games = null;
        if (announcer != null) announcer.stop();
        announcer = null;
        if (discord != null) discord.stop();
        discord = null;
        if (filters != null) filters.stop();
        filters = null;
        if (pics != null) pics.clear();
        motd = null;
        joinQuit = null;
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
            case "tokens" -> {
                if (tokens != null) tokens.stop();
            }
            case "motd" -> motd = null;
            case "joinquit" -> joinQuit = null;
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

    boolean reloadAll() {
        try {
            Cfg.loadMainConfig(new File(getDataFolder(), "config.yml"));
        } catch (java.io.IOException | org.bukkit.configuration.InvalidConfigurationException ex) {
            getLogger().severe("No se recargó config.yml: el archivo está dañado o no se puede leer y se conserva sin sobrescribir: " + ex.getMessage());
            return false;
        }
        reloadConfig();
        if (modLog != null) modLog.reload();
        settings.reload();
        lang.load();
        if (mail != null) mail.reloadStorage();
        sounds.load();
        menuFile.load();
        pics.clear();
        if (logs != null) logs.load();
        if (deaths != null) deaths.load();
        if (extras != null) extras.load();
        if (customCommands != null) customCommands.load();
        if (chatBots != null) chatBots.load();
        if (chatLog != null) chatLog.reload();
        if (doctor != null) doctor.logSummary();
        startModules();
        return true;
    }

    Logs logs() { return logs; }
    CustomCommands customCommands() { return customCommands; }
    ChatBots chatBots() { return chatBots; }
    Doctor doctor() { return doctor; }
    ChatPipelineMetrics chatPipelineMetrics() { return chatPipelineMetrics; }
    ChatRuleExecutor chatRuleExecutor() { return chatRuleExecutor; }
    boolean isChatRuleExecutorAvailable() {
        return chatRuleExecutor != null && !chatRuleExecutor.isShutdown();
    }
    Extras extras() { return extras; }
    Lang lang() { return lang; }
    Settings settings() { return settings; }
    PaperMessages messages() { return messages; }
    MessageService messageService() { return messageService; }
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
    Motd motd() { return motd; }
    JoinQuit joinQuit() { return joinQuit; }
    ChatState state() { return state; }
    GameManager games() { return games; }
    Announcer announcer() { return announcer; }
    Discord discord() { return discord; }
    boolean papi() { return papi; }
}
