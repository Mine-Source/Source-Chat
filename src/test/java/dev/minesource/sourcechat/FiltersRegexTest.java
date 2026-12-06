package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class FiltersRegexTest {

    @Test
    void acceptsValidRegexAndMatchesExpectedText() {
        AtomicReference<String> warning = new AtomicReference<>();
        Pattern pattern = Filters.Rx.compile("(?i)\\bdiscord\\b", true, warning::set);

        assertNotNull(pattern);
        assertNull(warning.get());
        assertTrue(pattern.matcher("Join our Discord server").find());
        assertFalse(pattern.matcher("disconnected").find());
    }

    @Test
    void rejectsInvalidRegexWithoutCrashingStartup() {
        AtomicReference<String> warning = new AtomicReference<>();

        assertNull(Filters.Rx.compile("(", true, warning::set));
        assertNotNull(warning.get());
    }

    @Test
    void rejectsOverlongRegex() {
        AtomicReference<String> warning = new AtomicReference<>();

        assertNull(Filters.Rx.compile("a".repeat(301), true, warning::set));
        assertNotNull(warning.get());
    }

    @Test
    void rejectsNestedQuantifiersKnownToCauseCatastrophicBacktracking() {
        AtomicReference<String> warning = new AtomicReference<>();

        assertNull(Filters.Rx.compile("(a+)+$", true, warning::set));
        assertNotNull(warning.get());
    }

    @Test
    void runtimeBudgetAbortsPathologicalExpressions() {
        Pattern pathological = Pattern.compile("(a|aa)+$");
        String hostileInput = "a".repeat(10_000) + "!";

        assertThrows(IllegalStateException.class,
                () -> pathological.matcher(new Filters.Guard(hostileInput)).find());
    }
}
