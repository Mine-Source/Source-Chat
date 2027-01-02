# Changelog

## 4.2.0-rc.1 — Bloques 1–2 y avances del Bloque 3 (pre-release; no estable)

### Chat pipeline parity work — etapa 3.5
- Keep the full configured Filters moderation pipeline, infractions, staff alerts, history, logs and restricted-channel ChatSpy on Paper/Purpur.
- Implement the Bukkit-safe subset in the native Spigot listener: channel routing/restrictions, mutes, cooldowns, duplicates, Settings legacy block rules, anti-flood, anti-links, ignore/chat visibility, logs, history and restricted-channel ChatSpy.
- The advanced Filters module itself is not Spigot-compatible because it owns Paper/Adventure UI and effects; the Spigot bootstrap therefore does not load it. Do not treat advanced moderation parity as delivered on Spigot.
- Record only actual delivered viewer UUIDs in ChatLog and preserve restricted-chat logging opt-in.
- Build and tests remain deferred to stage 3.8.

### Platform isolation and native Spigot bootstrap — etapa 3.6
- Select the Paper backend only when both Adventure and Paper's AsyncChatEvent are available; otherwise enter the native Bukkit/Bungee Spigot bootstrap.
- Add a Spigot bootstrap for configuration, language, profiles, neutral message service, chat history, logs, neutral channel API and AsyncPlayerChatEvent listener.
- Keep Paper-only modules and Adventure consumers out of the Spigot startup/shutdown path.
- Add SpigotPlatform facade for Bukkit inventories, items, player heads/skins, titles, action bars, boss bars and action-bar toast fallback.
- Register a native Spigot channel menu at /sourcechat, with channel selection and chat visibility toggle; support /sourcechat channel <id> and /sourcechat chat.
- Spigot intentionally does not start Paper-only Filters, Extras, Discord, JoinQuit/MOTD, minigames, Mail or PlaceholderAPI consumers. Advanced Filters parity on Spigot remains unimplemented and is not claimed.
- No build or tests run; certification remains deferred to stage 3.8.

### CI and compatibility tests — etapa 3.7
- Correct the Paper/Purpur/Spigot compatibility matrix so Spigot is required to enable through its native Bukkit/Bungee backend rather than being expected to reject the plugin.
- Require native Spigot bootstrap confirmation and fail on plugin disablement, linkage errors or uncaught runtime exceptions.
- Keep Paper/Purpur smoke checks for startup, module information and configuration/language reload.
- Add architectural tests that keep Paper/Adventure namespaces out of native Spigot adapters and prevent Paper-only consumers from being constructed in the Spigot bootstrap.
- Expand runtime capability tests for Adventure and Paper AsyncChatEvent combinations, including broken linkage.
- Keep real-server matrix execution manual; builds, tests and smoke checks remain reserved for stage 3.8.

### Reliability
- Refuse to remain enabled when the required Paper chat listener cannot be loaded or registered; a chatless partial enable is no longer accepted.
- Load SourceMail snapshots into temporary collections and publish them only after the complete mailbox validates.
- Make SourceMail API inbox and unread reads fail closed when mailbox storage is unhealthy instead of presenting partial data as an empty inbox.
- Preserve FAQ cooldowns across configuration reloads and use monotonic, bounded cooldown tracking for conversation flows.
- Force chatbot persistence snapshots before replacement, attempt an atomic move and directory sync, and disable persistent conversation writes after a storage failure.

### Compatibility and scope
- Keep the current source candidate distinct from stable 4.1.1; the native Spigot backend is implemented but remains uncertified until the final compatibility pass.
- Clarify that the future certification checklist targets the isolated Mine Source lab, not the user's production server or a third-party staging server.

### Moderation and anti-spam
- Extend built-in threat, intimidation and self-harm encouragement detection to Italian, Dutch, Polish and Turkish; keep all new patterns at staff-alert-only defaults with zero infraction points.
- Bound the global infraction history and in-memory point state to 50,000 players, with at most 250,000 retained entries; preflight snapshots before loading and preserve the existing file rather than partially loading or overwriting it when limits are exceeded.
- Stop scheduling persistence work once infraction storage is unhealthy or its global player cap has been reached.

### Message backend and templates
- Add an immutable platform-neutral template segment that preserves the complete configured MiniMessage source across placeholder boundaries, so nested formatting scopes are not broken by splitting templates.
- Keep placeholder trust explicit: literal and untrusted values render as text; only explicitly trusted markup is parsed. Bound templates to 16,384 characters and 128 arguments.
- Add focused template compilation and Paper renderer regression coverage; execution remains reserved for final certification.

### Common chat engine
- Extract deterministic chat decisions into a platform-neutral engine with no Bukkit, Paper or Adventure imports.
- Move channel shortcut selection, per-player global/channel cooldown state, duplicate suppression, grammar/caps normalization, mention resolution and restricted-channel Discord forwarding policy out of the Paper event listener.
- Keep Bukkit event lifecycle, permissions, filter services, Adventure rendering, audience selection and delivery in the Paper adapter; the upcoming Spigot adapter can reuse the same engine decisions.
- Add pure unit coverage for shortcut ordering, cooldowns, duplicate handling, Unicode-aware text normalization, mention matching and Discord privacy policy. Tests remain unexecuted until final certification.
### Channels, formatting and delivery
- Bound advanced channel configuration to 128 channels and 128 format files; validate IDs and shortcuts, disable duplicate shortcuts, and clamp radius, cooldown, priority, permissions, world lists and display/format lengths.
- Fail closed when a configured channel permission or world restriction is invalid instead of silently widening the channel to public access; reject invalid negative radii as zero-range.
- Index per-channel cooldowns by player and remove the player's whole cooldown bucket on quit instead of scanning every active key.
- Deliver mention and restricted-channel spy notifications in the existing primary-thread chat commit instead of scheduling an extra one-tick task.
- Keep signature-only chat deletion state truthful: if signature deletion cannot be performed, the entry remains available and is not falsely marked deleted.
- Reuse the chat timestamp formatter and avoid a redundant per-message scheduler dispatch for mention/spy notifications.
- Cache the bounded chat-history capacity instead of reading Bukkit configuration for every asynchronous chat entry, and defensively snapshot each entry's viewer set.
- Bound custom chat placeholders to 128 entries and validate trigger, text, hover, click and permission lengths; cap emoji configuration at 256 entries while preserving configured order.
- Document the configuration limits and add focused unit coverage for shortcut and numeric bounds.

### Platform compatibility
- Add Spigot-native visual adapters: string-based inventories with click/close routing, item metadata and texture heads using Bukkit PlayerProfile, titles/action bars/animated effects, boss bars, and a safe toast-to-actionbar fallback. These classes do not import Adventure or Paper APIs.
- Add a native Spigot message renderer backed only by Bukkit/Bungee chat APIs, including localized messages, typed placeholder safety, action bars, broadcasts, plain-text extraction and supported click/hover actions. Unsupported clipboard actions degrade explicitly to plain text.
- Add a native Spigot AsyncPlayerChatEvent adapter. It cancels the vanilla event, snapshots recipient UUIDs, moves Bukkit/profile/channel work to the primary thread, and reuses ChatMessageEngine for channel shortcuts, global/channel cooldowns, duplicate suppression and text normalization.
- The Spigot adapter implements core channel visibility (permission, world, radius), hidden-chat/ignore preferences, anti-link checks, chat history/logging and restricted-channel Discord privacy. Full moderation/mentions/spy parity and bootstrap activation remain assigned to later Block 3 stages; this does not yet certify runtime compatibility.
### Validation
- Final build, runtime and failure-injection certification is intentionally reserved for the dedicated testing block; no new test result is claimed here.

## 4.1.1 — 2026-12-07

### Security
- Revalidate menu permissions on every click and require explicit per-item permissions plus global opt-in for console actions.
- Expand fail-closed redaction of authentication, recovery, MFA and private-message commands from command logs.
- Restrict Discord webhook URLs to known official hosts and valid webhook endpoint paths.
- Bound nickname regex execution and use a safe fallback for invalid configured patterns.

### Reliability
- Preserve SourceMail cooldowns across reloads and make attachment recovery safe across storage/playerdata failure windows.
- Persist terminal mail transaction states before clearing inventory markers; emit recovery events only after mail storage succeeds.
- Unregister SourceChat's internal PlaceholderAPI expansion when SourceChat disables while keeping it persistent across /papi reload.
- Refresh Vault provider references safely when the registered service changes.
- Preserve anti-bot verification and newbie tracking across configuration reloads.
- Tie token snapshot cleanup to the tokens module lifecycle and isolate token module failures from normal chat.
- Use UUID-derived Namesync teams, clean player metadata on quit, and remove stale name-tag state when options are disabled.

### Performance
- Bound and batch filter-log writes instead of scheduling one file write per infraction.
- Keep profile snapshot disk writes outside the main-thread lock; synchronize only the final atomic replacement.
- Avoid unnecessary token snapshot cleanup work while the tokens module is disabled.

### Validation
- 102 automated tests passed with zero failures, errors or skips on the 4.1.1 pre-release candidate.
- Paper 1.21.11 build 132 startup, /sourcechat info, and /sourcechat reload smoke test passed.
- Real-player staging, third-party integration and crash-injection checks remain required by PREPRODUCTION_CHECKLIST.md.
