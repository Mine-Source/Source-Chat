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
        plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
        return null;
    }

    // ---------------------------------------------------------------- apodos

    private void nick(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!s.hasPermission("sourcechat.nick")) {
            plugin.messageService().send(s, MessageRequest.prefixed("no-permission"));
            return;
        }
        if (a.length == 0) {
            if (s instanceof Player p) {
                Profile pr = plugin.profiles().of(p);
                s.sendMessage(plugin.messages().msg(s, "nick-current", Placeholder.component("nick", plugin.names().name(p, pr))));
            }
            plugin.messageService().send(s, MessageRequest.prefixed("nick-usage"));
            return;
        }
        // /nick <jugador> <apodo|off> (admin)
        Player other = a.length >= 2 ? Bukkit.getPlayerExact(a[0]) : null;
        if (other != null && !other.equals(s)) {
            if (!s.hasPermission("sourcechat.nick.others")) {
                plugin.messageService().send(s, MessageRequest.prefixed("no-permission"));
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
            plugin.messageService().send(s, MessageRequest.prefixed("realname-usage"));
            return;
        }
        Player t = plugin.names().byName(String.join(" ", a));
        if (t == null) {
            plugin.messageService().send(s, MessageRequest.prefixed("realname-none"));
            return;
        }
        plugin.messageService().send(s, MessageRequest.prefixed("realname-result")
                .with(MessageRequest.Argument.untrustedText("input", String.join(" ", a)))
                .with(MessageRequest.Argument.untrustedText("player", t.getName())));
    }

    // ---------------------------------------------------------------- monedas

    private void coins(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!plugin.eco().available()) {
            plugin.messageService().send(s, MessageRequest.prefixed("economy-error"));
            return;
        }
        if (a.length == 0) {
            Player p = player(s);
            if (p != null) {
                plugin.messageService().send(p, MessageRequest.prefixed("coins-balance")
                        .with(MessageRequest.Argument.untrustedText("coins", plugin.eco().fmt(plugin.eco().balance(p)))));
            }
            return;
        }
        Player t = Bukkit.getPlayerExact(a[0]);
        if (t == null) {
            plugin.messageService().send(s, MessageRequest.prefixed("player-not-found"));
            return;
        }
        plugin.messageService().send(s, MessageRequest.prefixed("coins-balance-other")
                .with(MessageRequest.Argument.untrustedText("player", t.getName()))
                .with(MessageRequest.Argument.untrustedText("coins", plugin.eco().fmt(plugin.eco().balance(t)))));
    }

    private void pay(CommandSender s, String[] a) {
        Player p = player(s);
        if (p == null) return;
        Settings st = plugin.settings();
        if (!plugin.eco().available()) {
            plugin.messageService().send(p, MessageRequest.prefixed("economy-error"));
            return;
        }
        if (a.length < 2) {
            plugin.messageService().send(p, MessageRequest.prefixed("pay-usage"));
            return;
        }
        Player t = Bukkit.getPlayerExact(a[0]);
        if (t == null) {
            plugin.messageService().send(p, MessageRequest.prefixed("player-not-found"));
            return;
        }
        if (t.equals(p)) {
            plugin.messageService().send(p, MessageRequest.prefixed("pay-self"));
            return;
        }
        long amount;
        try {
            amount = Long.parseLong(a[1]);
        } catch (NumberFormatException ex) {
            amount = -1;
        }
        if (amount <= 0) {
            plugin.messageService().send(p, MessageRequest.prefixed("pay-invalid"));
            return;
        }
        if (!plugin.eco().withdraw(p, amount)) {
            plugin.messageService().send(p, MessageRequest.prefixed("pay-notenough"));
            return;
        }
        if (!plugin.eco().deposit(t, amount)) {
            if (!plugin.eco().deposit(p, amount)) {
                plugin.getLogger().severe("No se pudo completar ni reembolsar /pay de " + p.getName() + " a " + t.getName() + " por " + amount + ".");
                plugin.messageService().send(p, MessageRequest.prefixed("pay-refund-failed"));
            } else {
                plugin.messageService().send(p, MessageRequest.prefixed("pay-failed"));
            }
            return;
        }
        plugin.messageService().send(p, MessageRequest.prefixed("pay-done")
                .with(MessageRequest.Argument.untrustedText("player", t.getName()))
                .with(MessageRequest.Argument.untrustedText("coins", plugin.eco().fmt(amount))));
        plugin.messageService().send(t, MessageRequest.prefixed("pay-received")
                .with(MessageRequest.Argument.untrustedText("player", p.getName()))
                .with(MessageRequest.Argument.untrustedText("coins", plugin.eco().fmt(amount))));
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
            plugin.messageService().send(p, MessageRequest.prefixed("lang-unknown")
                    .with(MessageRequest.Argument.untrustedText("list", String.join(", ", plugin.lang().codes()))));
            return;
        }
        plugin.profiles().of(p).lang = code;
        plugin.profiles().touch();
        plugin.messageService().send(p, MessageRequest.prefixed("language-set")
                .with(MessageRequest.Argument.untrustedText("language", Styler.plain(plugin.lang().meta(code).name(), 30))));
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
