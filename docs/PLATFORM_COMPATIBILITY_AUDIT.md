# SourceChat platform compatibility audit

Status: **Spigot runtime compatibility is not fixed.** This branch is an active migration; no release-ready Spigot support is claimed.

## Latest reproduced result

At commit `50480d7c90580454cc98bb379de2fe9bb5cbb018`, workflow run [49282325965](https://github.com/Mine-Source/Source-Chat/actions/runs/49282325965) completed its Spigot smoke step with failure:

- Maven build and tests: success (183 tests).
- Paper 1.21.11 smoke: success.
- Purpur 1.21.11 smoke: success.
- Spigot 1.21.11 BuildTools: success.
- Spigot server preparation: success.
- Spigot plugin enable/command smoke: **failure**.

The uploaded `sourcechat-spigot-smoke` artifact contains this server log:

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

Bundling Adventure alone is not accepted as the compatibility fix. Shared code may also invoke Paper-only Bukkit API overloads (component messaging, item metadata, titles, boss bars, and related signatures). Resolving the first missing class could simply expose a subsequent `NoSuchMethodError` or another linkage failure.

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
