package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ChatRuleExecutorTest {

    private static Filters.RuleSnapshot snapshot() {
        return new Filters.RuleSnapshot(3L, List.of("offense"), Map.of(),
                Set.of("offense"), "world", Set.of(), Set.of(), 10_000, 100);
    }

    @Test
    void evaluatesOnDedicatedWorkerAndReturnsTheSnapshotRevision() throws Exception {
        ChatPipelineMetrics metrics = new ChatPipelineMetrics();
        AtomicReference<String> threadName = new AtomicReference<>();
        try (ChatRuleExecutor executor = new ChatRuleExecutor(metrics,
                1, 2, (text, context) -> {
                    threadName.set(Thread.currentThread().getName());
                    return Filters.evaluateRules(text, context);
                })) {
            Filters.RuleEvaluation result = executor.submit("clean message", snapshot()).get(2, TimeUnit.SECONDS);

            assertFalse(result.blocked());
            assertEquals(3L, result.revision());
            assertNotNull(threadName.get());
            assertTrue(threadName.get().startsWith("SourceChat-RuleWorker-"));
            assertEquals(1, executor.maximumWorkers());
            assertEquals(0, executor.queuedTasks());
        }

        assertTrue(metrics.snapshot().stream()
                .anyMatch(s -> s.stage() == ChatPipelineMetrics.Stage.RULE_EVALUATION && s.count() == 1));
        assertTrue(metrics.snapshot().stream()
                .anyMatch(s -> s.stage() == ChatPipelineMetrics.Stage.RULE_QUEUE_WAIT && s.count() == 1));
    }

    @Test
    void boundedQueueRejectsOverflowInsteadOfRunningOnCallerThread() throws Exception {
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        ChatRuleExecutor executor = new ChatRuleExecutor(new ChatPipelineMetrics(), 1, 1,
                (text, context) -> {
                    workerStarted.countDown();
                    if (!releaseWorker.await(2, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("test worker release timed out");
                    }
                    return Filters.evaluateRules(text, context);
                });
        try {
            Future<Filters.RuleEvaluation> active = executor.submit("first", snapshot());
            assertTrue(workerStarted.await(1, TimeUnit.SECONDS));

            Future<Filters.RuleEvaluation> queued = executor.submit("second", snapshot());
            assertEquals(1, executor.queuedTasks());
            assertThrows(RejectedExecutionException.class,
                    () -> executor.submit("third", snapshot()));
            assertEquals(1L, executor.rejectedTasks());
            assertEquals(0L, executor.timedOutTasks());

            releaseWorker.countDown();
            assertEquals(3L, active.get(2, TimeUnit.SECONDS).revision());
            assertEquals(3L, queued.get(2, TimeUnit.SECONDS).revision());
        } finally {
            releaseWorker.countDown();
            executor.close();
        }
    }

    @Test
    void closingExecutorRejectsNewWork() {
        ChatRuleExecutor executor = new ChatRuleExecutor(new ChatPipelineMetrics(), 1, 1,
                Filters::evaluateRules);
        executor.close();

        assertTrue(executor.isShutdown());
        assertThrows(RejectedExecutionException.class,
                () -> executor.submit("after close", snapshot()));
        assertEquals(1L, executor.rejectedTasks());
    }

    @Test
    void shutdownCancelsQueuedFuturesSoTheirWaitersCannotHang() throws Exception {
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch neverReleased = new CountDownLatch(1);
        ChatRuleExecutor executor = new ChatRuleExecutor(new ChatPipelineMetrics(), 1, 1,
                (text, context) -> {
                    workerStarted.countDown();
                    neverReleased.await();
                    return Filters.evaluateRules(text, context);
                });
        try {
            Future<Filters.RuleEvaluation> active = executor.submit("active", snapshot());
            assertTrue(workerStarted.await(1, TimeUnit.SECONDS));
            Future<Filters.RuleEvaluation> queued = executor.submit("queued", snapshot());
            assertEquals(1, executor.queuedTasks());

            executor.close();

            assertTrue(executor.isShutdown());
            assertThrows(java.util.concurrent.CancellationException.class,
                    () -> queued.get(1, TimeUnit.SECONDS));
            assertThrows(ExecutionException.class, () -> active.get(1, TimeUnit.SECONDS));
        } finally {
            neverReleased.countDown();
            executor.close();
        }
    }

    @Test
    void recordsWorkerTimeoutsSeparatelyFromQueueRejections() {
        ChatRuleExecutor executor = new ChatRuleExecutor(new ChatPipelineMetrics(), 1, 1,
                Filters::evaluateRules);
        try {
            assertEquals(0L, executor.rejectedTasks());
            assertEquals(0L, executor.timedOutTasks());
            executor.recordTimeout();
            executor.recordTimeout();
            assertEquals(2L, executor.timedOutTasks());
            assertEquals(0L, executor.rejectedTasks());
        } finally {
            executor.close();
        }
    }

    @Test
    void validatesWorkerAndQueueBounds() {
        ChatPipelineMetrics metrics = new ChatPipelineMetrics();

        assertThrows(IllegalArgumentException.class,
                () -> new ChatRuleExecutor(metrics, 0, 1, Filters::evaluateRules));
        assertThrows(IllegalArgumentException.class,
                () -> new ChatRuleExecutor(metrics, 5, 1, Filters::evaluateRules));
        assertThrows(IllegalArgumentException.class,
                () -> new ChatRuleExecutor(metrics, 1, 0, Filters::evaluateRules));
        assertThrows(IllegalArgumentException.class,
                () -> new ChatRuleExecutor(metrics, 1, 1025, Filters::evaluateRules));
    }

    @Test
    void cancellingQueuedEvaluationImmediatelyFreesBoundedCapacity() throws Exception {
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        ChatRuleExecutor executor = new ChatRuleExecutor(new ChatPipelineMetrics(), 1, 1,
                (text, context) -> {
                    if (text.equals("active")) {
                        workerStarted.countDown();
                        if (!releaseWorker.await(2, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("test worker release timed out");
                        }
                    }
                    return Filters.evaluateRules(text, context);
                });
        try {
            Future<Filters.RuleEvaluation> active = executor.submit("active", snapshot());
            assertTrue(workerStarted.await(1, TimeUnit.SECONDS));

            Future<Filters.RuleEvaluation> stale = executor.submit("stale", snapshot());
            assertEquals(1, executor.queuedTasks());
            assertTrue(executor.cancel(stale, true));
            assertTrue(stale.isCancelled());
            assertEquals(0, executor.queuedTasks(),
                    "cancelled queued work must not consume bounded capacity");

            Future<Filters.RuleEvaluation> replacement = executor.submit("replacement", snapshot());
            assertEquals(1, executor.queuedTasks());

            releaseWorker.countDown();
            assertEquals(3L, active.get(2, TimeUnit.SECONDS).revision());
            assertEquals(3L, replacement.get(2, TimeUnit.SECONDS).revision());
            assertEquals(0, executor.queuedTasks());
        } finally {
            releaseWorker.countDown();
            executor.close();
        }
    }


    @Test
    void eightConcurrentProducersStayWithinWorkerAndQueueBounds() throws Exception {
        int producers = 8;
        int perProducer = 200;
        int expected = producers * perProducer;
        ChatRuleExecutor executor = new ChatRuleExecutor(new ChatPipelineMetrics(), 4, 128,
                Filters::evaluateRules);
        java.util.concurrent.ConcurrentLinkedQueue<Future<Filters.RuleEvaluation>> submitted =
                new java.util.concurrent.ConcurrentLinkedQueue<>();
        java.util.concurrent.atomic.AtomicInteger maximumObservedQueue = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger maximumObservedWorkers = new java.util.concurrent.atomic.AtomicInteger();
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(producers)) {
            var producersDone = new CountDownLatch(producers);
            for (int producer = 0; producer < producers; producer++) {
                final int producerId = producer;
                pool.execute(() -> {
                    try {
                        for (int index = 0; index < perProducer; index++) {
                            boolean accepted = false;
                            while (!accepted) {
                                try {
                                    submitted.add(executor.submit(
                                            "producer-" + producerId + "-message-" + index, snapshot()));
                                    accepted = true;
                                } catch (RejectedExecutionException saturated) {
                                    Thread.yield();
                                }
                                maximumObservedQueue.accumulateAndGet(executor.queuedTasks(), Math::max);
                                maximumObservedWorkers.accumulateAndGet(executor.activeWorkers(), Math::max);
                            }
                        }
                    } finally {
                        producersDone.countDown();
                    }
                });
            }
            assertTrue(producersDone.await(10, TimeUnit.SECONDS),
                    "all concurrent producers must finish without deadlock");
            for (Future<Filters.RuleEvaluation> result : submitted) {
                assertEquals(3L, result.get(5, TimeUnit.SECONDS).revision());
            }
        } finally {
            executor.close();
        }
        assertEquals(expected, submitted.size());
        assertTrue(maximumObservedQueue.get() <= 128);
        assertTrue(maximumObservedWorkers.get() <= 4);
        assertEquals(0, executor.queuedTasks());
    }

}
