package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Lightweight stateful conversation flows. Flow actions are deliberately data-only:
 * variables can be set, removed or cleared, but flows cannot execute console commands.
 */
final class ChatBotFlows {
    private static final int MAX_FLOWS = 50;
    private static final int MAX_STEPS = 50;
    private static final int MAX_MATCHES = 20;
    private static final int MAX_ROUTES = 10;
    private static final int MAX_BUTTONS = 5;
    private static final int MAX_VARIABLES = 12;
    private static final int MAX_VALUE_LENGTH = 256;
    private static final int MAX_SESSIONS = 1000;
    private static final int MAX_COOLDOWN_ENTRIES = 8192;
    private static final long MAX_DATA_BYTES = 2L * 1024L * 1024L;

    private record Match(String literal, Pattern regex) { }
    private record Route(String permission, String variable, String equals, String contains,
                         Pattern inputRegex, String next) { }
    private record Action(String type, String key, String value) { }
    private record Button(String label, String hover, String command) { }
    private record Step(String id, List<String> response, List<String> completeResponse, String capture,
                        String next, boolean terminal, List<Route> routes, List<Action> actions, List<Button> buttons) { }
    private record Flow(String id, String permission, boolean persistent, String mode, List<Match> matches,
                        int cooldownSeconds, String initial, Map<String, Step> steps) { }
    private record Session(String flow, String step, Map<String, String> variables, long updatedAt) {
        Session {
            variables = Map.copyOf(variables);
        }
    }
    private record PlayerVariables(Map<String, String> values, long updatedAt) {
        PlayerVariables {
            values = Map.copyOf(values);
        }
    }

    private final SourceChat plugin;
    private final File configFile;
    private final File dataFile;
    private volatile Map<String, Flow> flows = Map.of();
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerVariables> persistentVariables = new ConcurrentHashMap<>();
    private final Map<String, Long> cooldowns = new ConcurrentHashMap<>();
    private final ExecutorService writer = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "SourceChat-ChatBotFlows-Storage");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean writing = new AtomicBoolean();
    private final AtomicBoolean dirty = new AtomicBoolean();
    private volatile boolean storageEnabled = true;
    private volatile boolean storageHealthy = true;
    private volatile boolean storageLoaded;
    private volatile boolean configurationHealthy = true;
    private volatile int maxAgeDays = 30;
    private volatile Set<String> allowedSuggestions = Set.of();
    private volatile boolean stopped;

    ChatBotFlows(SourceChat plugin) {
        this.plugin = plugin;
        configFile = new File(plugin.getDataFolder(), "chat-bot-flows.yml");
        dataFile = new File(plugin.getDataFolder(), "chat-bot-data.yml");
    }

    void load() {
        configurationHealthy = false;
        if (!configFile.exists()) {
            try {
                plugin.saveResource("chat-bot-flows.yml", false);
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().severe("No se encontró el recurso chat-bot-flows.yml; se conservan las sesiones existentes y se bloquea su modificación.");
                flows = Map.of();
                return;
            }
        }
        if (!configFile.isFile()) {
            plugin.getLogger().severe("chat-bot-flows.yml no es un archivo regular; se conserva el estado persistente y se bloquean los flujos.");
            flows = Map.of();
            return;
        }

        YamlConfiguration yaml = new YamlConfiguration();
        try {
            if (configFile.isFile()) yaml.load(configFile);
        } catch (IOException | InvalidConfigurationException ex) {
            plugin.getLogger().severe("chat-bot-flows.yml está dañado; se conserva intacto y se desactivan los flujos. Las sesiones previas se mantienen en memoria y no se sobrescriben: " + ex.getMessage());
            flows = Map.of();
            return;
        }

        Object rawStorage = yaml.get("storage");
        Object rawFlows = yaml.get("flows");
        if ((rawStorage != null && yaml.getConfigurationSection("storage") == null)
                || (rawFlows != null && yaml.getConfigurationSection("flows") == null)) {
            plugin.getLogger().severe("chat-bot-flows.yml contiene una sección storage o flows inválida; se conserva y se bloquean los flujos hasta corregirla.");
            flows = Map.of();
            return;
        }
        ConfigurationSection storage = yaml.getConfigurationSection("storage");
        allowedSuggestions = yaml.getStringList("allowed-suggest-commands").stream().limit(100)
                .map(ChatBots::normalizeClickCommand).filter(value -> !value.isBlank())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        storageEnabled = storage == null || storage.getBoolean("enabled", true);
        maxAgeDays = storage == null ? 30 : Math.max(1, Math.min(365, storage.getInt("max-age-days", 30)));

        Map<String, Flow> loaded = new HashMap<>();
        ConfigurationSection root = yaml.getConfigurationSection("flows");
        if (root != null) {
            if (root.getKeys(false).size() > MAX_FLOWS) {
                plugin.getLogger().severe("chat-bot-flows.yml supera el máximo de flujos; se conserva sin recortar y se bloquea la carga para evitar perder sesiones persistentes.");
                flows = Map.of();
                return;
            }
            for (String id : root.getKeys(false)) {
                ConfigurationSection section = root.getConfigurationSection(id);
                if (section == null || !id.matches("[a-zA-Z0-9_-]{1,64}")) {
                    plugin.getLogger().severe("chat-bot-flows.yml contiene una definición de flujo inválida; se conserva y se bloquea la carga.");
                    flows = Map.of();
                    return;
                }
                if (!section.getBoolean("enabled", true)) continue;
                Flow flow = loadFlow(id.toLowerCase(Locale.ROOT), section);
                if (flow == null) {
                    plugin.getLogger().severe("chat-bot-flows.yml contiene el flujo '" + id + "' con configuración inválida; se bloquea la carga y se preservan las sesiones existentes.");
                    flows = Map.of();
                    return;
                }
                loaded.put(flow.id(), flow);
            }
        }
        flows = Map.copyOf(loaded);
        configurationHealthy = true;

        if (!storageEnabled) {
            // Keep durable data and active sessions on disk/in memory, but pause persistent flows.
            // This prevents a failed storage read from turning the next private reply into public chat.
            storageLoaded = false;
            persistentVariables.clear();
        }
        if (storageEnabled && (!storageLoaded || !storageHealthy)) {
            // loadStorage replaces in-memory persistent state only after the whole file validates.
            loadStorage();
            storageLoaded = true;
        } else if (storageLoaded) {
            boolean pruned = sessions.entrySet().removeIf(entry -> {
                Flow flow = flows.get(entry.getValue().flow());
                return flow == null || !flow.steps().containsKey(entry.getValue().step());
            });
            if (pruned) persist();
        }
        plugin.getLogger().info("ChatBots: " + flows.size() + " flujos conversacionales cargados.");
    }

    private Flow loadFlow(String id, ConfigurationSection section) {
        String rawPermission = value(section.getString("permission", ""), 129);
        if (rawPermission.length() > 128) {
            plugin.getLogger().warning("ChatBots: permiso demasiado largo en flujo '" + id + "'.");
            return null;
        }
        String permission = rawPermission;
        String mode = value(section.getString("start-mode", "contains"), 16).toLowerCase(Locale.ROOT);
        if (!Set.of("exact", "contains", "starts-with", "regex").contains(mode)) {
            plugin.getLogger().warning("ChatBots: modo de inicio inválido en flujo '" + id + "'.");
            return null;
        }
        List<Match> matches = new ArrayList<>();
        for (String raw : section.getStringList("start-match").stream().limit(MAX_MATCHES).toList()) {
            if (raw == null || raw.isBlank() || raw.length() > 128) continue;
            if (mode.equals("regex")) {
                Pattern pattern = Filters.Rx.compile(raw, true,
                        why -> plugin.getLogger().warning("ChatBots: regex inválida en flujo '" + id + "': " + why));
                if (pattern != null) matches.add(new Match("", pattern));
            } else {
                matches.add(new Match(raw.strip().toLowerCase(Locale.ROOT), null));
            }
        }
        ConfigurationSection stepsSection = section.getConfigurationSection("steps");
        if (matches.isEmpty() || stepsSection == null || stepsSection.getKeys(false).isEmpty()) {
            plugin.getLogger().warning("ChatBots: flujo '" + id + "' necesita start-match y steps.");
            return null;
        }

        Map<String, Step> steps = new HashMap<>();
        for (String stepId : stepsSection.getKeys(false).stream().limit(MAX_STEPS).toList()) {
            ConfigurationSection step = stepsSection.getConfigurationSection(stepId);
            if (step == null || !stepId.matches("[a-zA-Z0-9_-]{1,48}")) continue;
            List<Route> routes = new ArrayList<>();
            for (Map<?, ?> raw : step.getMapList("routes").stream().limit(MAX_ROUTES).toList()) {
                String next = value(raw.get("next"), 48).toLowerCase(Locale.ROOT);
                if (next.isBlank()) continue;
                String rawRoutePermission = value(raw.get("permission"), 129);
                if (rawRoutePermission.length() > 128) continue;
                String routePermission = rawRoutePermission;
                String variable = safeKey(value(raw.get("variable"), 24));
                String equals = value(raw.get("equals"), MAX_VALUE_LENGTH);
                String contains = value(raw.get("contains"), MAX_VALUE_LENGTH);
                Pattern inputRegex = null;
                boolean invalidInputRegex = false;
                Object regexRaw = raw.get("input-regex");
                if (regexRaw != null) {
                    String regex = String.valueOf(regexRaw);
                    if (regex.length() <= 300) {
                        inputRegex = Filters.Rx.compile(regex, true,
                                why -> plugin.getLogger().warning("ChatBots: condición regex inválida en " + id + "/" + stepId + ": " + why));
                    }
                    invalidInputRegex = inputRegex == null;
                }
                if (!invalidInputRegex && !(variable.isBlank() && (!equals.isBlank() || !contains.isBlank()))
                        && (!routePermission.isBlank() || !variable.isBlank() || inputRegex != null)) {
                    routes.add(new Route(routePermission, variable, equals, contains, inputRegex, next));
                }
            }

            List<Action> actions = new ArrayList<>();
            for (Map<?, ?> raw : step.getMapList("actions").stream().limit(10).toList()) {
                String type = value(raw.get("type"), 16).toLowerCase(Locale.ROOT);
                String key = safeKey(value(raw.get("key"), 24));
                String actionValue = value(raw.get("value"), MAX_VALUE_LENGTH);
                if (type.equals("clear")) actions.add(new Action(type, "", ""));
                else if (type.equals("set") && !key.isBlank()) actions.add(new Action(type, key, actionValue));
                else if (type.equals("unset") && !key.isBlank()) actions.add(new Action(type, key, ""));
            }

            List<Button> buttons = new ArrayList<>();
            for (Map<?, ?> raw : step.getMapList("buttons").stream().limit(MAX_BUTTONS).toList()) {
                String label = value(raw.get("label"), 80);
                String command = value(raw.get("suggest-command"), 120);
                String hover = value(raw.get("hover"), 160);
                if (!label.isBlank() && !command.isBlank()) buttons.add(new Button(label, hover, command));
            }

            String capture = safeKey(step.getString("capture", ""));
            String next = value(step.getString("next", ""), 48).toLowerCase(Locale.ROOT);
            boolean terminal = step.getBoolean("end", false);
            if (terminal && !capture.isBlank()) {
                plugin.getLogger().warning("ChatBots: el paso terminal '" + id + "/" + stepId + "' no puede capturar una respuesta; se ignora capture.");
                capture = "";
            }
            steps.put(stepId.toLowerCase(Locale.ROOT), new Step(stepId.toLowerCase(Locale.ROOT),
                    boundedLines(step.getStringList("response")), boundedLines(step.getStringList("complete-response")),
                    capture, next, terminal, List.copyOf(routes), List.copyOf(actions), List.copyOf(buttons)));
        }

        if (steps.isEmpty()) return null;
        for (Step step : steps.values()) {
            if (!step.next().isBlank() && !step.next().equals("end") && !steps.containsKey(step.next())) {
                plugin.getLogger().warning("ChatBots: flujo '" + id + "', paso '" + step.id() + "' apunta a un paso inexistente.");
            }
        }
        String initial = value(section.getString("initial", steps.keySet().iterator().next()), 48).toLowerCase(Locale.ROOT);
        if (!steps.containsKey(initial)) {
            plugin.getLogger().warning("ChatBots: flujo '" + id + "' tiene un paso inicial inexistente.");
            return null;
        }
        return new Flow(id, permission, section.getBoolean("persistent", false), mode, List.copyOf(matches),
                Math.max(0, Math.min(3600, section.getInt("cooldown-seconds", 10))), initial, Map.copyOf(steps));
    }

    private synchronized void loadStorage() {
        if (!storageEnabled) return;
        // Reset health only while holding the same lock used by snapshot writes.
        storageHealthy = true;
        if (!dataFile.exists()) return;
        if (!dataFile.isFile() || dataFile.length() > MAX_DATA_BYTES) {
            storageHealthy = false;
            plugin.getLogger().severe("chat-bot-data.yml supera 2 MiB o no es un archivo normal; se conserva y se desactiva su escritura.");
            return;
        }

        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(dataFile);
        } catch (IOException | InvalidConfigurationException ex) {
            storageHealthy = false;
            plugin.getLogger().severe("chat-bot-data.yml está dañado; se conserva sin sobrescribir: " + ex.getMessage());
            return;
        }

        Object rawPlayers = yaml.get("players");
        Object rawSessions = yaml.get("sessions");
        if ((rawPlayers != null && yaml.getConfigurationSection("players") == null)
                || (rawSessions != null && yaml.getConfigurationSection("sessions") == null)) {
            storageHealthy = false;
            plugin.getLogger().severe("chat-bot-data.yml contiene raíces inválidas; se conserva sin sobrescribir.");
            return;
        }
        if (yaml.getKeys(false).isEmpty()) {
            // An empty YAML snapshot is valid when no persistent flow data exists.
            return;
        }
        if (rawPlayers == null && rawSessions == null) {
            storageHealthy = false;
            plugin.getLogger().severe("chat-bot-data.yml no contiene las secciones players/sessions; se conserva sin sobrescribir.");
            return;
        }

        long now = System.currentTimeMillis();
        long cutoff = now - TimeUnit.DAYS.toMillis(maxAgeDays);
        Map<UUID, PlayerVariables> loadedVariables = new HashMap<>();
        Map<UUID, Session> loadedSessions = new HashMap<>();

        ConfigurationSection playerRoot = yaml.getConfigurationSection("players");
        if (playerRoot != null) {
            if (playerRoot.getKeys(false).size() > MAX_SESSIONS) {
                storageHealthy = false;
                plugin.getLogger().severe("chat-bot-data.yml supera el máximo de perfiles persistentes; se conserva sin truncar.");
                return;
            }
            for (String rawId : playerRoot.getKeys(false)) {
                UUID uuid;
                try {
                    uuid = UUID.fromString(rawId);
                } catch (IllegalArgumentException ex) {
                    storageHealthy = false;
                    plugin.getLogger().severe("chat-bot-data.yml contiene un UUID inválido en players; se conserva sin sobrescribir.");
                    return;
                }
                ConfigurationSection player = playerRoot.getConfigurationSection(rawId);
                if (player == null || !hasValidTimestamp(player, now)) {
                    storageHealthy = false;
                    plugin.getLogger().severe("chat-bot-data.yml contiene un perfil persistente inválido; se conserva sin sobrescribir.");
                    return;
                }
                long updated = player.getLong("updated-at");
                ConfigurationSection vars = player.getConfigurationSection("variables");
                Map<String, String> values = readVariablesStrict(vars);
                if (values == null) {
                    storageHealthy = false;
                    plugin.getLogger().severe("chat-bot-data.yml contiene variables persistentes inválidas; se conserva sin sobrescribir.");
                    return;
                }
                if (updated >= cutoff && !values.isEmpty()) {
                    loadedVariables.put(uuid, new PlayerVariables(values, updated));
                }
            }
        }

        ConfigurationSection root = yaml.getConfigurationSection("sessions");
        if (root != null) {
            if (root.getKeys(false).size() > MAX_SESSIONS) {
                storageHealthy = false;
                plugin.getLogger().severe("chat-bot-data.yml supera el máximo de sesiones persistentes; se conserva sin truncar.");
                return;
            }
            for (String rawId : root.getKeys(false)) {
                UUID uuid;
                try {
                    uuid = UUID.fromString(rawId);
                } catch (IllegalArgumentException ex) {
                    storageHealthy = false;
                    plugin.getLogger().severe("chat-bot-data.yml contiene un UUID inválido en sessions; se conserva sin sobrescribir.");
                    return;
                }
                ConfigurationSection session = root.getConfigurationSection(rawId);
                if (session == null || !hasValidTimestamp(session, now)) {
                    storageHealthy = false;
                    plugin.getLogger().severe("chat-bot-data.yml contiene una sesión persistente inválida; se conserva sin sobrescribir.");
                    return;
                }
                String flowId = value(session.getString("flow", ""), 64).toLowerCase(Locale.ROOT);
                String stepId = value(session.getString("step", ""), 48).toLowerCase(Locale.ROOT);
                long updated = session.getLong("updated-at");
                ConfigurationSection variablesSection = session.getConfigurationSection("variables");
                Map<String, String> variables = readVariablesStrict(variablesSection);
                if (variables == null || flowId.isBlank() || stepId.isBlank()) {
                    storageHealthy = false;
                    plugin.getLogger().severe("chat-bot-data.yml contiene campos de sesión o variables inválidos; se conserva sin sobrescribir.");
                    return;
                }
                if (updated < cutoff) continue;
                Flow flow = flows.get(flowId);
                // A removed or intentionally disabled flow is stale, not a corrupt snapshot.
                if (flow == null || !flow.persistent() || !flow.steps().containsKey(stepId)) continue;
                loadedSessions.put(uuid, new Session(flowId, stepId, variables, updated));
                if (!variables.isEmpty()) {
                    loadedVariables.putIfAbsent(uuid, new PlayerVariables(variables, updated));
                }
            }
        }

        // Publish only after the entire persisted snapshot has been validated.
        // Replace stale persistent sessions only after the complete durable snapshot passed validation.
        persistentVariables.clear();
        sessions.entrySet().removeIf(entry -> {
            Flow flow = flows.get(entry.getValue().flow());
            return flow == null || flow.persistent();
        });
        persistentVariables.putAll(loadedVariables);
        sessions.putAll(loadedSessions);
        plugin.getLogger().info("ChatBots: " + loadedSessions.size() + " sesiones y "
                + loadedVariables.size() + " perfiles de variables persistentes recuperados.");
    }

    private static boolean hasValidTimestamp(ConfigurationSection section, long now) {
        Object raw = section.get("updated-at");
        if (!(raw instanceof Number) && !(raw instanceof String)) return false;
        try {
            long updated = Long.parseLong(String.valueOf(raw));
            return updated >= 0L && updated <= now + TimeUnit.MINUTES.toMillis(5);
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private Map<String, String> readVariablesStrict(ConfigurationSection section) {
        if (section == null || section.getKeys(false).size() > MAX_VARIABLES) return null;
        Map<String, String> values = new HashMap<>();
        for (String key : section.getKeys(false)) {
            String safe = safeKey(key);
            Object raw = section.get(key);
            if (!key.equals(safe) || !(raw instanceof String value) || value.length() > MAX_VALUE_LENGTH
                    || values.putIfAbsent(safe, value) != null) return null;
        }
        return Map.copyOf(values);
    }

    boolean hasActiveSession(Player player) {
        return player != null && sessions.containsKey(player.getUniqueId());
    }

    boolean respond(Player player, String message) {
        if (player == null || message == null || message.isBlank()) return false;
        UUID uuid = player.getUniqueId();
        if (!plugin.settings().module("chatbots")) {
            if (sessions.containsKey(uuid)) {
                player.sendMessage(Component.text("Las conversaciones están desactivadas temporalmente; tu sesión se mantiene privada y pausada."));
                return true;
            }
            return false;
        }
        if (!configurationHealthy) {
            if (sessions.containsKey(uuid)) {
                player.sendMessage(Component.text("El archivo de configuración de conversaciones está dañado; tu sesión se conserva y no se modificará hasta recuperarlo."));
                return true;
            }
            return false;
        }
        Session active = sessions.get(uuid);
        if (active != null) {
            Flow activeFlow = flows.get(active.flow());
            if (activeFlow == null) {
                player.sendMessage(Component.text("La conversación anterior no está disponible; tu mensaje se mantiene privado hasta recuperar su configuración."));
                return true;
            }
            if (activeFlow.persistent() && (!storageEnabled || !storageHealthy)) {
                player.sendMessage(Component.text("La conversación persistente está pausada por un problema de almacenamiento; tu mensaje se mantiene privado."));
                return true;
            }
            long expiry = TimeUnit.DAYS.toMillis(maxAgeDays);
            if (System.currentTimeMillis() - active.updatedAt() > expiry) {
                sessions.remove(uuid);
                Flow expiredFlow = flows.get(active.flow());
                if (expiredFlow == null || expiredFlow.persistent()) persist();
                player.sendMessage(Component.text("La conversación anterior ha caducado. Puedes iniciar una nueva."));
                return true;
            }
            return continueFlow(player, uuid, active, message);
        }

        String input = message.strip();
        if (input.length() > 256) return false;
        long now = System.currentTimeMillis();
        long cooldownNow = System.nanoTime();
        PlayerVariables savedVariables = persistentVariables.get(uuid);
        if (savedVariables != null && now - savedVariables.updatedAt() > TimeUnit.DAYS.toMillis(maxAgeDays)) {
            persistentVariables.remove(uuid);
            persist();
            savedVariables = null;
        }
        for (Flow flow : flows.values()) {
            if (!flow.permission().isBlank() && !player.hasPermission(flow.permission())) continue;
            if (!matches(flow, input)) continue;
            if (flow.persistent() && (!storageEnabled || !storageHealthy)) {
                player.sendMessage(Component.text("Ese flujo necesita almacenamiento persistente, que ahora no está disponible."));
                return true;
            }
            String key = uuid + ":" + flow.id();
            long cooldownNanos = TimeUnit.SECONDS.toNanos(flow.cooldownSeconds());
            if (cooldownNanos > 0L) {
                Long previous = cooldowns.get(key);
                if (previous != null && cooldownNow - previous < cooldownNanos) return true;
                if (cooldowns.size() >= MAX_COOLDOWN_ENTRIES) {
                    long retention = TimeUnit.HOURS.toNanos(1);
                    cooldowns.entrySet().removeIf(entry -> cooldownNow - entry.getValue() >= retention);
                }
                if (cooldowns.size() >= MAX_COOLDOWN_ENTRIES && !cooldowns.containsKey(key)) {
                    player.sendMessage(Component.text("El control de frecuencia de conversaciones está ocupado; inténtalo más tarde."));
                    return true;
                }
                cooldowns.put(key, cooldownNow);
            }
            PlayerVariables saved = flow.persistent() ? savedVariables : null;
            Map<String, String> initialVariables = saved == null ? Map.of() : saved.values();
            Session session = new Session(flow.id(), flow.initial(), initialVariables, now);
            putSession(uuid, session);
            enterStep(player, flow, flow.steps().get(flow.initial()), session, "");
            return true;
        }
        return false;
    }

    private boolean continueFlow(Player player, UUID uuid, Session active, String message) {
        Flow flow = flows.get(active.flow());
        if (flow != null && flow.persistent() && (!storageEnabled || !storageHealthy)) {
            sessions.remove(uuid);
            player.sendMessage(Component.text("La conversación persistente se cerró porque el almacenamiento no está disponible."));
            return true;
        }
        if (flow == null || !flow.permission().isBlank() && !player.hasPermission(flow.permission())) {
            if (flow == null || flow.persistent()) persist();
            player.sendMessage(Component.text("La conversación se cerró porque el flujo ya no está disponible."));
            return true;
        }
        String input = message.strip();
        if (input.equalsIgnoreCase("cancelar") || input.equalsIgnoreCase("cancel") || input.equalsIgnoreCase("salir")) {
            sessions.remove(uuid);
            if (flow.persistent()) persist();
            player.sendMessage(Component.text("Has cancelado la conversación."));
            return true;
        }
        if (input.isBlank()) return true;
        if (input.length() > MAX_VALUE_LENGTH) {
            player.sendMessage(Component.text("La respuesta es demasiado larga (máximo 256 caracteres)."));
            return true;
        }

        Step step = flow.steps().get(active.step());
        if (step == null) {
            sessions.remove(uuid);
            if (flow.persistent()) persist();
            return true;
        }
        Map<String, String> variables = new HashMap<>(active.variables());
        if (!step.capture().isBlank()) {
            if (variables.size() >= MAX_VARIABLES && !variables.containsKey(step.capture())) {
                player.sendMessage(Component.text("La conversación alcanzó el límite de variables."));
                sessions.remove(uuid);
                persist();
                return true;
            }
            variables.put(step.capture(), input);
        }
        storeVariables(uuid, flow, variables);
        String next = routeNext(player, step, variables, input);
        if (next.isBlank() || next.equals("end") || !flow.steps().containsKey(next)) {
            sendLines(player, step.completeResponse(), variables, input);
            sessions.remove(uuid);
            if (flow.persistent()) persist();
            return true;
        }

        Session updated = new Session(flow.id(), next, variables, System.currentTimeMillis());
        putSession(uuid, updated);
        enterStep(player, flow, flow.steps().get(next), updated, input);
        return true;
    }

    private String routeNext(Player player, Step step, Map<String, String> variables, String input) {
        for (Route route : step.routes()) {
            if (!route.permission().isBlank() && !player.hasPermission(route.permission())) continue;
            if (!route.variable().isBlank()) {
                String value = variables.get(route.variable());
                if (value == null) continue;
                if (!route.equals().isBlank() && !value.equalsIgnoreCase(route.equals())) continue;
                if (!route.contains().isBlank() && !value.toLowerCase(Locale.ROOT).contains(route.contains().toLowerCase(Locale.ROOT))) continue;
            }
            if (route.inputRegex() != null && !regexMatches(route.inputRegex(), input)) continue;
            return route.next();
        }
        return step.next();
    }

    private void applyActions(List<Action> actions, Map<String, String> variables, String input, String player) {
        for (Action action : actions) {
            switch (action.type()) {
                case "clear" -> variables.clear();
                case "unset" -> variables.remove(action.key());
                case "set" -> {
                    if (variables.size() < MAX_VARIABLES || variables.containsKey(action.key())) {
                        String value = action.value().replace("{input}", input).replace("{player}", player);
                        variables.put(action.key(), value.length() > MAX_VALUE_LENGTH
                                ? value.substring(0, MAX_VALUE_LENGTH) : value);
                    }
                }
                default -> { }
            }
        }
    }

    private void enterStep(Player player, Flow flow, Step step, Session session, String input) {
        if (step == null) {
            sessions.remove(player.getUniqueId());
            if (flow.persistent()) persist();
            return;
        }
        Map<String, String> variables = new HashMap<>(session.variables());
        applyActions(step.actions(), variables, input, player.getName());
        long now = System.currentTimeMillis();
        Session updated = new Session(flow.id(), step.id(), variables, now);
        sessions.put(player.getUniqueId(), updated);
        storeVariables(player.getUniqueId(), flow, variables);
        sendLines(player, step.response(), variables, input);
        sendButtons(player, step.buttons());
        if (step.terminal()) sessions.remove(player.getUniqueId());
        if (flow.persistent()) persist();
    }

    private void sendLines(Player player, List<String> lines, Map<String, String> variables, String input) {
        if (lines.isEmpty()) return;
        List<TagResolver> resolvers = new ArrayList<>();
        resolvers.add(Placeholder.unparsed("player", player.getName()));
        resolvers.add(Placeholder.unparsed("input", input == null ? "" : input));
        variables.forEach((key, value) -> resolvers.add(Placeholder.unparsed("var_" + key, value)));
        TagResolver resolver = TagResolver.resolver(resolvers.toArray(TagResolver[]::new));
        for (String line : lines) {
            try {
                player.sendMessage(Text.MM.deserialize(line, resolver));
            } catch (RuntimeException ex) {
                player.sendMessage(Component.text(line.replaceAll("<[^>]*>", "")));
                plugin.getLogger().warning("ChatBots: no se pudo interpretar una respuesta de flujo.");
            }
        }
    }

    private void sendButtons(Player player, List<Button> buttons) {
        if (buttons.isEmpty()) return;
        Set<String> allowed = configAllowedSuggestions();
        for (Button button : buttons) {
            String command = ChatBots.normalizeClickCommand(button.command());
            if (!ChatBots.isSafeClickCommand(command, allowed)) continue;
            try {
                Component component = Text.MM.deserialize(button.label())
                        .clickEvent(ClickEvent.suggestCommand("/" + command))
                        .hoverEvent(HoverEvent.showText(Text.MM.deserialize(button.hover().isBlank()
                                ? "Haz clic para sugerir el comando." : button.hover())));
                player.sendMessage(component);
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("ChatBots: botón de sugerencia inválido en un flujo.");
            }
        }
    }

    private Set<String> configAllowedSuggestions() {
        return allowedSuggestions;
    }

    private boolean matches(Flow flow, String input) {
        String normalized = input.toLowerCase(Locale.ROOT);
        for (Match match : flow.matches()) {
            if (flow.mode().equals("regex")) {
                if (match.regex() != null && regexMatches(match.regex(), input)) return true;
            } else if ((flow.mode().equals("exact") && normalized.equals(match.literal()))
                    || (flow.mode().equals("contains") && normalized.contains(match.literal()))
                    || (flow.mode().equals("starts-with") && normalized.startsWith(match.literal()))) {
                return true;
            }
        }
        return false;
    }

    private boolean regexMatches(Pattern pattern, String input) {
        int[] budget = {50_000 + Math.min(input.length(), 4096) * 200};
        try {
            return pattern.matcher(new Filters.Guard(input, budget)).find();
        } catch (IllegalStateException | StackOverflowError ex) {
            plugin.getLogger().warning("ChatBots: regex agotó su presupuesto; se ignora esa coincidencia.");
            return false;
        }
    }

    private void storeVariables(UUID uuid, Flow flow, Map<String, String> variables) {
        if (!flow.persistent()) return;
        if (variables.isEmpty()) persistentVariables.remove(uuid);
        else {
            if (persistentVariables.size() >= MAX_SESSIONS && !persistentVariables.containsKey(uuid)) {
                UUID oldest = persistentVariables.entrySet().stream()
                        .min(java.util.Comparator.comparingLong(entry -> entry.getValue().updatedAt()))
                        .map(Map.Entry::getKey).orElse(null);
                if (oldest != null) persistentVariables.remove(oldest);
            }
            persistentVariables.put(uuid, new PlayerVariables(variables, System.currentTimeMillis()));
        }
        persist();
    }

    private Map<String, String> readVariables(ConfigurationSection section) {
        Map<String, String> variables = new HashMap<>();
        if (section == null) return variables;
        for (String key : section.getKeys(false).stream().limit(MAX_VARIABLES).toList()) {
            String safe = safeKey(key);
            String variable = section.getString(key, "");
            if (!safe.isBlank() && variable != null && variable.length() <= MAX_VALUE_LENGTH) {
                variables.put(safe, variable);
            }
        }
        return variables;
    }

    private void putSession(UUID uuid, Session session) {
        if (sessions.size() >= MAX_SESSIONS && !sessions.containsKey(uuid)) {
            UUID oldest = sessions.entrySet().stream()
                    .min(java.util.Comparator.comparingLong(entry -> entry.getValue().updatedAt()))
                    .map(Map.Entry::getKey).orElse(null);
            if (oldest != null) sessions.remove(oldest);
        }
        sessions.put(uuid, session);
        Flow flow = flows.get(session.flow());
        if (flow != null && flow.persistent()) persist();
    }

    void forget(UUID playerId) {
        Session session = sessions.get(playerId);
        if (session != null) {
            Flow flow = flows.get(session.flow());
            if (flow == null || !flow.persistent()) {
                sessions.remove(playerId);
                if (flow == null) persist();
            }
        }
        String prefix = playerId + ":";
        cooldowns.keySet().removeIf(key -> key.startsWith(prefix));
    }

    void stop() {
        stopped = true;
        boolean hasPersistentSessions = sessions.values().stream()
                .anyMatch(session -> {
                    Flow flow = flows.get(session.flow());
                    return flow != null && flow.persistent();
                });
        if (!persistentVariables.isEmpty() || hasPersistentSessions || dataFile.exists()) persist();
        writer.shutdown();
        try {
            if (!writer.awaitTermination(3, TimeUnit.SECONDS)) writer.shutdownNow();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            writer.shutdownNow();
        }
    }

    private void persist() {
        if (!storageEnabled || !storageHealthy || stopped && writer.isShutdown()) return;
        dirty.set(true);
        if (!writing.compareAndSet(false, true)) return;
        try {
            writer.execute(() -> {
                try {
                    while (dirty.getAndSet(false)) writeSnapshot();
                } finally {
                    writing.set(false);
                    if (dirty.get() && writer.isShutdown()) {
                        if (dirty.getAndSet(false)) writeSnapshot();
                    } else if (dirty.get()) {
                        persist();
                    }
                }
            });
        } catch (RuntimeException ex) {
            writing.set(false);
            plugin.getLogger().warning("ChatBots: no se pudo programar el guardado de sesiones persistentes.");
        }
    }

    private synchronized void writeSnapshot() {
        if (!storageHealthy) return;
        Map<UUID, Session> snapshot = new HashMap<>();
        sessions.forEach((uuid, session) -> {
            Flow flow = flows.get(session.flow());
            if (flow != null && flow.persistent()) snapshot.put(uuid, session);
        });
        Map<UUID, PlayerVariables> variableSnapshot = new HashMap<>(persistentVariables);
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, PlayerVariables> entry : variableSnapshot.entrySet()) {
            String path = "players." + entry.getKey();
            yaml.set(path + ".updated-at", entry.getValue().updatedAt());
            yaml.createSection(path + ".variables", entry.getValue().values());
        }
        for (Map.Entry<UUID, Session> entry : snapshot.entrySet()) {
            Session session = entry.getValue();
            String path = "sessions." + entry.getKey();
            yaml.set(path + ".flow", session.flow());
            yaml.set(path + ".step", session.step());
            yaml.set(path + ".updated-at", session.updatedAt());
            yaml.createSection(path + ".variables", session.variables());
        }

        java.nio.file.Path destination = dataFile.toPath().toAbsolutePath();
        java.nio.file.Path parent = destination.getParent();
        java.nio.file.Path temporary = destination.resolveSibling(dataFile.getName() + ".tmp");
        try {
            if (parent == null) throw new IOException("No se pudo resolver la carpeta de datos.");
            byte[] serialized = yaml.saveToString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if (serialized.length > MAX_DATA_BYTES) {
                throw new IOException("El archivo de sesiones superaría 2 MiB.");
            }
            Files.createDirectories(parent);
            try (java.nio.channels.FileChannel channel = java.nio.channels.FileChannel.open(
                    temporary, java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                    java.nio.file.StandardOpenOption.WRITE)) {
                java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(serialized);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            try {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                throw new IOException("El sistema de archivos no admite reemplazo atómico de las sesiones.", ex);
            }
            try (java.nio.channels.FileChannel directory = java.nio.channels.FileChannel.open(
                    parent, java.nio.file.StandardOpenOption.READ)) {
                directory.force(true);
            } catch (IOException | UnsupportedOperationException ignored) {
                // Directory fsync is not portable; the file itself was forced before replacement.
            }
        } catch (IOException | RuntimeException ex) {
            storageHealthy = false;
            plugin.getLogger().severe("ChatBots: no se pudieron guardar las sesiones persistentes; se bloquean nuevos cambios persistentes y se conserva el snapshot anterior: " + ex.getMessage());
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
        }
    }

    private static List<String> boundedLines(List<String> lines) {
        return lines.stream().limit(10).filter(line -> line != null && !line.isBlank())
                .map(line -> line.length() > 1000 ? line.substring(0, 1000) : line).toList();
    }

    private static String safeKey(String key) {
        if (key == null) return "";
        String normalized = key.trim().toLowerCase(Locale.ROOT);
        return normalized.matches("[a-z0-9_]{1,24}") ? normalized : "";
    }

    private static String value(Object raw, int max) {
        if (raw == null) return "";
        String value = String.valueOf(raw).trim();
        return value.length() > max ? value.substring(0, max) : value;
    }
}
