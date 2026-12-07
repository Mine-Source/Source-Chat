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
}
