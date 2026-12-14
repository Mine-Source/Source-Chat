package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlatformRuntimeTest {
    private static final String ADVENTURE = "net.kyori.adventure.text.ComponentLike";

    @Test
    void detectsAdventureWhenAvailable() {
        assertTrue(PlatformRuntime.hasAdventure(getClass().getClassLoader()));
    }

    @Test
    void rejectsRuntimeWithoutAdventure() {
        ClassLoader withoutAdventure = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (ADVENTURE.equals(name)) throw new ClassNotFoundException(name);
                return super.loadClass(name, resolve);
            }
        };
        assertFalse(PlatformRuntime.hasAdventure(withoutAdventure));
    }

    @Test
    void rejectsBrokenAdventureLinkage() {
        ClassLoader brokenAdventure = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) {
                if (ADVENTURE.equals(name)) throw new NoClassDefFoundError("simulated broken Adventure runtime");
                try {
                    return super.loadClass(name, resolve);
                } catch (ClassNotFoundException ex) {
                    throw new NoClassDefFoundError(name);
                }
            }
        };
        assertFalse(PlatformRuntime.hasAdventure(brokenAdventure));
    }
}
