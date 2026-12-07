package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class RulePriorityTest {

    @Test
    void higherPriorityRulesRunFirstAndEqualPrioritiesKeepDeclarationOrder() {
        Filters.Rule first = rule("first", 0);
        Filters.Rule high = rule("high", 100);
        Filters.Rule second = rule("second", 0);
        Filters.Rule low = rule("low", -10);

        List<Filters.Rule> ordered = Filters.orderRules(List.of(first, high, second, low));

        assertEquals(List.of("high", "first", "second", "low"),
                ordered.stream().map(Filters.Rule::id).toList());
    }

    @Test
    void ruleOrderingDoesNotMutateInputAndReturnsImmutableSnapshot() {
        List<Filters.Rule> source = new java.util.ArrayList<>(List.of(rule("low", -1), rule("high", 1)));
        List<Filters.Rule> ordered = Filters.orderRules(source);

        assertEquals("low", source.get(0).id());
        assertEquals("high", ordered.get(0).id());
        assertThrows(UnsupportedOperationException.class, () -> ordered.add(rule("extra", 0)));
    }

    private static Filters.Rule rule(String id, int priority) {
        return new Filters.Rule("user", "filters/user.yml", id, Pattern.compile("x"),
                Filters.View.RAW, Filters.Act.BLOCK, "", 1.0, "", false,
                List.of(), Set.of(), "", List.of(), priority, false);
    }
}
