package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;

class ProductionSafeguardsTest {

    @Test
    void malformedMainConfigYamlIsRejectedWithoutFallbackToDefaults() throws Exception {
        java.nio.file.Path malformed = java.nio.file.Files.createTempFile("sourcechat-config-corrupt", ".yml");
        try {
            java.nio.file.Files.writeString(malformed, "modules: [\\n");
            assertThrows(org.bukkit.configuration.InvalidConfigurationException.class,
                    () -> Cfg.loadMainConfig(malformed.toFile()));
        } finally {
            java.nio.file.Files.deleteIfExists(malformed);
        }
    }

    @Test
    void profileSnapshotsUseDistinctTemporaryFilesPerRevision() {
        java.nio.file.Path file = java.nio.file.Path.of("plugins", "SourceChat", "data.yml");
        java.nio.file.Path first = ProfileStore.temporaryPath(file, 7L);
        java.nio.file.Path second = ProfileStore.temporaryPath(file, 8L);
        assertNotEquals(first, second);
        assertEquals(file.getParent(), first.getParent());
        assertTrue(first.getFileName().toString().startsWith("data.yml.tmp."));
    }

    @Test
    void profileWriteFailuresAreRetriedOnlyForTheCurrentSnapshot() {
        assertTrue(ProfileStore.shouldRetryWrite(7L, 7L));
        assertFalse(ProfileStore.shouldRetryWrite(7L, 8L));
    }

    @Test
    void vaultBridgeDetectsProviderReplacementAndUnregistration() {
        Object first = new Object();
        Object replacement = new Object();
        assertTrue(Eco.isCurrentProvider(first, first));
        assertFalse(Eco.isCurrentProvider(first, replacement));
        assertFalse(Eco.isCurrentProvider(first, null));
        assertFalse(Eco.isCurrentProvider(null, replacement));
    }

    @Test
    void antibotTrackingRequiresEnabledModuleAndNoPriorVerificationOrBypass() {
        assertTrue(Extras.shouldMarkUnverified(true, false, false));
        assertFalse(Extras.shouldMarkUnverified(false, false, false));
        assertFalse(Extras.shouldMarkUnverified(true, true, false));
        assertFalse(Extras.shouldMarkUnverified(true, false, true));
    }

    @Test
    void tokenCleanerRunsOnlyWhenModuleIsEnabledAndHasNoActiveTask() {
        assertTrue(TokenService.shouldStartCleaner(true, false));
        assertFalse(TokenService.shouldStartCleaner(false, false));
        assertFalse(TokenService.shouldStartCleaner(true, true));
        assertFalse(TokenService.shouldStartCleaner(false, true));
    }

    @Test
    void namesyncUsesUuidTeamIdsAndSafeNickFallback() {
        java.util.UUID first = java.util.UUID.fromString("11111111-1111-1111-1111-111111111111");
        java.util.UUID second = java.util.UUID.fromString("22222222-2222-2222-2222-222222222222");
        assertEquals(16, Names.teamId(first).length());
        assertNotEquals(Names.teamId(first), Names.teamId(second));
        assertTrue(Names.allowedNickPattern(null).matcher("Player_1").matches());
        assertFalse(Names.allowedNickPattern(null).matcher("Player!").matches());
    }

    @Test
    void menuConsoleActionsRequireGlobalOptInAndPerItemPermission() {
        assertFalse(MenuFile.canRunConsoleAction(false, "sourcechat.menu.console"));
        assertFalse(MenuFile.canRunConsoleAction(true, ""));
        assertFalse(MenuFile.canRunConsoleAction(true, "   "));
        assertTrue(MenuFile.canRunConsoleAction(true, "sourcechat.menu.console"));
        assertTrue(MenuFile.hasConsoleAction(new MenuFile.Item("x", new int[]{1}, true, null, 1,
                null, null, 0, null, "", false, "", "", java.util.List.of(), "", java.util.List.of("[console] say hi"), java.util.List.of(), java.util.List.of())));
        assertFalse(MenuFile.hasConsoleAction(new MenuFile.Item("x", new int[]{1}, true, null, 1,
                null, null, 0, null, "", false, "", "", java.util.List.of(), "", java.util.List.of("[command] spawn"), java.util.List.of(), java.util.List.of())));
        assertFalse(MenuFile.menuPermissionAllows("sourcechat.menu.admin", false));
        assertTrue(MenuFile.menuPermissionAllows("", false));
        assertTrue(MenuFile.menuPermissionAllows(null, false));
    }

    @Test
    void customCommandConsoleActionsRequireAnExplicitPermission() {
        assertFalse(CustomCommands.canRunConsoleAction(true, ""));
        assertFalse(CustomCommands.canRunConsoleAction(true, "   "));
        assertFalse(CustomCommands.canRunConsoleAction(false, "sourcechat.custom.example"));
        assertTrue(CustomCommands.canRunConsoleAction(true, "sourcechat.custom.example"));
        assertTrue(CustomCommands.isProtectedCommand("conv"));
    }

    @Test
    void moderationLogMemoryLimitIsBounded() {
        assertEquals(50, ModLog.boundedMemory(0));
        assertEquals(300, ModLog.boundedMemory(300));
        assertEquals(5000, ModLog.boundedMemory(Integer.MAX_VALUE));
    }

    @Test
    void profileStorePrunesOnlyTransientDefaultProfiles() {
        java.util.UUID emptyId = java.util.UUID.randomUUID();
        java.util.UUID conversationId = java.util.UUID.randomUUID();
        java.util.UUID savedId = java.util.UUID.randomUUID();
        java.util.Map<java.util.UUID, Profile> profiles = new java.util.HashMap<>();
        profiles.put(emptyId, new Profile());
        Profile conversation = new Profile();
        conversation.conv = java.util.UUID.randomUUID();
        profiles.put(conversationId, conversation);
        Profile saved = new Profile();
        saved.nick = "Persisted";
        profiles.put(savedId, saved);

        assertEquals(1, ProfileStore.pruneDefaultProfiles(profiles));
        assertFalse(profiles.containsKey(emptyId));
        assertTrue(profiles.containsKey(conversationId));
        assertTrue(profiles.containsKey(savedId));
    }

    @Test
    void tokenProcessingRequestsOnlyTheDataMentionedInTheMessage() {
        TokenService.Needs needs = TokenService.needs("[item] hello [pos] [POS]");
        assertTrue(needs.item());
        assertFalse(needs.inv());
        assertFalse(needs.ender());
        assertTrue(needs.pos());
        assertTrue(needs.any());

        assertFalse(TokenService.needs("ordinary chat").any());
        assertTrue(TokenService.needs("[inv] [ender]").inv());
        assertTrue(TokenService.needs("[inv] [ender]").ender());
    }

    @Test
    void tokenSnapshotStorageRemovesExpiredAndOldestEntriesBeforeAdding() {
        java.util.Map<String, Long> snapshots = new java.util.HashMap<>();
        snapshots.put("expired", 5L);
        snapshots.put("oldest", 20L);
        snapshots.put("newer", 30L);
        snapshots.put("newest", 40L);

        TokenService.makeSnapshotRoom(snapshots, 3, 10L, Long::longValue);

        assertFalse(snapshots.containsKey("expired"));
        assertFalse(snapshots.containsKey("oldest"));
        assertTrue(snapshots.containsKey("newer"));
        assertTrue(snapshots.containsKey("newest"));
        assertEquals(32, TokenService.newSnapshotId().length());
        assertEquals(512, TokenService.MAX_SNAPSHOTS);
    }

    @Test
    void imageWorkerQueueIsBounded() {
        java.util.concurrent.ThreadPoolExecutor pool = Pics.newImageExecutor();
        try {
            assertInstanceOf(java.util.concurrent.ArrayBlockingQueue.class, pool.getQueue());
            assertEquals(128, pool.getQueue().remainingCapacity());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void invalidLinkAndUnicodeRegexUseSafeDefaultPatterns() {
        assertTrue(Settings.linkPatternOrFallback(null).matcher("example.com").find());
        assertTrue(Settings.linkPatternOrFallback(null).matcher("https://example.org").find());
        assertTrue(Settings.unicodePatternOrFallback(null).matcher("A").matches());
        assertFalse(Settings.unicodePatternOrFallback(null).matcher("💥").matches());
    }

    @Test
    void legacyChatRegexMatchingUsesSharedBudgetAndFailsClosed() {
        java.util.regex.Pattern safe = java.util.regex.Pattern.compile("https?://\\S+");
        assertEquals(java.util.List.of("https://example.org"),
                Settings.findAllWithinBudget(safe, "visit https://example.org", new int[]{10_000}));

        java.util.regex.Pattern expensive = java.util.regex.Pattern.compile("(a+)+$");
        assertNull(Settings.findAllWithinBudget(expensive, "a".repeat(128) + "!", new int[]{8}));
        assertNull(Settings.matchesWithinBudget(expensive, "a".repeat(128) + "!", new int[]{8}));
    }

    @Test
    void malformedProfileAndInfractionYamlIsRejectedInsteadOfLoadedAsEmptyData() throws Exception {
        java.nio.file.Path malformed = java.nio.file.Files.createTempFile("sourcechat-corrupt", ".yml");
        try {
            java.nio.file.Files.writeString(malformed, "players: [\\n");
            assertThrows(org.bukkit.configuration.InvalidConfigurationException.class,
                    () -> ProfileStore.loadYaml(malformed.toFile()));
            assertThrows(org.bukkit.configuration.InvalidConfigurationException.class,
                    () -> Filters.loadHistoryYaml(malformed.toFile()));
        } finally {
            java.nio.file.Files.deleteIfExists(malformed);
        }
    }

    @Test
    void customCommandOverridesRestorePreviousHandlersWithoutOverwritingNewOwners() {
        org.bukkit.command.Command original = new org.bukkit.command.Command("original") {
            @Override
            public boolean execute(org.bukkit.command.CommandSender sender, String label, String[] args) {
                return true;
            }
        };
        org.bukkit.command.Command replacement = new org.bukkit.command.Command("replacement") {
            @Override
            public boolean execute(org.bukkit.command.CommandSender sender, String label, String[] args) {
                return true;
            }
        };
        java.util.Map<String, org.bukkit.command.Command> displaced = java.util.Map.of("welcome", original);
        java.util.Map<String, org.bukkit.command.Command> known = new java.util.HashMap<>();

        CustomCommands.restoreDisplacedCommands(known, displaced);
        assertSame(original, known.get("welcome"));

        known.put("welcome", replacement);
        CustomCommands.restoreDisplacedCommands(known, displaced);
        assertSame(replacement, known.get("welcome"));
    }

    @Test
    void customCommandsCannotOverrideSourceChatOrEcosystemCommandRoots() {
        for (String root : java.util.List.of("msg", "mail", "mute", "sourcechat", "chatspy",
                "discord", "ayuda", "info", "pay", "staffchat", "execute", "stop")) {
            assertTrue(CustomCommands.isProtectedCommand(root), root);
        }
        assertTrue(CustomCommands.isProtectedCommand("MSG"));
        assertFalse(CustomCommands.isProtectedCommand("welcome"));
    }

    @Test
    void sourceMailSnapshotForcesTempFileAndReplacesDestinationAtomically() throws Exception {
        java.nio.file.Path directory = java.nio.file.Files.createTempDirectory("sourcechat-mail-durable");
        java.nio.file.Path destination = directory.resolve("mail.yml");
        java.nio.file.Path temporary = directory.resolve("mail.yml.tmp");
        try {
            java.nio.file.Files.writeString(destination, "old-snapshot");
            byte[] replacement = "messages: []\\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);

            MailService.writeAtomically(temporary, destination, replacement);

            assertEquals("messages: []\\n", java.nio.file.Files.readString(destination));
            assertFalse(java.nio.file.Files.exists(temporary));
        } finally {
            java.nio.file.Files.deleteIfExists(temporary);
            java.nio.file.Files.deleteIfExists(destination);
            java.nio.file.Files.deleteIfExists(directory);
        }
    }

    @Test
    void sourceMailSnapshotRejectsTempFilesOutsideDestinationDirectory() throws Exception {
        java.nio.file.Path directory = java.nio.file.Files.createTempDirectory("sourcechat-mail-path");
        java.nio.file.Path other = java.nio.file.Files.createTempDirectory("sourcechat-mail-other");
        try {
            assertThrows(java.io.IOException.class, () -> MailService.writeAtomically(
                    other.resolve("mail.yml.tmp"), directory.resolve("mail.yml"), new byte[]{1, 2, 3}));
            assertFalse(java.nio.file.Files.exists(directory.resolve("mail.yml")));
        } finally {
            java.nio.file.Files.deleteIfExists(directory);
            java.nio.file.Files.deleteIfExists(other);
        }
    }

    @Test
    void sourceMailSnapshotFailureBeforeReplacementPreservesLastKnownGoodFile() throws Exception {
        java.nio.file.Path directory = java.nio.file.Files.createTempDirectory("sourcechat-mail-failure");
        java.nio.file.Path destination = directory.resolve("mail.yml");
        java.nio.file.Path temporary = directory.resolve("mail.yml.tmp");
        try {
            java.nio.file.Files.writeString(destination, "last-known-good");
            // A directory at the temporary-file path forces FileChannel.open to fail before move.
            java.nio.file.Files.createDirectory(temporary);

            assertThrows(java.io.IOException.class, () -> MailService.writeAtomically(
                    temporary, destination, "replacement".getBytes(java.nio.charset.StandardCharsets.UTF_8)));

            assertEquals("last-known-good", java.nio.file.Files.readString(destination));
            assertTrue(java.nio.file.Files.isDirectory(temporary));
        } finally {
            java.nio.file.Files.deleteIfExists(temporary);
            java.nio.file.Files.deleteIfExists(destination);
            java.nio.file.Files.deleteIfExists(directory);
        }
    }

    @Test
    void sourceMailSnapshotWritesCompleteUtf8PayloadBeforeReplacingDestination() throws Exception {
        java.nio.file.Path directory = java.nio.file.Files.createTempDirectory("sourcechat-mail-utf8");
        java.nio.file.Path destination = directory.resolve("mail.yml");
        java.nio.file.Path temporary = directory.resolve("mail.yml.tmp");
        String snapshot = "messages:\n  - body: 'Panamá 😀 Привет'\n";
        try {
            java.nio.file.Files.writeString(destination, "old-snapshot");

            MailService.writeAtomically(temporary, destination,
                    snapshot.getBytes(java.nio.charset.StandardCharsets.UTF_8));

            assertEquals(snapshot, java.nio.file.Files.readString(destination,
                    java.nio.charset.StandardCharsets.UTF_8));
            assertFalse(java.nio.file.Files.exists(temporary));
        } finally {
            java.nio.file.Files.deleteIfExists(temporary);
            java.nio.file.Files.deleteIfExists(destination);
            java.nio.file.Files.deleteIfExists(directory);
        }
    }

    @Test
    void sourceMailAbruptJvmTerminationLeavesEitherOldOrNewCompleteSnapshot() throws Exception {
        java.nio.file.Path directory = java.nio.file.Files.createTempDirectory("sourcechat-mail-crash");
        java.nio.file.Path destination = directory.resolve("mail.yml");
        java.nio.file.Path temporary = directory.resolve("mail.yml.tmp");
        String oldSnapshot = "old-complete-snapshot";
        String newSnapshot = "new-complete-snapshot";
        String javaExecutable = java.nio.file.Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win") ? "java.exe" : "java").toString();
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        try {
            java.nio.file.Files.writeString(destination, oldSnapshot);

            Process partialWrite = new ProcessBuilder(javaExecutable, "-cp", classpath,
                    MailSnapshotCrashHarness.class.getName(), temporary.toString(), destination.toString(),
                    "TEMP_FILE_PARTIAL_WRITE").redirectErrorStream(true).start();
            assertTrue(partialWrite.waitFor(20, java.util.concurrent.TimeUnit.SECONDS),
                    "child JVM did not terminate during the partial temporary write");
            String partialOutput = new String(partialWrite.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(73, partialWrite.exitValue(), partialOutput);
            assertEquals(oldSnapshot, java.nio.file.Files.readString(destination),
                    "a crash during the temporary write must preserve the previous snapshot");
            assertEquals(newSnapshot.substring(0, newSnapshot.length() / 2),
                    java.nio.file.Files.readString(temporary),
                    "the crash fixture must stop after a deliberately partial temporary write");

            java.nio.file.Files.delete(temporary);
            java.nio.file.Files.writeString(destination, oldSnapshot);
            Process completeUnforced = new ProcessBuilder(javaExecutable, "-cp", classpath,
                    MailSnapshotCrashHarness.class.getName(), temporary.toString(), destination.toString(),
                    "TEMP_FILE_WRITTEN").redirectErrorStream(true).start();
            assertTrue(completeUnforced.waitFor(20, java.util.concurrent.TimeUnit.SECONDS),
                    "child JVM did not terminate after completing the temporary write");
            String completeUnforcedOutput = new String(completeUnforced.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(73, completeUnforced.exitValue(), completeUnforcedOutput);
            assertEquals(oldSnapshot, java.nio.file.Files.readString(destination),
                    "crash after writing but before force must preserve the previous snapshot");
            assertEquals(newSnapshot, java.nio.file.Files.readString(temporary),
                    "the temporary snapshot should be complete but not yet forced");

            java.nio.file.Files.delete(temporary);
            java.nio.file.Files.writeString(destination, oldSnapshot);
            Process beforeMove = new ProcessBuilder(javaExecutable, "-cp", classpath,
                    MailSnapshotCrashHarness.class.getName(), temporary.toString(), destination.toString(),
                    "TEMP_FILE_FORCED").redirectErrorStream(true).start();
            assertTrue(beforeMove.waitFor(20, java.util.concurrent.TimeUnit.SECONDS),
                    "child JVM did not terminate at the pre-move crash point");
            String beforeMoveOutput = new String(beforeMove.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(73, beforeMove.exitValue(), beforeMoveOutput);
            assertEquals(oldSnapshot, java.nio.file.Files.readString(destination),
                    "crash before replacement must preserve the previous snapshot");
            assertEquals(newSnapshot, java.nio.file.Files.readString(temporary),
                    "the forced temporary snapshot should be complete after the simulated crash");

            java.nio.file.Files.delete(temporary);
            java.nio.file.Files.writeString(destination, oldSnapshot);
            Process afterMove = new ProcessBuilder(javaExecutable, "-cp", classpath,
                    MailSnapshotCrashHarness.class.getName(), temporary.toString(), destination.toString(),
                    "DESTINATION_REPLACED").redirectErrorStream(true).start();
            assertTrue(afterMove.waitFor(20, java.util.concurrent.TimeUnit.SECONDS),
                    "child JVM did not terminate at the post-move crash point");
            String afterMoveOutput = new String(afterMove.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(73, afterMove.exitValue(), afterMoveOutput);
            assertEquals(newSnapshot, java.nio.file.Files.readString(destination),
                    "crash after replacement must leave the complete new snapshot");
            assertFalse(java.nio.file.Files.exists(temporary));
        } finally {
            java.nio.file.Files.deleteIfExists(temporary);
            java.nio.file.Files.deleteIfExists(destination);
            java.nio.file.Files.deleteIfExists(directory);
        }
    }

    @Test
    void sourceMailApiReadMethodsRejectAsyncThreadAccess() {
        MailService.requireApiReadThread(true);
        assertThrows(IllegalStateException.class, () -> MailService.requireApiReadThread(false));
    }

    @Test
    void invalidEconomyProviderFailsClosedInsteadOfFallingBackToInternalWallet() {
        assertEquals("auto", Eco.normalizeProvider(null));
        assertEquals("disabled", Eco.normalizeProvider(" DISABLED "));
        assertEquals("vault", Eco.normalizeProvider("Vault"));
        assertEquals("invalid", Eco.normalizeProvider("internal"));
        assertEquals("invalid", Eco.normalizeProvider(""));
    }

    @Test
    void challengeOnlyProfileIsNotDiscardedAsDefault() {
        Profile profile = new Profile();
        profile.dailyKey = "2026-12-06";
        profile.dailyWins = 1;
        profile.weeklyKey = "2026-W49";
        profile.weeklyWins = 1;

        assertFalse(profile.isDefault());
    }

    @Test
    void emptyProfileCanStillBeOmittedFromStorage() {
        assertTrue(new Profile().isDefault());
    }

    @Test
    void optionalDiscordCredentialsAndRoutesFailClosedWhenMissingOrMalformed() {
        assertNull(Discord.parseWebhookEndpoint(null));
        assertNull(Discord.parseWebhookEndpoint(""));
        assertNull(Discord.parseWebhookEndpoint("   "));
        assertNull(Discord.parseWebhookEndpoint("not a uri"));
        assertNull(Discord.parseWebhookEndpoint("http://discord.com/api/webhooks/123456789012345678/token"));
        assertNotNull(Discord.parseWebhookEndpoint(
                "https://discord.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz1234567890"));
        assertEquals("", Discord.usableInboundToken(null));
        assertEquals("", Discord.usableInboundToken("  "));
        assertEquals("", Discord.usableInboundToken("token with spaces"));
        assertEquals("", Discord.usableInboundToken("t".repeat(257)));
        assertEquals("valid-token", Discord.usableInboundToken(" valid-token "));
        var channels = new org.bukkit.configuration.file.YamlConfiguration();
        var routes = channels.getConfigurationSection("discord.inbound.channels");
        assertFalse(DiscordGateway.hasValidChannelRoutes(null));
        assertFalse(DiscordGateway.hasValidChannelRoutes(routes));
        channels.set("discord.inbound.channels.not-a-channel", "invalid");
        assertFalse(DiscordGateway.hasValidChannelRoutes(channels.getConfigurationSection("discord.inbound.channels")));
        channels.set("discord.inbound.channels.123456789012345678", "staff");
        assertTrue(DiscordGateway.hasValidChannelRoutes(channels.getConfigurationSection("discord.inbound.channels")));
    }

    @Test
    void acceptsOnlyHttpsDiscordWebhookEndpoints() {
        assertTrue(Discord.isDiscordWebhook(URI.create("https://discord.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz1234567890")));
        assertTrue(Discord.isDiscordWebhook(URI.create("https://canary.discord.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz1234567890")));
        assertTrue(Discord.isDiscordWebhook(URI.create("https://ptb.discord.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz1234567890")));
        assertTrue(Discord.isDiscordWebhook(URI.create("https://discordapp.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz1234567890")));
        assertFalse(Discord.isDiscordWebhook(URI.create("https://random.discord.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz1234567890")));
        assertFalse(Discord.isDiscordWebhook(URI.create("https://foo.discordapp.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz1234567890")));
        assertFalse(Discord.isDiscordWebhook(URI.create("https://discord.com/api/webhooks/123456789012345678")));
        assertFalse(Discord.isDiscordWebhook(URI.create("https://discord.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz1234567890/extra")));
        assertFalse(Discord.isDiscordWebhook(URI.create("http://discord.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz1234567890")));
        assertFalse(Discord.isDiscordWebhook(URI.create("https://evil-discord.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz1234567890")));
        assertFalse(Discord.isDiscordWebhook(URI.create("https://discord.com.attacker.invalid/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz1234567890")));
        assertFalse(Discord.isDiscordWebhook(URI.create("https://discord.com.example.invalid/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz1234567890")));
        assertFalse(Discord.isDiscordWebhook(URI.create("https://discord.com/other/path")));
        assertFalse(Discord.isDiscordWebhook(URI.create("https://user@discord.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz1234567890")));
    }

    @Test
    void inboundDiscordLimiterAllowsFiveMessagesPerSlidingTenSecondWindow() {
        DiscordGateway.SlidingWindowLimiter limiter = new DiscordGateway.SlidingWindowLimiter(5, java.util.concurrent.TimeUnit.SECONDS.toNanos(10));

        for (int i = 0; i < 5; i++) {
            assertTrue(limiter.allow(1_000_000_000L + i * 100_000_000L));
        }
        assertFalse(limiter.allow(1_500_000_000L));
        assertTrue(limiter.allow(11_000_000_000L));
        assertTrue(limiter.allow(11_100_000_000L));
    }
    @Test
    void inboundDiscordSanitizerRemovesMentionsControlsAndBoundsUnicodeCodePoints() {
        assertEquals("hello world", DiscordGateway.clean("hello\n@everyone <@123456789012345678> world", 100));
        assertEquals("A B C", DiscordGateway.clean("A\u202eB\u200bC", 100));
        assertEquals("😀😀", DiscordGateway.clean("😀😀😀", 2));
        assertEquals("", DiscordGateway.clean("   ", 20));
    }

    @Test
    void inboundDiscordFrameAccumulatorHandlesFragmentsAndDropsOversizedFrames() {
        DiscordGateway.FrameAccumulator accumulator = new DiscordGateway.FrameAccumulator(16);
        assertNull(accumulator.append("{\"op\":", false));
        assertEquals("{\"op\":10}", accumulator.append("10}", true));
        assertNull(accumulator.append("12345678901234567", false));
        assertNull(accumulator.append("discarded", true));
        assertEquals("ok", accumulator.append("ok", true));
    }

    @Test
    void privateMessageCommandsAreNeverWrittenToCommandLogsOrDiscord() {
        var configured = java.util.Set.of("login", "register");

        assertTrue(Logs.isExcludedCommand(configured, "/msg Steve private text"));
        assertTrue(Logs.isExcludedCommand(configured, "/minecraft:msg Steve private text"));
        assertTrue(Logs.isExcludedCommand(configured, "/w Steve private text"));
        assertTrue(Logs.isExcludedCommand(configured, "/r private reply"));
        assertTrue(Logs.isExcludedCommand(configured, "/conv Steve"));
        assertTrue(Logs.isExcludedCommand(configured, "/mail send Steve Subject | private content"));
        assertTrue(Logs.isExcludedCommand(configured, "/minecraft:mail attach Steve Subject | private content"));
        assertTrue(Logs.isExcludedCommand(configured, "/correo send Steve Asunto | contenido privado"));
        assertTrue(Logs.isExcludedCommand(configured, "/login secret"));
        assertTrue(Logs.isExcludedCommand(configured, "/authme:login secret"));
        assertTrue(Logs.isExcludedCommand(configured, "/authme changepassword old new"));
        assertTrue(Logs.isExcludedCommand(configured, "/nlogin register Steve secret"));
        assertTrue(Logs.isExcludedCommand(configured, "/librelogin:changepw old new"));
        assertTrue(Logs.isExcludedCommand(configured, "/changeemail private@example.com"));
        assertTrue(Logs.isExcludedCommand(configured, "/premium token"));
        assertTrue(Logs.isExcludedCommand(configured, "/totp 123456"));
        assertTrue(Logs.isExcludedCommand(configured, "/email set private@example.com"));
        assertTrue(Logs.isExcludedCommand(configured, "/resetpassword recovery-token"));
        assertFalse(Logs.isExcludedCommand(configured, "/home"));
        assertFalse(Logs.isExcludedCommand(configured, "/message Steve public command"));
    }

    @Test
    void discordChatEscapesMarkdownAndCollapsesLineBreaks() {
        assertEquals("\\*admin\\*", Discord.escape("*admin*"));
        assertEquals("line one line two", Discord.escape("line one\nline two"));
        assertEquals("", Discord.escape(null));
    }

    @Test
    void discordChatTruncationPreservesUnicodeCodePointsAndLengthLimit() {
        assertEquals("a".repeat(1022) + "😀", Discord.escape("a".repeat(1022) + "😀tail"));
        assertEquals("a".repeat(1023), Discord.escape("a".repeat(1023) + "😀tail"));
        assertEquals("�", Discord.escape("\uD83D"));
        assertTrue(Discord.escape("*".repeat(600)).length() <= 1024);
    }

    @Test
    void discordRetryAfterIsBoundedAndDefaultsSafely() {
        assertEquals(java.util.concurrent.TimeUnit.SECONDS.toNanos(1), Discord.retryDelayNanos("0.25"));
        assertEquals(java.util.concurrent.TimeUnit.SECONDS.toNanos(5), Discord.retryDelayNanos("5"));
        assertEquals(java.util.concurrent.TimeUnit.SECONDS.toNanos(60), Discord.retryDelayNanos("999"));
        assertEquals(java.util.concurrent.TimeUnit.SECONDS.toNanos(2), Discord.retryDelayNanos("invalid"));
        assertEquals(java.util.concurrent.TimeUnit.SECONDS.toNanos(2), Discord.retryDelayNanos(null));
    }

    @Test
    void legacyInternalBalancesAreBackedUpWithoutAutomaticVaultCredit() {
        var data = new org.bukkit.configuration.file.YamlConfiguration();
        data.set("players.11111111-1111-1111-1111-111111111111.name", "Steve");
        data.set("players.11111111-1111-1111-1111-111111111111.coins", 250L);
        data.set("players.22222222-2222-2222-2222-222222222222.name", "Alex");
        data.set("players.22222222-2222-2222-2222-222222222222.coins", -10L);

        var backup = ProfileStore.legacyCoinsSnapshot(data.getConfigurationSection("players"));
        assertEquals("Steve", backup.getString("balances.11111111-1111-1111-1111-111111111111.name"));
        assertEquals(250L, backup.getLong("balances.11111111-1111-1111-1111-111111111111.amount"));
        assertFalse(backup.contains("balances.22222222-2222-2222-2222-222222222222"));
    }

    @Test
    void logWriterDrainsPendingEntriesAfterStopButOldWriterDoesNotStayAliveAfterReload() {
        assertTrue(Logs.shouldContinueWriter(true, true, false));
        assertTrue(Logs.shouldContinueWriter(false, false, true));
        assertFalse(Logs.shouldContinueWriter(false, false, false));
        assertFalse(Logs.shouldContinueWriter(true, false, false));
    }

    @Test
    void restrictedChannelMessagesAreNotPersistedToChatLogsWithoutExplicitOptIn() {
        assertTrue(Logs.shouldLogChat(true, false, false));
        assertFalse(Logs.shouldLogChat(true, false, true));
        assertTrue(Logs.shouldLogChat(true, true, true));
        assertFalse(Logs.shouldLogChat(false, true, false));
    }

    @Test
    void restrictedMessageDeleteButtonRequiresDedicatedPermissionInLiveAndReplayPaths() {
        assertTrue(ChatLog.canShowDeleteButton(false, true, false));
        assertTrue(ChatLog.canShowDeleteButton(false, true, true));
        assertFalse(ChatLog.canShowDeleteButton(true, true, false));
        assertTrue(ChatLog.canShowDeleteButton(true, true, true));
        assertFalse(ChatLog.canShowDeleteButton(true, false, true));
        assertFalse(ChatLog.canShowDeleteButton(false, false, false));
    }

    @Test
    void restrictedChatHistoryRequiresDedicatedViewOrDeletePermission() {
        assertTrue(ChatLog.canAccess(false, false));
        assertFalse(ChatLog.canAccess(true, false));
        assertTrue(ChatLog.canAccess(true, true));
    }

    @Test
    void deletingRestrictedMessagesDoesNotLeakTheirTextIntoActionLogs() {
        assertEquals("public text", ChatLog.auditText(false, "public text"));
        assertEquals("[contenido omitido: canal restringido]", ChatLog.auditText(true, "private text"));
    }

    @Test
    void inMemoryChatHistorySizeIsBoundedForMisconfiguredValues() {
        assertEquals(30, ChatLog.boundedLogSize(-100));
        assertEquals(300, ChatLog.boundedLogSize(300));
        assertEquals(5000, ChatLog.boundedLogSize(Integer.MAX_VALUE));
    }

    @Test
    void sourceMailRejectsInvalidNamesAndClampsResourceLimits() {
        assertTrue(MailService.validPlayerName("Steve_123"));
        assertFalse(MailService.validPlayerName("ab"));
        assertFalse(MailService.validPlayerName("bad name"));
        assertFalse(MailService.validPlayerName("name.with.dot"));
        assertEquals(5, MailService.boundedLimit(-10, 5, 200));
        assertEquals(50, MailService.boundedLimit(50, 5, 200));
        assertEquals(200, MailService.boundedLimit(Integer.MAX_VALUE, 5, 200));
        assertTrue(MailService.validContent("Subject", "Body", 500));
        assertFalse(MailService.validContent("", "Body", 500));
        assertFalse(MailService.validContent("S".repeat(65), "Body", 500));
        assertFalse(MailService.validContent("Subject", "B".repeat(501), 500));
        assertTrue(MailService.canDelete(true));
        assertFalse(MailService.canDelete(false));
        assertTrue(MailService.canDelete(false, true));
        assertTrue(MailService.canDelete(true, false));
        assertFalse(MailService.canDelete(false, false));
        assertTrue(MailService.canReceive(true, false, false));
        assertFalse(MailService.canReceive(false, false, true));
        assertFalse(MailService.canReceive(true, true, false));
        assertTrue(MailService.canReceive(true, true, true));
        assertEquals(1024, MailService.boundedAttachmentLimit(-1));
        assertEquals(65536, MailService.boundedAttachmentLimit(Integer.MAX_VALUE));
        assertEquals(65536, MailService.boundedTotalAttachmentBytes(-1));
        assertEquals(4194304, MailService.boundedTotalAttachmentBytes(Integer.MAX_VALUE));
    }

    @Test
    void sourceMailRejectsEmptyOrAirAttachmentPayloads() {
        assertFalse(MailService.validAttachmentPayload(null, 1));
        assertFalse(MailService.validAttachmentPayload("AIR", 1));
        assertFalse(MailService.validAttachmentPayload("CAVE_AIR", 1));
        assertFalse(MailService.validAttachmentPayload("VOID_AIR", 1));
        assertFalse(MailService.validAttachmentPayload("DIAMOND", 0));
        assertTrue(MailService.validAttachmentPayload("DIAMOND", 1));
    }

    @Test
    void sourceMailTreatsAnEmptyExistingSnapshotAsCorruption() {
        assertFalse(MailService.validSnapshotSize(0L));
        assertFalse(MailService.validSnapshotSize(-1L));
        assertTrue(MailService.validSnapshotSize(1L));
        assertTrue(MailService.validSnapshotSize(16L * 1024L * 1024L));
        assertFalse(MailService.validSnapshotSize(16L * 1024L * 1024L + 1L));
    }

    @Test
    void sourceMailRejectsMalformedRowsAndDuplicateMessageIdsBeforeSaving() {
        String firstId = "00000000-0000-0000-0000-000000000001";
        String secondId = "00000000-0000-0000-0000-000000000002";
        assertTrue(MailService.validMessageRows(java.util.List.of(java.util.Map.of("id", firstId))));
        assertTrue(MailService.validMessageRows(java.util.List.of()));
        assertFalse(MailService.validMessageRows("not-a-list"));
        assertFalse(MailService.validMessageRows(java.util.List.of("malformed-row")));
        assertFalse(MailService.validMessageRows(java.util.List.of(java.util.Map.of("id", "not-a-uuid"))));
        assertFalse(MailService.validMessageRows(java.util.Arrays.asList(java.util.Map.of("id", firstId), null)));
        assertFalse(MailService.validMessageRows(java.util.List.of(
                java.util.Map.of("id", firstId), java.util.Map.of("id", firstId))));
        assertTrue(MailService.validMessageRows(java.util.List.of(
                java.util.Map.of("id", firstId), java.util.Map.of("id", secondId))));
    }

    @Test
    void sourceMailEscrowRecoveryIsDeterministicAcrossCrashWindows() {
        assertEquals("abort", MailService.recoveryOutcome("prepared", false));
        assertEquals("abort", MailService.recoveryOutcome("prepared", true));
        assertEquals("abort", MailService.recoveryOutcome("marked", true));
        assertEquals("committed", MailService.recoveryOutcome("marked", false));
        assertEquals("committed", MailService.recoveryOutcome("claim-prepared", false));
        assertEquals("claimed", MailService.recoveryOutcome("claim-prepared", true));
        assertEquals("committed", MailService.recoveryOutcome("claim-added", false));
        assertEquals("claimed", MailService.recoveryOutcome("claim-added", true));
        assertEquals("pending", MailService.recoveryOutcome("committed", false));
        assertEquals("claimed", MailService.recoveryOutcome("committed", true));
        assertEquals("clean", MailService.recoveryOutcome("claimed", true));
        assertEquals("clean", MailService.recoveryOutcome("aborted", true));
        assertEquals("clean", MailService.recoveryOutcome("aborted", false));
        assertTrue(MailService.terminalAttachmentState("claimed"));
        assertTrue(MailService.terminalAttachmentState("aborted"));
        assertFalse(MailService.terminalAttachmentState("committed"));
        assertEquals("invalid", MailService.recoveryOutcome("unknown", false));
        assertEquals("invalid", MailService.recoveryOutcome(null, false));
        assertEquals("clean", MailService.recoveryOutcome("claimed", false));
        assertTrue(MailService.removeDeathDropForRecovery("marked"));
        assertTrue(MailService.removeDeathDropForRecovery("committed"));
        assertTrue(MailService.removeDeathDropForRecovery("claim-prepared"));
        assertTrue(MailService.removeDeathDropForRecovery("claim-added"));
        assertFalse(MailService.removeDeathDropForRecovery("prepared"));
        assertFalse(MailService.removeDeathDropForRecovery("claimed"));
    }

    @Test
    void sourceMailBlocksMarkedItemsInCurrentSlotCursorAndNumberKeyHotbarPaths() {
        assertTrue(MailService.blocksMarkedInventoryClick(true, false, false));
        assertTrue(MailService.blocksMarkedInventoryClick(false, true, false));
        assertTrue(MailService.blocksMarkedInventoryClick(false, false, true));
        assertTrue(MailService.blocksMarkedInventoryClick(true, true, true));
        assertFalse(MailService.blocksMarkedInventoryClick(false, false, false));
    }

    @Test
    void sourceMailSanitizesControlCharactersAndBoundsStoredText() {
        assertEquals("hello\nworld", MailService.bounded("hello" + (char) 0 + "\nworld", 20));
        assertEquals("abc", MailService.bounded("abcdef", 3));
        assertEquals("", MailService.bounded(null, 20));
    }

    @Test
    void sourceMailCooldownCannotBeBypassedByReloadAndUsesMonotonicElapsedTime() {
        long cooldown = java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
        long sentAt = 10_000_000_000L;

        assertEquals(0L, MailService.cooldownRemainingNanos(null, sentAt, cooldown));
        assertEquals(cooldown, MailService.cooldownRemainingNanos(sentAt, sentAt, cooldown));
        assertEquals(java.util.concurrent.TimeUnit.SECONDS.toNanos(15),
                MailService.cooldownRemainingNanos(sentAt, sentAt + java.util.concurrent.TimeUnit.SECONDS.toNanos(15), cooldown));
        assertEquals(0L, MailService.cooldownRemainingNanos(sentAt, sentAt + cooldown, cooldown));
        assertEquals(0L, MailService.cooldownRemainingNanos(sentAt, sentAt + cooldown + 1L, cooldown));
        assertEquals(cooldown, MailService.cooldownRemainingNanos(sentAt, sentAt - 1L, cooldown));
        assertEquals(0L, MailService.cooldownRemainingNanos(sentAt, sentAt, 0L));
    }

}
