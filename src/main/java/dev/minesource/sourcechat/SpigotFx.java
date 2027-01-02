package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.Locale;

/** Spigot visual-effects adapter: titles, action bars and native Bukkit boss bars. */
final class SpigotFx {
    private SpigotFx() {}

    static void title(Player player, String title, String subtitle, int fadeIn, int stay, int fadeOut) {
        player.sendTitle(SpigotMessageService.translate(title), SpigotMessageService.translate(subtitle),
                Math.max(0, fadeIn), Math.max(0, stay), Math.max(0, fadeOut));
    }

    static void actionbar(Player player, String text) {
        player.spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                net.md_5.bungee.api.chat.TextComponent.fromLegacyText(SpigotMessageService.translate(text)));
    }

    static BarColor color(String value, BarColor fallback) {
        try { return BarColor.valueOf(value.toUpperCase(Locale.ROOT)); }
        catch (RuntimeException ex) { return fallback; }
    }

    static BarStyle style(String value) {
        try { return BarStyle.valueOf(value.toUpperCase(Locale.ROOT)); }
        catch (RuntimeException ex) { return BarStyle.SOLID; }
    }

    static void bossbar(SourceChat plugin, Player player, String text, BarColor color, BarStyle style, int seconds) {
        BossBar bar = Bukkit.createBossBar(SpigotMessageService.translate(text), color, style);
        bar.addPlayer(player);
        int ticks = Math.max(1, Math.min(3600, seconds)) * 20;
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            int left = ticks;
            @Override public void run() {
                if (!player.isOnline() || left <= 0) {
                    bar.removePlayer(player);
                    bar.setVisible(false);
                    task[0].cancel();
                    return;
                }
                left = Math.max(0, left - 5);
                bar.setProgress(Math.max(0.0, Math.min(1.0, left / (double) ticks)));
            }
        }, 5L, 5L);
    }

    private static String phase(int frame) {
        return String.format(Locale.ROOT, "%.2f", ((frame * 0.08) % 2.0) - 1.0);
    }

    private static int animationSeconds(SourceChat plugin) {
        return Math.max(1, Math.min(30, plugin.getConfig().getInt("fx.animation-seconds", 5)));
    }

    static boolean animated(String template) {
        return template != null && template.contains("{phase}");
    }

    static void actionbar(SourceChat plugin, Player player, String template) {
        if (!animated(template)) { actionbar(player, template); return; }
        int frames = animationSeconds(plugin) * 10;
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            int frame;
            @Override public void run() {
                if (!player.isOnline() || frame >= frames) { task[0].cancel(); return; }
                actionbar(player, template.replace("{phase}", phase(frame++)));
            }
        }, 0L, 2L);
    }

    static void title(SourceChat plugin, Player player, String title, String subtitle,
                      int fadeIn, int stay, int fadeOut) {
        String safeTitle = title == null ? "" : title;
        String safeSubtitle = subtitle == null ? "" : subtitle;
        if (!animated(safeTitle) && !animated(safeSubtitle)) {
            title(player, safeTitle, safeSubtitle, fadeIn, stay, fadeOut);
            return;
        }
        int frames = Math.max(1, (fadeIn + stay) / 4);
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            int frame;
            @Override public void run() {
                if (!player.isOnline()) { task[0].cancel(); return; }
                boolean last = frame >= frames;
                String currentPhase = phase(frame * 2);
                title(player, safeTitle.replace("{phase}", currentPhase), safeSubtitle.replace("{phase}", currentPhase),
                        frame == 0 ? Math.min(fadeIn, 6) : 0, last ? 4 : 8, last ? fadeOut : 0);
                if (last) task[0].cancel(); else frame++;
            }
        }, 0L, 4L);
    }

    /** Spigot has no safe public toast API; action bar is the documented fallback. */
    static void toast(Player player, String title) { actionbar(player, title); }
}
