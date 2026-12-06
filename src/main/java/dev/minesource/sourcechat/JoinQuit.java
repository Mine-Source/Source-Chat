package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Anuncios públicos de entrada, primera entrada y salida. Independiente del MOTD privado. */
final class JoinQuit {
    record Prof(String id,int priority,String permission,List<String> join,List<String> first,List<String> quit,
                Map<String,String> joinPlayers,Map<String,String> quitPlayers) {}
    private final SourceChat plugin;
    private volatile List<Prof> profiles=List.of();

    JoinQuit(SourceChat plugin){this.plugin=plugin;}

    void load(){
        ConfigurationSection root=plugin.getConfig().getConfigurationSection("joinquit.profiles");
        List<Prof> loaded=new ArrayList<>();
        if(root!=null)for(String id:root.getKeys(false)){
            if(!id.matches("[a-zA-Z0-9_-]{1,32}")){
                plugin.getLogger().warning("joinquit.profiles: perfil ignorado por nombre inválido: "+id);continue;
            }
            ConfigurationSection p=root.getConfigurationSection(id);if(p==null)continue;
            loaded.add(new Prof(id,clamp(p.getInt("priority",0),-10000,10000),clean(p.getString("permission",""),128),
                    List.copyOf(p.getStringList("join.messages")),List.copyOf(p.getStringList("join.first-messages")),
                    List.copyOf(p.getStringList("quit.messages")),players(p.getConfigurationSection("join.players")),
                    players(p.getConfigurationSection("quit.players"))));
        }
        loaded.sort((a,b)->Integer.compare(b.priority(),a.priority()));
        profiles=List.copyOf(loaded);
        if(loaded.isEmpty())plugin.getLogger().warning("Join/Quit: no hay perfiles válidos en config.yml → joinquit.profiles.");
    }

    private static int clamp(int n,int min,int max){return Math.max(min,Math.min(max,n));}
    private static String clean(String s,int max){if(s==null)return "";s=s.trim();return s.length()>max?s.substring(0,max):s;}
    private static Map<String,String> players(ConfigurationSection s){
        Map<String,String> out=new HashMap<>();if(s==null)return Map.of();
        for(String name:s.getKeys(false)){String v=s.getString(name);if(v!=null&&!v.isBlank()&&name.length()<=32)out.put(name.toLowerCase(Locale.ROOT),v);}
        return Map.copyOf(out);
    }
    Prof pick(Player p){
        for(Prof profile:profiles){
            if(profile.permission().isEmpty()||p.hasPermission(profile.permission()))return profile;
            if((profile.permission().equalsIgnoreCase("sourcechat.joinquit.vip")||profile.permission().equalsIgnoreCase("sourcechat.motd.vip"))&&p.hasPermission("sourcechat.welcome.vip"))return profile;
            if((profile.permission().equalsIgnoreCase("sourcechat.joinquit.staff")||profile.permission().equalsIgnoreCase("sourcechat.motd.staff"))&&p.hasPermission("sourcechat.welcome.staff"))return profile;
        }
        return null;
    }
    private Component line(Player p,String raw){
        String value=plugin.papi()?PapiHook.safe(p,raw):raw;
        TagResolver tags=TagResolver.builder().resolver(Placeholder.unparsed("player",p.getName()))
                .resolver(Placeholder.unparsed("online",String.valueOf(Bukkit.getOnlinePlayers().size())))
                .resolver(Placeholder.component("displayname",plugin.names().name(p,plugin.profiles().of(p)))).build();
        return Text.MM.deserialize(Text.legacyToMini(value),tags);
    }
    private static String random(List<String> values){return values.isEmpty()?null:values.get(ThreadLocalRandom.current().nextInt(values.size()));}
    Component joinMessage(Player p,Prof profile,boolean first){
        if(profile==null)return null;
        String own=profile.joinPlayers().get(p.getName().toLowerCase(Locale.ROOT));
        String raw=own!=null?own:first&&!profile.first().isEmpty()?random(profile.first()):random(profile.join());
        return raw==null?null:line(p,raw);
    }
    Component quitMessage(Player p,Prof profile){
        if(profile==null)return null;
        String own=profile.quitPlayers().get(p.getName().toLowerCase(Locale.ROOT));
        String raw=own!=null?own:random(profile.quit());
        return raw==null?null:line(p,raw);
    }
    boolean logToConsole(){return plugin.getConfig().getBoolean("joinquit.log-to-console",true);}
}
