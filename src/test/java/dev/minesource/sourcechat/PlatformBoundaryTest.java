package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Architectural guard for known Paper-only imports while platform adapters
 * are being extracted. The allowlist is temporary and deliberately explicit:
 * PaperChatListener uses Paper's chat event API; Items and PaperSkinProfile use Paper's profile APIs.
 * These checks are not proof that the plugin can run on Spigot.
 */
class PlatformBoundaryTest {

    private static final Path SOURCE_ROOT = Path.of("src/main/java/dev/minesource/sourcechat");

    private static final Set<String> KNOWN_PAPER_BOUNDARIES = Set.of(
            "PaperChatListener.java",
            "Items.java",
            "PaperSkinProfile.java"
    );

    @Test
    void paperApiImportsStayInsideKnownPlatformBoundaries() throws IOException {
        assertTrue(Files.isDirectory(SOURCE_ROOT), "main Java source directory must exist");

        List<String> violations = new ArrayList<>();
        Set<String> observedPaperBoundaries = new java.util.HashSet<>();
        try (var files = Files.walk(SOURCE_ROOT)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                boolean paperImport = source.contains("io.papermc.paper.")
                        || source.contains("com.destroystokyo.paper.");
                if (paperImport) {
                    String fileName = file.getFileName().toString();
                    if (KNOWN_PAPER_BOUNDARIES.contains(fileName)) {
                        observedPaperBoundaries.add(fileName);
                    } else {
                        violations.add(SOURCE_ROOT.relativize(file) + " references a Paper-only namespace");
                    }
                }
            }
        }

        assertTrue(violations.isEmpty(),
                "Paper-only imports must remain in the explicit platform boundary allowlist: "
                        + String.join(", ", violations));
        assertTrue(observedPaperBoundaries.equals(KNOWN_PAPER_BOUNDARIES),
                "Remove stale entries and keep every temporary Paper boundary explicit; expected "
                        + KNOWN_PAPER_BOUNDARIES + " but observed " + observedPaperBoundaries);
    }

    @Test
    void customPlaceholderConfigurationDoesNotExposeAdventureTypes() {
        var components = Settings.Custom.class.getRecordComponents();
        assertTrue(components != null, "Custom placeholder configuration must remain a record");
        for (var component : components) {
            assertTrue(component.getType() == String.class,
                    "Custom placeholder field must be platform-neutral: " + component.getName());
        }
    }

    @Test
    void settingsDoesNotExposeAdventureTypesInItsRuntimeContract() {
        for (var field : Settings.class.getDeclaredFields()) {
            assertFalse(field.getType().getName().startsWith("net.kyori.adventure."),
                    "Settings field must remain platform-neutral: " + field.getName());
        }
        for (var method : Settings.class.getDeclaredMethods()) {
            assertFalse(method.getReturnType().getName().startsWith("net.kyori.adventure."),
                    "Settings return type must remain platform-neutral: " + method.getName());
            for (var parameter : method.getParameterTypes()) {
                assertFalse(parameter.getName().startsWith("net.kyori.adventure."),
                        "Settings parameter must remain platform-neutral: " + method.getName());
            }
        }
    }

    @Test
    void optionalPaperSkinBridgeIsLoadedThroughItsPublicReflectiveContract() throws IOException {
        String pics = Files.readString(SOURCE_ROOT.resolve("Pics.java"));
        String bridge = Files.readString(SOURCE_ROOT.resolve("PaperSkinProfile.java"));

        assertFalse(pics.contains("io.papermc.paper."),
                "Pics must not import or directly reference Paper namespaces");
        assertFalse(pics.contains("com.destroystokyo.paper."),
                "Pics must not import or directly reference legacy Paper profile namespaces");
        assertTrue(pics.contains("Class.forName(\"dev.minesource.sourcechat.PaperSkinProfile\")"),
                "Pics must load the optional Paper skin bridge by name");
        assertTrue(pics.contains("getMethod(\"skinUrl\", Player.class)"),
                "Pics must resolve the bridge through its public Player-based entrypoint");
        assertTrue(bridge.contains("public static String skinUrl(Player player)"),
                "Paper skin bridge must keep a public reflective entrypoint with a shared Bukkit type");
        assertTrue(bridge.contains("ProfileProperty"),
                "Paper profile-property access must remain isolated in the Paper bridge");
    }
    @Test
    void paperChatAdapterIsLoadedReflectivelyInsteadOfFromThePluginEntrypoint() throws IOException {
        String entrypoint = Files.readString(SOURCE_ROOT.resolve("SourceChat.java"));
        assertTrue(entrypoint.contains("Class.forName(") && entrypoint.contains("PaperChatListener"),
                "The Paper event adapter must be loaded only at runtime through its isolated boundary");
        assertFalse(entrypoint.contains("new PaperChatListener(this)"),
                "The plugin entrypoint must not statically instantiate the Paper-only listener");
        assertTrue(Files.exists(SOURCE_ROOT.resolve("PaperChatListener.java")),
                "The isolated Paper adapter source must exist");
    }

    @Test
    void runtimeGuardRunsBeforeBootstrapSideEffectsAndPaperRendererConstruction() throws IOException {
        String entrypoint = Files.readString(SOURCE_ROOT.resolve("SourceChat.java"));
        int guard = entrypoint.indexOf("if (!PlatformRuntime.hasAdventure(");
        int disable = entrypoint.indexOf("disablePlugin(this)", guard);
        int saveConfig = entrypoint.indexOf("saveDefaultConfig()");
        int settings = entrypoint.indexOf("new Settings(this)");
        int renderer = entrypoint.indexOf("new PaperMessages(this)");
        int messageService = entrypoint.indexOf("new PaperMessageService(this)");
        int services = entrypoint.indexOf("getServicesManager().register");

        assertTrue(guard >= 0, "The runtime capability guard must exist in onEnable");
        assertTrue(disable > guard, "Unsupported runtimes must be disabled by the guard");
        assertTrue(saveConfig > guard, "The guard must run before creating or migrating plugin files");
        assertTrue(settings > guard, "The guard must run before initializing shared settings");
        assertTrue(renderer > guard, "The guard must run before constructing the Paper-only renderer");
        assertTrue(messageService > renderer, "The neutral service must be wired only after the platform guard and Paper renderer bootstrap");
        assertTrue(services > guard, "The guard must run before registering public services");
    }

}
