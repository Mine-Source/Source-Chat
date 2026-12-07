package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MenuPokaYokeTest {

    @Test
    void acceptsOnlyKnownMenuConditionTypes() {
        assertTrue(MenuFile.validCondition("permission:sourcechat.admin"));
        assertTrue(MenuFile.validCondition("!permission:sourcechat.admin"));
        assertTrue(MenuFile.validCondition("module:games"));
        assertTrue(MenuFile.validCondition("module:cosmetics"));
        assertTrue(MenuFile.validCondition("world:world_nether"));
        assertTrue(MenuFile.validCondition("pref:mentions"));
        assertTrue(MenuFile.validCondition("coins:100"));
        assertTrue(MenuFile.validCondition("wins:10"));
    }

    @Test
    void rejectsUnknownOrMalformedConditionsInsteadOfFailingOpen() {
        assertFalse(MenuFile.validCondition(null));
        assertFalse(MenuFile.validCondition(""));
        assertFalse(MenuFile.validCondition("permission"));
        assertFalse(MenuFile.validCondition(":sourcechat.admin"));
        assertFalse(MenuFile.validCondition("permission:"));
        assertFalse(MenuFile.validCondition("unknown:anything"));
        assertFalse(MenuFile.validCondition("module:typo"));
        assertFalse(MenuFile.validCondition("pref:unknown"));
        assertFalse(MenuFile.validCondition("coins:not-a-number"));
        assertFalse(MenuFile.validCondition("coins:NaN"));
        assertFalse(MenuFile.validCondition("coins:Infinity"));
        assertFalse(MenuFile.validCondition("wins:-1"));
        assertFalse(MenuFile.validCondition("permission:" + "x".repeat(129)));
        assertFalse(MenuFile.validCondition("x".repeat(193)));
    }

    @Test
    void hubDemoLayoutKeepsPrimaryAndSecondaryActionsVisuallyBalanced() throws Exception {
        var config = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                new java.io.InputStreamReader(
                        getClass().getResourceAsStream("/menus/hub.yml"),
                        java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(5, config.getInt("rows"));
        assertEquals(12, config.getInt("items.prefs.slot"));
        assertEquals(14, config.getInt("items.language.slot"));
        assertEquals(16, config.getInt("items.games.slot"));
        assertEquals(24, config.getInt("items.mail.slot"));
        assertEquals(30, config.getInt("items.help.slot"));
        assertEquals(32, config.getInt("items.admin.slot"));
        assertEquals(34, config.getInt("items.close.slot"));
    }
}
