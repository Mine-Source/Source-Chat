package dev.minesource.sourcechat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Child JVM used to terminate profile snapshot writes at durable replacement boundaries. */
final class ProfileSnapshotCrashHarness {
    private ProfileSnapshotCrashHarness() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("temporary, destination and phase required");
        Path temporary = Path.of(args[0]);
        Path destination = Path.of(args[1]);
        String haltAt = args[2];
        byte[] payload = "new-complete-profile-snapshot".getBytes(StandardCharsets.UTF_8);
        ProfileStore.writeTemporarySnapshot(temporary, payload,
                phase -> { if (phase.equals(haltAt)) Runtime.getRuntime().halt(74); });
        ProfileStore.replaceSnapshotAtomically(temporary, destination,
                phase -> { if (phase.equals(haltAt)) Runtime.getRuntime().halt(74); });
    }
}
