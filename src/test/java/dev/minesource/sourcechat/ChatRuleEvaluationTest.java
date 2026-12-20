package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class ChatRuleEvaluationTest {

    private static Filters.Rule rule(String module, String id, String regex,
                                     Filters.Act action, String replacement,
                                     Set<String> worlds, String exceptPermission) {
        return new Filters.Rule(module, "filters/" + module + ".yml", id,
                Pattern.compile(regex), Filters.View.RAW, action, replacement,
                1.0, "", true, List.of(), worlds, exceptPermission, List.of(), 0, false);
    }

    private static Filters.RuleSnapshot snapshot(List<String> modules,
                                                   Map<String, List<Filters.Rule>> rules,
                                                   Set<String> enabled,
                                                   Set<String> bypassed,
                                                   Set<String> exceptPermissions,
                                                   int budgetBase,
                                                   int budgetPerChar) {
        return new Filters.RuleSnapshot(7L, modules, rules, enabled, "world",
                bypassed, exceptPermissions, budgetBase, budgetPerChar);
    }

    @Test
    void warnsAndReplacementsAreReturnedAsEffectsWithoutBlocking() {
        Filters.Rule warn = rule("offense", "warn-word", "rude",
                Filters.Act.WARN, "", Set.of(), "");
        Filters.Rule replace = rule("offense", "replace-word", "bad",
                Filters.Act.REPLACE, "[censored]", Set.of(), "");
        Filters.RuleSnapshot context = snapshot(
                List.of("offense"),
                Map.of("offense", List.of(warn, replace)),
                Set.of("offense"), Set.of(), Set.of(), 10_000, 100);

        Filters.RuleEvaluation result = Filters.evaluateRules("rude and bad behavior", context);

        assertFalse(result.blocked());
        assertEquals("rude and [censored] behavior", result.text());
        assertEquals(context.revision(), result.revision());
        assertEquals(List.of("warn", "replace"),
                result.effects().stream().map(Filters.RuleEffect::action).toList());
        assertEquals(List.of("warn-word", "replace-word"),
                result.effects().stream().map(effect -> effect.rule().id()).toList());
    }

    @Test
    void blockStopsLaterRulesButPreservesEarlierEffects() {
        Filters.Rule warn = rule("offense", "warn-first", "rude",
                Filters.Act.WARN, "", Set.of(), "");
        Filters.Rule block = rule("toxicity", "block-second", "threat",
                Filters.Act.BLOCK, "", Set.of(), "");
        Filters.Rule never = rule("client", "never-reached", "client",
                Filters.Act.BLOCK, "", Set.of(), "");
        Filters.RuleSnapshot context = snapshot(
                List.of("offense", "toxicity", "client"),
                Map.of("offense", List.of(warn), "toxicity", List.of(block), "client", List.of(never)),
                Set.of("offense", "toxicity", "client"), Set.of(), Set.of(), 10_000, 100);

        Filters.RuleEvaluation result = Filters.evaluateRules("rude threat client", context);

        assertTrue(result.blocked());
        assertEquals("block-second", result.blockedRule().id());
        assertEquals(List.of("warn-first", "block-second"),
                result.effects().stream().map(effect -> effect.rule().id()).toList());
    }

    @Test
    void worldPermissionAndModuleBypassesAreAppliedFromTheSnapshot() {
        Filters.Rule worldRule = rule("offense", "wrong-world", "bad",
                Filters.Act.BLOCK, "", Set.of("world_nether"), "");
        Filters.Rule permissionRule = rule("offense", "permission-exempt", "bad",
                Filters.Act.BLOCK, "", Set.of(), "sourcechat.bypass.filter.offense");
        Filters.Rule bypassedModuleRule = rule("toxicity", "bypassed-module", "bad",
                Filters.Act.BLOCK, "", Set.of(), "");
        Filters.RuleSnapshot context = snapshot(
                List.of("offense", "toxicity"),
                Map.of("offense", List.of(worldRule, permissionRule),
                        "toxicity", List.of(bypassedModuleRule)),
                Set.of("offense", "toxicity"),
                Set.of("toxicity"),
                Set.of("sourcechat.bypass.filter.offense"),
                10_000, 100);

        Filters.RuleEvaluation result = Filters.evaluateRules("bad", context);

        assertFalse(result.blocked());
        assertTrue(result.effects().isEmpty());
    }

    @Test
    void snapshotDefensivelyCopiesCollectionsAndRuleLists() {
        Filters.Rule first = rule("offense", "first", "bad",
                Filters.Act.BLOCK, "", Set.of(), "");
        Filters.Rule second = rule("offense", "second", "evil",
                Filters.Act.BLOCK, "", Set.of(), "");
        List<Filters.Rule> ruleList = new ArrayList<>(List.of(first));
        Map<String, List<Filters.Rule>> rules = new HashMap<>();
        rules.put("offense", ruleList);
        Set<String> enabled = new HashSet<>(Set.of("offense"));
        List<String> modules = new ArrayList<>(List.of("offense"));

        Filters.RuleSnapshot context = snapshot(modules, rules, enabled, Set.of(), Set.of(), 10_000, 100);
        ruleList.add(second);
        enabled.clear();
        modules.clear();
        rules.clear();

        assertEquals(List.of("offense"), context.modules());
        assertEquals(Set.of("offense"), context.enabledModules());
        assertEquals(List.of(first), context.rules().get("offense"));
        assertThrows(UnsupportedOperationException.class,
                () -> context.rules().get("offense").add(second));
    }

    @Test
    void rulePreparationDefensivelyCopiesModuleListAndCarriesItsSnapshot() {
        List<String> modules = new ArrayList<>(List.of("security", "offense"));
        Filters.RuleSnapshot snapshot = snapshot(
                modules, Map.of(), Set.of("security", "offense"),
                Set.of(), Set.of(), 10_000, 100);

        Filters.RulePreparation preparation = new Filters.RulePreparation(
                true, modules, snapshot, null, false, false);
        modules.clear();

        assertTrue(preparation.evaluateRules());
        assertEquals(List.of("security", "offense"), preparation.modules());
        assertEquals(snapshot, preparation.snapshot());
        assertNull(preparation.immediateVerdict());
        assertThrows(UnsupportedOperationException.class,
                () -> preparation.modules().add("user"));
    }

    @Test
    void compiledRuleDefensivelyCopiesAllCollectionInputs() {
        List<String> commands = new ArrayList<>(List.of("say %player%"));
        Set<String> worlds = new HashSet<>(Set.of("world"));
        List<String> whitelist = new ArrayList<>(List.of("good.example"));

        Filters.Rule compiled = new Filters.Rule("offense", "filters/offense.yml", "immutable",
                Pattern.compile("bad"), Filters.View.RAW, Filters.Act.BLOCK, "", 1.0,
                "", true, commands, worlds, "", whitelist, 0, false);

        commands.add("op %player%");
        worlds.add("world_nether");
        whitelist.add("trusted.example");

        assertEquals(List.of("say %player%"), compiled.commands());
        assertEquals(Set.of("world"), compiled.worlds());
        assertEquals(List.of("good.example"), compiled.allow());
        assertThrows(UnsupportedOperationException.class, () -> compiled.commands().add("stop"));
        assertThrows(UnsupportedOperationException.class, () -> compiled.worlds().add("world_the_end"));
        assertThrows(UnsupportedOperationException.class, () -> compiled.allow().add("other.example"));

        Filters.Rule synthetic = new Filters.Rule("user", "filters/user.yml", "length",
                null, Filters.View.RAW, Filters.Act.BLOCK, "", 1.0, "", false,
                List.of(), Set.of(), "", List.of(), 0, false);
        assertNull(synthetic.pattern(), "Synthetic moderation records do not compile a regex.");
    }

    @Test
    void snapshotRevisionCanBeCheckedBeforeCommittingAWorkerResult() {
        Filters.RuleSnapshot context = snapshot(
                List.of("offense"), Map.of(), Set.of("offense"),
                Set.of(), Set.of(), 10_000, 100);

        assertEquals(7L, context.revision());
        assertTrue(Filters.ruleSnapshotRevisionMatches(7L, context));
        assertFalse(Filters.ruleSnapshotRevisionMatches(8L, context));
        assertFalse(Filters.ruleSnapshotRevisionMatches(7L, null));

        Filters.RuleEvaluation current = Filters.evaluateRules("clean", context);
        Filters.RuleEvaluation stale = new Filters.RuleEvaluation(6L, "clean",
                false, null, false, List.of());
        assertTrue(Filters.ruleEvaluationMatchesSnapshot(context, current));
        assertFalse(Filters.ruleEvaluationMatchesSnapshot(context, stale));
        assertFalse(Filters.ruleEvaluationMatchesSnapshot(null, current));
        assertFalse(Filters.ruleEvaluationMatchesSnapshot(context, null));
    }

    @Test
    void exhaustedRegexBudgetFailsClosedAndReturnsTheSyntheticRule() {
        Filters.Rule block = rule("offense", "bounded-rule", "bad",
                Filters.Act.BLOCK, "", Set.of(), "");
        Filters.RuleSnapshot context = snapshot(
                List.of("offense"), Map.of("offense", List.of(block)),
                Set.of("offense"), Set.of(), Set.of(), 0, 0);

        Filters.RuleEvaluation result = Filters.evaluateRules("bad", context);

        assertTrue(result.blocked());
        assertTrue(result.regexBudgetExceeded());
        assertEquals("regex-budget-bounded-rule", result.blockedRule().id());
        assertEquals("block", result.effects().getFirst().action());
    }
}
