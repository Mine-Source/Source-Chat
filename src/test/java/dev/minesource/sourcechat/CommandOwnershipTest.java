package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandOwnershipTest {

    @Test
    void transferredCommandsAreNotRegisteredAndDescriptorHasNoSourceAdminDependency() {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("plugin.yml")) {
            assertNotNull(input, "plugin.yml must be packaged");
            Object loaded = new Yaml().load(input);
            assertTrue(loaded instanceof Map<?, ?>, "plugin.yml must be valid YAML");
            Map<?, ?> descriptor = (Map<?, ?>) loaded;
            Object dependencies = descriptor.get("depend");
            Object softDependencies = descriptor.get("softdepend");
            assertFalse(dependencies instanceof Iterable<?> deps && containsIgnoreCase(deps, "SourceAdmin"),
                    "SourceChat must not have a hard SourceAdmin dependency");
            assertFalse(softDependencies instanceof Iterable<?> deps && containsIgnoreCase(deps, "SourceAdmin"),
                    "SourceChat must not have a soft SourceAdmin dependency");

            Object commandSection = ((Map<?, ?>) loaded).get("commands");
            assertTrue(commandSection instanceof Map<?, ?>, "plugin.yml must declare commands");

            Map<?, ?> commands = (Map<?, ?>) commandSection;
            assertFalse(commands.containsKey("helpop"));
            assertFalse(commands.containsKey("staffchat"));
            assertFalse(commands.containsKey("mute"));
            assertFalse(commands.containsKey("unmute"));
            assertTrue(commands.containsKey("chatmute"));
            assertTrue(commands.containsKey("chatunmute"));
        } catch (Exception ex) {
            throw new AssertionError("Could not validate SourceChat command ownership and plugin.yml", ex);
        }
    }

    private static boolean containsIgnoreCase(Iterable<?> values, String expected) {
        for (Object value : values) if (expected.equalsIgnoreCase(String.valueOf(value))) return true;
        return false;
    }
}
