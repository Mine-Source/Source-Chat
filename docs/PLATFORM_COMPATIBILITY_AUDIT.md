# SourceChat platform compatibility audit

Status: investigation baseline; no runtime fix is claimed.

## Reproduced failure

At commit `1a390c9b746ed5e41ca9258e69e4868afe69170c`, the Platform compatibility workflow builds SourceChat and starts Spigot 1.21.11, but SourceChat fails during enable:

```text
java.lang.NoClassDefFoundError: net/kyori/adventure/text/event/HoverEventSource
    at dev.minesource.sourcechat.SourceChat.onEnable(SourceChat.java:69)
Caused by: java.lang.ClassNotFoundException: net.kyori.adventure.text.event.HoverEventSource
```

This is a runtime linkage failure, not a BuildTools failure.

## Root cause and risk

The Maven project compiles against `io.papermc.paper:paper-api` with `provided` scope. Shared production code uses Adventure components in many classes, including `Settings`, `Text`, `Gui`, `MailService`, `Filters`, `ChatBots`, `Announcer`, and `Extras`. Paper supplies Adventure at runtime; Spigot does not supply the same runtime API surface.

Bundling Adventure alone is not a complete compatibility fix. Shared code may also invoke Paper-only Bukkit API overloads (component messaging, item metadata, titles, boss bars, and related signatures). Resolving the first missing class could simply expose a subsequent `NoSuchMethodError` or another linkage failure.

The existing `PlatformBoundaryTest` checks explicit Paper namespace imports, but it does not inspect method signatures or prove runtime compatibility. Its own documentation acknowledges this limitation.

## Required implementation sequence

1. Establish Spigot/Bukkit as the compile-time baseline for shared production code, or enforce an equally strict shared API boundary. Keep Paper-only functionality in optional adapters loaded reflectively.
2. Inventory all Adventure types and Paper-only method signatures used by shared code. Inspect method calls, return types, fields, lambdas, and static initialization—not just imports.
3. Introduce a platform messaging/component adapter. Preserve rich components on Paper/Purpur and provide deliberate Spigot-compatible rendering without exposing Paper classes in shared signatures.
4. Isolate Paper-only chat events, profile APIs, item metadata, boss bars/titles, and other unsupported extensions. Define safe fallbacks for Spigot.
5. Add architecture tests that reject forbidden Paper signatures in shared classes, plus runtime smoke tests for enable, command response, reload, and shutdown on all three platforms.
6. Re-run Maven tests and all three platform smoke jobs. A passing compile or resolving one class error is not acceptance.

## Acceptance criteria

- SourceChat enables without class-loading/linkage errors on Paper, Spigot, and Purpur 1.21.11 / Java 21.
- `sourcechat info` and `sourcechat reload` complete on all three platforms.
- Optional Paper features fail soft and do not prevent shared plugin startup on Spigot.
- Existing Paper/Purpur rich chat behavior and SourceMail storage/inventory safeguards remain covered.
- The three-platform compatibility workflow is green.

## Scope

This audit branch is based on the failing compatibility commit. It does not modify or merge SourceMail/moderation branches and does not claim that Spigot support is fixed.
