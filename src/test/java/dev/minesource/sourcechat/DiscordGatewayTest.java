package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import org.bukkit.configuration.file.YamlConfiguration;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscordGatewayTest {

    private static final long TEN_SECONDS = TimeUnit.SECONDS.toNanos(10);

    @Test
    void consoleDeliveryIsOptInEvenForPublicRoutesWithoutPermission() {
        YamlConfiguration route = new YamlConfiguration();
        assertFalse(DiscordGateway.consoleEnabled(route));
        route.set("console", true);
        assertTrue(DiscordGateway.consoleEnabled(route));
        route.set("console", false);
        assertFalse(DiscordGateway.consoleEnabled(route));
        assertFalse(DiscordGateway.consoleEnabled(null));
    }

    @Test
    void inboundDeliveryRequiresExplicitTrustValidContentAndHumanAuthor() {
        assertFalse(DiscordGateway.shouldDeliverInbound(false, true, true, true));
        assertFalse(DiscordGateway.shouldDeliverInbound(true, false, true, true));
        assertFalse(DiscordGateway.shouldDeliverInbound(true, true, false, true));
        assertFalse(DiscordGateway.shouldDeliverInbound(true, true, true, false));
        assertTrue(DiscordGateway.shouldDeliverInbound(true, true, true, true));
    }

    @Test
    void inboundQueueGateRejectsUntrustedEmptyOrBotMessages() {
        assertTrue(DiscordGateway.shouldQueueInbound(true, true, true));
        assertFalse(DiscordGateway.shouldQueueInbound(false, true, true));
        assertFalse(DiscordGateway.shouldQueueInbound(true, false, true));
        assertFalse(DiscordGateway.shouldQueueInbound(true, true, false));
    }

    @Test
    void inboundModerationIsRequiredWhenFiltersAreAvailable() {
        assertTrue(DiscordGateway.shouldAcceptInbound(true, false, true, true, true));
        assertFalse(DiscordGateway.shouldAcceptInbound(false, true, true, true, true));
        assertFalse(DiscordGateway.shouldAcceptInbound(true, false, false, true, true));
        assertFalse(DiscordGateway.shouldAcceptInbound(true, false, true, false, true));
    }

    @Test
    void inboundRelayNeedsExplicitUnmoderatedOptInOnlyWhenFiltersAreUnavailable() {
        assertFalse(DiscordGateway.shouldAcceptInbound(true, false, true, true, false));
        assertTrue(DiscordGateway.shouldAcceptInbound(true, true, true, true, false));
        assertFalse(DiscordGateway.shouldAcceptInbound(false, true, true, true, false));
    }

    @Test
    void inboundDeliveryFailsClosedForLegacyRoutesWithoutTrustFlag() {
        assertFalse(DiscordGateway.shouldDeliverInbound(false, false, true, true));
    }

    @Test
    void inboundDeliveryFailsClosedUnlessUnmoderatedRelayIsExplicitlyEnabled() {
        assertFalse(DiscordGateway.shouldDeliverInbound(true, false, true, true));
        assertTrue(DiscordGateway.shouldDeliverInbound(true, true, true, true));
    }

    @Test
    void inboundLimiterAllowsFiveMessagesAndRejectsTheSixthWithinWindow() {
        DiscordGateway.SlidingWindowLimiter limiter = new DiscordGateway.SlidingWindowLimiter(5, TEN_SECONDS);

        for (int i = 0; i < 5; i++) {
            assertTrue(limiter.allow(TimeUnit.SECONDS.toNanos(i)));
        }
        assertFalse(limiter.allow(TimeUnit.SECONDS.toNanos(5)));
    }

    @Test
    void inboundLimiterExpiresEventsAtTheExactWindowBoundary() {
        DiscordGateway.SlidingWindowLimiter limiter = new DiscordGateway.SlidingWindowLimiter(2, TEN_SECONDS);

        assertTrue(limiter.allow(0L));
        assertTrue(limiter.allow(TimeUnit.SECONDS.toNanos(1)));
        assertFalse(limiter.allow(TimeUnit.SECONDS.toNanos(9)));
        assertTrue(limiter.allow(TEN_SECONDS));
        assertFalse(limiter.allow(TimeUnit.SECONDS.toNanos(10) + 1L));
        assertTrue(limiter.allow(TimeUnit.SECONDS.toNanos(11)));
    }

    @Test
    void inboundLimiterIsThreadSafeUnderConcurrentMessages() throws Exception {
        DiscordGateway.SlidingWindowLimiter limiter = new DiscordGateway.SlidingWindowLimiter(5, TEN_SECONDS);
        int workers = 24;
        ExecutorService executor = Executors.newFixedThreadPool(workers);
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(workers);
        AtomicInteger accepted = new AtomicInteger();

        try {
            for (int i = 0; i < workers; i++) {
                executor.execute(() -> {
                    ready.countDown();
                    try {
                        if (start.await(5, TimeUnit.SECONDS) && limiter.allow(TimeUnit.SECONDS.toNanos(3))) {
                            accepted.incrementAndGet();
                        }
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                });
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            assertTrue(done.await(5, TimeUnit.SECONDS));
            assertEquals(5, accepted.get());
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void inboundSanitizerRemovesMentionsControlsAndDiscordMassMentions() {
        String cleaned = DiscordGateway.clean("  Hello <@123456789012345678> @everyone @here <#123456789012345678> world  ", 200);
        assertEquals("Hello world", cleaned);
        assertEquals("Alpha Beta", DiscordGateway.clean("Alpha\u202EBeta\u0000", 200));
    }

    @Test
    void inboundSanitizerNeverSplitsSupplementaryUnicodeCharacters() {
        assertEquals("a😀", DiscordGateway.clean("a😀bc", 2));
        assertEquals("😀", DiscordGateway.clean("😀x", 1));
    }

    @Test
    void inboundSanitizerBoundsOutputAndHandlesEmptyInputs() {
        assertEquals("abcd", DiscordGateway.clean("abcdefgh", 4));
        assertEquals("", DiscordGateway.clean(null, 20));
        assertEquals("", DiscordGateway.clean("anything", 0));
        assertEquals("", DiscordGateway.clean("   ", 20));
    }

    @Test
    void gatewayFrameAccumulatorReassemblesFragmentedPayloads() {
        DiscordGateway.FrameAccumulator frames = new DiscordGateway.FrameAccumulator(32);

        assertEquals(null, frames.append("{\"op\":", false));
        assertEquals(null, frames.append("0,\"t\":", false));
        assertEquals("{\"op\":0,\"t\":\"READY\"}", frames.append("\"READY\"}", true));
        assertEquals("{\"op\":11}", frames.append("{\"op\":11}", true));
    }

    @Test
    void gatewayFrameAccumulatorDiscardsOversizedFragmentedFrameAndRecovers() {
        DiscordGateway.FrameAccumulator frames = new DiscordGateway.FrameAccumulator(8);

        assertEquals(null, frames.append("123456", false));
        assertEquals(null, frames.append("789", false));
        assertEquals(null, frames.append("discarded-tail", true));
        assertEquals("ok", frames.append("ok", true));
    }

    @Test
    void gatewayFrameAccumulatorAcceptsExactLimitAndRejectsOneCharacterOver() {
        DiscordGateway.FrameAccumulator frames = new DiscordGateway.FrameAccumulator(4);

        assertEquals("1234", frames.append("1234", true));
        assertEquals(null, frames.append("12345", true));
        assertEquals("next", frames.append("next", true));
    }

    @Test
    void gatewayFrameAccumulatorResetDropsPartialOrDiscardedFrames() {
        DiscordGateway.FrameAccumulator frames = new DiscordGateway.FrameAccumulator(4);

        assertEquals(null, frames.append("partial", false));
        frames.reset();
        assertEquals("new", frames.append("new", true));

        assertEquals(null, frames.append("12345", false));
        frames.reset();
        assertEquals("ok", frames.append("ok", true));
    }

    @Test
    void separateGatewayInstancesKeepIndependentRateLimits() {
        DiscordGateway.SlidingWindowLimiter first = new DiscordGateway.SlidingWindowLimiter(1, TEN_SECONDS);
        DiscordGateway.SlidingWindowLimiter second = new DiscordGateway.SlidingWindowLimiter(1, TEN_SECONDS);

        assertTrue(first.allow(0L));
        assertFalse(first.allow(1L));
        assertTrue(second.allow(1L));
    }
}
