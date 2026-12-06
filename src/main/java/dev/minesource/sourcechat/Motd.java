package dev.minesource.sourcechat;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** MOTD privado: exclusivamente la bienvenida que recibe el jugador al entrar. */
final class Motd {
    record Prof(String id, int priority, String permission, List<String> messages, Pics.Spec image,
                String title, String subtitle, int fadeIn, int stay, int fadeOut, String actionbar,
                String bossText, String bossColor, String bossOverlay, int bossSeconds, String sound,
                List<String> commands, String toastIcon, String toastFrame, String toastTitle, String toastDesc) {}

    private final SourceChat plugin;
    private volatile List<Prof> profiles = List.of();

    Motd(SourceChat plugin) { this.plugin = plugin; }

    void load() {
        ConfigurationSection root = plugin.getConfig().getConfigurationSection("motd.profiles");
        List<Prof> loaded = new ArrayList<>();
        if (root != null) for (String id : root.getKeys(false)) {
            if (!id.matches("[a-zA-Z0-9_-]{1,32}")) {
                plugin.getLogger().warning("motd.profiles: perfil ignorado por nombre inválido: " + id);
                continue;
            }
            ConfigurationSection p = root.getConfigurationSection(id);
            if (p == null) continue;
            loaded.add(new Prof(id, clamp(p.getInt("priority", 0), -10000, 10000),
                    clean(p.getString("permission", ""), 128), List.copyOf(p.getStringList("messages")),
                    Pics.Spec.parse(p.getConfigurationSection("image")),
                    clean(p.getString("title.title", ""), 2048), clean(p.getString("title.subtitle", ""), 2048),
                    clamp(p.getInt("title.fade-in", 10), 0, 1200), clamp(p.getInt("title.stay", 50), 0, 1200),
                    clamp(p.getInt("title.fade-out", 20), 0, 1200), clean(p.getString("actionbar", ""), 2048),
                    clean(p.getString("bossbar.text", ""), 2048), clean(p.getString("bossbar.color", "PURPLE"), 32),
                    clean(p.getString("bossbar.overlay", "PROGRESS"), 32),
                    clamp(p.getInt("bossbar.seconds", 6), 1, 120), clean(p.getString("sound", ""), 128),
                    List.copyOf(p.getStringList("commands")), clean(p.getString("toast.icon", "PLAYER_HEAD"), 64),
                    clean(p.getString("toast.frame", "goal"), 32), clean(p.getString("toast.title", ""), 512),
                    clean(p.getString("toast.description", ""), 512)));
        }
        loaded.sort((a,b) -> Integer.compare(b.priority(), a.priority()));
        profiles = List.copyOf(loaded);
        if (loaded.isEmpty()) plugin.getLogger().warning("MOTD: no hay perfiles válidos en config.yml → motd.profiles.");
        plugin.pics().clear();
    }

    private static int clamp(int n,int min,int max){ return Math.max(min,Math.min(max,n)); }
    private static String clean(String s,int max){ if(s==null)return ""; s=s.trim(); return s.length()>max?s.substring(0,max):s; }
    List<String> ids(){ return profiles.stream().map(Prof::id).toList(); }
    Prof find(String id){ if(id==null)return null; for(Prof p:profiles)if(p.id().equalsIgnoreCase(id))return p; return null; }

    Prof pick(Player player) {
        for (Prof p : profiles) {
            if (p.permission().isEmpty() || player.hasPermission(p.permission())) return p;
            if (p.permission().equalsIgnoreCase("sourcechat.motd.vip") && player.hasPermission("sourcechat.welcome.vip")) return p;
            if (p.permission().equalsIgnoreCase("sourcechat.motd.staff") && player.hasPermission("sourcechat.welcome.staff")) return p;
        }
        return null;
    }

    private String resolve(Player p,String raw) { return plugin.papi() ? PapiHook.safe(p,raw) : raw; }

    private Component build(Player p,String raw) {
        TagResolver tags = TagResolver.builder()
                .resolver(Placeholder.unparsed("player",p.getName()))
                .resolver(Placeholder.unparsed("online",String.valueOf(Bukkit.getOnlinePlayers().size())))
                .resolver(Placeholder.component("displayname",plugin.names().name(p,plugin.profiles().of(p)))).build();
        return Text.MM.deserialize(Text.legacyToMini(resolve(p,raw)),tags);
    }

    private Component imageText(Player p,Pics.Spec spec,List<Component> rows) {
        List<Component> lines=new ArrayList<>();
        for(String raw:spec.text())lines.add(build(p,raw));
        return Pics.compose(rows,lines,spec,plugin.getConfig().getDouble("images.pad-ratio",1.5));
    }

    private boolean hasImage(Prof p) {
        return p!=null&&p.image()!=null&&p.image().enabled()&&!p.image().text().isEmpty()&&plugin.pics().enabled();
    }

    boolean preview(Player p,String id) {
        Prof profile=id==null?pick(p):find(id);
        if(profile==null)return false;
        effects(p,profile,false);
        return true;
    }

    void effects(Player p,Prof profile){ effects(p,profile,true); }

    void effects(Player p,Prof profile,boolean runCommands) {
        if(profile==null||!p.isOnline())return;
        if(hasImage(profile)) {
            Pics.Spec spec=profile.image();
            plugin.pics().get(p,spec,rows->{ if(rows!=null&&p.isOnline())p.sendMessage(imageText(p,spec,rows)); });
        }
        for(String raw:profile.messages())if(raw!=null&&!raw.isBlank())p.sendMessage(build(p,raw));
        if(!profile.title().isEmpty()||!profile.subtitle().isEmpty())
            if(Fx.animated(profile.title())||Fx.animated(profile.subtitle()))
                Fx.title(plugin,p,resolve(p,profile.title()),resolve(p,profile.subtitle()),profile.fadeIn(),profile.stay(),profile.fadeOut(),t->build(p,t));
            else Fx.title(p,build(p,profile.title()),build(p,profile.subtitle()),profile.fadeIn(),profile.stay(),profile.fadeOut());
        if(!profile.actionbar().isEmpty()) {
            if(Fx.animated(profile.actionbar())) Fx.actionbar(plugin,p,resolve(p,profile.actionbar()),t->build(p,t));
            else p.sendActionBar(build(p,profile.actionbar()));
        }
        if(!profile.toastTitle().isEmpty()&&Toast.enabled(plugin))
            Toast.send(plugin,p,profile.toastIcon(),profile.toastFrame(),build(p,profile.toastTitle()),build(p,profile.toastDesc()));
        if(!profile.bossText().isEmpty())
            Fx.bossbar(plugin,p,build(p,profile.bossText()),Fx.color(profile.bossColor(),BossBar.Color.PURPLE),
                    Fx.overlay(profile.bossOverlay()),profile.bossSeconds());
        if(!profile.sound().isEmpty())Sounds.raw(p,profile.sound());
        if(!runCommands)return;
        for(String raw:profile.commands()) {
            if(raw==null||raw.isBlank())continue;
            String command=raw.trim();
            if(command.regionMatches(true,0,"[book]",0,6)) {
                if(plugin.customCommands()!=null)plugin.customCommands().openBook(p,command.substring(6).trim());
                continue;
            }
            command=command.replace("%player%",p.getName());
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(),command.startsWith("/")?command.substring(1):command);
        }
    }
}
