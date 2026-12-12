package com.rankedsmp.elo;

import com.rankedsmp.Msg;
import com.rankedsmp.RankedSMP;
import com.rankedsmp.data.PlayerData;
import com.rankedsmp.data.Rank;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Elo math and everything that happens when a player dies. */
public final class EloService {
    private record Credit(PlayerData data, double share) {}

    private final RankedSMP plugin;
    private final Map<String, Long> killCooldowns = new HashMap<>();
    private final Map<String, Long> swapCooldowns = new HashMap<>();

    public EloService(RankedSMP plugin) {
        this.plugin = plugin;
    }

    public static double expected(int rating, int opponent) {
        return 1.0 / (1.0 + Math.pow(10, (opponent - rating) / 400.0));
    }

    private int kFor(PlayerData d) {
        FileConfiguration c = plugin.getConfig();
        return d.fights < c.getInt("elo.provisional-fights", 10)
                ? c.getInt("elo.provisional-k-factor", 48)
                : c.getInt("elo.k-factor", 32);
    }

    public void handleDeath(Player victim, boolean combatLog) {
        UUID vid = victim.getUniqueId();
        FileConfiguration c = plugin.getConfig();
        long window = combatLog ? plugin.combat().tagMs() : c.getInt("elo.credit-window", 15) * 1000L;
        Map<UUID, Double> shares = plugin.damage().shares(vid, window);
        plugin.damage().clear(vid);
        plugin.combat().untag(victim);

        boolean victimIsTarget = plugin.bounty().isTarget(vid);
        PlayerData vd = plugin.data().get(vid);
        if (vd == null || !vd.initialized) return;

        long now = System.currentTimeMillis();
        long killCd = c.getLong("elo.same-victim-cooldown", 3600) * 1000L;
        boolean blockIp = c.getBoolean("elo.block-same-ip", true);

        List<Credit> eligible = new ArrayList<>();
        for (Map.Entry<UUID, Double> e : shares.entrySet()) {
            PlayerData ad = plugin.data().get(e.getKey());
            if (ad == null || !ad.initialized || ad.uuid.equals(vid)) continue;
            Player ap = Bukkit.getPlayer(ad.uuid);
            if (blockIp && ad.lastIp != null && ad.lastIp.equals(vd.lastIp)) {
                if (ap != null) Msg.send(ap, "<gray>No Elo: you share an IP with <name>.", Msg.p("name", vd.name));
                continue;
            }
            Long last = killCooldowns.get(ad.uuid + ":" + vid);
            if (last != null && now - last < killCd) {
                if (ap != null) Msg.send(ap, "<gray>No Elo: you killed <name> too recently.", Msg.p("name", vd.name));
                continue;
            }
            eligible.add(new Credit(ad, e.getValue()));
        }

        if (eligible.isEmpty()) {
            if (victimIsTarget) plugin.bounty().onTargetDied(null);
            return;
        }

        Credit top = eligible.get(0);
        for (Credit cr : eligible) if (cr.share > top.share) top = cr;

        if (trySwap(vd, top.data, now)) {
            for (Credit cr : eligible) {
                cr.data.fights++;
                plugin.data().save(cr.data);
            }
            vd.fights++;
            plugin.data().save(vd);
            killCooldowns.put(top.data.uuid + ":" + vid, now);
            if (victimIsTarget) plugin.bounty().onTargetDied(top.data.name);
            return;
        }

        double bountyMult = c.getDouble("bounty.elo-multiplier", 2.0);
        Rank victimBefore = vd.rank();
        int totalLoss = 0;
        List<PlayerData> changed = new ArrayList<>();
        changed.add(vd);
        for (Credit cr : eligible) {
            PlayerData ad = cr.data;
            double mult = 1.0;
            if (victimIsTarget) mult = bountyMult;
            if (plugin.bounty().isTarget(ad.uuid)) {
                mult = bountyMult;
                plugin.bounty().recordTargetKill();
            }
            int gain = (int) Math.round(kFor(ad) * (1.0 - expected(ad.elo, vd.elo)) * cr.share * mult);
            Rank before = ad.rank();
            ad.elo += gain;
            ad.fights++;
            totalLoss += gain;
            killCooldowns.put(ad.uuid + ":" + vid, now);
            changed.add(ad);
            Player ap = Bukkit.getPlayer(ad.uuid);
            if (ap != null) {
                Msg.send(ap, "<green>+<gain> Elo</green> <gray>for killing <name> (now <elo>)",
                        Msg.p("gain", gain), Msg.p("name", vd.name), Msg.p("elo", ad.elo));
                announceRankChange(ap, before, ad.rank());
            }
        }

        int floor = c.getInt("elo.rating-floor", 100);
        vd.elo = Math.max(floor, vd.elo - totalLoss);
        vd.fights++;
        Msg.send(victim, "<red>-<loss> Elo</red> <gray>(now <elo>)", Msg.p("loss", totalLoss), Msg.p("elo", vd.elo));
        announceRankChange(victim, victimBefore, vd.rank());

        plugin.data().eloChanged(changed.toArray(new PlayerData[0]));
        if (victimIsTarget) plugin.bounty().onTargetDied(top.data.name);
    }

    /** Top-3 swap. Returns true if a swap happened. */
    private boolean trySwap(PlayerData victim, PlayerData killer, long now) {
        FileConfiguration c = plugin.getConfig();
        if (!c.getBoolean("top-players.swap.enabled", true)) return false;
        int topSpots = c.getInt("top-players.swap.top-spots", 3);
        int vPos = plugin.data().position(victim.uuid);
        int kPos = plugin.data().position(killer.uuid);
        if (vPos < 1 || vPos > topSpots || kPos <= vPos) return false;

        String pair = victim.uuid.compareTo(killer.uuid) < 0
                ? victim.uuid + ":" + killer.uuid : killer.uuid + ":" + victim.uuid;
        long pairCd = c.getLong("top-players.swap.pair-cooldown-hours", 24) * 3_600_000L;
        Long last = swapCooldowns.get(pair);
        Player kp = Bukkit.getPlayer(killer.uuid);
        if (last != null && now - last < pairCd) {
            if (kp != null) Msg.send(kp, "<gray>No swap: you two swapped too recently. Normal Elo applies.");
            return false;
        }

        Rank kBefore = killer.rank();
        Rank vBefore = victim.rank();
        int tmp = killer.elo;
        killer.elo = victim.elo;
        victim.elo = tmp;
        swapCooldowns.put(pair, now);
        plugin.data().eloChanged(victim, killer);

        Msg.broadcast("<gold><bold><killer></bold> took the <yellow>#<pos></yellow> spot from <bold><victim></bold>!",
                Msg.p("killer", killer.name), Msg.p("victim", victim.name), Msg.p("pos", vPos));
        Player vp = Bukkit.getPlayer(victim.uuid);
        if (kp != null) {
            kp.showTitle(Title.title(Msg.mm("<gold><bold>#" + vPos), Msg.mm("<yellow>You took the spot!"),
                    Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(3), Duration.ofMillis(500))));
            kp.playSound(kp.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            announceRankChange(kp, kBefore, killer.rank());
        }
        if (vp != null) {
            Msg.send(vp, "<red>You lost your #<pos> spot. Your Elo is now <elo>.", Msg.p("pos", vPos), Msg.p("elo", victim.elo));
            announceRankChange(vp, vBefore, victim.rank());
        }
        return true;
    }

    public void announceRankChange(Player p, Rank before, Rank after) {
        if (before == after) return;
        boolean up = after.ordinal() > before.ordinal();
        Component main = Component.text(after.display(), after.color());
        p.showTitle(Title.title(main, Msg.mm(up ? "<green>Ranked up!" : "<red>Ranked down"),
                Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(2), Duration.ofMillis(500))));
        p.playSound(p.getLocation(), up ? Sound.ENTITY_PLAYER_LEVELUP : Sound.ENTITY_VILLAGER_NO, 1f, 1f);
        if (up) {
            Msg.broadcast("<name> ranked up to <rank>!", Msg.p("name", p.getName()), Msg.c("rank", main));
        }
    }
}
