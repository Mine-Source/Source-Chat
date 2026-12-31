package dev.minesource.sourcechat;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * Low-overhead, content-free timing metrics for the Paper chat hot path.
 *
 * Values are kept in bounded logarithmic histograms. No message text, player identity,
 * world name, channel name, or permission data is retained.
 */
final class ChatPipelineMetrics {

    private static final int SUB_BUCKETS = 8;
    private static final int BUCKETS = 64 * SUB_BUCKETS;

    enum Stage {
        SCHEDULER_QUEUE("scheduler-queue"),
        ASYNC_WAIT("async-wait"),
        HANDLER_TOTAL("handler-total"),
        PREPARE_CONTEXT("prepare-context"),
        FILTER_COMMIT("filter-commit"),
        RULE_SNAPSHOT("rule-snapshot"),
        RULE_EVALUATION("rule-evaluation"),
        RULE_EFFECTS("rule-effects"),
        USER_SPAM("user-spam"),
        RULE_QUEUE_WAIT("rule-queue-wait"),
        AUTOMATION("automation"),
        FORMAT_SETUP("format-setup"),
        RENDER("render"),
        AUDIENCE("audience"),
        DELIVERY("delivery");

        private final String key;

        Stage(String key) {
            this.key = key;
        }

        String key() {
            return key;
        }
    }

    record Snapshot(Stage stage, long count, long p50Nanos, long p95Nanos,
                    long p99Nanos, long maxNanos) {
    }

    private static final class Counter {
        private final AtomicLong count = new AtomicLong();
        private final AtomicLong max = new AtomicLong();
        private final AtomicLongArray histogram = new AtomicLongArray(BUCKETS);

        void record(long elapsedNanos) {
            long value = Math.max(1L, elapsedNanos);
            histogram.incrementAndGet(bucket(value));
            updateMax(value);
            count.incrementAndGet();
        }

        Snapshot snapshot(Stage stage) {
            long samples = count.get();
            if (samples == 0) return null;
            return new Snapshot(stage, samples,
                    percentile(histogram, samples, 0.50),
                    percentile(histogram, samples, 0.95),
                    percentile(histogram, samples, 0.99),
                    max.get());
        }

        private void updateMax(long value) {
            long current = max.get();
            while (value > current && !max.compareAndSet(current, value)) {
                current = max.get();
            }
        }
    }

    private final EnumMap<Stage, Counter> counters = new EnumMap<>(Stage.class);

    ChatPipelineMetrics() {
        for (Stage stage : Stage.values()) counters.put(stage, new Counter());
    }

    void record(Stage stage, long elapsedNanos) {
        if (stage == null || elapsedNanos < 0) return;
        Counter counter = counters.get(stage);
        if (counter != null) counter.record(elapsedNanos);
    }

    List<Snapshot> snapshot() {
        List<Snapshot> result = new ArrayList<>(Stage.values().length);
        for (Stage stage : Stage.values()) {
            Snapshot snapshot = counters.get(stage).snapshot(stage);
            if (snapshot != null) result.add(snapshot);
        }
        return List.copyOf(result);
    }

    static String formatNanos(long nanos) {
        return String.format(Locale.ROOT, "%.2f ms", nanos / 1_000_000.0);
    }

    private static int bucket(long value) {
        int exponent = 63 - Long.numberOfLeadingZeros(value);
        long base = 1L << exponent;
        long step = Math.max(1L, base >>> 3);
        int subBucket = (int) Math.min(SUB_BUCKETS - 1L, (value - base) / step);
        return Math.min(BUCKETS - 1, exponent * SUB_BUCKETS + subBucket);
    }

    private static long percentile(AtomicLongArray histogram, long samples, double quantile) {
        long target = Math.max(1L, (long) Math.ceil(samples * quantile));
        long seen = 0;
        for (int index = 0; index < histogram.length(); index++) {
            seen += histogram.get(index);
            if (seen >= target) return bucketUpperBound(index);
        }
        return Long.MAX_VALUE;
    }

    private static long bucketUpperBound(int index) {
        int exponent = index / SUB_BUCKETS;
        int subBucket = index % SUB_BUCKETS;
        long base = 1L << exponent;
        long step = Math.max(1L, base >>> 3);
        if (exponent == 62 && subBucket == SUB_BUCKETS - 1) return Long.MAX_VALUE;
        return base + step * (subBucket + 1L);
    }
}
