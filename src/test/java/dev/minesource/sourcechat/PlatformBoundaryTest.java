package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Keeps Paper-specific APIs at the platform boundary while the Bukkit/Spigot
 * adapter is being extracted. This is an architectural guard, not proof that
 * the current plugin can run on Spigot.
 */
class PlatformBoundaryTest {

    @Test
    void paperApiReferencesStayInsideChatListenerUntilAdapterExtraction() throws IOException {
        Path sourceRoot = Path.of("src/main/java/dev/minesource/sourcechat");
        assertTrue(Files.isDirectory(sourceRoot), "main Java source directory must exist");

        List<String> violations = new ArrayList<>();
        try (var files = Files.walk(sourceRoot)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                if (file.getFileName().toString().equals("ChatListener.java")) continue;
                if (source.contains("io.papermc.paper.")) {
                    violations.add(sourceRoot.relativize(file) + " references io.papermc.paper");
                }
            }
        }

        assertTrue(violations.isEmpty(),
                "Paper API references must remain isolated in ChatListener until the platform adapter is extracted: "
                        + String.join(", ", violations));
    }
}
