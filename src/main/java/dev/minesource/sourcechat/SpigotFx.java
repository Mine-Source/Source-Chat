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

    /** Spigot has no safe public toast API; action bar is the documented fallback. */
    static void toast(Player player, String title) { actionbar(player, title); }
}
