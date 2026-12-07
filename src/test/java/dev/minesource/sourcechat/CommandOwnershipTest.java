package dev.minesource.sourcechat;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandOwnershipTest {

    @Test
    void administrativeCommandsRemainExclusiveToSourceAdmin() {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("plugin.yml")) {
            assertNotNull(input, "plugin.yml must be packaged");
            YamlConfiguration descriptor = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(input, StandardCharsets.UTF_8));
            ConfigurationSection commands = descriptor.getConfigurationSection("commands");
            assertNotNull(commands, "plugin.yml must declare commands");

            Set<String> registered = commands.getKeys(false);
            assertFalse(registered.contains("helpop"));
            assertFalse(registered.contains("staffchat"));
            assertFalse(registered.contains("mute"));
            assertFalse(registered.contains("unmute"));
            assertTrue(registered.contains("chatmute"));
            assertTrue(registered.contains("chatunmute"));
        } catch (Exception ex) {
            throw new AssertionError("Could not validate SourceChat command ownership", ex);
        }
    }
}
