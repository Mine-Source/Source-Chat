package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Toasts (notificaciones de logro) mediante un logro temporal que se crea, se concede y se elimina enseguida.
 * Usa la API interna UnsafeValues de Paper; si el servidor no la admite se desactiva solo y se usa la ActionBar como alternativa.
 * Solo debe llamarse desde el hilo principal.
 */
final class Toast {

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static volatile boolean broken;
    private static final AtomicInteger ACTIVE = new AtomicInteger();
    private static final int MAX_ACTIVE = 25; // límite de avances temporales a la vez (entradas masivas)

    private Toast() {
    }

    static boolean enabled(SourceChat plugin) {
        return !broken && plugin.getConfig().getBoolean("toasts.enabled", true);
    }

    /** frame: TASK, GOAL o CHALLENGE. icon: nombre de material. */
    static void send(SourceChat plugin, Player p, String icon, String frame, Component title, Component description) {
        if (!p.isOnline()) return;
        if (!enabled(plugin)) {
            p.sendActionBar(title);
            return;
        }
        if (ACTIVE.get() >= MAX_ACTIVE) {
            p.sendActionBar(title);
            return;
        }
        try {
            Material mat = Material.matchMaterial(icon == null || icon.isBlank() ? "PAPER" : icon);
            if (mat == null || !mat.isItem()) mat = Material.PAPER;
            String fr = frame == null ? "goal" : frame.toLowerCase(Locale.ROOT);
            if (!fr.equals("task") && !fr.equals("goal") && !fr.equals("challenge")) fr = "goal";
            Gson0 g = new Gson0();
            String json = "{\"display\":{\"icon\":{\"id\":\"" + mat.getKey() + "\"},\"title\":" + g.ser(title)
                    + ",\"description\":" + g.ser(description == null ? Component.empty() : description)
                    + ",\"frame\":\"" + fr + "\",\"show_toast\":true,\"announce_to_chat\":false,\"hidden\":true},"
                    + "\"criteria\":{\"t\":{\"trigger\":\"minecraft:impossible\"}}}";
            final NamespacedKey key = new NamespacedKey(plugin, "toast_" + SEQ.incrementAndGet());
            @SuppressWarnings("deprecation")
            Advancement adv = Bukkit.getUnsafe().loadAdvancement(key, json);
            if (adv == null) throw new IllegalStateException("loadAdvancement devolvió null");
            AdvancementProgress progress = p.getAdvancementProgress(adv);
            ACTIVE.incrementAndGet();
            progress.awardCriteria("t");
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                ACTIVE.decrementAndGet();
                cleanup(p, key);
            }, 40L);
        } catch (Throwable t) {
            broken = true;
            plugin.getLogger().warning("Los toasts no son compatibles con este servidor (" + t.getClass().getSimpleName()
                    + "); se usará la ActionBar en su lugar.");
            p.sendActionBar(title);
        }
    }

    @SuppressWarnings("deprecation")
    private static void cleanup(Player p, NamespacedKey key) {
        try {
            Advancement adv = Bukkit.getAdvancement(key);
            if (adv != null && p.isOnline()) p.getAdvancementProgress(adv).revokeCriteria("t");
            Bukkit.getUnsafe().removeAdvancement(key);
        } catch (Throwable ignored) {
            // limpieza de mejor esfuerzo
        }
    }

    /** Pequeño envoltorio para serializar componentes a JSON sin exponer el serializador. */
    private static final class Gson0 {
        String ser(Component c) {
            return GsonComponentSerializer.gson().serialize(c);
        }
    }
}
