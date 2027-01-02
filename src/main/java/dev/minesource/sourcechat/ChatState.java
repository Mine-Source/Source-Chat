package dev.minesource.sourcechat;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Estado global y temporal del chat (no se guarda en disco). */
final class ChatState {
    volatile boolean locked;
    volatile int slowSeconds;
    final Set<UUID> spies = ConcurrentHashMap.newKeySet();
    final Set<UUID> cmdSpies = ConcurrentHashMap.newKeySet();
    final Set<UUID> contentSpies = ConcurrentHashMap.newKeySet();

    /** Spy modes are session-only; disconnect always revokes every active observation mode. */
    void forget(UUID playerId) {
        if (playerId == null) return;
        spies.remove(playerId);
        cmdSpies.remove(playerId);
        contentSpies.remove(playerId);
    }
}
