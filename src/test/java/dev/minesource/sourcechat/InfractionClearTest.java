package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class InfractionClearTest {

    @Test
    void clearingPlayerRemovesPointsHistoryAndRecentFeedWithoutTouchingOtherPlayers() {
        UUID target = UUID.randomUUID();
        UUID other = UUID.randomUUID();

        Map<UUID, Object> points = new HashMap<>();
        Map<UUID, Object> history = new HashMap<>();
        Deque<Filters.Inf> recent = new ArrayDeque<>();

        points.put(target, new Object());
        points.put(other, new Object());
        history.put(target, new Object());
        history.put(other, new Object());
        recent.add(new Filters.Inf(1L, target, "target", "user", "rate", "filters/user.yml",
                "spam", "block", 1.0));
        recent.add(new Filters.Inf(2L, other, "other", "user", "rate", "filters/user.yml",
                "spam", "block", 1.0));

        Filters.clearPlayerRecords(target, points, history, recent);

        assertFalse(points.containsKey(target));
        assertFalse(history.containsKey(target));
        assertTrue(points.containsKey(other));
        assertTrue(history.containsKey(other));
        assertEquals(1, recent.size());
        assertEquals(other, recent.peekFirst().id());
    }

    @Test
    void clearingNullPlayerIsSafeAndDoesNotMutateCollections() {
        Map<UUID, Object> points = new HashMap<>();
        Map<UUID, Object> history = new HashMap<>();
        Deque<Filters.Inf> recent = new ArrayDeque<>();
        UUID id = UUID.randomUUID();
        points.put(id, new Object());

        assertDoesNotThrow(() -> Filters.clearPlayerRecords(null, points, history, recent));
        assertTrue(points.containsKey(id));
    }
}
