package dev.minesource.sourcechat;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class SettingsBoundaryTest {

    @Test
    void defaultConfigurationDoesNotDeclareAdministrativeChatChannels() {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("config.yml")) {
            assertNotNull(input, "Default config.yml must be packaged");
            YamlConfiguration config = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(input, StandardCharsets.UTF_8));
            ConfigurationSection channels = config.getConfigurationSection("channels.list");
            assertNotNull(channels, "Default chat channels must be configured");
            assertFalse(channels.contains("admin"));
            assertFalse(channels.contains("staff"));
        } catch (java.io.IOException ex) {
            throw new AssertionError("Could not read default config.yml", ex);
        }
    }
    @Test
    void adminAndStaffRemainValidCustomChannelIds() {
        for (String id : java.util.List.of("admin", "ADMIN", "Admin", "staff", "STAFF", "Staff",
                "global", "trade", "help", "staff-help", "administrator")) {
            org.junit.jupiter.api.Assertions.assertTrue(Settings.isValidChannelId(id),
                    "valid custom channel id must remain accepted: " + id);
        }
        assertFalse(Settings.isValidChannelId("staff chat"));
    }

    @Test
    void channelShortcutsAreBoundedAndCannotContainWhitespaceOrCommands() {
        for (String shortcut : java.util.List.of("", "!", "?", "$", "trade:")) {
            org.junit.jupiter.api.Assertions.assertTrue(Settings.isValidChannelShortcut(shortcut));
        }
        for (String shortcut : java.util.List.of("two words", "/help", "bad\nkey", "123456789")) {
            assertFalse(Settings.isValidChannelShortcut(shortcut));
        }
    }

    @Test
    void invalidChannelAccessSettingsFailClosed() {
        org.junit.jupiter.api.Assertions.assertNotEquals("", Settings.safeChannelPermission(null));
        org.junit.jupiter.api.Assertions.assertNotEquals("", Settings.safeChannelPermission("p".repeat(129)));
        org.junit.jupiter.api.Assertions.assertEquals("", Settings.safeChannelPermission(""));
        org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(),
                Settings.safeChannelWorlds(java.util.List.of()));
        org.junit.jupiter.api.Assertions.assertFalse(Settings.safeChannelWorlds(
                java.util.List.of(" ".repeat(1), "w".repeat(129))).isEmpty());
    }

    @Test
    void channelAndFormatNumericSettingsHaveExplicitBounds() {
        org.junit.jupiter.api.Assertions.assertEquals(0, Settings.boundedChannelRadius(-20));
        org.junit.jupiter.api.Assertions.assertEquals(100_000, Settings.boundedChannelRadius(100_001));
        org.junit.jupiter.api.Assertions.assertEquals(0, Settings.boundedChannelCooldown(-1));
        org.junit.jupiter.api.Assertions.assertEquals(86_400, Settings.boundedChannelCooldown(100_000));
        org.junit.jupiter.api.Assertions.assertEquals(-10_000, Settings.boundedFormatPriority(-20_000));
        org.junit.jupiter.api.Assertions.assertEquals(10_000, Settings.boundedFormatPriority(20_000));
    }


}
