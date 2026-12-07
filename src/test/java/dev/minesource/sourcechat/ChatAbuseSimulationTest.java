package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Deterministic synthetic chat scenarios. These exercise policy helpers with virtual players;
 * they are not a substitute for a Paper server load test.
 */
class ChatAbuseSimulationTest {

    @Test
    void oneHundredVirtualPlayersCanChatNormallyWithoutAlternationFalsePositives() {
        for (int player = 0; player < 100; player++) {
            List<String> history = new ArrayList<>();
            for (int message = 0; message < 200; message++) {
                String current = "player-" + player + " conversation message-" + message;
                assertFalse(Filters.alternatingSpam(history, current, 3, 2),
                        "false positive for virtual player " + player + " at message " + message);
                history.add(current);
                if (history.size() > 8) history.remove(0);
            }
        }
    }

    @Test
    void virtualFloodersUsingTwoAndThreeMessageCyclesAreDetected() {
        for (int player = 0; player < 100; player++) {
            assertTrue(simulateCycle(player, List.of("buy", "now"), 2, 2));
            assertTrue(simulateCycle(player, List.of("join", "my", "server"), 3, 2));
        }
    }

    @Test
    void similarButNotIdenticalMessagesStayWithinExpectedSimilarityRange() {
        assertTrue(Filters.similarity("hello everyone", "hello every one") >= 0.75);
        assertTrue(Filters.similarity("hello everyone", "hello everyone") == 1.0);
        assertEquals(0.0, Filters.similarity("a", "b"));
        assertTrue(Filters.similarity("completely different", "xylophone zebra") < 0.25);
    }

    private static boolean simulateCycle(int player, List<String> pattern, int period, int minCycles) {
        List<String> history = new ArrayList<>();
        boolean detected = false;
        for (int message = 0; message < 30; message++) {
            String current = pattern.get(message % period);
            detected |= Filters.alternatingSpam(history, current, 3, minCycles);
            history.add(current);
            if (history.size() > 8) history.remove(0);
        }
        assertTrue(detected, "virtual spammer " + player + " should be detected");
        return detected;
    }
}
