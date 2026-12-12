package com.rankedsmp.welcome;

import com.rankedsmp.Msg;
import com.rankedsmp.RankedSMP;
import com.rankedsmp.data.PlayerData;
import com.rankedsmp.data.Rank;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** First-join welcome and the starting-rank spin. */
public final class WelcomeManager {
    private record Option(Rank rank, double weight, int elo) {}

    /** Gaps (in ticks) between spin frames: fast at first, then slowing down. */
    private static final int[] SPIN_GAPS = {2, 2, 2, 2, 2, 2, 3, 3, 3, 4, 4, 5, 6, 7, 9, 11, 14, 18};
    private static final int RULES_AT = 60;
    private static final int SPIN_AT = 110;

    private final RankedSMP plugin;
    private final Map<UUID, BukkitTask> running = new HashMap<>();

    public WelcomeManager(RankedSMP plugin) {
        this.plugin = plugin;
    }

    private List<Option> options() {
        List<Option> list = new ArrayList<>();
        ConfigurationSection sec = plugin.getConfig().getConfigurationSection("first-join.spin");
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                Rank r = Rank.byName(key);
                if (r == null) {
                    plugin.getLogger().warning("Unknown rank in first-join.spin: " + key);
                    continue;
                }
                list.add(new Option(r, sec.getDouble(key + ".weight", 0), sec.getInt(key + ".elo", r.minElo())));
            }
        }
        if (list.isEmpty()) list.add(new Option(Rank.UNRANKED, 1, 700));
        return list;
    }

    private static Option pick(List<Option> options) {
        double total = 0;
        for (Option o : options) total += Math.max(0, o.weight);
        double roll = ThreadLocalRandom.current().nextDouble() * total;
        for (Option o : options) {
            roll -= Math.max(0, o.weight);
            if (roll <= 0) return o;
        }
        return options.get(options.size() - 1);
    }

    private static Title.Times times(long stayMs) {
        return Title.Times.times(Duration.ZERO, Duration.ofMillis(stayMs), Duration.ofMillis(300));
    }

    public void start(Player player) {
        cancel(player.getUniqueId());
        PlayerData d = plugin.data().getOrCreate(player);
        d.protectionUntil = System.currentTimeMillis() + plugin.getConfig().getInt("first-join.protection-minutes", 30) * 60_000L;
        plugin.data().save(d);

        List<Option> options = options();
        Option result = pick(options);

        List<Integer> frameTicks = new ArrayList<>();
        int t = SPIN_AT;
        for (int gap : SPIN_GAPS) {
            frameTicks.add(t);
            t += gap;
        }
        final int revealAt = t + 10;
        UUID id = player.getUniqueId();

        BukkitTask task = new BukkitRunnable() {
            int tick = 0;
            int frame = 0;
            Rank shown = null;

            @Override
            public void run() {
                Player p = Bukkit.getPlayer(id);
                if (p == null) {
                    cancel();
                    running.remove(id);
                    return;
                }
                if (tick == 0) {
                    String server = plugin.getConfig().getString("server-name", "Ranked SMP");
                    p.showTitle(Title.title(Msg.mm("<gold><bold>Welcome"), Msg.mm("<yellow>to " + server), times(2500)));
                    p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                }
                if (tick == RULES_AT) {
                    for (String line : plugin.getConfig().getStringList("first-join.rules")) p.sendMessage(Msg.mm(line));
                }
                if (frame < frameTicks.size() && tick == frameTicks.get(frame)) {
                    Rank next;
                    do {
                        next = options.get(ThreadLocalRandom.current().nextInt(options.size())).rank;
                    } while (options.size() > 1 && next == shown);
                    shown = next;
                    p.showTitle(Title.title(Component.text(next.display(), next.color()),
                            Msg.mm("<gray>Rolling your starting rank..."), times(1500)));
                    float pitch = 0.8f + 0.06f * frame;
                    p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, Math.min(2f, pitch));
                    frame++;
                }
                if (tick == revealAt) {
                    reveal(p, result);
                    cancel();
                    running.remove(id);
                    return;
                }
                tick++;
            }
        }.runTaskTimer(plugin, 20L, 1L);
        running.put(id, task);
    }

    private void reveal(Player p, Option result) {
        PlayerData d = plugin.data().getOrCreate(p);
        d.elo = result.elo;
        d.fights = 0;
        d.initialized = true;
        plugin.data().eloChanged(d);

        Component rankText = Component.text(result.rank.display(), result.rank.color());
        p.showTitle(Title.title(rankText, Msg.mm("<white>is your starting rank!"),
                Title.Times.times(Duration.ZERO, Duration.ofSeconds(3), Duration.ofMillis(800))));
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
        p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, p.getLocation().add(0, 1, 0), 40, 0.6, 0.8, 0.6);

        Msg.broadcast("<white><name></white> <gray>joined and rolled</gray> <rank><gray>!</gray>",
                Msg.p("name", p.getName()), Msg.c("rank", rankText));
        Msg.send(p, "<gray>You start at <yellow><elo> Elo</yellow>. You have <white><min> minutes</white> of new-player protection (it ends if you attack someone).",
                Msg.p("elo", result.elo), Msg.p("min", plugin.getConfig().getInt("first-join.protection-minutes", 30)));
    }

    public void cancel(UUID id) {
        BukkitTask t = running.remove(id);
        if (t != null) t.cancel();
    }
}
