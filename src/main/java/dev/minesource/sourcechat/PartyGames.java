package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Juegos de grupo en el chat, sin arenas: Patata Caliente (hotpotato) y Sillas Musicales (chairs).
 * Se inician con /chatgame party &lt;hotpotato|chairs&gt; (admin) y los jugadores se unen con el botón del chat.
 * Todo corre en el hilo principal y se limpia al apagar el módulo.
 */
final class PartyGames {

    static final List<String> KINDS = List.of("hotpotato", "chairs");

    private final SourceChat plugin;
    private final GameManager gm;
    private String kind;            // null = sin partida
    private boolean joining;
    private final Set<UUID> alive = new LinkedHashSet<>();
    private final List<BukkitTask> tasks = new ArrayList<>();

    // patata
    private UUID holder;
    private long fuseAt;
    private long passDeadline;
    // sillas
    private boolean music;
    private int chairs;
    private final Set<UUID> seated = new LinkedHashSet<>();

    PartyGames(SourceChat plugin, GameManager gm) {
        this.plugin = plugin;
        this.gm = gm;
    }

    boolean active() {
        return kind != null;
    }

    void stop() {
        for (BukkitTask t : tasks) t.cancel();
        tasks.clear();
        kind = null;
        joining = false;
        alive.clear();
        seated.clear();
        holder = null;
        music = false;
    }

    private Settings st() {
        return plugin.settings();
    }

    private void later(long ticks, Runnable r) {
        final String k = kind;
        final BukkitTask[] ref = new BukkitTask[1];
        ref[0] = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            tasks.remove(ref[0]); // no acumular tareas ya ejecutadas durante partidas largas
            if (kind != null && kind.equals(k)) r.run();
        }, ticks);
        tasks.add(ref[0]);
    }

    private void broadcast(String key, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... r) {
        for (Player p : Bukkit.getOnlinePlayers()) p.sendMessage(plugin.messages().fmt(p, key, r));
    }

    private int minPlayers() {
        return Math.max(2, gm.gc().getInt("party.min-players", 3));
    }

    /** Abre la fase de inscripción. Devuelve false si ya hay una partida de chat o de grupo. */
    boolean start(String k) {
        if (kind != null || gm.active() || gm.voting() || !KINDS.contains(k)) return false;
        kind = k;
        joining = true;
        alive.clear();
        int secs = Math.max(5, gm.gc().getInt("party.join-seconds", 25));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(plugin.messages().fmt(p, "party-announce", Placeholder.parsed("title", st().raw(p, "party-title-" + k)),
                    Placeholder.unparsed("seconds", String.valueOf(secs)),
                    Placeholder.component("button", button(p, "party-join-button", "/chatgame join", "party-join-hover"))));
            plugin.sounds().play(p, "game-start");
        }
        later(secs * 20L, this::begin);
        return true;
    }

    private Component button(Player p, String textKey, String cmd, String hoverKey) {
        return Component.text(st().raw(p, textKey)).clickEvent(ClickEvent.runCommand(cmd))
                .hoverEvent(HoverEvent.showText(Component.text(st().raw(p, hoverKey))));
    }

    boolean join(Player p) {
        if (kind == null || !joining) {
            plugin.messageService().send(p, MessageRequest.prefixed("party-none"));
            return false;
        }
        if (!alive.add(p.getUniqueId())) {
            plugin.messageService().send(p, MessageRequest.prefixed("party-already"));
            return false;
        }
        plugin.sounds().play(p, "success");
        plugin.messageService().send(p, MessageRequest.prefixed("party-joined")
                .with(MessageRequest.Argument.untrustedText("count", String.valueOf(alive.size()))));
        return true;
    }

    private void begin() {
        joining = false;
        alive.removeIf(id -> Bukkit.getPlayer(id) == null);
        if (alive.size() < minPlayers()) {
            broadcast("party-cancel", Placeholder.unparsed("min", String.valueOf(minPlayers())));
            stop();
            return;
        }
        broadcast("party-begin", Placeholder.unparsed("count", String.valueOf(alive.size())));
        if (kind.equals("hotpotato")) potatoStart();
        else chairsRound();
    }

    private void eliminate(UUID id) {
        alive.remove(id);
        seated.remove(id);
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            plugin.messageService().send(p, MessageRequest.prefixed("party-out"));
            plugin.sounds().play(p, "error");
        }
    }

    private void win(UUID id) {
        Player w = Bukkit.getPlayer(id);
        String name = w == null ? "?" : w.getName();
        broadcast("party-win", Placeholder.unparsed("player", name));
        if (w != null) {
            long base = Math.max(0, gm.gc().getLong("party.reward", 150));
            long coins = gm.payout(w, "normal", base, 3, kind);
            gm.recordChallengeWin(w);
            if (coins > 0) plugin.messageService().send(w, MessageRequest.prefixed("game-reward")
                    .with(MessageRequest.Argument.untrustedText("coins", plugin.eco().fmt(coins))));
            plugin.sounds().playAsync(w, "game-win");
        }
        stop();
    }

    private void check() {
        alive.removeIf(id -> Bukkit.getPlayer(id) == null);
        if (alive.size() <= 1) {
            if (alive.isEmpty()) {
                broadcast("party-nobody");
                stop();
            } else {
                win(alive.iterator().next());
            }
        }
    }

    // ------------------------------------------------------------ patata caliente

    private void potatoStart() {
        long total = (8 + ThreadLocalRandom.current().nextInt(13)) * 1000L;
        fuseAt = System.currentTimeMillis() + total;
        List<UUID> l = new ArrayList<>(alive);
        holder = l.get(ThreadLocalRandom.current().nextInt(l.size()));
        giveTo(holder);
        potatoTick();
    }

    private void giveTo(UUID id) {
        holder = id;
        int secs = Math.max(3, gm.gc().getInt("party.pass-seconds", 6));
        passDeadline = System.currentTimeMillis() + secs * 1000L;
        Player h = Bukkit.getPlayer(id);
        if (h == null) return;
        broadcast("party-potato-has", Placeholder.unparsed("player", h.getName()));
        Component list = Component.empty();
        boolean first = true;
        for (UUID a : alive) {
            Player ap = Bukkit.getPlayer(a);
            if (ap == null || a.equals(id)) continue;
            if (!first) list = list.append(Component.text("  "));
            first = false;
            list = list.append(Component.text("[" + ap.getName() + "]")
                    .clickEvent(ClickEvent.runCommand("/chatgame pass " + ap.getName()))
                    .hoverEvent(HoverEvent.showText(Component.text(st().raw(h, "party-pass-hover")))));
        }
        h.sendMessage(plugin.messages().fmt(h, "party-potato-pass", Placeholder.unparsed("seconds", String.valueOf(secs)),
                Placeholder.component("players", list)));
        h.showTitle(net.kyori.adventure.title.Title.title(plugin.messages().fmt(h, "party-potato-title"), Component.empty()));
        plugin.sounds().play(h, "warn");
    }

    private void potatoTick() {
        // Revisión cada 5 ticks: pasa el turno o explota.
        later(5L, () -> {
            if (holder == null) return;
            long now = System.currentTimeMillis();
            if (now >= fuseAt || now >= passDeadline) {
                UUID boom = holder;
                Player b = Bukkit.getPlayer(boom);
                broadcast("party-potato-boom", Placeholder.unparsed("player", b == null ? "?" : b.getName()));
                eliminate(boom);
                holder = null;
                check();
                if (kind == null) return;
                later(40L, () -> {
                    long total = (8 + ThreadLocalRandom.current().nextInt(13)) * 1000L;
                    fuseAt = System.currentTimeMillis() + total;
                    List<UUID> l = new ArrayList<>(alive);
                    giveTo(l.get(ThreadLocalRandom.current().nextInt(l.size())));
                    potatoTick();
                });
                return;
            }
            potatoTick();
        });
    }

    /** /chatgame pass <jugador>: solo vale si eres quien tiene la patata y el objetivo sigue vivo. */
    boolean pass(Player p, String target) {
        if (kind == null || !kind.equals("hotpotato") || joining || holder == null || !p.getUniqueId().equals(holder)) {
            plugin.messageService().send(p, MessageRequest.prefixed("party-none"));
            return false;
        }
        Player t = Bukkit.getPlayerExact(target);
        if (t == null || t.equals(p) || !alive.contains(t.getUniqueId())) {
            plugin.messageService().send(p, MessageRequest.prefixed("player-not-found"));
            return false;
        }
        plugin.sounds().play(t, "mention");
        giveTo(t.getUniqueId());
        return true;
    }

    // ------------------------------------------------------------ sillas musicales

    private void chairsRound() {
        seated.clear();
        chairs = alive.size() - 1;
        music = true;
        broadcast("party-music", Placeholder.unparsed("alive", String.valueOf(alive.size())));
        long wait = (60 + ThreadLocalRandom.current().nextInt(100));
        later(wait, () -> {
            music = false;
            int window = Math.max(2, gm.gc().getInt("party.sit-seconds", 4));
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendMessage(plugin.messages().fmt(p, "party-sit", Placeholder.unparsed("chairs", String.valueOf(chairs)),
                        Placeholder.component("button", button(p, "party-sit-button", "/chatgame sit", "party-sit-hover"))));
                plugin.sounds().play(p, "warn");
            }
            later(window * 20L, () -> {
                List<UUID> out = new ArrayList<>();
                for (UUID id : alive) if (!seated.contains(id)) out.add(id);
                for (UUID id : out) {
                    Player o = Bukkit.getPlayer(id);
                    broadcast("party-chairs-out", Placeholder.unparsed("player", o == null ? "?" : o.getName()));
                    eliminate(id);
                }
                check();
                if (kind == null) return;
                later(40L, this::chairsRound);
            });
        });
    }

    /** /chatgame sit: durante la música eliminas; al parar, solo caben "sillas" jugadores. */
    boolean sit(Player p) {
        if (kind == null || !kind.equals("chairs") || joining || !alive.contains(p.getUniqueId())) {
            plugin.messageService().send(p, MessageRequest.prefixed("party-none"));
            return false;
        }
        if (music) {
            broadcast("party-too-early", Placeholder.unparsed("player", p.getName()));
            eliminate(p.getUniqueId());
            check();
            return false;
        }
        if (seated.contains(p.getUniqueId())) return false;
        if (seated.size() >= chairs) {
            plugin.messageService().send(p, MessageRequest.prefixed("party-no-chair"));
            return false;
        }
        seated.add(p.getUniqueId());
        plugin.sounds().play(p, "success");
        plugin.messageService().send(p, MessageRequest.prefixed("party-seated")
                .with(MessageRequest.Argument.untrustedText("n", String.valueOf(seated.size())))
                .with(MessageRequest.Argument.untrustedText("chairs", String.valueOf(chairs))));
        return true;
    }

    void quit(UUID id) {
        if (kind == null) return;
        boolean was = alive.remove(id);
        seated.remove(id);
        if (was && !joining) {
            if (id.equals(holder)) {
                holder = null;
                if (kind.equals("hotpotato") && alive.size() > 1) {
                    List<UUID> l = new ArrayList<>(alive);
                    Collections.shuffle(l);
                    giveTo(l.get(0));
                }
            }
            check();
        }
    }

}
