package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChatPipelineMetricsTest {

    @Test
    void startsEmptyAndIgnoresInvalidSamples() {
        ChatPipelineMetrics metrics = new ChatPipelineMetrics();

        assertTrue(metrics.snapshot().isEmpty());

        metrics.record(null, 10);
        metrics.record(ChatPipelineMetrics.Stage.HANDLER_TOTAL, -1);

        assertTrue(metrics.snapshot().isEmpty());
    }

    @Test
    void aggregatesBoundedPercentilesAndMaximumPerStage() {
        ChatPipelineMetrics metrics = new ChatPipelineMetrics();
        long[] samples = {1_000_000L, 2_000_000L, 3_000_000L, 4_000_000L, 5_000_000L};

        for (long sample : samples) {
            metrics.record(ChatPipelineMetrics.Stage.HANDLER_TOTAL, sample);
        }
        metrics.record(ChatPipelineMetrics.Stage.MODERATION, 750_000L);

        List<ChatPipelineMetrics.Snapshot> snapshots = metrics.snapshot();
        assertEquals(2, snapshots.size());

        ChatPipelineMetrics.Snapshot handler = snapshots.stream()
                .filter(s -> s.stage() == ChatPipelineMetrics.Stage.HANDLER_TOTAL)
                .findFirst().orElseThrow();

        assertEquals(5, handler.count());
        assertTrue(handler.p50Nanos() >= 3_000_000L);
        assertTrue(handler.p50Nanos() <= 3_500_000L);
        assertTrue(handler.p95Nanos() >= 5_000_000L);
        assertTrue(handler.p99Nanos() >= handler.p95Nanos());
        assertEquals(5_000_000L, handler.maxNanos());

        ChatPipelineMetrics.Snapshot moderation = snapshots.stream()
                .filter(s -> s.stage() == ChatPipelineMetrics.Stage.MODERATION)
                .findFirst().orElseThrow();
        assertEquals(1, moderation.count());
        assertTrue(moderation.maxNanos() >= 750_000L);
    }

    @Test
    void formatsDurationsWithoutLocaleDependentDecimalSeparators() {
        assertEquals("1.50 ms", ChatPipelineMetrics.formatNanos(1_500_000L));
    }
}
