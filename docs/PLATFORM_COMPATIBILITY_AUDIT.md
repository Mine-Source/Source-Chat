# SourceChat platform compatibility audit

Status: investigation branch; no runtime compatibility fix is claimed.

## Reproduced failure

The platform compatibility workflow at commit `1a390c9b746ed5e41ca9258e69e4868afe69170c` builds the plugin and starts a Spigot 1.21.11 server, but SourceChat fails during enable:

```
java.lang.NoClassDefFoundError: net/kyori/adventure/text/event/HoverEventSource
    at dev.minesource.sourcechat.SourceChat.onEnable(SourceChat.java:69)
Caused by: java.lang.ClassNotFoundException:
    net.kyori.adventure.text.event.HoverEventSource
```

This is a runtime linkage failure, not a BuildTools failure. The Spigot smoke test correctly detects it and exits non-zero.

## Why adding one dependency is not an adequate fix

The project currently compiles against `io.papermc.paper:paper-api` with `provided` scope. The codebase uses Adventure components in many core classes (for example `Settings`, `Text`, `Gui`, `MailService`, `Filters`, `ChatBots`, `Announcer`, and `Extras`). Paper supplies Adventure at runtime; Spigot does not provide the same runtime API surface.

Bundling Adventure classes alone may remove the first missing-class error, but it does not make Paper-only Bukkit API overloads available on Spigot. Calls such as component-based player messaging, component item metadata, titles, boss bars, and other Paper-specific signatures must be audited individually. A dependency-only change could merely move the failure from `NoClassDefFoundError` to `NoSuchMethodError` or linkage errors.

The existing `PlatformBoundaryTest` only guards explicit Paper namespace imports and already states that it is not proof of Spigot runtime compatibility. Its current allowlist is not a complete platform boundary.

## Required implementation sequence

1. Make Spigot/Bukkit the compile-time baseline for shared production code, or introduce an equally strict shared API boundary. Keep Paper-only features in isolated optional adapters loaded reflectively.
2. Inventory every Adventure type and every Paper-only method signature used by shared code. Do not treat imports alone as the boundary: inspect method calls, return types, fields, lambdas, and class initialization.
3. Introduce a platform messaging/component adapter. Preserve rich components on Paper/Purpur; provide a deliberate Spigot-compatible rendering path without exposing Paper classes in shared signatures.
4. Move Paper-only chat events, profile APIs, item metadata, boss bars/titles, and other extensions behind adapters where the Spigot API does not supply equivalent methods. Define safe fallbacks when a feature cannot be represented.
5. Add static architecture tests that reject forbidden Paper signatures in shared classes, plus runtime smoke tests that assert successful enable, command response, reload, and clean shutdown on all three server implementations.
6. Re-run the full Maven test suite and all three platform smoke jobs. A passing compile or a single resolved class error is not acceptance.

## Acceptance criteria

- SourceChat enables without class-loading/linkage errors on Paper, Spigot, and Purpur 1.21.11 / Java 21.
- `sourcechat info` and `sourcechat reload` complete on all three platforms.
- Optional Paper features fail soft and do not prevent the shared plugin from enabling on Spigot.
- Existing Paper/Purpur rich chat behavior and SourceMail storage/inventory safeguards remain covered by tests.
- The compatibility workflow is green for all three matrix entries.

## Scope and safety

This branch is based on the failing compatibility commit above. It is an isolated investigation branch; it does not change the existing SourceMail or moderation branches, does not merge any PR, and does not claim that Spigot support is fixed.
