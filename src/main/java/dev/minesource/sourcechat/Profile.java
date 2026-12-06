package dev.minesource.sourcechat;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Preferencias, cosméticos y estado de un jugador. Thread-safe (campos volatile + colecciones concurrentes). */
final class Profile {
    volatile boolean mentions = true;
    volatile boolean sounds = true;
    volatile boolean messages = true;
    volatile boolean chat = true;
    volatile UUID lastMsg;
    /** Canal activo (null = el canal por defecto). */
    volatile String channel;
    /** Momento en que termina el silencio (0 = sin silencio, Long.MAX_VALUE = permanente). */
    volatile long muteUntil;
    volatile String muteReason = "";
    /** Idioma elegido (null = el del servidor). */
    volatile String lang;
    /** Apodo en formato MiniMessage restringido (null = sin apodo). */
    volatile String nick;
    volatile long coins;
    volatile int wins;
    /** Progresión de minijuegos. */
    volatile long points;
    volatile int streak;
    volatile int bestStreak;
    volatile long lastWin;
    volatile String dailyKey = "";
    volatile int dailyWins;
    volatile boolean dailyClaimed;
    volatile String weeklyKey = "";
    volatile int weeklyWins;
    volatile boolean weeklyClaimed;
    volatile double boosterMult = 1.0;
    volatile long boosterUntil;
    /** Último nombre conocido (para rankings). */
    volatile String name;
    final Set<UUID> ignored = ConcurrentHashMap.newKeySet();
    /** LEGACY (3.x): cosméticos comprados "tipo:id". Ya no se usan aquí (los guarda SourceCosmetics); se conservan en data.yml para poder importarlos. */
    final Set<String> owned = ConcurrentHashMap.newKeySet();
    /** LEGACY (3.x): cosméticos equipados tipo -> id (ver arriba). */
    final Map<String, String> equipped = new ConcurrentHashMap<>();
    /** LEGACY (3.x): pruebas de admin (no se guardan). */
    final Set<String> testing = ConcurrentHashMap.newKeySet();
    /** Silencios por canal: id del canal -> momento en que terminan (Long.MAX_VALUE = permanente). */
    final Map<String, Long> channelMutes = new ConcurrentHashMap<>();
    /** Datos heredados del Arcade retirado; se conservan para migrar perfiles y devolver apuestas pendientes. */
    volatile long arcadeStake;
    volatile long arcadeDay;
    volatile long arcadeCoins;
    final Map<String, Long> arcadeCd = new ConcurrentHashMap<>();
    /** Conversación privada automática: todo lo que escribe va a este jugador (no se guarda). */
    volatile UUID conv;
    /** Categorías de anuncios que el jugador desactivó. */
    final Set<String> annOff = ConcurrentHashMap.newKeySet();

    boolean muted() {
        return muteUntil > System.currentTimeMillis();
    }

    /** Devuelve el momento en que termina el silencio del canal, o 0 si no está silenciado. */
    long channelMutedUntil(String channelId) {
        Long u = channelMutes.get(channelId);
        if (u == null) return 0;
        if (u <= System.currentTimeMillis()) {
            channelMutes.remove(channelId);
            return 0;
        }
        return u;
    }

    boolean isDefault() {
        return mentions && sounds && messages && chat && ignored.isEmpty() && channel == null && !muted()
                && lang == null && nick == null && coins == 0 && wins == 0 && points == 0
                && streak == 0 && bestStreak == 0 && lastWin == 0
                && dailyKey.isEmpty() && dailyWins == 0 && !dailyClaimed
                && weeklyKey.isEmpty() && weeklyWins == 0 && !weeklyClaimed
                && boosterUntil <= System.currentTimeMillis()
                && owned.isEmpty() && equipped.isEmpty() && annOff.isEmpty()
                && !hasChannelMutes() && !hasArcade();
    }

    private boolean hasArcade() {
        long now = System.currentTimeMillis();
        if (arcadeStake > 0 || (arcadeCoins > 0 && arcadeDay == java.time.LocalDate.now().toEpochDay())) return true;
        for (long u : arcadeCd.values()) if (u > now) return true;
        return false;
    }

    private boolean hasChannelMutes() {
        long now = System.currentTimeMillis();
        for (long u : channelMutes.values()) if (u > now) return true;
        return false;
    }
}
