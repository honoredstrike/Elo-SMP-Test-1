package com.rankedsmp;

import com.rankedsmp.data.PlayerData;
import com.rankedsmp.data.Rank;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /elo, /leaderboard, /backpack and /rankedadmin. */
public final class Commands implements CommandExecutor, TabCompleter {
    private final RankedSMP plugin;

    public Commands(RankedSMP plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        switch (cmd.getName().toLowerCase(Locale.ROOT)) {
            case "elo" -> elo(sender, args);
            case "leaderboard" -> leaderboard(sender);
            case "backpack" -> {
                if (sender instanceof Player p) plugin.backpacks().open(p);
                else sender.sendMessage("Players only.");
            }
            case "rankedadmin" -> admin(sender, args);
            default -> { return false; }
        }
        return true;
    }

    private void elo(CommandSender sender, String[] args) {
        PlayerData d;
        if (args.length > 0) {
            d = plugin.data().byName(args[0]);
        } else if (sender instanceof Player p) {
            d = plugin.data().get(p.getUniqueId());
        } else {
            sender.sendMessage("Usage: /elo <player>");
            return;
        }
        if (d == null || !d.initialized) {
            Msg.send(sender, "<red>That player isn't ranked yet.");
            return;
        }
        int pos = plugin.data().position(d.uuid);
        Rank r = d.rank();
        Msg.send(sender, "<white><name></white> <gray>—</gray> <rank> <gray>|</gray> <yellow><elo> Elo</yellow> <gray>| #<pos> | <fights> fights",
                Msg.p("name", d.name), Msg.c("rank", Component.text(r.display(), r.color())),
                Msg.p("elo", d.elo), Msg.p("pos", pos), Msg.p("fights", d.fights));
    }

    private void leaderboard(CommandSender sender) {
        List<PlayerData> top = plugin.data().top(10);
        sender.sendMessage(Msg.mm("<gold><bold>Leaderboard"));
        if (top.isEmpty()) {
            sender.sendMessage(Msg.mm("<gray>Nobody is ranked yet."));
            return;
        }
        int i = 1;
        for (PlayerData d : top) {
            Rank r = d.rank();
            sender.sendMessage(Msg.mm("<gold>#<pos></gold> <white><name></white> <rank> <yellow><elo></yellow>",
                    Msg.p("pos", i++), Msg.p("name", d.name), Msg.c("rank", Component.text(r.display(), r.color())),
                    Msg.p("elo", d.elo)));
        }
    }

    private void admin(CommandSender sender, String[] args) {
        if (!sender.hasPermission("rankedsmp.admin")) {
            Msg.send(sender, "<red>No permission.");
            return;
        }
        if (args.length == 0) {
            adminHelp(sender);
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "setelo", "addelo" -> {
                if (args.length < 3) { Msg.send(sender, "<red>Usage: /rsa " + args[0] + " <player> <amount>"); return; }
                PlayerData d = plugin.data().byName(args[1]);
                if (d == null) { Msg.send(sender, "<red>Unknown player."); return; }
                int n;
                try { n = Integer.parseInt(args[2]); } catch (NumberFormatException ex) { Msg.send(sender, "<red>Not a number."); return; }
                d.elo = args[0].equalsIgnoreCase("setelo") ? n : d.elo + n;
                d.initialized = true;
                plugin.data().eloChanged(d);
                Msg.send(sender, "<green><name> now has <elo> Elo.", Msg.p("name", d.name), Msg.p("elo", d.elo));
            }
            case "respin" -> {
                if (args.length < 2) { Msg.send(sender, "<red>Usage: /rsa respin <player>"); return; }
                Player t = Bukkit.getPlayerExact(args[1]);
                if (t == null) { Msg.send(sender, "<red>Player must be online."); return; }
                PlayerData d = plugin.data().getOrCreate(t);
                d.initialized = false;
                plugin.data().eloChanged(d);
                plugin.welcome().start(t);
                Msg.send(sender, "<green>Restarted the rank spin for <name>.", Msg.p("name", t.getName()));
            }
            case "bounty" -> {
                String sub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "status";
                switch (sub) {
                    case "start" -> Msg.send(sender, plugin.bounty().start(true)
                            ? "<green>Bounty starting." : "<red>A bounty is already running.");
                    case "stop" -> plugin.bounty().stop();
                    default -> Msg.send(sender, "<gray>Bounty: <white><s>", Msg.p("s", plugin.bounty().status()));
                }
            }
            case "season" -> {
                String sub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "info";
                if (sub.equals("reset")) {
                    plugin.seasonReset();
                } else {
                    Msg.send(sender, "<gray><s>", Msg.p("s", plugin.seasonInfo()));
                }
            }
            case "reload" -> {
                plugin.reload();
                Msg.send(sender, "<green>RankedSMP config reloaded.");
            }
            default -> adminHelp(sender);
        }
    }

    private void adminHelp(CommandSender s) {
        s.sendMessage(Msg.mm("<gold>/rsa setelo|addelo <player> <amount>"));
        s.sendMessage(Msg.mm("<gold>/rsa respin <player>"));
        s.sendMessage(Msg.mm("<gold>/rsa bounty start|stop|status"));
        s.sendMessage(Msg.mm("<gold>/rsa season reset|info"));
        s.sendMessage(Msg.mm("<gold>/rsa reload"));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        if (name.equals("rankedadmin")) {
            if (args.length == 1) out.addAll(List.of("setelo", "addelo", "respin", "bounty", "season", "reload"));
            else if (args.length == 2 && args[0].equalsIgnoreCase("bounty")) out.addAll(List.of("start", "stop", "status"));
            else if (args.length == 2 && args[0].equalsIgnoreCase("season")) out.addAll(List.of("reset", "info"));
            else if (args.length == 2) for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else if (name.equals("elo") && args.length == 1) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        }
        String last = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
