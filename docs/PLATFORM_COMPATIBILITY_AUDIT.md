# SourceChat platform compatibility audit

Status: **Spigot runtime compatibility is not fixed.** This branch is an active migration; no release-ready Spigot support is claimed.

## Latest reproduced result

At branch HEAD `0b10e73f450bba43cb60c187b36d7b6536e1814f`, workflow run [49284155944](https://github.com/Mine-Source/Source-Chat/actions/runs/49284155944) reproduced the same Spigot smoke failure. The earlier run [49282325965](https://github.com/Mine-Source/Source-Chat/actions/runs/49282325965) first exposed it. The latest result is:

- Maven build and tests: success (183 tests).
- Paper 1.21.11 smoke: success.
- Purpur 1.21.11 smoke: success.
- Spigot 1.21.11 BuildTools: success.
- Spigot server preparation: success.
- Spigot plugin enable/command smoke: **failure**.

The latest uploaded `sourcechat-spigot-smoke` artifact (run 49284155944) contains this server log:

```text
[SourceChat] Enabling SourceChat v4.1.1
java.lang.NoClassDefFoundError: net/kyori/adventure/text/ComponentLike
    at dev.minesource.sourcechat.SourceChat.onEnable(SourceChat.java:77)
Caused by: java.lang.ClassNotFoundException: net.kyori.adventure.text.ComponentLike
    at org.bukkit.plugin.java.PluginClassLoader.loadClass0(...)
```

Line 77 is the direct initialization of `new PaperMessages(this)`. The failure is therefore a runtime class-loading problem in the shared enable path, not a BuildTools/download issue.

## Root cause and risk

The Maven project compiles against `io.papermc.paper:paper-api` with `provided` scope. Paper supplies Adventure at runtime; Spigot does not supply the same runtime API surface.

The latest migration removed Adventure types from the `Settings` runtime contract and routed many message consumers through `PaperMessages`. This is useful boundary progress, but it is not a platform-neutral messaging implementation: `SourceChat` still stores and returns the concrete `PaperMessages` type, constructs it directly during enable, and its methods expose Adventure types.

Bundling Adventure alone is not accepted as the compatibility fix. The source inspection also confirms direct Paper-only dependencies outside the message renderer: `Gui` accepts Adventure `Component` and calls the component inventory-title overload; `Items` uses Paper profile classes and component item metadata; `Fx` uses Adventure boss bars/titles/action bars; `PaperChatListener` uses Paper chat events; and `SourceChatAPI` publicly exposes Adventure `Component`. Resolving the first missing class could simply expose a subsequent `NoSuchMethodError` or another linkage failure.

## Required implementation sequence

1. Keep Adventure-bearing implementation classes out of shared class signatures and eager initialization. Use a genuinely neutral shared contract; load Paper implementation only behind a reflective platform boundary.
2. Inventory all consumers of message rendering and migrate their shared contracts/call sites deliberately. Do not replace types with `Object` or suppress linkage errors.
3. Implement a Spigot-compatible message backend with legacy text and Bukkit sender APIs; retain rich Adventure rendering in the Paper/Purpur backend.
4. Isolate Paper-only chat events, profile APIs, item metadata, boss bars/titles, and other unsupported extensions. Define explicit safe fallbacks for Spigot.
5. Preserve the public `SourceChatAPI` compatibility contract; any public API change needs deliberate versioning rather than an incidental refactor.
6. Add architecture tests that reject forbidden Paper/Adventure signatures in shared classes, plus runtime smoke tests for enable, command response, reload, chat, and shutdown on all three platforms.
7. Re-run Maven tests and all three platform smoke jobs. A passing compile or resolving one class error is not acceptance.

## Acceptance criteria

- SourceChat enables without class-loading/linkage errors on Paper, Spigot, and Purpur 1.21.11 / Java 21.
- `sourcechat info` and `sourcechat reload` complete on all three platforms.
- Shared messaging works on Spigot using supported Bukkit APIs; Paper/Purpur retain rich chat behavior.
- Optional Paper features fail soft and do not prevent shared plugin startup on Spigot.
- Existing Paper/Purpur behavior and SourceMail storage/inventory safeguards remain covered.
- The three-platform compatibility workflow is green.

## Scope

This audit branch is based on the Spigot platform-boundary investigation. It does not modify or merge SourceMail/moderation branches and does not claim that Spigot support is fixed.


## Latest workflow state

For HEAD `0b10e73f450bba43cb60c187b36d7b6536e1814f`, Build & Release run `49284155873` completed successfully, Platform compatibility run `49284155944` completed with failure specifically in the Spigot runtime smoke, and Preproduction integration lab run `49284155908` was pending at the time of this audit. The latest Spigot log again fails at `SourceChat.java:77` while constructing `PaperMessages`; this is not a new failure mode and no Java compatibility fix has landed in this branch.

## Latest validation — HEAD f5a4619551c6c5e44ba422d3fdbbf0e8befcf4c0

- Build & Release run [49288081326](https://github.com/Mine-Source/Source-Chat/actions/runs/49288081326): **success**; Maven verification and Paper 1.21.11 smoke passed.
- Platform compatibility run [49288081384](https://github.com/Mine-Source/Source-Chat/actions/runs/49288081384): **failure** in Spigot smoke; Paper and Purpur smoke passed.
- Spigot now detects the missing `ComponentLike` runtime before shared initialization and disables SourceChat cleanly. The log confirms there is no `NoClassDefFoundError` during bootstrap; the subsequent `sourcechat info` check fails because the plugin is deliberately disabled.
- This is a fail-fast guard, **not Spigot support**. The matrix must remain failing until a real Spigot backend starts and passes command/chat functionality.
- Preproduction integration lab run [49288081329](https://github.com/Mine-Source/Source-Chat/actions/runs/49288081329) was pending at the time of review.

## Validation — HEAD bc96035a04a6495444a772541d15ce78c2bf7ddc

- Build & Release run [49298444030](https://github.com/Mine-Source/Source-Chat/actions/runs/49298444030): **success**. Maven verification, unit tests, and Paper smoke passed.
- Platform compatibility run [49298444037](https://github.com/Mine-Source/Source-Chat/actions/runs/49298444037): Paper **success**, Purpur **success**, Spigot **failure** at the intentional fail-fast state. BuildTools and server preparation passed; the plugin is disabled because Spigot lacks the Adventure runtime required by the current shared implementation. The `sourcechat info` smoke cannot pass until a Spigot backend exists.
- Added `PlatformRuntime` so capability detection is independently testable, plus tests for Adventure present, absent, and broken linkage. Build & Release success validates these tests.
- Preproduction integration lab [49298443943](https://github.com/Mine-Source/Source-Chat/actions/runs/49298443943) is still running its live Paper integrations and two-hour stability load; its result is not yet available.
- This remains a safety guard only. No Spigot support claim is made.


## Validation — HEAD d249f1afc42cc25bf673f4a2cdcb8e83bd2f0c39

- Build & Release [49306743024](https://github.com/Mine-Source/Source-Chat/actions/runs/49306743024): **success**; Maven build, tests and verification passed.
- Platform compatibility [49306743036](https://github.com/Mine-Source/Source-Chat/actions/runs/49306743036): Paper **success**, Purpur **success**, Spigot **failure** at the deliberate fail-fast guard. The Spigot log confirms SourceChat logs the missing Adventure runtime and disables before initialization; the sourcechat info command then cannot execute because the plugin is disabled. This is expected evidence of safe rejection, not Spigot compatibility.
- The new architecture regression test for guard ordering is included in the successful build.
- Preproduction lab [49298443943](https://github.com/Mine-Source/Source-Chat/actions/runs/49298443943) remains **in progress** on its Paper integrations and two-hour stability test; no result is claimed.
- No Spigot support claim. Keep this PR Draft and unmerged until the real neutral backend, Bukkit renderer/listener and complete runtime matrix are implemented.


## Current status — 15 December 2026

- Current branch HEAD: `b09b037`. Latest code-bearing commit: `b09b037` (neutral ChatLog replay); subsequent commits are documentation/CI updates.
- Build & Release for `b09b037`: success, 203 tests with zero failures/errors/skips; Paper smoke passed.
- Platform run for `b09b037`: Paper and Purpur smoke passed; Spigot BuildTools/smoke is still running. The last completed full matrix at `71066cc` passed all jobs with Spigot safe rejection.
- Platform run for `71066cc`: complete success. Paper and Purpur smoke passed; Spigot compiled with BuildTools and passed the intentional safe-rejection check because Adventure is absent. This is not functional Spigot support. The latest completed full matrix at `e27d75c` passed Paper/Purpur and the deliberate Spigot safe-rejection check.
- The Spigot result is **not functional compatibility**. SourceChat still disables on Spigot when Adventure is absent. No SpigotMessageService or AsyncPlayerChatEvent listener is implemented.
- Platform-neutral progress: `MessageService`, typed `MessageRequest`, `MessageDocument`, `SourceChatPlatformAPI v1`, shared `ChannelDelivery`, action-bar contract, and 258 neutral message deliveries across 18 classes. A static scan still finds direct Adventure imports in 37 classes; Paper-specific method use remains in PaperMessageService, chat, GUI, items, effects and MOTD layers.
- The two-hour Paper integration lab passed at HEAD `2e627f2` (run [49481595639](https://github.com/Mine-Source/Source-Chat/actions/runs/49481595639)): eight automated offline clients, 10,290 messages, SourceMail escrow/reload/claim-once, LuckPerms, Vault/Economy, PlaceholderAPI and Discord Gateway/webhook. Final sample: 20 TPS, median tick 2.7 ms, p95 3.8 ms. The artifact is [sourcechat-preproduction-lab](https://github.com/Mine-Source/Source-Chat/actions/runs/49481595639/artifacts/16860067648).
- The latest lab for the current code branch is queued. Offline Mineflayer clients do not replace authenticated-client acceptance; abrupt-process crash recovery during an attachment claim remains untested.
- PR #51 remains Draft and unmerged: 729 commits ahead, 2 behind main, 100 changed files. Do not merge until the branch is scoped/rebased and all functional platform criteria pass.

