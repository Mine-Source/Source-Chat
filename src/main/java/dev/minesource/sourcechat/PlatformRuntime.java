package dev.minesource.sourcechat;

import java.util.Objects;

/** Runtime capability probes that can be tested without initializing platform adapters. */
final class PlatformRuntime {
    private static final String ADVENTURE_COMPONENT_LIKE = "net.kyori.adventure.text.ComponentLike";
    private static final String PAPER_CHAT_EVENT = "io.papermc.paper.event.player.AsyncChatEvent";

    private PlatformRuntime() { }

    static boolean supportsPaperRuntime(ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        try {
            Class.forName(ADVENTURE_COMPONENT_LIKE, false, classLoader);
            Class.forName(PAPER_CHAT_EVENT, false, classLoader);
            return true;
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return false;
        }
    }

    static boolean hasAdventure(ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        try {
            Class.forName(ADVENTURE_COMPONENT_LIKE, false, classLoader);
            return true;
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return false;
        }
    }
}
