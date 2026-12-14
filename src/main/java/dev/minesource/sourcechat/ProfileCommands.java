package dev.minesource.sourcechat;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Perfil: /nick /realname /coins /pay /lang.
 * (La tienda de cosméticos y sus comandos viven ahora en el plugin SourceCosmetics.)
 */
final class ProfileCommands implements TabExecutor {

    private final SourceChat plugin;

    ProfileCommands(SourceChat plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        Settings st = plugin.settings();
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        switch (name) {
            case "nick" -> nick(s, a);
            case "realname" -> realname(s, a);
            case "coins" -> coins(s, a);
            case "pay" -> pay(s, a);
            case "lang" -> lang(s, a);
            default -> {
                return false;
            }
        }
        return true;
    }

    private Player player(CommandSender s) {
        if (s instanceof Player p) return p;
        s.sendMessage(plugin.messages().msg(s, "only-players"));
        return null;
    }

    // ---------------------------------------------------------------- apodos

    private void nick(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!s.hasPermission("sourcechat.nick")) {
            s.sendMessage(plugin.messages().msg(s, "no-permission"));
            return;
        }
        if (a.length == 0) {
            if (s instanceof Player p) {
                Profile pr = plugin.profiles().of(p);
                s.sendMessage(plugin.messages().msg(s, "nick-current", Placeholder.component("nick", plugin.names().name(p, pr))));
            }
            s.sendMessage(plugin.messages().msg(s, "nick-usage"));
            return;
        }
        // /nick <jugador> <apodo|off> (admin)
        Player other = a.length >= 2 ? Bukkit.getPlayerExact(a[0]) : null;
        if (other != null && !other.equals(s)) {
            if (!s.hasPermission("sourcechat.nick.others")) {
                s.sendMessage(plugin.messages().msg(s, "no-permission"));
                return;
            }
            String rest = String.join(" ", Arrays.copyOfRange(a, 1, a.length));
            if (isOff(rest)) plugin.names().resetNick(s, other);
            else plugin.names().setNick(s, other, rest);
            return;
        }
        Player p = player(s);
        if (p == null) return;
        String text = String.join(" ", a);
        if (isOff(text)) plugin.names().resetNick(p, p);
        else plugin.names().setNick(p, p, text);
    }

    private static boolean isOff(String t) {
        String k = t.trim().toLowerCase(Locale.ROOT);
        return k.equals("off") || k.equals("reset") || k.equals("clear") || k.equals("quitar");
    }

    private void realname(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (a.length == 0) {
            s.sendMessage(plugin.messages().msg(s, "realname-usage"));
            return;
        }
        Player t = plugin.names().byName(String.join(" ", a));
        if (t == null) {
            s.sendMessage(plugin.messages().msg(s, "realname-none"));
            return;
        }
        s.sendMessage(plugin.messages().msg(s, "realname-result", Placeholder.unparsed("input", String.join(" ", a)),
                Placeholder.unparsed("player", t.getName())));
    }

    // ---------------------------------------------------------------- monedas

    private void coins(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!plugin.eco().available()) {
            s.sendMessage(plugin.messages().msg(s, "economy-error"));
            return;
        }
        if (a.length == 0) {
            Player p = player(s);
            if (p != null) {
                p.sendMessage(plugin.messages().msg(p, "coins-balance", Placeholder.unparsed("coins", plugin.eco().fmt(plugin.eco().balance(p)))));
            }
            return;
        }
        Player t = Bukkit.getPlayerExact(a[0]);
        if (t == null) {
            s.sendMessage(plugin.messages().msg(s, "player-not-found"));
            return;
        }
        s.sendMessage(plugin.messages().msg(s, "coins-balance-other", Placeholder.unparsed("player", t.getName()),
                Placeholder.unparsed("coins", plugin.eco().fmt(plugin.eco().balance(t)))));
    }

    private void pay(CommandSender s, String[] a) {
        Player p = player(s);
        if (p == null) return;
        Settings st = plugin.settings();
        if (!plugin.eco().available()) {
            p.sendMessage(plugin.messages().msg(p, "economy-error"));
            return;
        }
        if (a.length < 2) {
            p.sendMessage(plugin.messages().msg(p, "pay-usage"));
            return;
        }
        Player t = Bukkit.getPlayerExact(a[0]);
        if (t == null) {
            p.sendMessage(plugin.messages().msg(p, "player-not-found"));
            return;
        }
        if (t.equals(p)) {
            p.sendMessage(plugin.messages().msg(p, "pay-self"));
            return;
        }
        long amount;
        try {
            amount = Long.parseLong(a[1]);
        } catch (NumberFormatException ex) {
            amount = -1;
        }
        if (amount <= 0) {
            p.sendMessage(plugin.messages().msg(p, "pay-invalid"));
            return;
        }
        if (!plugin.eco().withdraw(p, amount)) {
            p.sendMessage(plugin.messages().msg(p, "pay-notenough"));
            return;
        }
        if (!plugin.eco().deposit(t, amount)) {
            if (!plugin.eco().deposit(p, amount)) {
                plugin.getLogger().severe("No se pudo completar ni reembolsar /pay de " + p.getName() + " a " + t.getName() + " por " + amount + ".");
                p.sendMessage(plugin.messages().msg(p, "pay-refund-failed"));
            } else {
                p.sendMessage(plugin.messages().msg(p, "pay-failed"));
            }
            return;
        }
        p.sendMessage(plugin.messages().msg(p, "pay-done", Placeholder.unparsed("player", t.getName()),
                Placeholder.unparsed("coins", plugin.eco().fmt(amount))));
        t.sendMessage(plugin.messages().msg(t, "pay-received", Placeholder.unparsed("player", p.getName()),
                Placeholder.unparsed("coins", plugin.eco().fmt(amount))));
    }

    // ---------------------------------------------------------------- idioma

    private void lang(CommandSender s, String[] a) {
        Player p = player(s);
        if (p == null) return;
        Settings st = plugin.settings();
        if (a.length == 0) {
            plugin.menus().openLang(p);
            return;
        }
        String code = a[0].toLowerCase(Locale.ROOT);
        if (!plugin.lang().has(code)) {
            p.sendMessage(plugin.messages().msg(p, "lang-unknown", Placeholder.unparsed("list", String.join(", ", plugin.lang().codes()))));
            return;
        }
        plugin.profiles().of(p).lang = code;
        plugin.profiles().touch();
        p.sendMessage(plugin.messages().msg(p, "language-set", Placeholder.unparsed("language", Styler.plain(plugin.lang().meta(code).name(), 30))));
    }

    // ---------------------------------------------------------------- tab

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        if (name.equals("lang") && a.length == 1) {
            out.addAll(plugin.lang().codes());
        } else if ((name.equals("pay") || name.equals("coins") || name.equals("realname")) && a.length == 1) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else if (name.equals("nick") && a.length == 1) {
            out.add("off");
            if (s.hasPermission("sourcechat.nick.others")) for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        }
        String last = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(o -> !o.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
