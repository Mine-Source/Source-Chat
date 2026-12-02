package dev.minesource.sourcechat;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.Locale;
import java.util.function.Function;

/** Efectos visuales reutilizables (hilo principal): títulos y bossbars animadas. */
final class Fx {

    private Fx() {
    }

    static void title(Player p, Component title, Component sub, int inTicks, int stayTicks, int outTicks) {
        p.showTitle(Title.title(title, sub, Title.Times.times(Duration.ofMillis(inTicks * 50L),
                Duration.ofMillis(stayTicks * 50L), Duration.ofMillis(outTicks * 50L))));
    }

    static BossBar.Color color(String s, BossBar.Color def) {
        try {
            return BossBar.Color.valueOf(s.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return def;
        }
    }

    static BossBar.Overlay overlay(String s) {
        try {
            return BossBar.Overlay.valueOf(s.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return BossBar.Overlay.PROGRESS;
        }
    }

    /** Muestra una bossbar que se vacía durante {@code seconds} segundos y se oculta sola. */
    static void bossbar(SourceChat plugin, Player p, Component text, BossBar.Color color, BossBar.Overlay overlay, int seconds) {
        final BossBar bar = BossBar.bossBar(text, 1f, color, overlay);
        p.showBossBar(bar);
        final int total = Math.max(1, seconds) * 20;
        final BukkitTask[] ref = new BukkitTask[1];
        ref[0] = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            int left = total;

            @Override
            public void run() {
                left -= 5;
                if (left <= 0 || !p.isOnline()) {
                    p.hideBossBar(bar);
                    ref[0].cancel();
                    return;
                }
                bar.progress(Math.max(0f, Math.min(1f, left / (float) total)));
            }
        }, 5L, 5L);
    }

    // ------------------------------------------------------------ animaciones ({phase})

    /** Un texto con {phase} se anima: el marcador se sustituye por un valor que va de -1 a 1 (ej. &lt;gradient:#8B5CF6:#22D3EE:{phase}&gt;). */
    static boolean animated(String raw) {
        return raw != null && raw.contains("{phase}");
    }

    private static String phase(int frame) {
        double v = ((frame * 0.08) % 2.0) - 1.0;
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static int animSeconds(SourceChat plugin) {
        return Math.max(1, Math.min(30, plugin.getConfig().getInt("fx.animation-seconds", 5)));
    }

    /** ActionBar normal o animada. {@code parse} convierte la plantilla (ya con PAPI) a Component. */
    static void actionbar(SourceChat plugin, Player p, String template, Function<String, Component> parse) {
        if (!animated(template)) {
            p.sendActionBar(parse.apply(template));
            return;
        }
        final int frames = animSeconds(plugin) * 10;
        final BukkitTask[] ref = new BukkitTask[1];
        ref[0] = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            int f;

            @Override
            public void run() {
                if (f >= frames || !p.isOnline()) {
                    ref[0].cancel();
                    return;
                }
                p.sendActionBar(parse.apply(template.replace("{phase}", phase(f++))));
            }
        }, 0L, 2L);
    }

    /** Título normal o animado (se vuelve a enviar sin fundido cada 4 ticks). */
    static void title(SourceChat plugin, Player p, String title, String sub, int in, int stay, int out, Function<String, Component> parse) {
        if (!animated(title) && !animated(sub)) {
            title(p, parse.apply(title), parse.apply(sub), in, stay, out);
            return;
        }
        final int frames = Math.max(1, (in + stay) / 4);
        final BukkitTask[] ref = new BukkitTask[1];
        ref[0] = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            int f;

            @Override
            public void run() {
                if (!p.isOnline()) {
                    ref[0].cancel();
                    return;
                }
                boolean last = f >= frames;
                String ph = phase(f * 2);
                title(p, parse.apply(title.replace("{phase}", ph)), parse.apply(sub.replace("{phase}", ph)),
                        f == 0 ? Math.min(in, 6) : 0, last ? 4 : 8, last ? out : 0);
                if (last) {
                    ref[0].cancel();
                    return;
                }
                f++;
            }
        }, 0L, 4L);
    }
}
