package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class ModerationPolicyMatrixTest {

    private static Filters.Rule rule(String module, String id, String regex, Filters.View view,
                                     Filters.Act action, String replacement, Set<String> worlds,
                                     String exceptPermission, boolean alert) {
        return new Filters.Rule(module, "filters/" + module + ".yml", id, Pattern.compile(regex),
                view, action, replacement, 0.0, "", alert, List.of(), worlds,
                exceptPermission, List.of(), 0, false);
    }

    private static Filters.RuleSnapshot snapshot(String module, List<Filters.Rule> rules,
                                                  Set<String> bypassed, Set<String> permissions,
                                                  String world, int budgetBase, int budgetPerChar) {
        return new Filters.RuleSnapshot(7L, List.of(module), Map.of(module, rules),
                Set.of(module), world, bypassed, permissions, budgetBase, budgetPerChar);
    }

    @Test
    void leetspeakRulesBlockObfuscatedContentWithoutChangingTheOriginalEvidence() {
        Filters.Rule block = rule("offense", "obfuscated-word", "badword",
                Filters.View.LEET, Filters.Act.BLOCK, "", Set.of(), "", true);

        Filters.RuleEvaluation result = Filters.evaluateRules("b4dw0rd", snapshot(
                "offense", List.of(block), Set.of(), Set.of(), "world", 10_000, 100));

        assertTrue(result.blocked());
        assertEquals("b4dw0rd", result.text());
        assertEquals("obfuscated-word", result.blockedRule().id());
        assertEquals("block", result.effects().getFirst().action());
    }

    @Test
    void foldedReplacementMapsExpandedUnicodeAndEveryOccurrenceToOriginalSpans() {
        Filters.Rule replace = rule("offense", "redact", "strasse",
                Filters.View.FOLD, Filters.Act.REPLACE, "[redacted]", Set.of(), "", false);

        Filters.RuleEvaluation result = Filters.evaluateRules("😀 Straße and STRASSE", snapshot(
                "offense", List.of(replace), Set.of(), Set.of(), "world", 20_000, 100));

        assertFalse(result.blocked());
        assertEquals("😀 [redacted] and [redacted]", result.text());
        assertEquals(1, result.effects().size());
        assertEquals("replace", result.effects().getFirst().action());
    }

    @Test
    void warningRulesPreserveDeliveryAndProduceAnAlertEffect() {
        Filters.Rule warning = rule("toxicity", "threat-warning", "moderationwarning",
                Filters.View.RAW, Filters.Act.WARN, "", Set.of(), "", true);

        Filters.RuleEvaluation result = Filters.evaluateRules("moderationwarning in context", snapshot(
                "toxicity", List.of(warning), Set.of(), Set.of(), "world", 10_000, 100));

        assertFalse(result.blocked());
        assertEquals("moderationwarning in context", result.text());
        assertEquals("warn", result.effects().getFirst().action());
        assertTrue(result.effects().getFirst().rule().alert());
    }

    @Test
    void worldAndPermissionScopedRulesDoNotApplyOutsideTheirScope() {
        Filters.Rule netherOnly = rule("security", "nether-only", "probe",
                Filters.View.RAW, Filters.Act.BLOCK, "", Set.of("world_nether"), "", true);
        Filters.Rule staffExempt = rule("security", "staff-exempt", "probe",
                Filters.View.RAW, Filters.Act.BLOCK, "", Set.of(), "sourcechat.bypass.filter.security", true);

        Filters.RuleEvaluation result = Filters.evaluateRules("probe", snapshot(
                "security", List.of(netherOnly, staffExempt), Set.of(),
                Set.of("sourcechat.bypass.filter.security"), "world", 10_000, 100));

        assertFalse(result.blocked());
        assertTrue(result.effects().isEmpty());
    }

    @Test
    void explicitModuleBypassSkipsOnlyThatModule() {
        Filters.Rule security = rule("security", "security-block", "probe",
                Filters.View.RAW, Filters.Act.BLOCK, "", Set.of(), "", true);
        Filters.Rule offense = rule("offense", "offense-block", "probe",
                Filters.View.RAW, Filters.Act.BLOCK, "", Set.of(), "", true);
        Filters.RuleSnapshot state = new Filters.RuleSnapshot(8L,
                List.of("security", "offense"),
                Map.of("security", List.of(security), "offense", List.of(offense)),
                Set.of("security", "offense"), "world", Set.of("security"), Set.of(),
                10_000, 100);

        Filters.RuleEvaluation result = Filters.evaluateRules("probe", state);

        assertTrue(result.blocked());
        assertEquals("offense-block", result.blockedRule().id());
    }

    @Test
    void exhaustedRegexBudgetFailsClosedAndIdentifiesTheResponsibleRule() {
        Filters.Rule rule = rule("security", "budget-probe", "probe",
                Filters.View.RAW, Filters.Act.BLOCK, "", Set.of(), "", true);

        Filters.RuleEvaluation result = Filters.evaluateRules("probe", snapshot(
                "security", List.of(rule), Set.of(), Set.of(), "world", 0, 0));

        assertTrue(result.blocked());
        assertTrue(result.regexBudgetExceeded());
        assertTrue(result.blockedRule().id().startsWith("regex-budget-"));
    }

    @Test
    void excessiveReplacementMatchesFailClosedInsteadOfPartiallySanitizing() {
        Filters.Rule replace = rule("offense", "many-matches", "a",
                Filters.View.RAW, Filters.Act.REPLACE, "*", Set.of(), "", false);

        Filters.RuleEvaluation result = Filters.evaluateRules("a".repeat(129), snapshot(
                "offense", List.of(replace), Set.of(), Set.of(), "world", 1_000_000, 100));

        assertTrue(result.blocked());
        assertTrue(result.regexBudgetExceeded());
        assertEquals("a".repeat(129), result.text());
    }
}
