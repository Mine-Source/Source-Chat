package dev.minesource.sourcechat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;

/** Paper-side rendering of localized messages; Settings stores only raw localized text. */
final class PaperMessages {

    private final SourceChat plugin;

    PaperMessages(SourceChat plugin) {
        this.plugin = plugin;
    }

    Component fmt(String key, TagResolver... resolvers) {
        return Text.MM.deserialize(plugin.settings().raw(key), TagResolver.resolver(resolvers));
    }

    Component fmt(CommandSender who, String key, TagResolver... resolvers) {
        return Text.MM.deserialize(plugin.settings().raw(who, key), TagResolver.resolver(resolvers));
    }

    List<Component> lines(CommandSender who, String key, TagResolver... resolvers) {
        List<Component> out = new ArrayList<>();
        TagResolver resolver = TagResolver.resolver(resolvers);
        for (String line : plugin.settings().raw(who, key).split("\\n")) {
            out.add(Text.MM.deserialize(line, resolver));
        }
        return out;
    }

    Component msg(String key, TagResolver... resolvers) {
        return prefixed(plugin.settings().raw(key), resolvers);
    }

    Component msg(CommandSender who, String key, TagResolver... resolvers) {
        return prefixed(plugin.settings().raw(who, key), resolvers);
    }

    private Component prefixed(String raw, TagResolver... resolvers) {
        TagResolver[] all = new TagResolver[resolvers.length + 1];
        all[0] = Placeholder.parsed("prefix", plugin.getConfig().getString("prefix", ""));
        System.arraycopy(resolvers, 0, all, 1, resolvers.length);
        return Text.MM.deserialize("<prefix>" + raw, TagResolver.resolver(all));
    }

    Component muted(CommandSender who, Profile profile) {
        String time = profile.muteUntil == Long.MAX_VALUE
                ? plugin.settings().raw(who, "time-permanent")
                : Durations.format(profile.muteUntil - System.currentTimeMillis());
        return msg(who, "muted", Placeholder.parsed("time", time),
                Placeholder.unparsed("reason", profile.muteReason));
    }
}
