package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ChatMessageEngineTest {

    @Test
    void shortcutSelectionPreservesConfiguredOrderAndRepeatedPrefixEscape() {
        ChatMessageEngine engine = new ChatMessageEngine();
        var shortcuts = List.of(
                java.util.Map.entry("staff", "!"),
                java.util.Map.entry("global", "!!"));

        var selected = engine.selectShortcut("!hello", shortcuts,
                entry -> entry.getKey(), entry -> entry.getValue(),
                entry -> entry.getKey().equals("staff"));
        assertEquals("staff", selected.channelId());
        assertEquals("hello", selected.message());

        var escaped = engine.selectShortcut("!!hello", shortcuts.subList(0, 1),
                java.util.Map.Entry::getKey, java.util.Map.Entry::getValue, ignored -> true);
        assertNull(escaped.channelId());
        assertEquals("!!hello", escaped.message());

        var unavailable = engine.selectShortcut("!hello", shortcuts,
                java.util.Map.Entry::getKey, java.util.Map.Entry::getValue, ignored -> false);
        assertNull(unavailable.channelId());
        assertEquals("!hello", unavailable.message());
    }

    @Test
    void globalCooldownAndDuplicateChecksDoNotMutateAcceptedState() {
        ChatMessageEngine engine = new ChatMessageEngine();
        UUID player = UUID.randomUUID();

        assertEquals(ChatMessageEngine.Rejection.NONE,
                engine.checkRate(player, 1_000L, 5_000L, "hello", true).rejection());
        engine.recordAccepted(player, 1_000L, "hello");

        var cooldown = engine.checkRate(player, 2_000L, 5_000L, "different", true);
        assertEquals(ChatMessageEngine.Rejection.COOLDOWN, cooldown.rejection());
        assertEquals(4_000L, cooldown.remainingMillis());

        var duplicate = engine.checkRate(player, 6_000L, 5_000L, "HELLO", true);
        assertEquals(ChatMessageEngine.Rejection.DUPLICATE, duplicate.rejection());

        assertEquals(ChatMessageEngine.Rejection.NONE,
                engine.checkRate(player, 6_000L, 5_000L, "HELLO", false).rejection());
    }

    @Test
    void channelCooldownIsIsolatedPerPlayerAndChannel() {
        ChatMessageEngine engine = new ChatMessageEngine();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        assertEquals(0L, engine.reserveChannel(first, "global", 1_000L, 3_000L));
        assertEquals(2_000L, engine.reserveChannel(first, "global", 2_000L, 3_000L));
        assertEquals(0L, engine.reserveChannel(first, "staff", 2_000L, 3_000L));
        assertEquals(0L, engine.reserveChannel(second, "global", 2_000L, 3_000L));
        assertEquals(0L, engine.reserveChannel(first, "global", 4_000L, 3_000L));
    }

    @Test
    void acceptedStateCanBeForgottenOnQuit() {
        ChatMessageEngine engine = new ChatMessageEngine();
        UUID player = UUID.randomUUID();
        engine.recordAccepted(player, 1_000L, "hello");
        engine.reserveChannel(player, "global", 1_000L, 5_000L);

        engine.forget(player);

        assertEquals(ChatMessageEngine.Rejection.NONE,
                engine.checkRate(player, 1_001L, 5_000L, "hello", true).rejection());
        assertEquals(0L, engine.reserveChannel(player, "global", 1_001L, 5_000L));
    }

    @Test
    void grammarAndCapsPoliciesRemainPureAndUnicodeAware() {
        assertEquals("¡Hola mundo.", ChatMessageEngine.grammar("¡hola mundo",
                true, true, 5));
        assertEquals("/say hello.", ChatMessageEngine.grammar("/say hello",
                true, true, 1));
        assertEquals("Hello WORLD", ChatMessageEngine.grammar("Hello WORLD",
                false, false, 5));
        assertEquals("Hola mundo", ChatMessageEngine.fixCaps("HOLA MUNDO", 5, 70));
        assertEquals("東京", ChatMessageEngine.fixCaps("東京", 3, 50));
    }

    @Test
    void mentionResolutionSupportsExactUniquePartialEveryoneAndPunctuation() {
        ChatMessageEngine engine = new ChatMessageEngine();
        var candidates = java.util.Map.of(
                "alexander", "Alex",
                "steve", "Steve",
                "stella", "Stella");

        var exact = engine.resolveMention("Steve.", candidates, false, java.util.Set.of(), false);
        assertEquals("Steve", exact.target());
        assertEquals(".", exact.trailing());

        var partial = engine.resolveMention("alex", candidates, false, java.util.Set.of(), true);
        assertEquals("Alex", partial.target());
        assertEquals("alex", partial.matchedName());

        var ambiguous = engine.resolveMention("ste", candidates, false, java.util.Set.of(), true);
        assertFalse(ambiguous.matched());

        var everyone = engine.resolveMention("all-", candidates, true,
                java.util.Set.of("all"), false);
        assertTrue(everyone.everyone());
        assertEquals("all", everyone.matchedName());
        assertEquals("-", everyone.trailing());
    }

    @Test
    void discordPolicyDoesNotLeakRestrictedChannelsByDefault() {
        assertFalse(ChatMessageEngine.shouldForwardToDiscord(true, true, false));
        assertTrue(ChatMessageEngine.shouldForwardToDiscord(true, true, true));
        assertTrue(ChatMessageEngine.shouldForwardToDiscord(true, false, false));
        assertFalse(ChatMessageEngine.shouldForwardToDiscord(false, false, true));
    }
}
