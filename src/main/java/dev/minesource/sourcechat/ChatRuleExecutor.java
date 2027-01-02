package dev.minesource.sourcechat;

import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bounded executor for pure chat-rule evaluation.
 *
 * Worker input is restricted to immutable text and a deeply immutable RuleSnapshot.
 * This class deliberately has no SourceChat, Player, event, scheduler, or Bukkit reference.
 * All moderation effects must be committed later on the server thread.
 */
final class ChatRuleExecutor implements AutoCloseable {

    static final int DEFAULT_WORKERS = 2;
    static final int DEFAULT_QUEUE_CAPACITY = 128;

    @FunctionalInterface
    interface Evaluator {
        Filters.RuleEvaluation evaluate(String text, Filters.RuleSnapshot snapshot) throws Exception;
    }

    private static final AtomicInteger POOL_IDS = new AtomicInteger();

    private final ThreadPoolExecutor executor;
    private final Evaluator evaluator;
    private final ChatPipelineMetrics metrics;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final java.util.concurrent.atomic.AtomicLong rejectedTasks = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong timedOutTasks = new java.util.concurrent.atomic.AtomicLong();

    ChatRuleExecutor(ChatPipelineMetrics metrics) {
        this(metrics, DEFAULT_WORKERS, DEFAULT_QUEUE_CAPACITY, Filters::evaluateRules);
    }

    ChatRuleExecutor(ChatPipelineMetrics metrics, int workers, int queueCapacity, Evaluator evaluator) {
        this.metrics = Objects.requireNonNull(metrics, "metrics");
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
        if (workers < 1 || workers > 4) {
            throw new IllegalArgumentException("workers must be between 1 and 4");
        }
        if (queueCapacity < 1 || queueCapacity > 1024) {
            throw new IllegalArgumentException("queueCapacity must be between 1 and 1024");
        }

        int poolId = POOL_IDS.incrementAndGet();
        AtomicInteger threadIds = new AtomicInteger();
        ThreadFactory factory = task -> {
            Thread thread = new Thread(task,
                    "SourceChat-RuleWorker-" + poolId + "-" + threadIds.incrementAndGet());
            thread.setDaemon(true);
            thread.setUncaughtExceptionHandler((t, error) ->
                    java.util.logging.Logger.getLogger("SourceChat")
                            .severe("Uncaught rule worker error in " + t.getName() + ": " + error));
            return thread;
        };

        executor = new ThreadPoolExecutor(
                workers,
                workers,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                factory,
                new ThreadPoolExecutor.AbortPolicy());
    }

    Future<Filters.RuleEvaluation> submit(String text, Filters.RuleSnapshot snapshot) {
        if (text == null) throw new IllegalArgumentException("text must not be null");
        Objects.requireNonNull(snapshot, "snapshot");
        if (closed.get()) {
            rejectedTasks.incrementAndGet();
            throw new RejectedExecutionException("chat rule executor is closed");
        }

        long submittedAt = System.nanoTime();
        FutureTask<Filters.RuleEvaluation> task = new FutureTask<>(() -> {
            metrics.record(ChatPipelineMetrics.Stage.RULE_QUEUE_WAIT,
                    System.nanoTime() - submittedAt);
            long started = System.nanoTime();
            try {
                return evaluator.evaluate(text, snapshot);
            } finally {
                metrics.record(ChatPipelineMetrics.Stage.RULE_EVALUATION,
                        System.nanoTime() - started);
            }
        });

        try {
            executor.execute(task);
        } catch (RejectedExecutionException rejected) {
            task.cancel(false);
            rejectedTasks.incrementAndGet();
            throw rejected;
        }
        return task;
    }

    int queuedTasks() {
        return executor.getQueue().size();
    }

    int activeWorkers() {
        return executor.getActiveCount();
    }

    int maximumWorkers() {
        return executor.getMaximumPoolSize();
    }

    int queueCapacity() {
        return executor.getQueue().size() + executor.getQueue().remainingCapacity();
    }

    long rejectedTasks() {
        return rejectedTasks.get();
    }

    long timedOutTasks() {
        return timedOutTasks.get();
    }

    void recordTimeout() {
        timedOutTasks.incrementAndGet();
    }

    /**
     * Cancels an evaluation and eagerly removes it from the bounded queue when it has
     * not started yet. FutureTask.cancel() alone leaves queued work occupying capacity
     * until a worker dequeues it, which can cause avoidable rejections during bursts.
     */
    boolean cancel(Future<?> task, boolean mayInterruptIfRunning) {
        if (task == null) return false;
        boolean cancelled = task.cancel(mayInterruptIfRunning);
        if (task instanceof Runnable queuedTask) {
            executor.remove(queuedTask);
        }
        return cancelled;
    }

    boolean isShutdown() {
        return executor.isShutdown();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        for (Runnable pending : executor.shutdownNow()) {
            if (pending instanceof Future<?> future) future.cancel(false);
        }
    }
}
