package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.Set;

import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class FiltersRegexTest {

    @Test
    void externalModerationAcceptsOnlyRulesWithoutPlayerOrWorldContext() {
        Filters.Rule global = new Filters.Rule("offense", "filters/offense.yml", "word",
                Pattern.compile("bad"), Filters.View.RAW, Filters.Act.BLOCK, "", 1.0, "", true,
                java.util.List.of(), Set.of(), "", java.util.List.of(), 0, false);
        Filters.Rule worldScoped = new Filters.Rule("offense", "filters/offense.yml", "word",
                Pattern.compile("bad"), Filters.View.RAW, Filters.Act.BLOCK, "", 1.0, "", true,
                java.util.List.of(), Set.of("world_nether"), "", java.util.List.of(), 0, false);
        Filters.Rule permissionScoped = new Filters.Rule("offense", "filters/offense.yml", "word",
                Pattern.compile("bad"), Filters.View.RAW, Filters.Act.BLOCK, "", 1.0, "", true,
                java.util.List.of(), Set.of(), "sourcechat.bypass.filter.offense", java.util.List.of(), 0, false);

        assertTrue(Filters.externalRuleScopeSupported(global));
        assertFalse(Filters.externalRuleScopeSupported(worldScoped));
        assertFalse(Filters.externalRuleScopeSupported(permissionScoped));
        assertFalse(Filters.externalRuleScopeSupported(null));
    }

    @Test
    void externalPipelineBlocksGlobalBlockAndWarnRulesWithoutPlayerSideEffects() {
        Filters.Rule block = externalRule(Filters.Act.BLOCK, Filters.View.RAW, "bad", "", Set.of(), "");
        Filters.Rule warn = externalRule(Filters.Act.WARN, Filters.View.RAW, "toxic", "", Set.of(), "");

        Filters.Verdict blocked = Filters.evaluateExternalContent("this is bad", 
                java.util.Map.of("offense", java.util.List.of(block)), Set.of("offense"), 10_000, 100);
        Filters.Verdict warned = Filters.evaluateExternalContent("toxic content",
                java.util.Map.of("toxicity", java.util.List.of(warn)), Set.of("toxicity"), 10_000, 100);

        assertNotNull(blocked);
        assertTrue(blocked.blocked());
        assertEquals("this is bad", blocked.text());
        assertTrue(warned.blocked());
        assertEquals("toxic content", warned.text());
        assertEquals("offense", warned.module());
        assertEquals("external-test", warned.rule());
        assertEquals("warn", warned.action());
        assertTrue(warned.alert());
    }

    @Test
    void externalPipelineReplacesEveryMatchAndPreservesUnmatchedText() {
        Filters.Rule replace = externalRule(Filters.Act.REPLACE, Filters.View.RAW, "bad", "[censurado]", Set.of(), "");

        Filters.Verdict verdict = Filters.evaluateExternalContent("bad word, very bad", 
                java.util.Map.of("offense", java.util.List.of(replace)), Set.of("offense"), 10_000, 100);

        assertNotNull(verdict);
        assertFalse(verdict.blocked());
        assertEquals("[censurado] word, very [censurado]", verdict.text());
    }

    @Test
    void externalPipelineMapsFoldedUnicodeReplacementBackToWholeSourceCodePoints() {
        Filters.Rule replace = externalRule(Filters.Act.REPLACE, Filters.View.FOLD, "strasse",
                "[oculto]", Set.of(), "");

        Filters.Verdict verdict = Filters.evaluateExternalContent("😀 Straße! e\\u0301",
                java.util.Map.of("offense", java.util.List.of(replace)), Set.of("offense"), 10_000, 100);

        assertNotNull(verdict);
        assertFalse(verdict.blocked());
        assertEquals("😀 [oculto]! e\\u0301", verdict.text(),
                "Expanded sharp-s and supplementary characters must map to intact original UTF-16 spans");
    }

    @Test
    void externalPipelineFailsClosedForContextScopedRulesAndAdsReplacement() {
        Filters.Rule worldScoped = externalRule(Filters.Act.BLOCK, Filters.View.RAW, "never-matches",
                "", Set.of("world_nether"), "");
        Filters.Rule adsReplacement = externalRule(Filters.Act.REPLACE, Filters.View.ADS, "discord\\.gg",
                "[safe]", Set.of(), "");

        Filters.Verdict scoped = Filters.evaluateExternalContent("ordinary text",
                java.util.Map.of("offense", java.util.List.of(worldScoped)), Set.of("offense"), 10_000, 100);
        Filters.Verdict ads = Filters.evaluateExternalContent("discord.gg/invite",
                java.util.Map.of("advertisement", java.util.List.of(adsReplacement)), Set.of("advertisement"), 10_000, 100);

        assertTrue(scoped.blocked(), "World-dependent rules must fail closed without a world context");
        assertTrue(ads.blocked(), "Advertisement REPLACE rules must remain blocking for external content");
    }

    @Test
    void externalPipelineUsesOnlyModulesExplicitlyEnabledByConfiguration() {
        assertEquals(Set.of("offense", "toxicity"), Filters.externalEnabledModules(
                java.util.Map.of("offense", true, "toxicity", true, "security", false, "client", false)));
        assertTrue(Filters.externalEnabledModules(java.util.Map.of()).isEmpty());
    }

    @Test
    void externalPipelineSkipsDisabledModulesAndReturnsNullOnlyForNullInput() {
        Filters.Rule block = externalRule(Filters.Act.BLOCK, Filters.View.RAW, "bad", "", Set.of(), "");

        Filters.Verdict clean = Filters.evaluateExternalContent("bad",
                java.util.Map.of("offense", java.util.List.of(block)), Set.of(), 10_000, 100);

        assertNotNull(clean);
        assertFalse(clean.blocked());
        assertEquals("bad", clean.text());
        assertNull(Filters.evaluateExternalContent(null, java.util.Map.of(), Set.of(), 10_000, 100));
    }

    @Test
    void externalPipelineFailsClosedWhenSharedRegexBudgetIsExhausted() {
        Filters.Rule block = externalRule(Filters.Act.BLOCK, Filters.View.RAW, "bad", "", Set.of(), "");

        Filters.Verdict verdict = Filters.evaluateExternalContent("bad",
                java.util.Map.of("offense", java.util.List.of(block)), Set.of("offense"), 0, 0);

        assertNotNull(verdict);
        assertTrue(verdict.blocked(), "Regex work over budget must never pass external content");
        assertEquals("bad", verdict.text());
    }


    @Test
    void whitelistNormalizationRemovesDefaultRegexWhitespaceWithoutChangingMatching() {
        Filters.Rule allowed = new Filters.Rule("advertisement", "filters/advertisement.yml", "allow-space",
                Pattern.compile("foo\\s+bar"), Filters.View.RAW, Filters.Act.BLOCK, "", 1.0, "", true,
                java.util.List.of(), Set.of(), "", java.util.List.of("foobar"), 0, false);

        Filters.Verdict verdict = Filters.evaluateExternalContent("foo bar",
                java.util.Map.of("advertisement", java.util.List.of(allowed)),
                Set.of("advertisement"), 10_000, 100);

        assertNotNull(verdict);
        assertFalse(verdict.blocked(), "A whitespace-normalized whitelist match must remain allowed");
        assertEquals("foo bar", verdict.text());
    }

    @Test
    void dryRunRateSnapshotCopiesEveryWindowWithoutSharingMutableQueues() {
        Filters.Rate live = new Filters.Rate();
        live.times.addAll(java.util.List.of(10L, 20L, 30L));
        live.recent.add(new Filters.Sent(20L, "hello"));
        live.sequence.add(new Filters.Sequence(20L, "hello"));
        live.cmds.addAll(java.util.List.of(5L, 15L));

        Filters.Rate dry = Filters.copyRateForDryRun(live);
        assertEquals(java.util.List.copyOf(live.times), java.util.List.copyOf(dry.times));
        assertEquals(java.util.List.copyOf(live.recent), java.util.List.copyOf(dry.recent));
        assertEquals(java.util.List.copyOf(live.sequence), java.util.List.copyOf(dry.sequence));
        assertEquals(java.util.List.copyOf(live.cmds), java.util.List.copyOf(dry.cmds));

        dry.times.clear();
        dry.recent.clear();
        dry.sequence.clear();
        dry.cmds.clear();

        assertEquals(3, live.times.size());
        assertEquals(1, live.recent.size());
        assertEquals(1, live.sequence.size());
        assertEquals(2, live.cmds.size());
    }

    @Test
    void spamNormalizationUnifiesLeetspeakHomoglyphsAndRepeatedSeparators() {
        assertEquals(Filters.normalizeSpamText("hello"),
                Filters.normalizeSpamText("h3ll0"));
        assertEquals(Filters.normalizeSpamText("casino"),
                Filters.normalizeSpamText("cаsіnо")); // Cyrillic lookalikes
        assertEquals(Filters.normalizeSpamText("heyy"),
                Filters.normalizeSpamText("h-e-y-y-y"));
    }

    private static Filters.Rule externalRule(Filters.Act act, Filters.View view, String regex,
                                             String replacement, Set<String> worlds, String exceptPermission) {
        return new Filters.Rule("offense", "filters/offense.yml", "external-test",
                Pattern.compile(regex), view, act, replacement, 1.0, "", true,
                java.util.List.of(), worlds, exceptPermission, java.util.List.of(), 0, false);
    }

    @Test
    void lexiconStatsRequireDedicatedPermissionOrAdmin() {
        assertFalse(Filters.canViewLexiconStats(false, false));
        assertTrue(Filters.canViewLexiconStats(true, false));
        assertTrue(Filters.canViewLexiconStats(false, true));
        assertTrue(Filters.canViewLexiconStats(true, true));
    }

    @Test
    void anvilCachePermissionMaskIncludesEveryContentFilterModule() {
        int withoutToxicity = Filters.anvilPermissionMask(false, false, false, false, false);
        int withToxicity = Filters.anvilPermissionMask(false, false, false, false, true);
        assertEquals(0, withoutToxicity);
        assertEquals(16, withToxicity);
        assertNotEquals(withoutToxicity, withToxicity);
        assertEquals(31, Filters.anvilPermissionMask(true, true, true, true, true));
    }

    @Test
    void filterLogQueueIsBoundedAndRejectsOverflowWithoutBlocking() {
        var queue = new java.util.concurrent.ArrayBlockingQueue<String>(2);
        assertTrue(Filters.offerFilterLogLine(queue, "first"));
        assertTrue(Filters.offerFilterLogLine(queue, "second"));
        assertFalse(Filters.offerFilterLogLine(queue, "third"));
        assertEquals(2, queue.size());
        assertEquals("first", queue.poll());
        assertTrue(Filters.offerFilterLogLine(queue, "third"));
    }

    @Test
    void filterLogDrainBatchIsBoundedAndLeavesRemainingEntriesQueued() {
        var queue = new java.util.concurrent.ArrayBlockingQueue<String>(4);
        queue.addAll(java.util.List.of("one", "two", "three", "four"));

        var first = Filters.pollFilterLogBatch(queue, 2);

        assertEquals(java.util.List.of("one", "two"), first);
        assertEquals(2, queue.size());
        assertEquals(java.util.List.of("three", "four"), Filters.pollFilterLogBatch(queue, 2));
        assertTrue(queue.isEmpty());
    }

    @Test
    void detectsTwoMessageAlternatingSpamCycle() {
        assertTrue(Filters.alternatingSpam(java.util.List.of("alpha", "beta", "alpha"), "beta", 3, 2));
    }

    @Test
    void detectsThreeMessageAlternatingSpamCycle() {
        assertTrue(Filters.alternatingSpam(java.util.List.of("alpha", "beta", "gamma", "alpha", "beta"), "gamma", 3, 2));
    }

    @Test
    void detectsMaximumConfiguredThreeMessageCycleAfterFourCycles() {
        assertTrue(Filters.alternatingSpam(
                java.util.List.of("alpha", "beta", "gamma", "alpha", "beta", "gamma",
                        "alpha", "beta", "gamma", "alpha", "beta"),
                "gamma", 3, 4));
    }

    @Test
    void doesNotFlagNaturalConversationOrSingleRepeatedMessageAsAlternation() {
        assertFalse(Filters.alternatingSpam(java.util.List.of("alpha", "beta", "alpha"), "gamma", 3, 2));
        assertFalse(Filters.alternatingSpam(java.util.List.of("alpha", "alpha", "alpha"), "alpha", 3, 2));
    }

    @Test
    void clampsAlternatingPatternLimitsAndRequiresFullCycles() {
        assertFalse(Filters.alternatingSpam(java.util.List.of("alpha", "beta"), "alpha", 99, 2));
        assertTrue(Filters.alternatingSpam(java.util.List.of("alpha", "beta", "alpha", "beta", "alpha", "beta", "alpha"), "beta", 99, 99));
    }

    @Test
    void regexGuardSharesOneCpuBudgetAcrossSubsequences() {
        int[] budget = {2};
        Filters.Guard guard = new Filters.Guard("abcdef", budget);
        assertEquals('a', guard.charAt(0));
        CharSequence slice = guard.subSequence(1, 4);
        assertEquals('b', slice.charAt(0));
        assertThrows(IllegalStateException.class, () -> slice.charAt(1));
    }

    @Test
    void advertisementWhitelistSupportsSpecificInvitePathsWithoutAllowingWholeDomains() {
        assertTrue(Filters.hostAllowed("discord.com/invite/abc123", Set.of("discord.com/invite/abc123")));
        assertTrue(Filters.hostAllowed("discord.com/invite/abc123.", Set.of("discord.com/invite/abc123")));
        assertTrue(Filters.hostAllowed("discord.com/invite/abc123/extra", Set.of("discord.com/invite/abc123")));
        assertFalse(Filters.hostAllowed("discord.com/invite/abc1234", Set.of("discord.com/invite/abc123")));
        assertFalse(Filters.hostAllowed("discord.gg/other", Set.of("discord.com/invite/abc123")));
        assertTrue(Filters.hostAllowed("m.youtube.com/watch?v=abc", Set.of("youtube.com")));
    }

    @Test
    void advertisementWhitelistHandlesPortsQueriesAndSubdomainsSafely() {
        assertTrue(Filters.hostAllowed("youtube.com:25565", Set.of("youtube.com")));
        assertTrue(Filters.hostAllowed("youtube.com:443", Set.of("youtube.com:443")));
        assertFalse(Filters.hostAllowed("youtube.com:25565", Set.of("youtube.com:443")));
        assertFalse(Filters.hostAllowed("youtube.com:65536", Set.of("youtube.com")));
        assertFalse(Filters.hostAllowed("youtube.com@evil.example", Set.of("youtube.com")));
        assertTrue(Filters.hostAllowed("m.youtube.com?feature=share", Set.of("youtube.com")));
        assertTrue(Filters.hostAllowed("https://youtube.com/watch?v=abc", Set.of("youtube.com")));
        assertTrue(Filters.hostAllowed("discord.com/invite/abc123?ref=server", Set.of("discord.com/invite/abc123")));
        assertFalse(Filters.hostAllowed("youtube.com.evil.example/path", Set.of("youtube.com")));
        assertFalse(Filters.hostAllowed("discord.com/invite/abc1234", Set.of("discord.com/invite/abc123")));
    }

    @Test
    void advertisementNormalizationHandlesDotWordsBracketsSpacesAndInvisibleCharacters() {
        assertEquals("play.example.com", Filters.ads("play punto example punto com"));
        assertEquals("play.example.com", Filters.ads("play (dot) example . com"));
        assertEquals("play.example.com", Filters.ads("play\u200B.example.com"));
        assertEquals("play.example.com", Filters.ads("play\u00AD.example.com"));
        assertEquals("play.example.com", Filters.ads("play\uFE0F.example.com"));
        assertEquals("play.example.com", Filters.ads("play.e\u0301xample.com"));
        assertEquals("play.international", Filters.ads("play punto international"));
    }

    @Test
    void ipv4DetectorRequiresStandaloneAddressTokens() {
        assertTrue(Filters.IPV4_ENDPOINT.matcher("server: 192.168.1.10:25565").find());
        assertFalse(Filters.IPV4_ENDPOINT.matcher("version192.168.1.10").find());
        assertFalse(Filters.IPV4_ENDPOINT.matcher("192.168.1.10beta").find());
        assertFalse(Filters.IPV4_ENDPOINT.matcher("_192.168.1.10_").find());
    }

    @Test
    void validatesIpv4AdvertisementEndpointsWithoutFalsePositives() {
        assertTrue(Filters.validIpv4Endpoint("192.168.1.10"));
        assertTrue(Filters.validIpv4Endpoint("255.255.255.255:65535"));
        assertFalse(Filters.validIpv4Endpoint("999.168.1.10"));
        assertFalse(Filters.validIpv4Endpoint("192.168.1.10:65536"));
        assertFalse(Filters.validIpv4Endpoint("192.168.1.10:0"));
        assertFalse(Filters.validIpv4Endpoint("192.168.1"));
        assertFalse(Filters.validIpv4Endpoint("192.168.1.10:abc"));
    }

    @Test
    void ipv6AdvertisementDetectorValidatesLiteralAddressesAndPorts() {
        assertTrue(Filters.IPV6_ENDPOINT.matcher("server [2001:db8::1]:25565").find());
        assertTrue(Filters.validIpv6Endpoint("[2001:db8::1]:25565"));
        assertTrue(Filters.validIpv6Endpoint("2001:db8:0:0:0:0:0:1"));
        assertFalse(Filters.validIpv6Endpoint("[2001:db8::1]:99999"));
        assertFalse(Filters.validIpv6Endpoint("dead:beef"));
        assertFalse(Filters.validIpv6Endpoint("2001:db8::xyz"));
    }

    @Test
    void adaptiveSpamThresholdsDecreaseGraduallyAndNeverReachZero() {
        assertEquals(6, Filters.adaptiveLimit(6, 0.0, 5.0, 3));
        assertEquals(6, Filters.adaptiveLimit(6, 4.99, 5.0, 3));
        assertEquals(5, Filters.adaptiveLimit(6, 5.0, 5.0, 3));
        assertEquals(4, Filters.adaptiveLimit(6, 10.0, 5.0, 3));
        assertEquals(3, Filters.adaptiveLimit(6, 100.0, 5.0, 3));
        assertEquals(1, Filters.adaptiveLimit(2, 100.0, 5.0, 3));
        assertEquals(6, Filters.adaptiveLimit(6, Double.NaN, 5.0, 3));
    }

    @Test
    void restoresPersistedPointSnapshotsWithSafeClockAndValueValidation() {
        assertEquals(8.0, Filters.restorePointSnapshot(10.0, 1_000L, 121_000L, 1.0), 0.0001);
        assertEquals(10.0, Filters.restorePointSnapshot(10.0, 121_000L, 1_000L, 1.0), 0.0001);
        assertEquals(0.0, Filters.restorePointSnapshot(Double.NaN, 1_000L, 1_000L, 1.0), 0.0001);
        assertEquals(0.0, Filters.restorePointSnapshot(-1.0, 1_000L, 1_000L, 1.0), 0.0001);
    }

    @Test
    void rebuildsPersistedInfractionPointsWithDecayBetweenViolations() {
        assertEquals(8.0, Filters.rebuildPoints(java.util.List.of(1_000L), java.util.List.of(10.0), 121_000L, 1.0), 0.0001);
        assertEquals(10.0, Filters.rebuildPoints(java.util.List.of(1_000L, 61_000L),
                java.util.List.of(10.0, 2.0), 121_000L, 1.0), 0.0001);
        assertEquals(0.0, Filters.rebuildPoints(java.util.List.of(1_000L),
                java.util.List.of(1.0), 121_000L, 1.0), 0.0001);
        assertEquals(0.0, Filters.rebuildPoints(java.util.List.of(1_000L),
                java.util.List.of(Double.NaN), 1_000L, 1.0), 0.0001);
    }

    @Test
    void offenseWordPatternsSupportUnicodeLanguagesWithoutMatchingInsideOtherWords() {
        String russian = Filters.wordRegex("блядь");
        assertNotNull(russian);
        var russianPattern = java.util.regex.Pattern.compile(
                "(?<![\\p{L}\\p{N}])(?:" + russian + ")(?![\\p{L}\\p{N}])",
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
        assertTrue(russianPattern.matcher("БЛЯДЬ").find());
        assertTrue(russianPattern.matcher("б л я д ь").find());

        String spanish = Filters.wordRegex("puta");
        var spanishPattern = java.util.regex.Pattern.compile(
                "(?<![\\p{L}\\p{N}])(?:" + spanish + ")(?:e?s)?(?![\\p{L}\\p{N}])",
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
        assertTrue(spanishPattern.matcher("PUTAAA").find());
        assertFalse(spanishPattern.matcher("disputa").find(), spanishPattern.pattern());

        String phrase = Filters.wordRegex("hijo de puta");
        var phrasePattern = Pattern.compile(
                "(?<![\\p{L}\\p{N}])(?:" + phrase + ")(?:e?s)?(?![\\p{L}\\p{N}])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        assertTrue(phrasePattern.matcher("vete HIJO DE PUTA").find());
        assertTrue(phrasePattern.matcher("hijo-de-puta").find());
        assertFalse(phrasePattern.matcher("hijodeputa").find());
    }

    @Test
    void multilingualWordBoundariesAvoidBlockingBenignWordsContainingProfanityFragments() {
        assertFalse(matchesOffenseWord("puta", "disputa"));
        assertFalse(matchesOffenseWord("asshole", "assistant"));
        assertFalse(matchesOffenseWord("arsch", "Arschitekt"));
        assertFalse(matchesOffenseWord("con", "conseil"));
        assertFalse(matchesOffenseWord("fuck", "firetruck"));
    }

    private static boolean matchesOffenseWord(String word, String input) {
        String regex = Filters.wordRegex(word);
        var pattern = java.util.regex.Pattern.compile(
                "(?<![\\p{L}\\p{N}])(?:" + regex + ")(?:e?s)?(?![\\p{L}\\p{N}])",
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
        return pattern.matcher(Filters.fold(input, true)).find();
    }

    @Test
    void securityFilterRecognizesMiniMessageInteractiveAndDynamicTags() {
        Pattern dangerous = Pattern.compile(Filters.MINIMESSAGE_DANGEROUS_TAGS_REGEX, Pattern.CASE_INSENSITIVE);
        assertTrue(dangerous.matcher("<click:run_command:'/op'>click me</click>").find());
        assertTrue(dangerous.matcher("<hover:show_text:'hello'>text</hover>").find());
        assertTrue(dangerous.matcher("<insertion:'copy this'>text</insertion>").find());
        assertTrue(dangerous.matcher("<font:uniform>text</font>").find());
        assertTrue(dangerous.matcher("<selector:@a>").find());
        assertFalse(dangerous.matcher("<gradient:red:blue>safe formatting</gradient>").find());
        assertFalse(dangerous.matcher("<bold>safe formatting</bold>").find());
    }

    @Test
    void clientCatalogCanBeConfiguredWithoutRegexInjectionOrUnboundedEntries() {
        String regex = Filters.clientAdvertisementRegex(
                java.util.List.of("Meteor", "RusherHack", "invalid client!", "x", "meteor", "Ares"),
                false);
        Pattern configured = Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
        assertTrue(configured.matcher("RusherHack client").find());
        assertTrue(configured.matcher("Ares hacked").find());
        assertFalse(configured.matcher("invalid client! client").find());
        assertFalse(configured.matcher("meteorological client").find());
        String promo = Filters.clientAdvertisementRegex(java.util.List.of("Meteor"), true);
        assertTrue(Pattern.compile(promo, Pattern.CASE_INSENSITIVE).matcher("Meteor free download").find());
        assertTrue(Pattern.compile(promo, Pattern.CASE_INSENSITIVE).matcher("Get free Meteor download").find());
        assertFalse(Pattern.compile(promo, Pattern.CASE_INSENSITIVE).matcher("meteorological app").find());
        assertFalse(Pattern.compile(Filters.clientAdvertisementRegex(java.util.List.of(), false),
                Pattern.CASE_INSENSITIVE).matcher("Meteor client").find());
    }

    @Test
    void hackedClientRulesCatchPromotionalPhrasesWithoutFlaggingNamesAlone() {
        Pattern clientAd = Pattern.compile(Filters.CLIENT_AD_REGEX, Pattern.CASE_INSENSITIVE);
        Pattern clientSpam = Pattern.compile(Filters.CLIENT_SPAM_REGEX, Pattern.CASE_INSENSITIVE);

        assertTrue(clientAd.matcher("Download ThunderHack client").find());
        assertTrue(clientAd.matcher("ThunderHack client").find());
        assertTrue(clientAd.matcher("Rise hacked client").find());
        assertTrue(clientSpam.matcher("Get free Raven download").find());
        assertFalse(clientAd.matcher("The weather is bright today").find());
        assertFalse(clientSpam.matcher("I use a meteorological app").find());
        assertFalse(clientAd.matcher("Rise to the challenge").find());
    }

    @Test
    void explicitThreatRulesLoadAsNonBlockingStaffWarnings() throws Exception {
        try (var input = getClass().getClassLoader().getResourceAsStream("filters/toxicity.yml")) {
            assertNotNull(input);
            var yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8));
            var rules = yaml.getConfigurationSection("rules");
            assertNotNull(rules);
            for (String id : rules.getKeys(false)) {
                var rule = rules.getConfigurationSection(id);
                assertNotNull(rule, id);
                assertDoesNotThrow(() -> Pattern.compile(rule.getString("regex")), id);
                assertEquals("warn", rule.getString("action"), id);
                assertEquals(0.0, rule.getDouble("points"), 0.0001, id);
                assertTrue(rule.getBoolean("alert"), id);
            }
            Pattern spanish = Pattern.compile(rules.getConfigurationSection("explicit-threat-es").getString("regex"), Pattern.CASE_INSENSITIVE);
            Pattern english = Pattern.compile(rules.getConfigurationSection("explicit-threat-en").getString("regex"), Pattern.CASE_INSENSITIVE);
            Pattern selfHarm = Pattern.compile(rules.getConfigurationSection("self-harm-encouragement-en").getString("regex"), Pattern.CASE_INSENSITIVE);
            assertTrue(spanish.matcher("te voy a matar").find());
            assertTrue(spanish.matcher(Filters.fold("te voy a hacer daño", false)).find());
            assertTrue(english.matcher("I'm going to kill you").find());
            assertTrue(selfHarm.matcher("go kill yourself").find());
            assertFalse(english.matcher("I will kill the process").find());
        }
    }

    @Test
    void toxicityRulesCoverThreatsIntimidationAndSelfHarmAcrossSixLanguages() throws Exception {
        try (var input = getClass().getClassLoader().getResourceAsStream("filters/toxicity.yml")) {
            assertNotNull(input);
            var yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8));
            var rules = yaml.getConfigurationSection("rules");
            assertNotNull(rules);
            var samples = java.util.Map.ofEntries(
                    java.util.Map.entry("explicit-threat-es", "te voy a matar"),
                    java.util.Map.entry("explicit-threat-en", "i will kill you"),
                    java.util.Map.entry("explicit-threat-pt", "vou te matar"),
                    java.util.Map.entry("explicit-threat-fr", "je vais te tuer"),
                    java.util.Map.entry("explicit-threat-de", "ich bringe dich um"),
                    java.util.Map.entry("explicit-threat-ru", "я тебя убью"),
                    java.util.Map.entry("intimidation-es", "se donde vives y voy por ti"),
                    java.util.Map.entry("intimidation-en", "i know where you live"),
                    java.util.Map.entry("intimidation-pt", "sei onde voce mora"),
                    java.util.Map.entry("intimidation-fr", "je sais ou tu habites"),
                    java.util.Map.entry("intimidation-de", "ich weiss wo du wohnst"),
                    java.util.Map.entry("intimidation-ru", "я знаю где ты живешь"),
                    java.util.Map.entry("self-harm-encouragement-es", "matate"),
                    java.util.Map.entry("self-harm-encouragement-en", "go kill yourself"),
                    java.util.Map.entry("self-harm-encouragement-pt", "se mata"),
                    java.util.Map.entry("self-harm-encouragement-fr", "suicide toi"),
                    java.util.Map.entry("self-harm-encouragement-de", "bring dich um"),
                    java.util.Map.entry("self-harm-encouragement-ru", "убей себя"));
            for (var sample : samples.entrySet()) {
                var rule = rules.getConfigurationSection(sample.getKey());
                assertNotNull(rule, sample.getKey());
                Pattern pattern = Pattern.compile(rule.getString("regex"), Pattern.CASE_INSENSITIVE);
                String view = rule.getString("view", "raw");
                String normalizedInput = "fold".equalsIgnoreCase(view) ? Filters.fold(sample.getValue(), false) : sample.getValue();
                assertTrue(pattern.matcher(normalizedInput).find(), sample.getKey());
            }
        }
    }

    @Test
    void offenseWhitelistOnlyExemptsAnExactMatchedWord() {
        assertTrue(Filters.wordAllowed("puta", Set.of("puta")));
        assertTrue(Filters.wordAllowed("hijo de puta", Set.of("hijo de puta")));
        assertFalse(Filters.wordAllowed("puta", Set.of("hijo de puta")));
        assertTrue(Filters.wordAllowed("p.u.t.a", Set.of("puta")));
        assertTrue(Filters.wordAllowed("pUUTAAA", Set.of("puta")));
        assertTrue(Filters.wordAllowed("1d10t4", Set.of("idiota")));
        assertFalse(Filters.wordAllowed("asshole", Set.of("ass")));
        assertFalse(Filters.wordAllowed("puta", Set.of("put")));
        assertFalse(Filters.wordAllowed("puta", Set.of("disputa")));
        assertTrue(Filters.wordAllowed("hijo-de-puta", Set.of("hijo de puta")));
        assertFalse(Filters.wordAllowed("hijodeputa", Set.of("hijo de puta")));
        assertFalse(Filters.wordAllowed("puta", Set.of("")));
    }

    @Test
    void truncationNeverSplitsSupplementaryUnicodeCharacters() {
        String value = "a😀b";
        assertEquals("a", Filters.truncateUtf16(value, 2));
        assertEquals("a😀", Filters.truncateUtf16(value, 3));
        assertEquals("", Filters.truncateUtf16(value, 0));
    }

    @Test
    void normalizedReplacementOffsetsMapExpandedUnicodeBackToOriginalText() {
        Filters.NormalizedView ligature = Filters.viewWithOffsets("ﬃ", Filters.View.FOLD);
        assertEquals("ffi", ligature.text());
        assertArrayEquals(new int[]{0, 0, 0}, ligature.sourceStarts());
        assertArrayEquals(new int[]{1, 1, 1}, ligature.sourceEnds());
        var mappedLigature = Filters.sourceSpans(ligature, java.util.List.of(new int[]{0, 3}));
        assertEquals(1, mappedLigature.size());
        assertArrayEquals(new int[]{0, 1}, mappedLigature.get(0));

        Filters.NormalizedView sharpS = Filters.viewWithOffsets("ß", Filters.View.FOLD);
        assertEquals("ss", sharpS.text());
        var mappedSharpS = Filters.sourceSpans(sharpS, java.util.List.of(new int[]{0, 2}));
        assertArrayEquals(new int[]{0, 1}, mappedSharpS.get(0));

        String decomposed = "x" + "a" + Character.toString(0x0301) + "y";
        Filters.NormalizedView combining = Filters.viewWithOffsets(decomposed, Filters.View.FOLD);
        assertEquals("xay", combining.text());
        var mappedCombining = Filters.sourceSpans(combining, java.util.List.of(new int[]{1, 2}));
        assertArrayEquals(new int[]{1, 3}, mappedCombining.get(0));

        Filters.NormalizedView adjacent = Filters.viewWithOffsets("badbad", Filters.View.RAW);
        var adjacentSpans = Filters.sourceSpans(adjacent,
                java.util.List.of(new int[]{0, 3}, new int[]{3, 6}));
        assertEquals(2, adjacentSpans.size());
        assertArrayEquals(new int[]{0, 3}, adjacentSpans.get(0));
        assertArrayEquals(new int[]{3, 6}, adjacentSpans.get(1));
    }

    @Test
    void unicodeNormalizationPreservesSupplementaryCharactersAndExpandsCompatibilityLetters() {
        assertEquals("ffi", Filters.fold("ﬃ", false));
        assertEquals("strasse", Filters.fold("Straße", false));
        assertEquals("a😀b", Filters.fold("A😀B", false));
        assertEquals("ab", Filters.fold("a" + Character.toString(0x200B) + Character.toString(0x0301) + "b", false));
    }

    @Test
    void offenseNormalizationCatchesCommonLeetspeakHomoglyphsAndInvisibleSeparators() {
        assertEquals("idiota", Filters.fold("1d10t4", true));
        assertEquals("bitch", Filters.fold("bιtch", false));
        assertEquals("bad", Filters.fold("bаd", false));

        String word = Filters.wordRegex("fuck");
        var pattern = java.util.regex.Pattern.compile(
                "(?<![\\p{L}\\p{N}])(?:" + word + ")(?![\\p{L}\\p{N}])",
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
        assertTrue(pattern.matcher("f.u.c.k").find());
        assertTrue(pattern.matcher("fuuuck").find());
        assertTrue(pattern.matcher("f\u200Buck").find());
    }

    @Test
    void rejectsNullAndBlankRegexWithoutCrashingConfigurationLoad() {
        AtomicReference<String> warning = new AtomicReference<>();

        assertNull(Filters.Rx.compile(null, true, warning::set));
        assertNotNull(warning.get());
        warning.set(null);
        assertNull(Filters.Rx.compile("   ", true, warning::set));
        assertNotNull(warning.get());
    }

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
    void rejectsOverlappingAlternationUnderRepetition() {
        AtomicReference<String> warning = new AtomicReference<>();

        assertNull(Filters.Rx.compile("(a|aa)+$", true, warning::set));
        assertNotNull(warning.get());
    }

    @Test
    void regexGuardEnforcesSliceBoundsAndSharedBudgetForToString() {
        int[] budget = {3};
        Filters.Guard guard = new Filters.Guard("abcdef", budget);
        CharSequence slice = guard.subSequence(1, 4);
        assertEquals("bcd", slice.toString());
        assertThrows(IndexOutOfBoundsException.class, () -> slice.charAt(3));
        assertThrows(IndexOutOfBoundsException.class, () -> slice.charAt(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> slice.subSequence(0, 4));
        assertThrows(IllegalStateException.class, () -> guard.charAt(0));
    }

    @Test
    void regexGuardRejectsInvalidSubsequenceRanges() {
        Filters.Guard guard = new Filters.Guard("abc", new int[]{10});
        assertThrows(IndexOutOfBoundsException.class, () -> guard.subSequence(-1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> guard.subSequence(2, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> guard.subSequence(0, 4));
    }

    @Test
    void clockRollbackNeverInflatesInfractionPoints() {
        assertEquals(10.0, Filters.decayedPoints(10.0, 2_000L, 1_000L, 1.0), 0.0001);
        assertEquals(8.0, Filters.decayedPoints(10.0, 1_000L, 121_000L, 1.0), 0.0001);
        assertEquals(0.0, Filters.decayedPoints(Double.NaN, 1_000L, 121_000L, 1.0), 0.0001);
        assertEquals(10.0, Filters.decayedPoints(10.0, 1_000L, 121_000L, Double.NaN), 0.0001);
    }

    @Test
    void punishmentThresholdsCanTriggerAgainAfterPointsDecayBelowThem() {
        var thresholds = java.util.List.of(
                new Filters.Threshold(5.0, java.util.List.of("warn")),
                new Filters.Threshold(10.0, java.util.List.of("mute:1m")),
                new Filters.Threshold(15.0, java.util.List.of("kick")));
        assertEquals(2, Filters.thresholdLevel(10.0, thresholds));
        assertEquals(0, Filters.thresholdLevel(0.0, thresholds));
        assertEquals(1, Filters.thresholdLevel(7.0, thresholds));
        assertEquals(2, Filters.thresholdLevel(12.0, thresholds));
        assertEquals(0, Filters.thresholdLevel(Double.NaN, thresholds));
    }

    @Test
    void lexiconEditorAllowsExistingGlobalTermsAtCapacity() {
        assertTrue(Filters.lexiconCapacityAllows(6000, 6000, true));
        assertFalse(Filters.lexiconCapacityAllows(6000, 6000, false));
        assertTrue(Filters.lexiconCapacityAllows(5999, 6000, false));
    }

    @Test
    void canonicalUnicodeKeysFoldSharpSAndGreekFinalSigma() {
        assertEquals(FilterLexicon.canonicalKey("strasse"), FilterLexicon.canonicalKey("straße"));
        assertEquals(FilterLexicon.canonicalKey("puta"), FilterLexicon.canonicalKey("p.u.t.a"));
        assertNotEquals(FilterLexicon.canonicalKey("hijo de puta"), FilterLexicon.canonicalKey("hijodeputa"));
        assertEquals(Filters.fold("οσ οσ", false), Filters.fold("οσ ος", false));
    }

    @Test
    void lexiconStatisticsDistinguishDuplicatesInvalidTermsAndCapacityOverflow() {
        FilterLexicon lexicon = new FilterLexicon(1);
        lexicon.addAll("es", java.util.List.of("palabra", "palabra", "xx", "segundo", "segundo"));

        FilterLexicon.Snapshot snapshot = lexicon.snapshot();
        assertEquals(java.util.List.of("palabra"), snapshot.terms());
        assertEquals(2, snapshot.duplicates());
        assertEquals(1, snapshot.rejected());
        assertEquals(1, snapshot.truncated());
        assertEquals(1, snapshot.acceptedBySource().get("es"));
    }

    @Test
    void offenseDictionaryIsSplitIntoBoundedRegexChunksBeyondFiveHundredEntries() {
        var dictionary = java.util.stream.IntStream.range(0, 1_200)
                .mapToObj(index -> "blockedword" + index)
                .toList();

        var chunks = Filters.offenseRegexChunks(dictionary, 350, 80_000);

        assertTrue(chunks.size() >= 4, "1200 entries must be split across bounded chunks");
        assertEquals(1_200, chunks.stream().mapToInt(java.util.List::size).sum());
        int matchingChunks = 0;
        String targetExpression = Filters.wordRegex("blockedword1199");
        for (var chunk : chunks) {
            assertTrue(chunk.size() <= 350);
            int patternLength = chunk.stream().mapToInt(String::length).sum() + chunk.size() - 1;
            assertTrue(patternLength <= 80_000);
            var pattern = Pattern.compile("(?<![\\\\p{L}\\\\p{N}])(?:" + String.join("|", chunk)
                    + ")(?:e?s)?(?![\\\\p{L}\\\\p{N}])",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            if (chunk.contains(targetExpression)) {
                matchingChunks++;
                assertTrue(pattern.matcher("player says BLOCKEDWORD1199").find());
            }
        }
        assertEquals(1, matchingChunks, "Every valid dictionary entry must belong to exactly one chunk");
    }

    @Test
    void allTenBundledLanguageDictionariesContainUsableEntries() throws Exception {
        int totalEntries = 0;
        for (String language : java.util.List.of("es", "en", "de", "fr", "pt", "ru", "it", "nl", "pl", "tr")) {
            String resource = "filters/languages/" + language + ".yml";
            try (var input = getClass().getClassLoader().getResourceAsStream(resource)) {
                assertNotNull(input, resource);
                var yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                        new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8));
                var words = yaml.getStringList("words");
                assertFalse(words.isEmpty(), resource + " must not be empty");
                for (String word : words) {
                    assertNotNull(Filters.wordRegex(word), resource + " contains an unusable entry: " + word);
                }
                totalEntries += words.size();
            }
        }
        assertTrue(totalEntries > 250, "Bundled dictionaries should provide substantial multilingual coverage");
    }

    @Test
    void commandSpyAlwaysProtectsPrivateAndAuthenticationRootsWithoutApplyingEveryLogExclusion() {
        assertTrue(Filters.isCommandSpyIgnored(Set.of(), "/msg Player private text"));
        assertTrue(Filters.isCommandSpyIgnored(null, "/minecraft:msg Player private text"));
        assertTrue(Filters.isCommandSpyIgnored(Set.of(), "/mail send Player private subject"));
        assertTrue(Filters.isCommandSpyIgnored(Set.of("msg"), "/login secret"));
        assertFalse(Filters.isCommandSpyIgnored(Set.of("msg"), "/home"));
        assertFalse(Filters.isCommandSpyIgnored(Set.of("mail"), "/message Player hello"));
        assertFalse(Filters.isCommandSpyIgnored(Set.of(), "/helpop report text"));
        assertFalse(Filters.isCommandSpyIgnored(Set.of("msg"), ""));
        assertEquals("msg", Filters.commandRoot("/minecraft:msg Player private text"));
    }


    @Test
    void ruleSnapshotDefensivelyCopiesMutableRuleConfiguration() {
        var modules = new java.util.ArrayList<>(java.util.List.of("security"));
        var moduleRules = new java.util.ArrayList<Filters.Rule>();
        var rules = new java.util.HashMap<String, java.util.List<Filters.Rule>>();
        rules.put("security", moduleRules);
        var enabled = new java.util.HashSet<>(java.util.Set.of("security"));
        var bypassed = new java.util.HashSet<String>();
        var exceptions = new java.util.HashSet<String>();

        Filters.RuleSnapshot snapshot = new Filters.RuleSnapshot(
                7L, modules, rules, enabled, "world", bypassed, exceptions, 100_000, 1_000);

        modules.add("offense");
        moduleRules.add(new Filters.Rule("security", "test.yml", "late",
                java.util.regex.Pattern.compile("late"), Filters.View.RAW, Filters.Act.BLOCK,
                "", 1.0, "", false, java.util.List.of(), java.util.Set.of(), "", java.util.List.of(), 0, false));
        rules.put("offense", java.util.List.of());
        enabled.clear();
        bypassed.add("security");
        exceptions.add("sourcechat.bypass");

        assertEquals(java.util.List.of("security"), snapshot.modules());
        assertEquals(java.util.List.of(), snapshot.rules().get("security"));
        assertFalse(snapshot.rules().containsKey("offense"));
        assertEquals(java.util.Set.of("security"), snapshot.enabledModules());
        assertTrue(snapshot.bypassedModules().isEmpty());
        assertTrue(snapshot.exceptPermissions().isEmpty());
        org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class,
                () -> snapshot.modules().add("offense"));
        org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class,
                () -> snapshot.rules().put("offense", java.util.List.of()));
    }


    @Test
    void cleanRuleEvaluationReturnsAnImmutableEmptyEffectsList() {
        Filters.RuleSnapshot snapshot = new Filters.RuleSnapshot(
                8L,
                java.util.List.of("security"),
                java.util.Map.of("security", java.util.List.of()),
                java.util.Set.of("security"),
                "world",
                java.util.Set.of(),
                java.util.Set.of(),
                100_000,
                1_000);

        Filters.RuleEvaluation evaluation = Filters.evaluateRules("ordinary chat", snapshot);

        assertFalse(evaluation.blocked());
        assertEquals("ordinary chat", evaluation.text());
        assertTrue(evaluation.effects().isEmpty());
        org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class,
                () -> evaluation.effects().add(null));
    }


    @Test
    void externalRuleViewCacheIsInvalidatedAfterReplacement() {
        Filters.Rule replace = externalRule(Filters.Act.REPLACE, Filters.View.RAW, "bad", "good", Set.of(), "");
        Filters.Rule block = externalRule(Filters.Act.BLOCK, Filters.View.RAW, "good", "", Set.of(), "");

        Filters.Verdict verdict = Filters.evaluateExternalContent(
                "bad",
                java.util.Map.of("offense", java.util.List.of(replace, block)),
                Set.of("offense"),
                10_000,
                100);

        assertTrue(verdict.blocked());
        assertEquals("good", verdict.text());
        assertEquals("external-test", verdict.rule());
    }


    @Test
    void alternatingSpamScratchUsesNewestWindowAndClearsRetainedReferences() {
        Filters.Rate state = new Filters.Rate();
        for (int i = 0; i < 7; i++) {
            state.sequence.addLast(new Filters.Sequence(i, "older-" + i));
        }
        state.sequence.addLast(new Filters.Sequence(7, "alpha"));
        state.sequence.addLast(new Filters.Sequence(8, "beta"));
        state.sequence.addLast(new Filters.Sequence(9, "alpha"));
        state.sequence.addLast(new Filters.Sequence(10, "beta"));
        state.sequence.addLast(new Filters.Sequence(11, "alpha"));

        assertTrue(Filters.alternatingSpam(state, "beta", 2, 3));
        assertTrue(java.util.Arrays.stream(state.alternatingScratch).allMatch(java.util.Objects::isNull));
    }


    @Test
    void multilingualAdversarialCorpusNormalizesUnicodeConfusablesAndFormatControls() {
        // Spanish diacritics: composed/decomposed forms must have the same moderation view.
        assertEquals(Filters.fold("mañana", true),
                Filters.fold(java.text.Normalizer.normalize("mañana", java.text.Normalizer.Form.NFD), true));

        // Full Unicode case folding and compatibility normalization.
        assertEquals("strasse", Filters.fold("Straße", true));
        assertEquals("casino", Filters.fold("ＣＡＳＩＮＯ", true));

        // Cyrillic and Greek lookalikes mixed into otherwise Latin words.
        assertEquals("casino", Filters.fold("cаsіnо", true));
        assertEquals("moderation", Filters.fold("mοderatιon", true));

        // Zero-width format controls are ignored without leaving a bypass.
        assertEquals(Filters.normalizeSpamText("casino"),
                Filters.normalizeSpamText("ca" + Character.toString(0x200B) + "sino"));

        // Leetspeak and separator variation share the same spam identity.
        assertEquals(Filters.normalizeSpamText("hello"),
                Filters.normalizeSpamText("h3ll0"));
        assertEquals(Filters.normalizeSpamText("heyy"),
                Filters.normalizeSpamText("h-e-y-y-y"));
    }

}
