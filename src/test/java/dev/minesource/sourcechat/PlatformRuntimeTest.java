package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlatformRuntimeTest {

    private static final String ADVENTURE = "net.kyori.adventure.text.ComponentLike";
    private static final String PAPER_CHAT = "io.papermc.paper.event.player.AsyncChatEvent";

    @Test
    void paperRuntimeRequiresBothAdventureAndPaperChatEvent() {
        assertTrue(PlatformRuntime.supportsPaperRuntime(runtime(true, true)));
        assertFalse(PlatformRuntime.supportsPaperRuntime(runtime(true, false)));
        assertFalse(PlatformRuntime.supportsPaperRuntime(runtime(false, true)));
        assertFalse(PlatformRuntime.supportsPaperRuntime(runtime(false, false)));
    }

    @Test
    void adventureProbeChecksOnlyAdventureCapability() {
        assertTrue(PlatformRuntime.hasAdventure(runtime(true, false)));
        assertFalse(PlatformRuntime.hasAdventure(runtime(false, true)));
    }

    @Test
    void brokenLinkageIsTreatedAsAnUnavailableCapability() {
        ClassLoader broken = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) {
                if (ADVENTURE.equals(name) || PAPER_CHAT.equals(name)) {
                    throw new NoClassDefFoundError("simulated missing transitive dependency");
                }
                try {
                    return super.loadClass(name, resolve);
                } catch (ClassNotFoundException ex) {
                    throw new NoClassDefFoundError(name);
                }
            }
        };
        assertFalse(PlatformRuntime.hasAdventure(broken));
        assertFalse(PlatformRuntime.supportsPaperRuntime(broken));
    }

    @Test
    void nullClassLoaderIsRejected() {
        assertThrows(NullPointerException.class, () -> PlatformRuntime.hasAdventure(null));
        assertThrows(NullPointerException.class, () -> PlatformRuntime.supportsPaperRuntime(null));
    }

    private static ClassLoader runtime(boolean adventure, boolean paperChat) {
        return new ClassLoader(PlatformRuntimeTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (ADVENTURE.equals(name)) {
                    if (!adventure) throw new ClassNotFoundException(name);
                    return super.loadClass(name, resolve);
                }
                if (PAPER_CHAT.equals(name)) {
                    if (!paperChat) throw new ClassNotFoundException(name);
                    return super.loadClass(name, resolve);
                }
                return super.loadClass(name, resolve);
            }
        };
    }
}
