package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** Mensajes de muerte editables (deaths.yml): uno o varios textos por causa, por muerte a manos de jugador o de criatura. */
final class Deaths implements Listener {

    private final SourceChat plugin;
    private volatile boolean enabled;
    private volatile boolean hide;
    private volatile Set<String> worldsOff = Set.of();
    private volatile Map<String, List<String>> messages = Map.of();
    private volatile String fists = "sus puños";
    private volatile String unknown = "???";

    Deaths(SourceChat plugin) {
        this.plugin = plugin;
    }

    void load() {
        YamlConfiguration y = Cfg.load(plugin, "deaths.yml");
        enabled = y.getBoolean("enabled", true);
        hide = y.getBoolean("hide-messages", false);
        Set<String> off = new HashSet<>(y.getStringList("disabled-worlds"));
        worldsOff = Set.copyOf(off);
        fists = y.getString("weapon-none", "sus puños");
        unknown = y.getString("unknown-killer", "???");
        Map<String, List<String>> m = new HashMap<>();
        var sec = y.getConfigurationSection("messages");
        if (sec != null) {
            for (String k : sec.getKeys(false)) {
                List<String> l = sec.isList(k) ? sec.getStringList(k) : List.of(sec.getString(k, ""));
                List<String> clean = l.stream().filter(t -> t != null && !t.isBlank()).toList();
                if (!clean.isEmpty()) m.put(k.toLowerCase(Locale.ROOT), clean);
            }
        }
        messages = Map.copyOf(m);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent e) {
        if (!enabled) return;
        Player p = e.getPlayer();
        if (worldsOff.contains(p.getWorld().getName())) return;
        if (hide) {
            e.deathMessage(null);
            return;
        }
        Entity killer = null;
        String weapon = fists;
        String key;
        EntityDamageEvent last = p.getLastDamageCause();
        if (last instanceof EntityDamageByEntityEvent be) {
            Entity d = be.getDamager();
            if (d instanceof Projectile pr && pr.getShooter() instanceof Entity sh) d = sh;
            killer = d;
        }
        if (p.getKiller() != null) killer = p.getKiller();
        if (killer instanceof Player kp && !kp.equals(p)) {
            key = "player";
            ItemStack it = kp.getInventory().getItemInMainHand();
            if (!it.getType().isAir()) {
                Component n = it.hasItemMeta() && it.getItemMeta().hasDisplayName() ? it.getItemMeta().displayName() : null;
                weapon = n != null ? PlainTextComponentSerializer.plainText().serialize(n) : pretty(it.getType().name());
            }
        } else if (killer != null && !killer.equals(p)) {
            key = "mob";
        } else {
            key = last == null ? "default" : switch (last.getCause()) {
                case BLOCK_EXPLOSION, ENTITY_EXPLOSION -> "explosion";
                case FIRE_TICK -> "fire";
                default -> last.getCause().name().toLowerCase(Locale.ROOT);
            };
            killer = null;
        }
        Map<String, List<String>> m = messages;
        List<String> list = m.get(key);
        if (list == null && key.equals("mob")) list = m.get("entity_attack");
        if (list == null) list = m.get("default");
        if (list == null) return; // sin texto: se deja el mensaje de Minecraft
        String raw = list.get(ThreadLocalRandom.current().nextInt(list.size()));
        Component killerName = killer == null ? Component.text(unknown)
                : killer instanceof Player kp ? plugin.names().name(kp, plugin.profiles().of(kp)) : killer.name();
        var loc = p.getLocation();
        TagResolver r = TagResolver.resolver(
                Placeholder.unparsed("player", p.getName()),
                Placeholder.component("displayname", plugin.names().name(p, plugin.profiles().of(p))),
                Placeholder.component("killer", killerName),
                Placeholder.unparsed("weapon", weapon),
                Placeholder.unparsed("world", p.getWorld().getName()),
                Placeholder.unparsed("x", String.valueOf(loc.getBlockX())),
                Placeholder.unparsed("y", String.valueOf(loc.getBlockY())),
                Placeholder.unparsed("z", String.valueOf(loc.getBlockZ())));
        String resolved = plugin.papi() ? PapiHook.safe(p, raw) : raw;
        e.deathMessage(Text.MM.deserialize(Text.legacyToMini(resolved), r));
    }

    private static String pretty(String mat) {
        String[] parts = mat.toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String s : parts) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(s.charAt(0))).append(s.substring(1));
        }
        return sb.toString();
    }
}
