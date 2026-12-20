package dev.minesource.sourcechat;

import java.util.Objects;

/** Runtime capability probes that can be tested without initializing platform adapters. */
final class PlatformRuntime {
    private static final String ADVENTURE_COMPONENT_LIKE = "net.kyori.adventure.text.ComponentLike";

    private PlatformRuntime() { }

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
