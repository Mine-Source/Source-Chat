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

    private static final Set<String> SPIGOT_RUNTIME_CLASSES = Set.of(
            "PlatformRuntime.java",
            "SpigotChatListener.java",
            "SpigotMessageService.java",
            "SpigotPlatform.java",
            "SpigotGui.java",
            "SpigotMenuListener.java",
            "SpigotMenuCommand.java",
            "SpigotItems.java",
            "SpigotSkinProfile.java",
            "SpigotFx.java",
            "Logs.java"
    );

    @Test
    void paperApiImportsStayInsideKnownPlatformBoundaries() throws IOException {
        assertTrue(Files.isDirectory(SOURCE_ROOT), "main Java source directory must exist");

        List<String> violations = new ArrayList<>();
        Set<String> observedPaperBoundaries = new java.util.HashSet<>();
        try (var files = Files.walk(SOURCE_ROOT)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                boolean paperImport = source.contains("import io.papermc.paper.")
                        || source.contains("import com.destroystokyo.paper.");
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
    void spigotRuntimeAdaptersContainNoPaperOrAdventureLinkage() throws IOException {
        for (String fileName : SPIGOT_RUNTIME_CLASSES) {
            Path sourceFile = SOURCE_ROOT.resolve(fileName);
            assertTrue(Files.isRegularFile(sourceFile), "Missing native Spigot adapter: " + fileName);
            String source = Files.readString(sourceFile);
            assertFalse(source.contains("import io.papermc.paper."),
                    fileName + " must not link Paper namespaces");
            assertFalse(source.contains("import com.destroystokyo.paper."),
                    fileName + " must not link legacy Paper namespaces");
            assertFalse(source.contains("import net.kyori.adventure."),
                    fileName + " must not link Adventure namespaces");
            assertFalse(source.contains("import me.clip.placeholderapi."),
                    fileName + " must not link optional PlaceholderAPI classes");
        }
    }

    @Test
    void logCommandFilteringStaysPlatformNeutralAndHandlesNamespacedCommands() {
        assertTrue(Logs.isExcludedCommand(Set.of(), "/minecraft:msg Player private text"));
        assertTrue(Logs.isExcludedCommand(Set.of(), "/essentials:login secret"));
        assertTrue(Logs.isExcludedCommand(Set.of("customstaff"), "/customstaff private"));
        assertFalse(Logs.isExcludedCommand(Set.of("customstaff"), "/minecraft:help"));
        assertFalse(Logs.isExcludedCommand(Set.of(), null));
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
    void backendSelectionRunsBeforeEitherPlatformBootstrap() throws IOException {
        String entrypoint = Files.readString(SOURCE_ROOT.resolve("SourceChat.java"));
        int selector = entrypoint.indexOf("if (!PlatformRuntime.supportsPaperRuntime(");
        int spigotSelection = entrypoint.indexOf("enableSpigotRuntime();", selector);
        int paperRenderer = entrypoint.indexOf("new PaperMessages(this)");
        int paperService = entrypoint.indexOf("new PaperMessageService(this)");

        assertTrue(selector >= 0, "The runtime must select a backend using both Paper capabilities");
        assertTrue(spigotSelection > selector, "A runtime without the Paper event API must select native Spigot");
        assertTrue(paperRenderer > spigotSelection, "The Spigot branch must return before Paper renderer construction");
        assertTrue(paperService > paperRenderer, "The Paper message service must remain in the Paper bootstrap");
        assertTrue(entrypoint.contains("private void enableSpigotRuntime()"),
                "The native Spigot bootstrap must remain an explicit independent path");
    }

    @Test
    void nativeSpigotBootstrapDoesNotConstructPaperOnlyConsumers() throws IOException {
        String entrypoint = Files.readString(SOURCE_ROOT.resolve("SourceChat.java"));
        int start = entrypoint.indexOf("private void enableSpigotRuntime()");
        int end = entrypoint.indexOf("private boolean registerSpigotChatListener()", start);
        assertTrue(start >= 0 && end > start, "The native Spigot bootstrap must be present");
        String bootstrap = entrypoint.substring(start, end);

        assertTrue(bootstrap.contains("new SpigotMessageService(this)"),
                "Spigot must use the Bukkit/Bungee message backend");
        assertTrue(bootstrap.contains("new SpigotPlatform(this)"),
                "Spigot must expose its Bukkit-only UI/effects facade");
        assertTrue(bootstrap.contains("registerSpigotChatListener()"),
                "Spigot must register its native AsyncPlayerChatEvent adapter");
        assertFalse(bootstrap.contains("new PaperMessages(this)"));
        assertFalse(bootstrap.contains("new PaperMessageService(this)"));
        assertFalse(bootstrap.contains("new Filters(this)"));
        assertFalse(bootstrap.contains("new Extras(this)"));
        assertFalse(bootstrap.contains("new Discord(this)"));
        assertFalse(bootstrap.contains("new PaperChatListener(this)"));
    }


    @Test
    void serverAndOptionalPluginApisUseProvidedScopes() throws IOException {
        String pom = Files.readString(Path.of("pom.xml"));
        assertDependencyScope(pom, "paper-api", "provided");
        assertDependencyScope(pom, "placeholderapi", "provided");
        assertDependencyScope(pom, "junit-jupiter", "test");

        String descriptor = Files.readString(Path.of("src/main/resources/plugin.yml"));
        assertTrue(descriptor.contains("softdepend: [PlaceholderAPI, Vault]"),
                "PlaceholderAPI and Vault must remain optional integrations");
        assertFalse(descriptor.contains("\ndepend:"),
                "SourceChat must not require an optional integration to load");
    }

    @Test
    void placeholderApiLinkageIsConfinedToItsOptionalBridge() throws IOException {
        List<String> violations = new ArrayList<>();
        try (var files = Files.walk(SOURCE_ROOT)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                if (source.contains("import me.clip.placeholderapi.")
                        && !Set.of("SourceExpansion.java", "PapiHook.java").contains(file.getFileName().toString())) {
                    violations.add(SOURCE_ROOT.relativize(file).toString());
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "PlaceholderAPI classes must remain isolated in the optional PAPI bridges: " + violations);

        String entrypoint = Files.readString(SOURCE_ROOT.resolve("SourceChat.java"));
        int start = entrypoint.indexOf("private void enableSpigotRuntime()");
        int end = entrypoint.indexOf("private boolean registerSpigotChatListener()", start);
        assertTrue(start >= 0 && end > start, "The native Spigot bootstrap must be present");
        String bootstrap = entrypoint.substring(start, end);
        assertFalse(bootstrap.contains("new SourceExpansion(this)"),
                "Spigot must not instantiate the optional PlaceholderAPI bridge");
    }

    private static void assertDependencyScope(String pom, String artifactId, String expectedScope) {
        int artifact = pom.indexOf("<artifactId>" + artifactId + "</artifactId>");
        assertTrue(artifact >= 0, "Missing Maven dependency: " + artifactId);
        int dependencyEnd = pom.indexOf("</dependency>", artifact);
        int scope = pom.indexOf("<scope>" + expectedScope + "</scope>", artifact);
        assertTrue(scope >= 0 && dependencyEnd > scope,
                artifactId + " must use Maven scope " + expectedScope);
    }

}
