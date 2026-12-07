package dev.minesource.sourcechat;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationSafetyTest {

    @Test
    void securityConfigContainsValidInheritedCommandGroupsAndPrivacyDefaults() throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/filters/security.yml")) {
            assertNotNull(stream, "security.yml must be packaged");
            YamlConfiguration config = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));

            assertFalse(config.getBoolean("content-spy.enabled"),
                    "content SocialSpy must remain opt-in by default");
            assertTrue(config.getInt("regex-budget.base-operations") >= 10_000);

            assertEquals("default", config.getString("command-groups.default.inherits"));
            assertEquals("vip", config.getString("command-groups.staff.inherits"));
            assertEquals("sourcechat.commands.vip", config.getString("command-groups.vip.permission"));
            assertTrue(config.getStringList("command-groups.staff.unblocked-commands").contains("plugins"));
            assertTrue(config.getString("command-groups.vip.sound").matches("[a-z0-9_.:-]+"));
            assertFalse(config.getString("command-groups.vip.title").isBlank());
            assertEquals(1024, config.getInt("max-command-length"));
        }
    }

    @Test
    void allBundledLanguagePacksAreValidAndNonEmpty() throws Exception {
        for (String language : java.util.List.of("es", "en", "fr", "de", "pt", "ru")) {
            try (InputStream stream = getClass().getResourceAsStream("/filters/languages/" + language + ".yml")) {
                assertNotNull(stream, "missing language pack: " + language);
                YamlConfiguration pack = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
                assertFalse(pack.getStringList("words").isEmpty(), "empty language pack: " + language);
            }
        }
    }

    @Test
    void bundledLanguageCorpusHasBroadCoverage() throws Exception {
        int total = 0;
        for (String language : java.util.List.of("es", "en", "fr", "de", "pt", "ru")) {
            try (InputStream stream = getClass().getResourceAsStream("/filters/languages/" + language + ".yml")) {
                assertNotNull(stream);
                YamlConfiguration pack = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
                total += pack.getStringList("words").size();
            }
        }
        assertTrue(total >= 200, "language corpus should retain broad curated coverage");
    }

    @Test
    void everyBundledOffenseWordCompilesAndMatchesItsNormalizedForm() throws Exception {
        for (String language : java.util.List.of("es", "en", "fr", "de", "pt", "ru")) {
            try (InputStream stream = getClass().getResourceAsStream("/filters/languages/" + language + ".yml")) {
                assertNotNull(stream);
                YamlConfiguration pack = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
                for (String word : pack.getStringList("words")) {
                    String regex = Filters.wordRegex(word);
                    assertNotNull(regex, language + " word is not usable: " + word);
                    var pattern = java.util.regex.Pattern.compile(
                            "(?<![\\p{L}\\p{N}])(?:" + regex + ")(?:e?s)?(?![\\p{L}\\p{N}])",
                            java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
                    assertTrue(pattern.matcher(Filters.fold(word, true)).find(),
                            language + " word does not match its normalized form: " + word);
                }
            }
        }
    }

    @Test
    void defaultTldCatalogueIsPackagedAndBroad() throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/filters/default-tlds.yml")) {
            assertNotNull(stream);
            YamlConfiguration config = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));
            assertTrue(config.getStringList("tlds").size() >= 80);
        }
    }

    @Test
    void userConfigDefinesBoundedAntiSpamSeverityWeights() throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/filters/user.yml")) {
            assertNotNull(stream, "user.yml must be packaged");
            YamlConfiguration config = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));

            assertEquals(2.0, config.getDouble("points-by-rule.alternating"), 0.0001);
            assertEquals(2.0, config.getDouble("points-by-rule.command-spam"), 0.0001);
            assertTrue(config.getBoolean("adaptive.enabled"));
            assertEquals(5.0, config.getDouble("adaptive.points-per-step"), 0.0001);
            assertEquals(3, config.getInt("adaptive.max-limit-reduction"));
        }
    }

    @Test
    void demonstrationProfileEnablesEveryLocalModuleAndKeepsDiscordOptIn() throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/config.yml")) {
            assertNotNull(stream);
            YamlConfiguration config = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));
            assertEquals(14, config.getInt("config-version"));
            for (String module : java.util.List.of("namesync", "games", "announcements", "tokens",
                    "mentions", "joinquit", "motd", "filters", "mail", "chatbots")) {
                assertTrue(config.getBoolean("modules." + module), "demo module should be enabled: " + module);
            }
            assertFalse(config.getBoolean("modules.discord"),
                    "Discord must stay opt-in until the owner configures real credentials");
        }
    }

    @Test
    void demonstrationFaqBotsAndAnnouncementGroupsAreActuallyEnabled() throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/chat-bots.yml")) {
            assertNotNull(stream);
            YamlConfiguration bots = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));
            assertTrue(bots.getBoolean("enabled"));
            var triggers = bots.getConfigurationSection("triggers");
            assertNotNull(triggers);
            assertFalse(triggers.getKeys(false).isEmpty());
            for (String id : triggers.getKeys(false)) {
                assertTrue(bots.getBoolean("triggers." + id + ".enabled"), "disabled demo trigger: " + id);
                assertFalse(bots.getStringList("triggers." + id + ".match").isEmpty());
                assertFalse(bots.getStringList("triggers." + id + ".response").isEmpty());
            }
        }
        for (String group : java.util.List.of("server", "features", "events")) {
            try (InputStream stream = getClass().getResourceAsStream("/announcements/" + group + ".yml")) {
                assertNotNull(stream, "missing announcement group: " + group);
                YamlConfiguration config = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
                assertTrue(config.getBoolean("group.enabled"), "demo announcement group disabled: " + group);
                assertEquals(1, config.getInt("group.min-players"));
            }
        }
    }

    @Test
    void adminMenuHasEveryModuleExactlyOnceAndNoOverlappingSlots() throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/menus/admin.yml")) {
            assertNotNull(stream);
            YamlConfiguration menu = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));
            var items = menu.getConfigurationSection("items");
            assertNotNull(items);
            var expected = java.util.List.of("namesync", "games", "announcements", "discord", "tokens",
                    "mentions", "joinquit", "filters", "mail", "motd", "chatbots");
            java.util.Set<Integer> slots = new java.util.HashSet<>();
            for (String module : expected) {
                String key = "module-" + module;
                assertTrue(items.contains(key + ".slot"), "admin menu missing " + key);
            }
            for (String id : items.getKeys(false)) {
                int slot = items.getInt(id + ".slot", -1);
                if (slot >= 0) assertTrue(slots.add(slot), "admin menu slot collision at " + slot + " (" + id + ")");
            }
        }
    }

    @Test
    void allBundledMenuYamlFilesAreValid() throws Exception {
        for (String menu : java.util.List.of("admin", "hub", "prefs", "games", "challenges", "lang", "info")) {
            try (InputStream stream = getClass().getResourceAsStream("/menus/" + menu + ".yml")) {
                assertNotNull(stream, "missing menu: " + menu);
                YamlConfiguration config = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
                assertFalse(config.getString("title", "").isBlank(), "menu title missing: " + menu);
                assertNotNull(config.getConfigurationSection("items"), "menu items missing: " + menu);
                if (menu.equals("hub")) {
                    String source = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                    assertEquals(1, source.lines().filter(line -> line.startsWith("open-sound:")).count(),
                            "hub.yml must not contain duplicate open-sound keys");
                }
            }
        }
    }

}
