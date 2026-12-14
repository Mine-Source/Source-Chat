package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Architectural guard for known Paper-only imports while platform adapters
 * are being extracted. The allowlist is temporary and deliberately explicit:
 * ChatListener uses Paper's chat event API; Items and PaperSkinProfile use Paper's profile APIs.
 * This test is not proof that the plugin can run on Spigot.
 */
class PlatformBoundaryTest {

    private static final Set<String> KNOWN_PAPER_BOUNDARIES = Set.of(
            "ChatListener.java",
            "Items.java",
            "PaperSkinProfile.java"
    );

    @Test
    void paperApiImportsStayInsideKnownPlatformBoundaries() throws IOException {
        Path sourceRoot = Path.of("src/main/java/dev/minesource/sourcechat");
        assertTrue(Files.isDirectory(sourceRoot), "main Java source directory must exist");

        List<String> violations = new ArrayList<>();
        Set<String> observedPaperBoundaries = new java.util.HashSet<>();
        try (var files = Files.walk(sourceRoot)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                boolean paperImport = source.contains("io.papermc.paper.")
                        || source.contains("com.destroystokyo.paper.");
                if (paperImport) {
                    String fileName = file.getFileName().toString();
                    if (KNOWN_PAPER_BOUNDARIES.contains(fileName)) {
                        observedPaperBoundaries.add(fileName);
                    } else {
                        violations.add(sourceRoot.relativize(file) + " references a Paper-only namespace");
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
}
