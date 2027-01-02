package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Guarda perfiles en data.yml (escritura asíncrona, agrupada y solo si hubo cambios).
 * <p>
 * Identidad: en servidores premium se usa el UUID de Mojang; en servidores no premium (cracked) o
 * detrás de proxies con UUID inestables se usa un UUID derivado del nombre en minúsculas, así los
 * datos no se pierden aunque cambie el UUID. Configurable en identity.mode (auto | uuid | name).
 */
final class ProfileStore {

    /** Jugador buscado por nombre (online u offline). */
    record Target(UUID id, String name, Player online) {
    }

    private final SourceChat plugin;
    private final Path file;
    private final Map<UUID, Profile> map = new ConcurrentHashMap<>();
    private final AtomicBoolean dirty = new AtomicBoolean();
    /** Invalida escrituras antiguas cuando se modifica o se fuerza el guardado final. */
    private final AtomicLong revision = new AtomicLong();
    private final Object writeLock = new Object();
    private final boolean nameMode;
    private boolean loadFailed;

    ProfileStore(SourceChat plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("data.yml");
        String mode = plugin.getConfig().getString("identity.mode", "auto").toLowerCase(Locale.ROOT);
        this.nameMode = mode.equals("name") || (mode.equals("auto") && !Bukkit.getOnlineMode());
    }

    boolean nameMode() {
        return nameMode;
    }

    // ------------------------------------------------------------ identidad

    private static UUID derive(String name) {
        return UUID.nameUUIDFromBytes(("SourceChat:" + name.toLowerCase(Locale.ROOT)).getBytes(StandardCharsets.UTF_8));
    }

    /** UUID con el que se guardan los datos de este jugador. */
    UUID id(OfflinePlayer p) {
        if (nameMode && p.getName() != null) return derive(p.getName());
        return p.getUniqueId();
    }

    Profile of(OfflinePlayer p) {
        return get(id(p));
    }

    Profile get(UUID id) {
        return map.computeIfAbsent(id, k -> new Profile());
    }

    /** Busca por nombre; en modo nombre no necesita que el jugador haya entrado antes. */
    Target target(String name) {
        Player on = Bukkit.getPlayerExact(name);
        if (on != null) return new Target(id(on), on.getName(), on);
        if (nameMode) return new Target(derive(name), name, null);
        OfflinePlayer op = Bukkit.getOfflinePlayerIfCached(name);
        if (op == null) return null;
        return new Target(op.getUniqueId(), op.getName() != null ? op.getName() : name, null);
    }

    Collection<Profile> all() {
        return map.values();
    }

    // ------------------------------------------------------------ persistencia

    /**
     * Conserva los saldos de la antigua cartera local para una migración manual controlada.
     * Nunca los acredita automáticamente en Vault: eso podría duplicar dinero en la economía externa.
     */
    private boolean backupLegacyCoins(ConfigurationSection root) {
        Path backup = file.resolveSibling("legacy-internal-coins.yml");
        if (Files.exists(backup)) return true;
        YamlConfiguration legacy = legacyCoinsSnapshot(root);
        if (legacy.getConfigurationSection("balances") == null) return true;
        Path temp = backup.resolveSibling(backup.getFileName() + ".tmp");
        try {
            Files.writeString(temp, legacy.saveToString(), StandardCharsets.UTF_8);
            try {
                Files.move(temp, backup, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temp, backup);
            }
            plugin.getLogger().warning("Se guardaron saldos de la antigua cartera local en legacy-internal-coins.yml. No se importaron en Vault para evitar duplicados; revisa el archivo si necesitas migrarlos manualmente.");
            return true;
        } catch (IOException ex) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
            }
            plugin.getLogger().severe("No se pudieron respaldar los antiguos saldos locales; se cancela la carga para no sobrescribir data.yml: " + ex.getMessage());
            return false;
        }
    }

    static YamlConfiguration legacyCoinsSnapshot(ConfigurationSection root) {
        YamlConfiguration legacy = new YamlConfiguration();
        if (root == null) return legacy;
        for (String key : root.getKeys(false)) {
            ConfigurationSection player = root.getConfigurationSection(key);
            if (player == null) continue;
            long amount = Math.max(0L, player.getLong("coins", 0L));
            if (amount <= 0L) continue;
            legacy.set("balances." + key + ".name",
                    java.util.Objects.requireNonNullElse(player.getString("name"), key));
            legacy.set("balances." + key + ".amount", amount);
        }
        return legacy;
    }

    static YamlConfiguration loadYaml(File source) throws IOException, InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(source);
        return yaml;
    }

    void load() {
        if (!Files.exists(file)) return;
        YamlConfiguration y;
        try {
            y = loadYaml(file.toFile());
        } catch (IOException | InvalidConfigurationException ex) {
            loadFailed = true;
            plugin.getLogger().severe("data.yml está dañado o no se puede leer; se conserva sin sobrescribir y se desactivan las escrituras: " + ex.getMessage());
            throw new IllegalStateException("No se pudo cargar data.yml de forma segura.", ex);
        }
        ConfigurationSection root = y.getConfigurationSection("players");
        if (root == null) {
            if (y.getKeys(false).isEmpty()) return;
            loadFailed = true;
            plugin.getLogger().severe("data.yml no contiene una sección players válida; se conserva sin sobrescribir.");
            throw new IllegalStateException("data.yml tiene una estructura inesperada; se canceló la carga para proteger los perfiles.");
        }
        if (!backupLegacyCoins(root)) {
            loadFailed = true;
            throw new IllegalStateException("No se pudo respaldar la cartera local anterior; data.yml se conserva sin modificaciones.");
        }
        for (String key : root.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                ConfigurationSection c = root.getConfigurationSection(key);
                if (c == null) continue;
                Profile p = new Profile();
                p.mentions = c.getBoolean("mentions", true);
                p.sounds = c.getBoolean("sounds", true);
                p.messages = c.getBoolean("messages", true);
                p.chat = c.getBoolean("chat", true);
                p.channel = c.getString("channel");
                p.muteUntil = c.getLong("mute-until", 0L);
                p.muteReason = java.util.Objects.requireNonNullElse(c.getString("mute-reason", ""), "");
                ConfigurationSection cm = c.getConfigurationSection("channel-mutes");
                if (cm != null) {
                    for (String ch : cm.getKeys(false)) {
                        long until = cm.getLong(ch, 0L);
                        if (until > System.currentTimeMillis()) p.channelMutes.put(ch, until);
                    }
                }
                p.arcadeStake = Math.max(0L, c.getLong("arcade.stake", 0L));
                p.arcadeDay = c.getLong("arcade.day", 0L);
                p.arcadeCoins = Math.max(0L, c.getLong("arcade.coins", 0L));
                ConfigurationSection ac = c.getConfigurationSection("arcade.cd");
                if (ac != null) {
                    for (String g : ac.getKeys(false)) {
                        long until = ac.getLong(g, 0L);
                        if (until > System.currentTimeMillis()) p.arcadeCd.put(g, until);
                    }
                }
                p.lang = c.getString("lang");
                p.nick = c.getString("nick");
                p.wins = Math.max(0, c.getInt("wins", 0));
                p.points = Math.max(0L, c.getLong("points", 0L));
                p.streak = Math.max(0, c.getInt("streak", 0));
                p.bestStreak = Math.max(0, c.getInt("best-streak", 0));
                p.lastWin = c.getLong("last-win", 0L);
                p.dailyKey = java.util.Objects.requireNonNullElse(c.getString("daily.key", ""), "");
                p.dailyWins = Math.max(0, c.getInt("daily.wins", 0));
                p.dailyClaimed = c.getBoolean("daily.claimed", false);
                p.weeklyKey = java.util.Objects.requireNonNullElse(c.getString("weekly.key", ""), "");
                p.weeklyWins = Math.max(0, c.getInt("weekly.wins", 0));
                p.weeklyClaimed = c.getBoolean("weekly.claimed", false);
                p.boosterMult = Math.max(1.0, Math.min(10.0, c.getDouble("booster.mult", 1.0)));
                p.boosterUntil = c.getLong("booster.until", 0L);
                p.name = c.getString("name");
                p.owned.addAll(c.getStringList("owned"));
                p.annOff.addAll(c.getStringList("ann-off"));
                ConfigurationSection eq = c.getConfigurationSection("equipped");
                if (eq != null) {
                    for (String t : eq.getKeys(false)) {
                        String v = eq.getString(t);
                        if (v != null) p.equipped.put(t, v);
                    }
                }
                for (String u : c.getStringList("ignored")) {
                    try {
                        p.ignored.add(UUID.fromString(u));
                    } catch (IllegalArgumentException ignored) {
                        // entrada inválida, se omite
                    }
                }
                map.put(id, p);
            } catch (IllegalArgumentException ignored) {
                // clave inválida, se omite
            }
        }
    }

    void start() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::flush, 1200L, 1200L);
    }

    void touch() {
        if (loadFailed) return;
        // Serializa la invalidación con la sustitución del archivo para cerrar la carrera
        // entre el último chequeo de revisión y el movimiento atómico.
        synchronized (writeLock) {
            revision.incrementAndGet();
            dirty.set(true);
        }
    }

    /** Removes transient default profiles so churn from new players cannot grow memory forever. */
    static int pruneDefaultProfiles(Map<UUID, Profile> profiles) {
        if (profiles == null || profiles.isEmpty()) return 0;
        java.util.concurrent.atomic.AtomicInteger removed = new java.util.concurrent.atomic.AtomicInteger();
        profiles.entrySet().removeIf(entry -> {
            Profile profile = entry.getValue();
            boolean unused = profile != null && profile.isDefault()
                    && profile.conv == null && profile.testing.isEmpty();
            if (unused) removed.incrementAndGet();
            return unused;
        });
        return removed.get();
    }

    static boolean shouldRetryWrite(long snapshotVersion, long currentRevision) {
        return snapshotVersion == currentRevision;
    }

    static java.nio.file.Path temporaryPath(java.nio.file.Path file, long version) {
        return file.resolveSibling(file.getFileName() + ".tmp." + version);
    }

    /** Writes and forces a complete sibling snapshot before it can replace the live profile file. */
    @FunctionalInterface
    interface SnapshotObserver {
        void reached(String phase) throws IOException;
    }

    static void writeTemporarySnapshot(Path temporary, byte[] content) throws IOException {
        writeTemporarySnapshot(temporary, content, phase -> { });
    }

    /** Test-only observer exposes deterministic abrupt-process boundaries without production switches. */
    static void writeTemporarySnapshot(Path temporary, byte[] content, SnapshotObserver observer) throws IOException {
        Path parent = temporary.toAbsolutePath().getParent();
        if (parent == null) throw new IOException("El snapshot temporal no tiene directorio padre");
        Files.createDirectories(parent);
        try (java.nio.channels.FileChannel channel = java.nio.channels.FileChannel.open(temporary,
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                java.nio.file.StandardOpenOption.WRITE)) {
            int split = content.length / 2;
            java.nio.ByteBuffer first = java.nio.ByteBuffer.wrap(content, 0, split);
            while (first.hasRemaining()) channel.write(first);
            observer.reached("TEMP_FILE_PARTIAL_WRITE");
            java.nio.ByteBuffer second = java.nio.ByteBuffer.wrap(content, split, content.length - split);
            while (second.hasRemaining()) channel.write(second);
            observer.reached("TEMP_FILE_WRITTEN");
            channel.force(true);
            observer.reached("TEMP_FILE_FORCED");
        }
    }

    /** Replaces data.yml only when the filesystem can guarantee an atomic sibling rename. */
    static void replaceSnapshotAtomically(Path temporary, Path destination) throws IOException {
        replaceSnapshotAtomically(temporary, destination, phase -> { });
    }

    static void replaceSnapshotAtomically(Path temporary, Path destination, SnapshotObserver observer) throws IOException {
        Path parent = destination.toAbsolutePath().getParent();
        if (parent == null || !temporary.toAbsolutePath().getParent().equals(parent)) {
            throw new IOException("El snapshot temporal debe estar junto a data.yml");
        }
        Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        observer.reached("DESTINATION_REPLACED");
        try (java.nio.channels.FileChannel directory = java.nio.channels.FileChannel.open(parent,
                java.nio.file.StandardOpenOption.READ)) {
            directory.force(true);
        } catch (IOException | UnsupportedOperationException ignored) {
            // Directory fsync is not available on every supported filesystem.
        }
    }

    /** Serializa en el hilo principal y escribe en un hilo asíncrono. */
    void flush() {
        if (loadFailed) return;
        pruneDefaultProfiles(map);
        if (dirty.compareAndSet(true, false)) {
            long version = revision.get();
            String data = serialize();
            try {
                plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> write(data, version));
            } catch (RuntimeException ex) {
                if (shouldRetryWrite(version, revision.get())) dirty.set(true);
                plugin.getLogger().warning("No se pudo programar el guardado de data.yml; se reintentará: " + ex.getMessage());
            }
        }
    }

    /**
     * Guardado síncrono (apagado del servidor). Invalida cualquier snapshot asíncrono
     * anterior y siempre escribe el estado actual, aunque el último flush ya limpiara dirty.
     */
    void saveNow() {
        if (loadFailed) return;
        long version;
        synchronized (writeLock) {
            dirty.set(false);
            version = revision.incrementAndGet();
        }
        write(serialize(), version);
    }

    private String serialize() {
        YamlConfiguration y = new YamlConfiguration();
        map.forEach((id, p) -> {
            if (p.isDefault()) return;
            String b = "players." + id + ".";
            if (p.name != null) y.set(b + "name", p.name);
            if (!p.mentions) y.set(b + "mentions", false);
            if (!p.sounds) y.set(b + "sounds", false);
            if (!p.messages) y.set(b + "messages", false);
            if (!p.chat) y.set(b + "chat", false);
            if (p.channel != null) y.set(b + "channel", p.channel);
            if (p.muted()) {
                y.set(b + "mute-until", p.muteUntil);
                y.set(b + "mute-reason", p.muteReason);
            }
            for (Map.Entry<String, Long> cm : p.channelMutes.entrySet()) {
                if (cm.getValue() > System.currentTimeMillis()) y.set(b + "channel-mutes." + cm.getKey(), cm.getValue());
            }
            if (p.arcadeStake > 0) y.set(b + "arcade.stake", p.arcadeStake);
            if (p.arcadeCoins > 0 && p.arcadeDay == java.time.LocalDate.now().toEpochDay()) {
                y.set(b + "arcade.day", p.arcadeDay);
                y.set(b + "arcade.coins", p.arcadeCoins);
            }
            for (Map.Entry<String, Long> cd : p.arcadeCd.entrySet()) {
                if (cd.getValue() > System.currentTimeMillis()) y.set(b + "arcade.cd." + cd.getKey(), cd.getValue());
            }
            if (p.lang != null) y.set(b + "lang", p.lang);
            if (p.nick != null) y.set(b + "nick", p.nick);
            if (p.wins != 0) y.set(b + "wins", p.wins);
            if (p.points != 0) y.set(b + "points", p.points);
            if (p.streak != 0) y.set(b + "streak", p.streak);
            if (p.bestStreak != 0) y.set(b + "best-streak", p.bestStreak);
            if (p.lastWin != 0) y.set(b + "last-win", p.lastWin);
            if (!p.dailyKey.isEmpty()) {
                y.set(b + "daily.key", p.dailyKey);
                y.set(b + "daily.wins", p.dailyWins);
                y.set(b + "daily.claimed", p.dailyClaimed);
            }
            if (!p.weeklyKey.isEmpty()) {
                y.set(b + "weekly.key", p.weeklyKey);
                y.set(b + "weekly.wins", p.weeklyWins);
                y.set(b + "weekly.claimed", p.weeklyClaimed);
            }
            if (p.boosterUntil > System.currentTimeMillis()) {
                y.set(b + "booster.mult", p.boosterMult);
                y.set(b + "booster.until", p.boosterUntil);
            }
            if (!p.annOff.isEmpty()) y.set(b + "ann-off", p.annOff.stream().sorted().toList());
            if (!p.owned.isEmpty()) y.set(b + "owned", p.owned.stream().sorted().toList());
            p.equipped.forEach((t, v) -> y.set(b + "equipped." + t, v));
            if (!p.ignored.isEmpty()) y.set(b + "ignored", p.ignored.stream().map(UUID::toString).toList());
        });
        return y.saveToString();
    }

    private void write(String data, long version) {
        // La escritura completa del temporal ocurre fuera del lock: touch() no debe bloquear el hilo principal
        // esperando a que el disco termine de escribir un data.yml grande.
        Path tmp = temporaryPath(file, version);
        try {
            writeTemporarySnapshot(tmp, data.getBytes(StandardCharsets.UTF_8));
            synchronized (writeLock) {
                // El lock solo protege la comprobación final y el reemplazo atómico.
                if (version != revision.get()) {
                    Files.deleteIfExists(tmp);
                    return;
                }
                replaceSnapshotAtomically(tmp, file);
            }
        } catch (IOException ex) {
            try { Files.deleteIfExists(tmp); } catch (IOException ignored) { }
            if (shouldRetryWrite(version, revision.get())) dirty.set(true);
            plugin.getLogger().warning("No se pudo guardar data.yml; se reintentará en el próximo ciclo: " + ex.getMessage());
        }
    }
}
