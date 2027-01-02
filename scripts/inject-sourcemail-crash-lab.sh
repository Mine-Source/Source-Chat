#!/usr/bin/env bash
set -Eeuo pipefail

# Applies crash checkpoints to this disposable CI checkout only. Never run against a release workspace.
# The companion controller kills the direct Paper/Purpur child after observing a checkpoint.
python3 - <<'PY'
from pathlib import Path

source = Path('src/main/java/dev/minesource/sourcechat/MailService.java')
content = source.read_text(encoding='utf-8')

replacements = [
    ('            attachmentStates.put(mail.id(), "prepared");\n        }\n        messages.add(mail);\n        try {\n            save();\n        } catch (IllegalStateException ex) {\n            messages.remove(mail);',
     '            attachmentStates.put(mail.id(), "prepared");\n        }\n        messages.add(mail);\n        try {\n            save();\n            CrashLabGate.hit("E1");\n        } catch (IllegalStateException ex) {\n            messages.remove(mail);'),
    ('                savePlayerDataVerified(sender, Map.of(mail.id(), originalItem.getAmount()),\n                        Map.of(originalItem.getType(), originalMaterialTotal));',
     '                savePlayerDataVerified(sender, Map.of(mail.id(), originalItem.getAmount()),\n                        Map.of(originalItem.getType(), originalMaterialTotal));\n                CrashLabGate.hit("E2");'),
    ('                attachmentStates.put(mail.id(), "marked");\n                save();',
     '                attachmentStates.put(mail.id(), "marked");\n                save();\n                CrashLabGate.hit("E3");'),
    ('                savePlayerDataVerified(sender, Map.of(mail.id(), 0),\n                        Map.of(originalItem.getType(), originalMaterialTotal - originalItem.getAmount()));',
     '                savePlayerDataVerified(sender, Map.of(mail.id(), 0),\n                        Map.of(originalItem.getType(), originalMaterialTotal - originalItem.getAmount()));\n                CrashLabGate.hit("E4");'),
    ('                attachmentStates.put(mail.id(), "committed");\n                save();',
     '                attachmentStates.put(mail.id(), "committed");\n                save();\n                CrashLabGate.hit("E5");'),
    ('        try {\n            save();\n        } catch (IllegalStateException ex) {\n            attachmentStates.put(mail.id(), "committed");',
     '        try {\n            save();\n            CrashLabGate.hit("C1");\n        } catch (IllegalStateException ex) {\n            attachmentStates.put(mail.id(), "committed");'),
    ('            savePlayerDataVerified(player, Map.of(mail.id(), item.getAmount()),\n                    Map.of(item.getType(), materialTotalAfter));',
     '            savePlayerDataVerified(player, Map.of(mail.id(), item.getAmount()),\n                    Map.of(item.getType(), materialTotalAfter));\n            CrashLabGate.hit("C2");'),
    ('            attachmentStates.put(mail.id(), "claim-added");\n            save();',
     '            attachmentStates.put(mail.id(), "claim-added");\n            save();\n            CrashLabGate.hit("C3");'),
    ('            attachmentStates.put(mail.id(), "claimed");\n            save();',
     '            attachmentStates.put(mail.id(), "claimed");\n            save();\n            CrashLabGate.hit("C4");'),
    ('            savePlayerDataVerified(player, Map.of(mail.id(), 0),\n                    Map.of(item.getType(), materialTotalAfter));',
     '            savePlayerDataVerified(player, Map.of(mail.id(), 0),\n                    Map.of(item.getType(), materialTotalAfter));\n            CrashLabGate.hit("C5");'),
    ('            attachmentStates.remove(mail.id());\n            save();',
     '            attachmentStates.remove(mail.id());\n            save();\n            CrashLabGate.hit("C6");'),
]
for old, new in replacements:
    count = content.count(old)
    if count != 1:
        raise SystemExit(f'Expected exactly one match for checkpoint patch, found {count}: {old[:90]!r}')
    content = content.replace(old, new, 1)
source.write_text(content, encoding='utf-8')

gate = Path('src/main/java/dev/minesource/sourcechat/CrashLabGate.java')
gate.write_text('''package dev.minesource.sourcechat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.locks.LockSupport;

/** CI-only crash checkpoint. Injected into disposable lab builds; never committed or shipped. */
final class CrashLabGate {
    private CrashLabGate() {}
    static void hit(String checkpoint) {
        // Each matrix job requests one checkpoint. Earlier/later gates must be transparent,
        // otherwise every E2-E5 run would stop at E1 before reaching its intended state.
        String requested = System.getenv("CRASH_LAB_CHECKPOINT");
        if (requested == null || !requested.equals(checkpoint)) return;
        String configured = System.getenv("SOURCECHAT_CRASH_LAB_DIR");
        if (configured == null || configured.isBlank()) return;
        Path directory = Path.of(configured).toAbsolutePath().normalize();
        try {
            Files.createDirectories(directory);
            Files.writeString(directory.resolve(checkpoint + ".ready"),
                    Long.toString(ProcessHandle.current().pid()));
            System.out.println("CRASH_LAB_READY=" + checkpoint + " PID=" + ProcessHandle.current().pid()
                    + " FILE=" + directory.resolve(checkpoint + ".ready"));
            System.out.flush();
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot publish crash-lab checkpoint " + checkpoint, ex);
        }
        // The external supervisor SIGKILLs Paper after observing the ready file.
        while (true) LockSupport.parkNanos(1_000_000_000L);
    }
}
''', encoding='utf-8')
print('Injected 11 isolated crash checkpoints: E1-E5 and C1-C6.')
PY
