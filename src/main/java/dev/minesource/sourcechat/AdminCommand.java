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
import java.util.Map;

/** /sourcechat: menú, ayuda, recarga, módulos, configuración rápida, administración de cosméticos y monedas. */
final class AdminCommand implements TabExecutor {

    private final SourceChat plugin;

    AdminCommand(SourceChat plugin) {
        this.plugin = plugin;
    }

    private boolean admin(CommandSender s) {
        if (s.hasPermission("sourcechat.admin")) return true;
        plugin.messageService().send(s, MessageRequest.prefixed("no-permission"));
        return false;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        Settings st = plugin.settings();
        if (a.length == 0) {
            if (s instanceof Player p) plugin.menus().openHub(p);
            else plugin.messageService().send(s, MessageRequest.of("help"));
            return true;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "menu" -> {
                if (s instanceof Player p) {
                    if (a.length > 1) plugin.menuFile().open(p, a[1]);
                    else plugin.menus().openHub(p);
                }
                else plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
            }
            case "lang" -> {
                if (s instanceof Player p) plugin.menus().openLang(p);
                else plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
            }
            case "admin" -> {
                if (s instanceof Player p) plugin.menus().openAdmin(p);
                else plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
            }
            case "filter", "filters" -> {
                if (plugin.filters() == null) plugin.messageService().send(s, MessageRequest.prefixed("module-disabled"));
                else if (a.length > 1 && a[1].equalsIgnoreCase("gui")) {
                    if (s instanceof Player p) plugin.filters().openAdminGui(p);
                    else plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
                } else plugin.filters().command(s, Arrays.copyOfRange(a, 1, a.length));
            }
            case "notify" -> {
                if (!(s instanceof Player p)) plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
                else if (plugin.announcer() == null) plugin.messageService().send(s, MessageRequest.prefixed("module-disabled"));
                else plugin.announcer().notifyCommand(p, Arrays.copyOfRange(a, 1, a.length));
            }
            case "view" -> {
                if (s instanceof Player p && a.length > 1) plugin.tokens().open(p, a[1]);
            }
            case "reload" -> {
                if (!admin(s)) return true;
                if (plugin.reloadAll()) plugin.messageService().send(s, MessageRequest.prefixed("reloaded"));
                else plugin.messageService().send(s, MessageRequest.prefixed("reload-invalid-config"));
            }
            case "module" -> {
                if (admin(s)) module(s, a);
            }
            case "quick", "cosmetic" -> {
                if (admin(s)) moved(s);
            }
            case "refresh" -> {
                if (admin(s)) refresh(s, a);
            }
            case "coins" -> {
                if (admin(s)) coins(s, a);
            }
            case "info" -> {
                if (admin(s)) info(s);
            }
            case "game" -> {
                if (!admin(s)) return true;
                if (plugin.games() == null) plugin.messageService().send(s, MessageRequest.prefixed("module-disabled"));
                else plugin.games().command(s, Arrays.copyOfRange(a, 1, a.length));
            }
            case "motd", "welcome" -> {
                if (admin(s)) motd(s, a);
            }
            case "menus" -> {
                if (admin(s)) menusList(s);
            }
            case "check", "doctor" -> {
                if (!admin(s)) return true;
                List<String> l = plugin.doctor().run();
                if (l.isEmpty()) {
                    plugin.messageService().send(s, MessageRequest.prefixed("check-ok"));
                } else {
                    s.sendMessage(plugin.messages().msg(s, "check-header", Placeholder.unparsed("count", String.valueOf(l.size()))));
                    for (int i = 0; i < Math.min(30, l.size()); i++) {
                        s.sendMessage(plugin.messages().msg(s, "check-item", Placeholder.unparsed("text", l.get(i))));
                    }
                    if (l.size() > 30) s.sendMessage(plugin.messages().msg(s, "check-more", Placeholder.unparsed("count", String.valueOf(l.size() - 30))));
                }
            }
            case "metrics", "pipeline" -> {
                if (admin(s)) pipelineMetrics(s);
            }
            case "book" -> {
                if (!admin(s)) return true;
                if (a.length < 2) {
                    plugin.messageService().send(s, MessageRequest.prefixed("book-usage"));
                    return true;
                }
                Player target = a.length > 2 ? Bukkit.getPlayerExact(a[2]) : (s instanceof Player pl ? pl : null);
                if (target == null) {
                    s.sendMessage(plugin.messages().msg(s, a.length > 2 ? "player-not-found" : "only-players"));
                } else if (plugin.customCommands() == null || !plugin.customCommands().openBook(target, a[1])) {
                    s.sendMessage(plugin.messages().msg(s, "book-not-found", Placeholder.unparsed("name", a[1])));
                }
            }
            case "delmsg" -> delmsg(s, a);
            case "chatlog" -> chatlog(s, a);
            case "actions" -> actions(s, a);
            default -> plugin.messageService().send(s, MessageRequest.of("help"));
        }
        return true;
    }

    private void pipelineMetrics(CommandSender sender) {
        List<ChatPipelineMetrics.Snapshot> snapshots = plugin.chatPipelineMetrics().snapshot();
        sender.sendMessage(plugin.messages().msg(sender, "chat-metrics-header"));
        if (snapshots.isEmpty()) {
            plugin.messageService().send(sender, MessageRequest.of("chat-metrics-empty"));
        } else {
            for (ChatPipelineMetrics.Snapshot snapshot : snapshots) {
                String stageKey = "chat-metrics-stage-" + snapshot.stage().key();
                sender.sendMessage(plugin.messages().msg(sender, "chat-metrics-row",
                        Placeholder.component("stage", plugin.messages().msg(sender, stageKey)),
                        Placeholder.unparsed("count", String.valueOf(snapshot.count())),
                        Placeholder.unparsed("p50", ChatPipelineMetrics.formatNanos(snapshot.p50Nanos())),
                        Placeholder.unparsed("p95", ChatPipelineMetrics.formatNanos(snapshot.p95Nanos())),
                        Placeholder.unparsed("p99", ChatPipelineMetrics.formatNanos(snapshot.p99Nanos())),
                        Placeholder.unparsed("max", ChatPipelineMetrics.formatNanos(snapshot.maxNanos()))));
            }
        }

        ChatRuleExecutor executor = plugin.chatRuleExecutor();
        if (executor == null || executor.isShutdown()) {
            plugin.messageService().send(sender, MessageRequest.of("chat-metrics-executor-offline"));
        } else {
            sender.sendMessage(plugin.messages().msg(sender, "chat-metrics-executor",
                    Placeholder.unparsed("active", String.valueOf(executor.activeWorkers())),
                    Placeholder.unparsed("workers", String.valueOf(executor.maximumWorkers())),
                    Placeholder.unparsed("queued", String.valueOf(executor.queuedTasks())),
                    Placeholder.unparsed("capacity", String.valueOf(executor.queueCapacity())),
                    Placeholder.unparsed("rejected", String.valueOf(executor.rejectedTasks())),
                    Placeholder.unparsed("timeouts", String.valueOf(executor.timedOutTasks()))));
        }
    }

    // ---------------------------------------------------------------- bienvenida y menús

    /** /sourcechat motd list | preview [perfil]: lista los perfiles de bienvenida o muestra uno solo a quien lo ejecuta. */
    private void motd(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        Motd w = plugin.motd();
        if (w == null) {
            plugin.messageService().send(s, MessageRequest.prefixed("module-disabled"));
            return;
        }
        String sub = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        if (sub.equals("list")) {
            s.sendMessage(plugin.messages().msg(s, "motd-list", Placeholder.unparsed("list", String.join(", ", w.ids()))));
        } else if (sub.equals("preview")) {
            if (!(s instanceof Player p)) {
                plugin.messageService().send(s, MessageRequest.prefixed("only-players"));
                return;
            }
            String id = a.length > 2 ? a[2] : null;
            if (!w.preview(p, id)) {
                s.sendMessage(plugin.messages().msg(s, "motd-unknown", Placeholder.unparsed("id", id == null ? "-" : Styler.plain(id, 30))));
            }
        } else {
            plugin.messageService().send(s, MessageRequest.prefixed("usage-motd"));
        }
    }

    /** /sourcechat menus: lista los menús cargados desde menus/ con su tipo y tamaño. */
    private void menusList(CommandSender s) {
        MenuFile mf = plugin.menuFile();
        StringBuilder sb = new StringBuilder();
        if (mf != null) {
            for (String n : mf.names()) {
                MenuFile.Def d = mf.def(n);
                if (d == null) continue;
                if (sb.length() > 0) sb.append(", ");
                sb.append(n).append(" (").append(d.type().name().toLowerCase(Locale.ROOT));
                if (d.type() == org.bukkit.event.inventory.InventoryType.CHEST) sb.append(' ').append(d.rows()).append('x').append(9);
                sb.append(')');
            }
        }
        s.sendMessage(plugin.messages().msg(s, "menus-list", Placeholder.unparsed("list", sb.length() == 0 ? "-" : sb.toString())));
    }

    // ---------------------------------------------------------------- herramientas de moderación

    /** /sourcechat delmsg <id|jugador>: elimina un mensaje (el botón [✖] del chat usa el id). */
    private void delmsg(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!s.hasPermission("sourcechat.delete")) {
            plugin.messageService().send(s, MessageRequest.prefixed("no-permission"));
            return;
        }
        if (a.length < 2) {
            plugin.messageService().send(s, MessageRequest.prefixed("usage-delmsg"));
            return;
        }
        ChatLog log = plugin.chatLog();
        long id = -1;
        try {
            id = Long.parseLong(a[1]);
        } catch (NumberFormatException ex) {
            ChatLog.Entry last = log.lastOf(a[1], s.hasPermission("sourcechat.delete.restricted"));
            if (last != null) id = last.id();
        }
        if (id < 0 || !log.delete(id, s.getName(), s.hasPermission("sourcechat.delete.restricted"))) {
            plugin.messageService().send(s, MessageRequest.prefixed("delete-missing"));
        }
    }

    /** /sourcechat chatlog [jugador] [n]: últimos mensajes del chat. */
    private void chatlog(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!s.hasPermission("sourcechat.logs")) {
            plugin.messageService().send(s, MessageRequest.prefixed("no-permission"));
            return;
        }
        String who = null;
        int n = 15;
        for (int i = 1; i < a.length; i++) {
            try {
                n = Math.max(1, Math.min(50, Integer.parseInt(a[i])));
            } catch (NumberFormatException ex) {
                who = a[i];
            }
        }
        List<ChatLog.Entry> l = plugin.chatLog().last(n, who, s.hasPermission("sourcechat.logs.restricted"));
        if (l.isEmpty()) {
            plugin.messageService().send(s, MessageRequest.prefixed("log-empty"));
            return;
        }
        for (ChatLog.Entry e : l) {
            s.sendMessage(plugin.messages().msg(s, "chatlog-line", Placeholder.unparsed("id", String.valueOf(e.id())),
                    Placeholder.unparsed("time", ModLog.time(e.time()).substring(11)),
                    Placeholder.unparsed("channel", e.channel()), Placeholder.unparsed("player", e.name()),
                    Placeholder.unparsed("message", e.text())));
        }
    }

    /** /sourcechat actions [n] [jugador]: registro de acciones de moderación. */
    private void actions(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!s.hasPermission("sourcechat.logs")) {
            plugin.messageService().send(s, MessageRequest.prefixed("no-permission"));
            return;
        }
        String who = null;
        int n = 15;
        for (int i = 1; i < a.length; i++) {
            try {
                n = Math.max(1, Math.min(50, Integer.parseInt(a[i])));
            } catch (NumberFormatException ex) {
                who = a[i];
            }
        }
        List<ModLog.Entry> l = plugin.modlog().last(n, who);
        if (l.isEmpty()) {
            plugin.messageService().send(s, MessageRequest.prefixed("log-empty"));
            return;
        }
        for (ModLog.Entry e : l) {
            s.sendMessage(plugin.messages().msg(s, "action-line", Placeholder.unparsed("time", ModLog.time(e.time())),
                    Placeholder.unparsed("actor", e.actor()), Placeholder.unparsed("action", e.action()),
                    Placeholder.unparsed("target", e.target()), Placeholder.unparsed("detail", e.detail())));
        }
    }

    // ---------------------------------------------------------------- módulos

    private void module(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (a.length < 3) {
            for (String m : SourceChat.MODULES) {
                s.sendMessage(plugin.messages().msg(s, "module-line", Placeholder.unparsed("module", m),
                        Placeholder.parsed("state", st.raw(s, st.module(m) ? "state-on" : "state-off"))));
            }
            plugin.messageService().send(s, MessageRequest.prefixed("module-usage"));
            return;
        }
        String m = a[1].toLowerCase(Locale.ROOT);
        if (!SourceChat.MODULES.contains(m)) {
            s.sendMessage(plugin.messages().msg(s, "module-unknown", Placeholder.unparsed("list", String.join(", ", SourceChat.MODULES))));
            return;
        }
        boolean on = switch (a[2].toLowerCase(Locale.ROOT)) {
            case "on", "true", "enable", "activar" -> true;
            case "off", "false", "disable", "desactivar" -> false;
            default -> !st.module(m);
        };
        plugin.setModule(m, on);
        s.sendMessage(plugin.messages().msg(s, "module-set", Placeholder.unparsed("module", m),
                Placeholder.parsed("state", plugin.settings().raw(s, on ? "state-on" : "state-off"))));
    }

    // ---------------------------------------------------------------- tienda movida a SourceCosmetics

    private void moved(CommandSender s) {
        plugin.messageService().send(s, MessageRequest.prefixed("moved-cosmetics"));
    }

    /** /sourcechat refresh [jugador|all]: vuelve a leer apodo y cosméticos (lo usa SourceCosmetics al equipar algo). */
    private void refresh(CommandSender s, String[] a) {
        if (a.length < 2 || a[1].equalsIgnoreCase("all")) {
            Cosmo.refreshAll();
            plugin.names().applyAll();
        } else {
            Player t = Bukkit.getPlayerExact(a[1]);
            if (t == null) {
                plugin.messageService().send(s, MessageRequest.prefixed("player-not-found"));
                return;
            }
            Cosmo.refresh(t);
            plugin.names().apply(t);
        }
        if (s instanceof Player) plugin.messageService().send(s, MessageRequest.prefixed("refresh-done"));
    }

    // ---------------------------------------------------------------- monedas

    private void coins(CommandSender s, String[] a) {
        Settings st = plugin.settings();
        if (!plugin.eco().available()) {
            plugin.messageService().send(s, MessageRequest.prefixed("economy-error"));
            return;
        }
        if (a.length < 3) {
            plugin.messageService().send(s, MessageRequest.of("coins-usage"));
            return;
        }
        String sub = a[1].toLowerCase(Locale.ROOT);
        ProfileStore.Target t = plugin.profiles().target(a[2]);
        if (t == null) {
            plugin.messageService().send(s, MessageRequest.prefixed("player-not-found"));
            return;
        }
        org.bukkit.OfflinePlayer target = t.online() != null ? t.online()
                : plugin.profiles().nameMode() ? Bukkit.getOfflinePlayer(t.name()) : Bukkit.getOfflinePlayer(t.id());
        if (sub.equals("balance")) {
            s.sendMessage(plugin.messages().msg(s, "coins-balance-other", Placeholder.unparsed("player", t.name()),
                    Placeholder.unparsed("coins", plugin.eco().fmt(plugin.eco().balance(target)))));
            return;
        }
        if (a.length < 4 || !a[3].matches("\\d{1,12}")) {
            plugin.messageService().send(s, MessageRequest.of("coins-usage"));
            return;
        }
        long amount = Long.parseLong(a[3]);
        switch (sub) {
            case "give" -> {
                if (!plugin.eco().deposit(target, amount)) {
                    plugin.messageService().send(s, MessageRequest.prefixed("economy-error"));
                    return;
                }
            }
            case "take" -> {
                long remove = Math.min(amount, plugin.eco().balance(target));
                if (remove > 0 && !plugin.eco().withdraw(target, remove)) {
                    plugin.messageService().send(s, MessageRequest.prefixed("economy-error"));
                    return;
                }
            }
            case "set" -> {
                if (!plugin.eco().set(target, amount)) {
                    plugin.messageService().send(s, MessageRequest.prefixed("economy-error"));
                    return;
                }
            }
            default -> {
                plugin.messageService().send(s, MessageRequest.of("coins-usage"));
                return;
            }
        }
        s.sendMessage(plugin.messages().msg(s, "coins-changed", Placeholder.unparsed("player", t.name()),
                Placeholder.unparsed("coins", plugin.eco().fmt(amount))));
    }

    // ---------------------------------------------------------------- info

    private void info(CommandSender s) {
        Settings st = plugin.settings();
        s.sendMessage(plugin.messages().fmt(s, "info",
                Placeholder.unparsed("version", plugin.getPluginMeta().getVersion()),
                Placeholder.unparsed("identity", plugin.profiles().nameMode() ? "name (offline)" : "uuid (online)"),
                Placeholder.unparsed("language", plugin.lang().def()),
                Placeholder.unparsed("languages", String.join(", ", plugin.lang().codes())),
                Placeholder.unparsed("economy", plugin.eco().providerName()),
                Placeholder.unparsed("papi", String.valueOf(plugin.papi())),
                Placeholder.unparsed("modules", String.join(", ", SourceChat.MODULES.stream().filter(st::module).toList()))));
    }

    // ---------------------------------------------------------------- tab

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        boolean adm = s.hasPermission("sourcechat.admin");
        if (a.length == 1) {
            out.addAll(List.of("menu", "help", "lang", "notify"));
            if (s.hasPermission("sourcechat.mod") || s.hasPermission("sourcechat.filter.list")
                    || s.hasPermission("sourcechat.filter.lexicon") || adm) out.add("filter");
            if (s.hasPermission("sourcechat.mod")) out.add("admin");
            if (s.hasPermission("sourcechat.delete")) out.add("delmsg");
            if (s.hasPermission("sourcechat.logs")) out.addAll(List.of("chatlog", "actions"));
            if (adm) out.addAll(List.of("reload", "module", "refresh", "coins", "info", "game", "motd", "menus", "check", "metrics", "pipeline", "book"));
        } else if (a.length == 2 && (a[0].equalsIgnoreCase("chatlog") || a[0].equalsIgnoreCase("actions")
                || a[0].equalsIgnoreCase("delmsg")) && s.hasPermission("sourcechat.logs")) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else if (adm || ((a[0].equalsIgnoreCase("filter") || a[0].equalsIgnoreCase("filters"))
                && (s.hasPermission("sourcechat.filter.list") || s.hasPermission("sourcechat.filter.lexicon")))) {
            String sub = a[0].toLowerCase(Locale.ROOT);
            if (sub.equals("book") && a.length == 2 && plugin.customCommands() != null) {
                for (String n : plugin.customCommands().names()) if (plugin.customCommands().hasBook(n)) out.add(n);
            } else if (sub.equals("book") && a.length == 3) {
                for (Player pl : Bukkit.getOnlinePlayers()) out.add(pl.getName());
            } else if ((sub.equals("filter") || sub.equals("filters")) && plugin.filters() != null) {
                out.addAll(plugin.filters().tab(s, Arrays.copyOfRange(a, 1, a.length)));
            } else if (sub.equals("module")) {
                if (a.length == 2) out.addAll(SourceChat.MODULES);
                else if (a.length == 3) out.addAll(List.of("on", "off", "toggle"));
            } else if (sub.equals("refresh")) {
                if (a.length == 2) {
                    out.add("all");
                    for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
                }
            } else if (sub.equals("coins")) {
                if (a.length == 2) out.addAll(List.of("give", "take", "set", "balance"));
                else if (a.length == 3) for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            } else if (sub.equals("motd")) {
                if (a.length == 2) out.addAll(List.of("list", "preview"));
                else if (a.length == 3 && a[1].equalsIgnoreCase("preview") && plugin.motd() != null) out.addAll(plugin.motd().ids());
            } else if (sub.equals("game") && plugin.games() != null) {
                out.addAll(plugin.games().tab(s, Arrays.copyOfRange(a, 1, a.length)));
            }
        }
        String last = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(o -> !o.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
