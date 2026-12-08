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
    void legacyAdminAndStaffChannelsAreAlwaysRejectedRegardlessOfCase() {
        for (String id : java.util.List.of("admin", "ADMIN", "Admin", "staff", "STAFF", "Staff")) {
            org.junit.jupiter.api.Assertions.assertTrue(Settings.isTransferredAdminChannel(id),
                    "legacy channel must be ignored: " + id);
        }
        for (String id : java.util.List.of("global", "trade", "help", "staff-help", "administrator")) {
            org.junit.jupiter.api.Assertions.assertFalse(Settings.isTransferredAdminChannel(id),
                    "unrelated channel must remain available: " + id);
        }
    }


}
