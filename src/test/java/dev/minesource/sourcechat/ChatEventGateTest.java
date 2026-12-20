package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ChatEventGateTest {

    @Test
    void closedGateSkipsQueuedMutation() throws Exception {
        ChatEventGate gate = new ChatEventGate();
        AtomicInteger mutations = new AtomicInteger();

        assertTrue(gate.cancel(() -> mutations.incrementAndGet()));
        assertTrue(gate.isClosed());
        assertNull(gate.run(() -> {
            mutations.incrementAndGet();
            return "late";
        }, true));
        assertEquals(1, mutations.get());
        assertFalse(gate.cancel(mutations::incrementAndGet));
    }

    @Test
    void closeAfterActionPreventsAnyLaterEventMutation() throws Exception {
        ChatEventGate gate = new ChatEventGate();
        AtomicInteger mutations = new AtomicInteger();

        String result = gate.run(() -> {
            mutations.incrementAndGet();
            return "committed";
        }, true);

        assertEquals("committed", result);
        assertTrue(gate.isClosed());
        assertNull(gate.run(() -> {
            mutations.incrementAndGet();
            return "too late";
        }, false));
        assertEquals(1, mutations.get());
    }

    @Test
    void deadlineCheckUsesMonotonicNanoTime() {
        long now = System.nanoTime();
        assertFalse(ChatEventGate.deadlineExceeded(now + TimeUnit.SECONDS.toNanos(1)));
        assertTrue(ChatEventGate.deadlineExceeded(now - 1L));
    }

    @Test
    void timeoutCancellationWaitsForAnAlreadyRunningMainThreadMutation() throws Exception {
        ChatEventGate gate = new ChatEventGate();
        CountDownLatch actionStarted = new CountDownLatch(1);
        CountDownLatch releaseAction = new CountDownLatch(1);
        CountDownLatch cancelAttempted = new CountDownLatch(1);
        AtomicBoolean cancelled = new AtomicBoolean();

        try (var pool = Executors.newFixedThreadPool(2)) {
            var action = pool.submit(() -> gate.run(() -> {
                actionStarted.countDown();
                if (!releaseAction.await(2, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("test action release timed out");
                }
                return "done";
            }, false));

            assertTrue(actionStarted.await(1, TimeUnit.SECONDS));

            var cancel = pool.submit(() -> {
                cancelAttempted.countDown();
                return gate.cancel(() -> cancelled.set(true));
            });
            assertTrue(cancelAttempted.await(1, TimeUnit.SECONDS));
            assertThrows(java.util.concurrent.TimeoutException.class,
                    () -> cancel.get(50, TimeUnit.MILLISECONDS));

            releaseAction.countDown();
            assertEquals("done", action.get(1, TimeUnit.SECONDS));
            assertTrue(cancel.get(1, TimeUnit.SECONDS));
            assertTrue(cancelled.get());
            assertTrue(gate.isClosed());
        } finally {
            releaseAction.countDown();
        }
    }
}
