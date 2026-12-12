package dev.minesource.sourcechat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * Child-process helper used by ProductionSafeguardsTest. Runtime.halt deliberately bypasses
 * shutdown hooks to approximate an abrupt JVM termination at a persistence boundary.
 */
final class MailSnapshotCrashHarness {
    private MailSnapshotCrashHarness() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("temporary destination phase required");
        Path temporary = Path.of(args[0]);
        Path destination = Path.of(args[1]);
        String haltAt = args[2];
        MailService.writeAtomically(temporary, destination,
                "new-complete-snapshot".getBytes(StandardCharsets.UTF_8), phase -> {
                    if (phase.equals(haltAt)) Runtime.getRuntime().halt(73);
                });
    }
}
