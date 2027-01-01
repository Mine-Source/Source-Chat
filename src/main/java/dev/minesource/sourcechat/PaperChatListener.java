package dev.minesource.sourcechat;

import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.chat.SignedMessage;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Corazón del plugin: canales, filtros, cosméticos, formato, tokens, menciones, ignorados, espía y Discord. */
final class PaperChatListener implements Listener {

    /** Acepta cualquier nombre (premium, no premium, Bedrock con "." delante, apodos). Se resuelve contra los destinatarios. */
    private static final Pattern MENTION = Pattern.compile("@([\\p{L}\\p{N}_.*\\-]{2,32})");

    private record PreparedChat(Settings settings, Player player, UUID id, Profile profile,
                                String plain, boolean bypassFilter, Channel channel, boolean restricted,
                                Filters filters, boolean filterWork,
                                Filters.RulePreparation rulePreparation) {
        boolean filtersChanged(Filters current) {
            return filters != current;
        }
    }

    private final SourceChat plugin;
    private final Map<UUID, Long> lastTime = new ConcurrentHashMap<>();
    private final Map<UUID, String> lastText = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Long>> channelLast = new ConcurrentHashMap<>();
    private final Set<String> warnedRegexBudget = ConcurrentHashMap.newKeySet();

    PaperChatListener(SourceChat plugin) {
        this.plugin = plugin;
    }

    private static final java.time.format.DateTimeFormatter CHAT_TIME_FORMAT =
            java.time.format.DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final long CHAT_ASYNC_BUDGET_SECONDS = 5L;
    private static final long CHAT_RULE_EVALUATION_TIMEOUT_SECONDS = 2L;

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        if (Bukkit.isPrimaryThread()) {
            handleChat(e);
            return;
        }
        handleAsyncChat(e);
    }

    /**
     * The event remains inside this listener until preparation, worker evaluation and
     * the main-thread event commit have all completed. The gate serializes timeouts with
     * event mutations so a queued main-thread task can never mutate a returned event.
     */
    private void handleAsyncChat(AsyncChatEvent event) {
        long handlerStarted = System.nanoTime();
        long waitStarted = handlerStarted;
        long deadline = handlerStarted
                + java.util.concurrent.TimeUnit.SECONDS.toNanos(CHAT_ASYNC_BUDGET_SECONDS);
        ChatEventGate gate = new ChatEventGate();
        java.util.concurrent.Future<PreparedChat> preparationTask = null;
        java.util.concurrent.Future<Filters.RuleEvaluation> evaluationTask = null;
        java.util.concurrent.Future<Void> completionTask = null;
        ChatRuleExecutor activeExecutor = null;
        boolean waitingForRuleEvaluation = false;

        try {
            preparationTask = scheduleMain(gate, () -> prepareChatMeasured(event), false);
            PreparedChat prepared = preparationTask.get(remainingNanos(deadline), java.util.concurrent.TimeUnit.NANOSECONDS);
            if (prepared == null) {
                gate.close();
                return;
            }

            Filters.RuleEvaluation evaluation = null;
            if (prepared.filterWork()
                    && prepared.rulePreparation() != null
                    && prepared.rulePreparation().evaluateRules()) {
                activeExecutor = plugin.chatRuleExecutor();
                if (activeExecutor == null || !plugin.isChatRuleExecutorAvailable()) {
                    throw new java.util.concurrent.RejectedExecutionException(
                            "Chat rule executor is unavailable");
                }
                // The worker receives only immutable text and the immutable snapshot.
                // Never capture PreparedChat, Player, AsyncChatEvent, or Bukkit services here.
                evaluationTask = activeExecutor.submit(prepared.plain(), prepared.rulePreparation().snapshot());
                waitingForRuleEvaluation = true;
                evaluation = evaluationTask.get(Math.min(
                        java.util.concurrent.TimeUnit.SECONDS.toNanos(CHAT_RULE_EVALUATION_TIMEOUT_SECONDS),
                        remainingNanos(deadline)), java.util.concurrent.TimeUnit.NANOSECONDS);
                waitingForRuleEvaluation = false;
            }

            Filters.RuleEvaluation completedEvaluation = evaluation;
            completionTask = scheduleMain(gate, () -> {
                finishChatPipeline(event, prepared, completedEvaluation);
                // The commit may start before the deadline but finish after it.
                // Cancel while still holding the gate, before the event can return.
                if (ChatEventGate.deadlineExceeded(deadline)) {
                    event.setCancelled(true);
                    plugin.getLogger().warning(
                            "El commit principal del chat superó el presupuesto global; mensaje cancelado por seguridad.");
                }
                return null;
            }, true);
            completionTask.get(remainingNanos(deadline), java.util.concurrent.TimeUnit.NANOSECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            cancelEventAndLog(gate, event, "Se interrumpió el procesamiento asíncrono del chat.", ex);
        } catch (java.util.concurrent.TimeoutException ex) {
            if (waitingForRuleEvaluation && activeExecutor != null) activeExecutor.recordTimeout();
            cancelEventAndLog(gate, event, "Se agotó el tiempo para verificar el chat; mensaje cancelado por seguridad.", ex);
        } catch (java.util.concurrent.ExecutionException ex) {
            cancelEventAndLog(gate, event, "Falló una fase del procesamiento asíncrono; mensaje cancelado por seguridad.", ex.getCause());
        } catch (java.util.concurrent.RejectedExecutionException | java.util.concurrent.CancellationException ex) {
            cancelEventAndLog(gate, event, "El procesamiento del chat fue rechazado o cancelado; mensaje bloqueado por seguridad.", ex);
        } catch (RuntimeException ex) {
            cancelEventAndLog(gate, event, "Error inesperado al procesar el chat; mensaje bloqueado por seguridad.", ex);
        } finally {
            if (!gate.isClosed()) {
                gate.cancel(() -> event.setCancelled(true));
            }
            if (preparationTask != null && !preparationTask.isDone()) preparationTask.cancel(false);
            if (evaluationTask != null && !evaluationTask.isDone()) evaluationTask.cancel(true);
            if (completionTask != null && !completionTask.isDone()) completionTask.cancel(false);
            plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.ASYNC_WAIT,
                    System.nanoTime() - waitStarted);
            plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.HANDLER_TOTAL,
                    System.nanoTime() - handlerStarted);
        }
    }

    private static long remainingNanos(long deadline) throws java.util.concurrent.TimeoutException {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0L) throw new java.util.concurrent.TimeoutException("Chat event time budget exhausted");
        return remaining;
    }

    private <T> java.util.concurrent.Future<T> scheduleMain(
            ChatEventGate gate, java.util.concurrent.Callable<T> action, boolean closeAfter) {
        long queuedAt = System.nanoTime();
        return Bukkit.getScheduler().callSyncMethod(plugin, () ->
                gate.run(() -> {
                    plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.SCHEDULER_QUEUE,
                            System.nanoTime() - queuedAt);
                    return action.call();
                }, closeAfter));
    }

    private void cancelEventAndLog(ChatEventGate gate, AsyncChatEvent event, String message, Throwable cause) {
        boolean cancelled = gate.cancel(() -> event.setCancelled(true));
        if (!cancelled) return; // The main-thread commit already completed before the timeout observed the gate.
        if (cause == null) {
            plugin.getLogger().warning(message);
        } else {
            plugin.getLogger().log(java.util.logging.Level.WARNING, message, cause);
        }
    }

    private void handleChat(AsyncChatEvent e) {
        long started = System.nanoTime();
        try {
            handleChatPipeline(e);
        } finally {
            plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.HANDLER_TOTAL,
                    System.nanoTime() - started);
        }
    }

    private PreparedChat prepareChat(AsyncChatEvent e) {
        Settings s = plugin.settings();
        if (!s.chatEnabled()) return null;

        final Player p = e.getPlayer();
        final UUID id = plugin.profiles().id(p);
        final Profile me = plugin.profiles().get(id);
        String plain = PlainTextComponentSerializer.plainText().serialize(e.message());

        // 0) ¿Está respondiendo a un menú (apodo, lista rápida...)?
        if (plugin.prompts().handle(p, plain)) {
            e.setCancelled(true);
            return null;
        }

        // 1) Silencio, chat oculto y chat bloqueado.
        if (me.muted()) {
            e.setCancelled(true);
            String muteTime = me.muteUntil == Long.MAX_VALUE
                    ? plugin.settings().raw(p, "time-permanent")
                    : Durations.format(me.muteUntil - System.currentTimeMillis());
            plugin.messageService().send(p, MessageRequests.muted(muteTime, me.muteReason));
            return null;
        }
        if (!me.chat) {
            e.setCancelled(true);
            plugin.messageService().send(p, MessageRequest.prefixed("chat-hidden-self"));
            return null;
        }
        boolean bypassFilter = p.hasPermission("sourcechat.bypass.filter");
        if (plugin.state().locked && !p.hasPermission("sourcechat.bypass.lock")) {
            e.setCancelled(true);
            plugin.messageService().send(p, MessageRequest.prefixed("chat-locked"));
            return null;
        }

        Extras xt = plugin.extras();
        if (xt != null && !bypassFilter) {
            if (xt.antibotBlocked(p)) {
                e.setCancelled(true);
                plugin.messageService().send(p, MessageRequest.prefixed("antibot-chat"));
                return null;
            }
            long left = xt.newbieChatLeft(p);
            if (left > 0) {
                e.setCancelled(true);
                plugin.messageService().send(p, MessageRequest.prefixed("newbie-chat")
                        .with(MessageRequest.Argument.untrustedText("time", Durations.format(left * 1000L))));
                return null;
            }
        }

        // 2) Canal (atajo tipo "!" o canal activo del jugador).
        Channel picked = null;
        for (Channel c : s.channels().values()) {
            String sc = c.shortcut();
            if (!sc.isEmpty() && plain.length() > sc.length() && plain.startsWith(sc)
                    && !plain.startsWith(sc + sc) && c.canUse(p)) {
                picked = c;
                plain = plain.substring(sc.length()).stripLeading();
                break;
            }
        }
        // 2b) Conversación privada automática (/conv): lo que escribe va a esa persona. Un atajo de canal la omite.
        if (picked == null && me.conv != null) {
            e.setCancelled(true);
            final UUID partnerId = me.conv;
            final String pm = plain;
            // La búsqueda del jugador y el envío van en el hilo principal (la API de Bukkit no es segura desde el chat asíncrono).
            Bukkit.getScheduler().runTask(plugin, () -> {
                Player partner = Bukkit.getPlayer(partnerId);
                if (partner == null || !partner.isOnline()) {
                    me.conv = null;
                    plugin.messageService().send(p, MessageRequest.prefixed("conv-off"));
                } else {
                    plugin.commands().whisper(p, partner, pm);
                }
            });
            return null;
        }
        if (picked == null) {
            picked = s.channel(me.channel);
            if (!picked.canUse(p)) picked = s.channel(null);
        }
        final Channel ch = picked;
        final boolean restricted = ch.radius() >= 0 || ch.worldOnly() || !ch.permission().isEmpty()
                || !ch.worlds().isEmpty() || s.worldChatFor(ch.id());

        // 2c) Silencio por canal y enfriamiento propio del canal.
        long chMute = me.channelMutedUntil(ch.id());
        if (chMute > 0) {
            e.setCancelled(true);
            String left = chMute == Long.MAX_VALUE ? s.raw(p, "time-permanent") : Durations.format(chMute - System.currentTimeMillis());
            MessageRequest mutedChannelNotice = MessageRequest.prefixed("channel-muted")
                    .with(MessageRequest.Argument.untrustedText("channel", ch.id()))
                    .with(MessageRequest.Argument.trustedMarkup("time", left));
            plugin.messageService().send(p, mutedChannelNotice);
            return null;
        }
        if (ch.cooldown() > 0 && !p.hasPermission("sourcechat.bypass.filter")) {
            long nowC = System.currentTimeMillis();
            Map<String, Long> playerChannelTimes = channelLast.computeIfAbsent(id, ignored -> new ConcurrentHashMap<>());
            Long lc = playerChannelTimes.get(ch.id());
            if (lc != null && nowC - lc < ch.cooldown() * 1000L) {
                e.setCancelled(true);
                plugin.messageService().send(p, MessageRequest.prefixed("cooldown")
                        .with(MessageRequest.Argument.untrustedText("seconds",
                                String.valueOf((ch.cooldown() * 1000L - (nowC - lc)) / 1000 + 1))));
                return null;
            }
            playerChannelTimes.put(ch.id(), nowC);
        }

        Filters filters = null;
        boolean filterWork = false;
        Filters.RulePreparation rulePreparation = null;
        if (!bypassFilter) {
            filters = plugin.filters();
            filterWork = filters != null && filters.hasChatWork(p);
            if (filterWork) {
                try {
                    rulePreparation = filters.prepareRuleEvaluation(
                            p, plain, Filters.MODULES, false, null, restricted);
                } catch (RuntimeException ex) {
                    plugin.failModule("filters", ex);
                    e.setCancelled(true);
                    try {
                        plugin.messageService().send(p, MessageRequest.prefixed("blocked"));
                    } catch (RuntimeException ignored) {
                        p.sendMessage(Component.text("Este mensaje no se pudo verificar y fue bloqueado por seguridad."));
                    }
                    return null;
                }
            }
        }
        return new PreparedChat(s, p, id, me, plain, bypassFilter, ch, restricted,
                filters, filterWork, rulePreparation);
    }

    private PreparedChat prepareChatMeasured(AsyncChatEvent event) {
        long started = System.nanoTime();
        try {
            return prepareChat(event);
        } finally {
            plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.PREPARE_CONTEXT,
                    System.nanoTime() - started);
        }
    }

    private void handleChatPipeline(AsyncChatEvent e) {
        PreparedChat prepared = prepareChatMeasured(e);
        if (prepared == null) return;
        Filters.RuleEvaluation evaluation = null;
        if (prepared.filterWork() && prepared.rulePreparation() != null
                && prepared.rulePreparation().evaluateRules()) {
            evaluation = prepared.filters().evaluatePreparedRules(
                    prepared.plain(), prepared.rulePreparation().snapshot());
        }
        finishChatPipeline(e, prepared, evaluation);
    }

    private void finishChatPipeline(AsyncChatEvent e, PreparedChat prepared,
                                    Filters.RuleEvaluation evaluation) {
        Settings s = prepared.settings();
        Player p = prepared.player();
        UUID id = prepared.id();
        Profile me = prepared.profile();
        String plain = prepared.plain();
        boolean bypassFilter = prepared.bypassFilter();
        Channel ch = prepared.channel();
        boolean restricted = prepared.restricted();
        // 3) Filtros: el snapshot se preparó antes; solo la evaluación pura puede ir a un worker.
        if (!bypassFilter) {
            long filterCommitStarted = System.nanoTime();
            try {
                if (prepared.filtersChanged(plugin.filters())) {
                    e.setCancelled(true);
                    plugin.messageService().send(p, MessageRequest.prefixed("filter-reload-retry"));
                    return;
                }
                if (prepared.filterWork()) {
                    Filters fl = prepared.filters();
                    Filters.RulePreparation preparation = prepared.rulePreparation();
                    Filters.Verdict fv;
                    try {
                        if (preparation == null) {
                            throw new IllegalStateException("Missing prepared filter context");
                        }
                        if (preparation.evaluateRules()) {
                            if (evaluation == null) {
                                throw new IllegalStateException("Missing pure rule evaluation result");
                            }
                            fv = fl.completeRuleEvaluation(p, preparation, evaluation, null, restricted);
                        } else {
                            fv = preparation.immediateVerdict();
                        }
                    } catch (RuntimeException ex) {
                        plugin.failModule("filters", ex);
                        e.setCancelled(true);
                        try {
                            plugin.messageService().send(p, MessageRequest.prefixed("blocked"));
                        } catch (RuntimeException ignored) {
                            p.sendMessage(Component.text("Este mensaje no se pudo verificar y fue bloqueado por seguridad."));
                        }
                        return;
                    }
                    if (fv != null) {
                        if (fv.blocked()) {
                            e.setCancelled(true);
                            if (fv.message() != null) plugin.messageService().send(p, fv.message());
                            else plugin.messageService().send(p, MessageRequest.prefixed("blocked"));
                            return;
                        }
                        plain = fv.text();
                        if (plain.isBlank()) {
                            e.setCancelled(true);
                            return;
                        }
                    }
                }
                long now = System.currentTimeMillis();
                long wait = Math.max(s.cooldownMs(), plugin.state().slowSeconds * 1000L);
                Long last = lastTime.get(id);
                if (last != null && now - last < wait) {
                    e.setCancelled(true);
                    double left = (wait - (now - last)) / 1000.0;
                    plugin.messageService().send(p, MessageRequest.prefixed("cooldown")
                            .with(MessageRequest.Argument.untrustedText("seconds", String.format(Locale.ROOT, "%.1f", left))));
                    return;
                }
                String prev = lastText.get(id);
                if (s.blockDupes() && prev != null && prev.equalsIgnoreCase(plain)) {
                    e.setCancelled(true);
                    plugin.messageService().send(p, MessageRequest.prefixed("duplicate"));
                    return;
                }
                int[] legacyRegexBudget = {50_000 + Math.min(plain.length(), 4096) * 200};
                for (Pattern pt : s.blocked()) {
                    List<String> matches = Settings.findAllWithinBudget(pt, plain, legacyRegexBudget);
                    if (matches == null) {
                        warnRegexBudget(pt);
                        e.setCancelled(true);
                        plugin.messageService().send(p, MessageRequest.prefixed("blocked"));
                        return;
                    }
                    if (!matches.isEmpty()) {
                        e.setCancelled(true);
                        plugin.messageService().send(p, MessageRequest.prefixed("blocked"));
                        return;
                    }
                }
                if (!p.hasPermission("sourcechat.bypass.links")) {
                    Boolean badLink = hasBadLink(plain, s, legacyRegexBudget);
                    if (badLink == null) {
                        warnRegexBudget(s.linkPattern());
                        e.setCancelled(true);
                        plugin.messageService().send(p, MessageRequest.prefixed("blocked"));
                        return;
                    }
                    if (badLink) {
                        e.setCancelled(true);
                        plugin.messageService().send(p, MessageRequest.prefixed("link-blocked"));
                        return;
                    }
                }
                if (s.floodPattern() != null) {
                    plain = s.floodPattern().matcher(plain).replaceAll(s.floodReplacement());
                }
                plain = fixCaps(plain, s);
                Pattern uni = s.unicodeAllowed();
                if (uni != null) {
                    StringBuilder sb = new StringBuilder(plain.length());
                    boolean removed = false;
                    for (int i = 0; i < plain.length(); ) {
                        int cp = plain.codePointAt(i);
                        i += Character.charCount(cp);
                        Boolean allowed = Settings.matchesWithinBudget(uni, new String(Character.toChars(cp)), legacyRegexBudget);
                        if (allowed == null) {
                            warnRegexBudget(uni);
                            e.setCancelled(true);
                            plugin.messageService().send(p, MessageRequest.prefixed("blocked"));
                            return;
                        }
                        if (allowed) sb.appendCodePoint(cp);
                        else removed = true;
                    }
                    if (removed && s.unicodeBlock()) {
                        e.setCancelled(true);
                        plugin.messageService().send(p, MessageRequest.prefixed("unicode-blocked"));
                        return;
                    }
                    plain = sb.toString();
                }
            } finally {
                plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.FILTER_COMMIT,
                        System.nanoTime() - filterCommitStarted);
            }
        }
        if (plain.isBlank()) {
            e.setCancelled(true);
            return;
        }
        lastTime.put(id, System.currentTimeMillis());
        lastText.put(id, plain);

        // 4) Emojis (:smile: -> ☺).
        if (p.hasPermission("sourcechat.emoji")) {
            for (Map.Entry<String, String> en : s.emojis().entrySet()) {
                if (plain.contains(en.getKey())) plain = plain.replace(en.getKey(), en.getValue());
            }
        }
        final String text = plain;

        // 5) Una conversación activa conserva el control de la respuesta antes de los minijuegos.
        long automationStarted = System.nanoTime();
        try {
            ChatBots bots = plugin.chatBots();
            if (bots != null && bots.hasActiveSession(p) && bots.respond(p, text)) {
                e.setCancelled(true);
                return;
            }
            // Los intentos de minijuego tienen prioridad sobre las nuevas respuestas FAQ.
            final GameManager games = plugin.games();
            boolean gameAttempt = games != null && games.interested(text);
            if (gameAttempt) {
                Bukkit.getScheduler().runTask(plugin, () -> games.attempt(p, text));
            } else if (bots != null && bots.respond(p, text)) {
                e.setCancelled(true);
                return;
            }
        } finally {
            plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.AUTOMATION,
                    System.nanoTime() - automationStarted);
        }

        // 6) Render: cosméticos, tokens, menciones y formato.
        long formatStarted = System.nanoTime();
        final String style = Cosmo.chatStyle(p);
        final Component prefix = Cosmo.slot(p, Cosmo.PREFIX);
        final Component tag = Cosmo.slot(p, Cosmo.TAG);

        // 7) Mensaje: color de chat o estilos permitidos -> tokens -> placeholders propios -> menciones.
        // La gramática (mayúscula inicial / punto final) solo cambia lo que se ve, no lo que valida el minijuego.
        final String shown = bypassFilter ? text : grammar(text, s);
        Component msg = style != null ? Text.SAFE.deserialize(style + Text.MM.escapeTags(shown)) : Text.user(p, shown);
        if (s.module("tokens")) {
            try {
                msg = plugin.tokens().process(p, msg, text);
            } catch (RuntimeException ex) {
                plugin.failModule("tokens", ex);
            }
        }
        for (Settings.Custom cu : s.customs()) {
            if (!cu.permission().isEmpty() && !p.hasPermission(cu.permission())) continue;
            msg = msg.replaceText(TextReplacementConfig.builder().matchLiteral(cu.trigger())
                    .replacement(customComponent(cu)).build());
        }
        Set<Player> mentioned = ConcurrentHashMap.newKeySet();
        boolean everyone = false;
        if (s.module("mentions")) {
            Map<String, Player> candidates = new java.util.HashMap<>();
            for (Audience a : e.viewers()) {
                if (!(a instanceof Player v)) continue;
                candidates.put(v.getName().toLowerCase(Locale.ROOT), v);
                Profile vp = plugin.profiles().of(v);
                if (vp.nick != null) candidates.putIfAbsent(plugin.names().plainName(v, vp).toLowerCase(Locale.ROOT).replace(' ', '_'), v);
            }
            everyone = p.hasPermission("sourcechat.mention.everyone");
            final boolean allowAll = everyone;
            final boolean[] hitAll = {false};
            msg = highlightMentions(msg, mentioned, candidates, allowAll, hitAll, s);
            everyone = hitAll[0];
            if (everyone) {
                for (Audience a : e.viewers()) if (a instanceof Player v && !v.equals(p)) mentioned.add(v);
            }
        }
        final Component body = msg;

        // 8) Formato (del canal o por permiso) + PlaceholderAPI.
        Settings.Format f = s.formatFor(p);
        String fmt = ch.format().isEmpty() ? f.format() : ch.format();
        if (plugin.papi()) fmt = PapiHook.safe(p, fmt);
        fmt = Text.legacyToMini(fmt);
        final String hhmm = java.time.LocalTime.now().format(CHAT_TIME_FORMAT);
        final Component line = Text.MM.deserialize(fmt, TagResolver.resolver(
                Placeholder.parsed("player", p.getName()),
                Placeholder.component("displayname", plugin.names().name(p, me)),
                Placeholder.component("channel", ch.display().isEmpty() ? Component.empty() : Text.MM.deserialize(ch.display())),
                Placeholder.component("prefix", prefix),
                Placeholder.component("tag", tag),
                Placeholder.unparsed("world", p.getWorld().getName()),
                Placeholder.unparsed("radius", ch.radius() >= 0 ? String.valueOf(ch.radius()) : ""),
                Placeholder.unparsed("time", hhmm),
                Placeholder.component("message", body)));
        final long messageId = plugin.chatLog().nextId();
        final ChatLog chatLog = plugin.chatLog();
        e.message(body);
        // Quien tiene sourcechat.delete ve un botón [✖] al final para eliminar el mensaje.
        e.renderer((source, name, message, viewer) -> {
            long viewerRenderStarted = System.nanoTime();
            try {
                return viewer instanceof Player v && v.hasPermission("sourcechat.delete")
                        ? line.append(deleteButton(messageId, v)) : line;
            } finally {
                plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.RENDER,
                        System.nanoTime() - viewerRenderStarted);
            }
        });
        plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.FORMAT_SETUP,
                System.nanoTime() - formatStarted);

        // 9) Destinatarios: permiso del canal, radio/mundo, chat oculto e ignorados.
        long audienceStarted = System.nanoTime();
        final boolean bypassIgnore = p.hasPermission("sourcechat.bypass.ignore");
        final var origin = p.getLocation();
        final boolean worldSplit = s.worldChatFor(ch.id()) && !p.hasPermission("sourcechat.worldchat.bypass");
        final String senderGroup = worldSplit ? s.worldGroup(origin.getWorld().getName()) : null;
        e.viewers().removeIf(a -> {
            if (!(a instanceof Player v) || v.equals(p)) return false;
            if (!ch.canUse(v)) return true;
            if (worldSplit && !v.hasPermission("sourcechat.worldchat.bypass")
                    && !senderGroup.equals(s.worldGroup(v.getWorld().getName()))) return true;
            if (ch.worldOnly() || ch.radius() >= 0) {
                if (!v.getWorld().equals(origin.getWorld())) return true;
                if (ch.radius() >= 0 && v.getLocation().distanceSquared(origin) > (double) ch.radius() * ch.radius()) {
                    return true;
                }
            }
            Profile vp = plugin.profiles().of(v);
            return !vp.chat || (!bypassIgnore && vp.ignored.contains(id));
        });
        plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.AUDIENCE,
                System.nanoTime() - audienceStarted);

        long deliveryStarted = System.nanoTime();
        final SignedMessage.Signature signature = e.signedMessage().signature();
        final Set<UUID> viewerIds = new java.util.HashSet<>();
        for (Audience a : e.viewers()) if (a instanceof Player vp) viewerIds.add(vp.getUniqueId());
        // La visibilidad se conserva en el historial para exigir permiso específico al consultarlo/borrarlo.
        MessageDocument logLine = toLogDocument(line);
        plugin.chatLog().add(new ChatLog.Entry(messageId, System.currentTimeMillis(), p.getUniqueId(), p.getName(), ch.id(),
                text, logLine, viewerIds, signature == null ? null : viewer -> viewer.deleteMessage(signature), restricted));

        // Los canales restringidos no se escriben en logs locales salvo opt-in explícito.
        Logs lg = plugin.logs();
        if (lg != null) lg.chat(p, ch.id(), text, restricted);

        // 10) Espías (solo en canales restringidos), menciones y Discord.
        final Set<Audience> viewers = e.viewers();
        final List<Player> spies = new ArrayList<>();
        if (restricted) {
            for (UUID u : plugin.state().spies) {
                Player sp = Bukkit.getPlayer(u);
                if (sp != null && !sp.equals(p) && !viewers.contains(sp)) spies.add(sp);
            }
        }
        mentioned.removeIf(t -> !viewers.contains(t));

        if (!mentioned.isEmpty() || !spies.isEmpty()) {
            // finishChatPipeline always runs on the primary thread (directly or through
            // scheduleMain). Deliver now instead of queueing another one-tick task per
            // mention/spy batch; this keeps notifications ordered with the chat commit.
            mentioned.forEach(t -> notifyMention(p, t));
            for (Player sp : spies) {
                MessageRequest spyNotice = MessageRequest.of("spy-chat")
                        .with(MessageRequest.Argument.untrustedText("channel", ch.id()))
                        .with(MessageRequest.Argument.untrustedText("player", p.getName()))
                        .with(MessageRequest.Argument.untrustedText("message", text));
                plugin.messageService().send(sp, spyNotice);
            }
        }
        Discord discord = plugin.discord();
        boolean discordChannelSelected = s.discordChannels().contains(ch.id());
        boolean includeRestrictedInDiscord = plugin.getConfig().getBoolean("discord.include-restricted", false);
        if (discord != null && shouldForwardToDiscord(discordChannelSelected, restricted, includeRestrictedInDiscord)) {
            discord.send(p.getName(), text);
        }
        plugin.chatPipelineMetrics().record(ChatPipelineMetrics.Stage.DELIVERY,
                System.nanoTime() - deliveryStarted);
    }

    static boolean shouldForwardToDiscord(boolean selectedChannel, boolean restricted, boolean includeRestricted) {
        return selectedChannel && (!restricted || includeRestricted);
    }

    private Boolean hasBadLink(String text, Settings s, int[] budget) {
        if (!s.antiLink()) return false;
        List<String> matches = Settings.findAllWithinBudget(s.linkPattern(), text, budget);
        if (matches == null) return null;
        for (String match : matches) {
            String host = match.toLowerCase(Locale.ROOT);
            int scheme = host.indexOf("://");
            if (scheme >= 0) host = host.substring(scheme + 3);
            int slash = host.indexOf('/');
            if (slash >= 0) host = host.substring(0, slash);
            if (host.startsWith("www.")) host = host.substring(4);
            boolean allowed = false;
            for (String w : s.linkWhitelist()) {
                if (host.equals(w) || host.endsWith("." + w)) {
                    allowed = true;
                    break;
                }
            }
            if (!allowed) return true;
        }
        return false;
    }

    private void warnRegexBudget(Pattern pattern) {
        if (pattern != null && warnedRegexBudget.add(pattern.pattern())) {
            plugin.getLogger().warning("Regex de chat '" + pattern.pattern()
                    + "' agotó el presupuesto de análisis; los mensajes que la activen se bloquearán por seguridad.");
        }
    }

    /**
     * Resuelve @nombre SOLO entre los destinatarios del mensaje (sin llamar a la API de Bukkit desde el hilo asíncrono).
     * Funciona con nombres no premium, Bedrock (.Nombre), apodos y prefijos únicos; admite @everyone si hay permiso.
     */
    private static TextColor mentionColor(String configured) {
        TextColor color = TextColor.fromHexString(configured);
        return color != null ? color : NamedTextColor.AQUA;
    }

    private Component customComponent(Settings.Custom custom) {
        Component component = Text.MM.deserialize(custom.text());
        if (!custom.hover().isEmpty()) {
            component = component.hoverEvent(HoverEvent.showText(Text.MM.deserialize(custom.hover())));
        }
        if (!custom.clickAction().isEmpty() && !custom.clickValue().isEmpty()) {
            try {
                ClickEvent click = switch (custom.clickAction().toLowerCase(Locale.ROOT)) {
                    case "open_url" -> ClickEvent.openUrl(custom.clickValue());
                    case "run_command" -> ClickEvent.runCommand(custom.clickValue());
                    case "suggest_command" -> ClickEvent.suggestCommand(custom.clickValue());
                    case "copy_to_clipboard", "copy" -> ClickEvent.copyToClipboard(custom.clickValue());
                    default -> null;
                };
                if (click != null) component = component.clickEvent(click);
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Acción click inválida en custom-placeholders: "
                        + custom.clickAction() + " " + custom.clickValue());
            }
        }
        return component;
    }

    private Component highlightMentions(Component msg, Set<Player> out, Map<String, Player> candidates,
                                        boolean allowAll, boolean[] hitAll, Settings s) {
        return msg.replaceText(TextReplacementConfig.builder().match(MENTION).replacement((mr, b) -> {
            String word = mr.group(1);
            // Los signos al final ("@Steve." / "@Steve-") no forman parte del nombre.
            String rest = "";
            Player t = null;
            boolean all = false;
            while (true) {
                String key = word.toLowerCase(Locale.ROOT);
                if (allowAll && s.mentionEveryone().contains(key)) {
                    all = true;
                    break;
                }
                t = candidates.get(key);
                if (t == null && s.mentionPartial() && key.length() >= 3) {
                    Player found = null;
                    int n = 0;
                    for (Map.Entry<String, Player> en : candidates.entrySet()) {
                        if (en.getKey().startsWith(key)) {
                            found = en.getValue();
                            n++;
                        }
                    }
                    if (n == 1) t = found;
                }
                if (t != null || word.length() <= 2) break;
                char last = word.charAt(word.length() - 1);
                if (last != '.' && last != '-' && last != '*' && last != '_') break;
                rest = last + rest;
                word = word.substring(0, word.length() - 1);
            }
            if (!all && t == null) return b;
            Component shown = Component.text("@" + (all ? word : t.getName()))
                    .color(mentionColor(s.mentionColor())).decorate(TextDecoration.BOLD);
            if (all) hitAll[0] = true;
            else out.add(t);
            return rest.isEmpty() ? shown : shown.append(Component.text(rest).color(null).decoration(TextDecoration.BOLD, false));
        }).build());
    }

    private static String grammar(String text, Settings s) {
        if (text.isEmpty()) return text;
        if (s.grammarCap() && !text.startsWith("/")) {
            int i = 0;
            while (i < text.length() && !Character.isLetter(text.charAt(i)) && !Character.isDigit(text.charAt(i))) i++;
            if (i < text.length() && Character.isLowerCase(text.charAt(i))) {
                text = text.substring(0, i) + Character.toUpperCase(text.charAt(i)) + text.substring(i + 1);
            }
        }
        if (s.grammarDot() && text.length() >= s.grammarMin() && text.indexOf(' ') > 0) {
            char last = text.charAt(text.length() - 1);
            if (Character.isLetterOrDigit(last)) text += ".";
        }
        return text;
    }

    private MessageDocument toLogDocument(Component line) {
        try {
            return MessageDocument.of(new MessageSegment.Placeholder(
                    MessageRequest.Argument.trustedMarkup("line", Text.MM.serialize(line))));
        } catch (RuntimeException serializationFailure) {
            return MessageDocument.of(new MessageSegment.Literal(
                    PlainTextComponentSerializer.plainText().serialize(line)));
        }
    }

    private Component deleteButton(long id, Player viewer) {
        return Component.text(" ✖", NamedTextColor.RED)
                .hoverEvent(HoverEvent.showText(plugin.messages().fmt(viewer, "delete-hover")))
                .clickEvent(ClickEvent.runCommand("/" + plugin.getConfig().getString("chat.delete.command", "sourcechat")
                        + " delmsg " + id));
    }

    private void notifyMention(Player from, Player to) {
        if (from.equals(to)) return;
        Profile tp = plugin.profiles().of(to);
        if (!tp.mentions) return;
        if (tp.ignored.contains(plugin.profiles().id(from)) && !from.hasPermission("sourcechat.bypass.ignore")) return;
        Settings s = plugin.settings();
        plugin.messageService().sendActionBar(to, MessageRequest.of("mention-actionbar")
                .with(MessageRequest.Argument.untrustedText("player", from.getName())));
        plugin.sounds().play(to, "mention");
    }

    private static String fixCaps(String text, Settings s) {
        int letters = 0, upper = 0;
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetter(cp)) {
                letters++;
                if (Character.isUpperCase(cp)) upper++;
            }
        }
        if (letters < s.capsMin() || upper * 100L / letters < s.capsPercent()) return text;

        // Sentence case is easier to read than forcing the entire message to lowercase.
        String lowered = text.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lowered.length();) {
            int cp = lowered.codePointAt(i);
            if (Character.isLetter(cp)) {
                int end = i + Character.charCount(cp);
                return lowered.substring(0, i) + new String(Character.toChars(cp)).toUpperCase(Locale.ROOT)
                        + lowered.substring(end);
            }
            i += Character.charCount(cp);
        }
        return lowered;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = plugin.profiles().id(e.getPlayer());
        lastTime.remove(id);
        lastText.remove(id);
        channelLast.remove(id);
        plugin.profiles().of(e.getPlayer()).conv = null;
        for (Profile other : plugin.profiles().all()) {
            if (e.getPlayer().getUniqueId().equals(other.conv)) other.conv = null;
        }
        plugin.state().spies.remove(e.getPlayer().getUniqueId());
        plugin.state().cmdSpies.remove(e.getPlayer().getUniqueId());
        plugin.state().contentSpies.remove(e.getPlayer().getUniqueId());
        plugin.names().removeTeam(e.getPlayer());
        Cosmo.clear(e.getPlayer());
        if (plugin.filters() != null) plugin.filters().clearContentSpyCache(e.getPlayer().getUniqueId());
        plugin.prompts().clear(e.getPlayer().getUniqueId());
        if (plugin.chatBots() != null) plugin.chatBots().forget(e.getPlayer().getUniqueId());
    }
}
