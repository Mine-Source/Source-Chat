package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
            for (String peer : java.util.List.of("SourceAdmin", "SourceCore", "SourceEconomy", "SourceWarp", "SourceGames", "SourceCosmetics")) {
                assertFalse(dependencies instanceof Iterable<?> deps && containsIgnoreCase(deps, peer),
                        "SourceChat must not require " + peer);
                assertFalse(softDependencies instanceof Iterable<?> deps && containsIgnoreCase(deps, peer),
                        "SourceChat must not depend optionally on " + peer);
            }

            Object commandSection = ((Map<?, ?>) loaded).get("commands");
            assertTrue(commandSection instanceof Map<?, ?>, "plugin.yml must declare commands");

            Map<?, ?> commands = (Map<?, ?>) commandSection;
            assertFalse(commands.containsKey("helpop"));
            assertFalse(commands.containsKey("staffchat"));
            assertFalse(commands.containsKey("mute"));
            assertFalse(commands.containsKey("unmute"));
            Map<?, ?> mail = (Map<?, ?>) commands.get("mail");
            assertNotNull(mail);
            Object mailAliases = mail.get("aliases");
            assertFalse(mailAliases instanceof Iterable<?> aliases && containsIgnoreCase(aliases, "mailbox"),
                    "The /mailbox command belongs to SourceEconomy");
            assertFalse(commands.containsKey("coins"), "Economy commands belong to SourceEconomy");
            assertFalse(commands.containsKey("pay"), "The /pay command belongs to SourceEconomy");
            assertFalse(commands.containsKey("ping"), "The /ping command belongs to SourceCore");
            assertFalse(commands.containsKey("rules"), "The /rules command belongs to SourceCore");
            assertTrue(commands.containsKey("chatmute"));
            assertTrue(commands.containsKey("chatunmute"));

            for (String language : java.util.List.of("lang/es.yml", "lang/en.yml")) {
                try (InputStream langInput = getClass().getClassLoader().getResourceAsStream(language)) {
                    assertNotNull(langInput, language + " must be packaged");
                    Map<?, ?> messages = (Map<?, ?>) new Yaml().load(langInput);
                    String help = String.valueOf(messages.get("help"));
                    for (String retired : java.util.List.of("/coins", "/pay", "/rules", "/ping")) {
                        assertFalse(help.contains(retired), language + " must not advertise " + retired);
                    }
                    assertFalse(help.contains("sourcechat ... coins"), language + " must not advertise removed admin economy commands");
                }
            }
        } catch (Exception ex) {
            throw new AssertionError("Could not validate SourceChat command ownership and plugin.yml", ex);
        }
    }


    @Test
    void localChatMuteCommandsDispatchToTheCorrectHandlers() {
        assertEquals("mute", ModCommands.dispatchName("chatmute"));
        assertEquals("unmute", ModCommands.dispatchName("chatunmute"));
        assertEquals("mute", ModCommands.dispatchName("CHATMUTE"));
        assertEquals("channelmute", ModCommands.dispatchName("channelmute"));
        assertEquals("", ModCommands.dispatchName(null));
    }

    @Test
    void cosmeticJoinTitleUsesOptionalMetadataWithoutAPluginDependency() {
        assertEquals("jointitle", Cosmo.JOINTITLE);
        assertEquals("jointitle:subtitle", Cosmo.JOINTITLE_SUBTITLE);
        assertEquals("jointitle:audience", Cosmo.JOINTITLE_AUDIENCE);
    }

    private static boolean containsIgnoreCase(Iterable<?> values, String expected) {
        for (Object value : values) if (expected.equalsIgnoreCase(String.valueOf(value))) return true;
        return false;
    }
}
