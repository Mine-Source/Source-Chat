package dev.minesource.sourcechat;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Platform-neutral chat pipeline core.
 *
 * <p>This class owns deterministic text/channel decisions and per-player rate state.
 * Platform adapters remain responsible for event lifecycle, permissions, Bukkit access,
 * rendering and delivery. No Bukkit, Paper or Adventure type crosses this boundary.</p>
 */
final class ChatMessageEngine {

    record ChannelSelection(String channelId, String message) {
    }


    record MentionMatch<T>(T target, boolean everyone, String matchedName, String trailing) {
        boolean matched() {
            return everyone || target != null;
        }
    }

    enum Rejection {
        NONE, COOLDOWN, DUPLICATE
    }

    record RateDecision(Rejection rejection, long remainingMillis) {
        static RateDecision accepted() {
            return new RateDecision(Rejection.NONE, 0L);
        }
    }

    private final Map<UUID, Long> lastAcceptedAt = new ConcurrentHashMap<>();
    private final Map<UUID, String> lastAcceptedText = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Long>> channelAcceptedAt = new ConcurrentHashMap<>();

    /**
     * Resolves the first usable shortcut in configured order. Repeated prefixes
     * (for example "!!") deliberately escape shortcut routing, matching legacy behavior.
     */
    <T> ChannelSelection selectShortcut(String message, Iterable<T> channels,
                                        java.util.function.Function<T, String> channelId,
                                        java.util.function.Function<T, String> shortcut,
                                        Predicate<T> canUseChannel) {
        if (message == null) throw new NullPointerException("message");
        if (channels == null) throw new NullPointerException("channels");
        if (channelId == null) throw new NullPointerException("channelId");
        if (shortcut == null) throw new NullPointerException("shortcut");
        if (canUseChannel == null) throw new NullPointerException("canUseChannel");
        for (T channel : channels) {
            String prefix = shortcut.apply(channel);
            if (prefix != null && !prefix.isEmpty() && message.length() > prefix.length()
                    && message.startsWith(prefix) && !message.startsWith(prefix + prefix)
                    && canUseChannel.test(channel)) {
                return new ChannelSelection(channelId.apply(channel),
                        message.substring(prefix.length()).stripLeading());
            }
        }
        return new ChannelSelection(null, message);
    }

    /**
     * Resolves a mention token against the adapter's already-filtered audience map.
     * Trailing punctuation is returned separately so the renderer can preserve it.
     */
    <T> MentionMatch<T> resolveMention(String token, Map<String, T> candidates,
                                       boolean allowEveryone, java.util.Set<String> everyoneAliases,
                                       boolean allowPartial) {
        if (token == null) throw new NullPointerException("token");
        if (candidates == null) throw new NullPointerException("candidates");
        if (everyoneAliases == null) throw new NullPointerException("everyoneAliases");
        String word = token;
        String trailing = "";
        T target = null;
        boolean everyone = false;
        while (true) {
            String key = word.toLowerCase(Locale.ROOT);
            if (allowEveryone && everyoneAliases.contains(key)) {
                everyone = true;
                break;
            }
            target = candidates.get(key);
            if (target == null && allowPartial && key.length() >= 3) {
                T found = null;
                int matches = 0;
                for (Map.Entry<String, T> entry : candidates.entrySet()) {
                    if (entry.getKey().startsWith(key)) {
                        found = entry.getValue();
                        matches++;
                    }
                }
                if (matches == 1) target = found;
            }
            if (target != null || word.length() <= 2) break;
            char last = word.charAt(word.length() - 1);
            if (last != '.' && last != '-' && last != '*' && last != '_') break;
            trailing = last + trailing;
            word = word.substring(0, word.length() - 1);
        }
        return new MentionMatch<>(target, everyone, word, trailing);
    }

    /** Checks the global cooldown and duplicate policy without mutating accepted state. */
    RateDecision checkRate(UUID playerId, long nowMillis, long waitMillis,
                           String message, boolean blockDuplicates) {
        if (playerId == null) throw new NullPointerException("playerId");
        if (message == null) throw new NullPointerException("message");
        Long previousAt = lastAcceptedAt.get(playerId);
        if (previousAt != null && nowMillis - previousAt < waitMillis) {
            return new RateDecision(Rejection.COOLDOWN,
                    Math.max(0L, waitMillis - (nowMillis - previousAt)));
        }
        String previousText = lastAcceptedText.get(playerId);
        if (blockDuplicates && previousText != null && previousText.equalsIgnoreCase(message)) {
            return new RateDecision(Rejection.DUPLICATE, 0L);
        }
        return RateDecision.accepted();
    }

    /** Records only a message that has passed all validation and is accepted for delivery. */
    void recordAccepted(UUID playerId, long nowMillis, String message) {
        if (playerId == null) throw new NullPointerException("playerId");
        if (message == null) throw new NullPointerException("message");
        lastAcceptedAt.put(playerId, nowMillis);
        lastAcceptedText.put(playerId, message);
    }

    /**
     * Applies a channel-specific cooldown. A zero result means accepted and reserves
     * the current slot; a positive result is the remaining wait in milliseconds.
     */
    long reserveChannel(UUID playerId, String channelId, long nowMillis, long cooldownMillis) {
        if (playerId == null) throw new NullPointerException("playerId");
        if (channelId == null || channelId.isBlank()) throw new IllegalArgumentException("channelId");
        if (cooldownMillis <= 0L) return 0L;
        Map<String, Long> perChannel = channelAcceptedAt.computeIfAbsent(
                playerId, ignored -> new ConcurrentHashMap<>());
        Long previousAt = perChannel.get(channelId);
        if (previousAt != null) {
            long elapsed = nowMillis - previousAt;
            if (elapsed < cooldownMillis) {
                return Math.max(1L, cooldownMillis - elapsed);
            }
        }
        perChannel.put(channelId, nowMillis);
        return 0L;
    }

    void forget(UUID playerId) {
        if (playerId == null) return;
        lastAcceptedAt.remove(playerId);
        lastAcceptedText.remove(playerId);
        channelAcceptedAt.remove(playerId);
    }

    static boolean shouldForwardToDiscord(boolean selectedChannel, boolean restricted,
                                          boolean includeRestricted) {
        return selectedChannel && (!restricted || includeRestricted);
    }

    static String grammar(String text, boolean capitalize, boolean appendPeriod, int minimumLength) {
        if (text == null || text.isEmpty()) return text;
        if (capitalize && !text.startsWith("/")) {
            int i = 0;
            while (i < text.length() && !Character.isLetter(text.charAt(i))
                    && !Character.isDigit(text.charAt(i))) i++;
            if (i < text.length() && Character.isLowerCase(text.charAt(i))) {
                text = text.substring(0, i) + Character.toUpperCase(text.charAt(i)) + text.substring(i + 1);
            }
        }
        if (appendPeriod && text.length() >= minimumLength && text.indexOf(' ') > 0) {
            char last = text.charAt(text.length() - 1);
            if (Character.isLetterOrDigit(last)) text += ".";
        }
        return text;
    }

    static String fixCaps(String text, int minimumLetters, int uppercasePercent) {
        int letters = 0;
        int upper = 0;
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetter(cp)) {
                letters++;
                if (Character.isUpperCase(cp)) upper++;
            }
        }
        if (letters < minimumLetters || upper * 100L / letters < uppercasePercent) return text;

        String lowered = text.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lowered.length();) {
            int cp = lowered.codePointAt(i);
            if (Character.isLetter(cp)) {
                int end = i + Character.charCount(cp);
                return lowered.substring(0, i) + new String(Character.toChars(cp)).toUpperCase(Locale.ROOT)
                        + lowered.substring(end);
            }
            i += Character.charCount(cp);
        }
        return lowered;
    }
}
