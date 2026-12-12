package com.rankedsmp.bounty;

import com.rankedsmp.Msg;
import com.rankedsmp.RankedSMP;
import com.rankedsmp.data.PlayerData;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** The Bounty Hunter event. */
public final class BountyManager implements Listener {
    private enum State { IDLE, WARNING, ACTIVE }

    private final RankedSMP plugin;
    private State state = State.IDLE;
    private UUID target;
    private UUID lastTarget;
    private long nextStartAt;
    private long warnEndsAt;
    private long startedAt;
    private long endAt;
    private int targetKills;
    private BossBar bar;

    public BountyManager(RankedSMP plugin) {
        this.plugin = plugin;
        scheduleNext();
    }

    private FileConfiguration cfg() {
        return plugin.getConfig();
    }

    public boolean isTarget(UUID uuid) {
        return state == State.ACTIVE && uuid.equals(target);
    }

    public UUID targetId() {
        return state == State.ACTIVE ? target : null;
    }

    public void recordTargetKill() {
        if (state == State.ACTIVE) targetKills++;
    }

    private void scheduleNext() {
        if (!cfg().getBoolean("bounty.enabled", true)) {
            nextStartAt = Long.MAX_VALUE;
            return;
        }
        int min = cfg().getInt("bounty.interval-minutes-min", 120);
        int max = Math.max(min, cfg().getInt("bounty.interval-minutes-max", 180));
        int minutes = ThreadLocalRandom.current().nextInt(min, max + 1);
        nextStartAt = System.currentTimeMillis() + minutes * 60_000L;
    }

    /** Runs every second. */
    public void tick() {
        long now = System.currentTimeMillis();
        switch (state) {
            case IDLE -> {
                if (now >= nextStartAt && !start(false)) scheduleNext();
            }
            case WARNING -> {
                if (now >= warnEndsAt) begin();
            }
            case ACTIVE -> {
                if (now >= endAt) survived();
                else updateBar();
            }
        }
    }

    /** Starts the warning countdown. Returns false if it can't start. */
    public boolean start(boolean forced) {
        if (state != State.IDLE) return false;
        if (!forced && Bukkit.getOnlinePlayers().size() < cfg().getInt("bounty.min-players", 5)) return false;
        state = State.WARNING;
        int warn = cfg().getInt("bounty.warning-seconds", 60);
        warnEndsAt = System.currentTimeMillis() + warn * 1000L;
        Msg.broadcast("<red><bold>BOUNTY HUNTER</bold></red> <gray>A bounty will be placed on a random player in <white><s> seconds</white>...",
                Msg.p("s", warn));
        for (Player p : Bukkit.getOnlinePlayers()) p.playSound(p.getLocation(), Sound.EVENT_RAID_HORN, 0.6f, 1f);
        return true;
    }

    private void begin() {
        List<Player> candidates = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = plugin.data().get(p.getUniqueId());
            if (d == null || !d.initialized || d.isProtected()) continue;
            if (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE) continue;
            candidates.add(p);
        }
        if (candidates.size() > 1 && lastTarget != null) {
            candidates.removeIf(p -> p.getUniqueId().equals(lastTarget));
        }
        if (candidates.isEmpty()) {
            Msg.broadcast("<gray>The bounty was cancelled: no eligible players.");
            state = State.IDLE;
            scheduleNext();
            return;
        }
        Player t = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
        target = t.getUniqueId();
        targetKills = 0;
        startedAt = System.currentTimeMillis();
        endAt = startedAt + cfg().getInt("bounty.duration-minutes", 18) * 60_000L;
        state = State.ACTIVE;
        if (t.isGliding()) t.setGliding(false);

        bar = BossBar.bossBar(Msg.mm("<red>Bounty"), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        updateBar();
        Title title = Title.title(Msg.mm("<red><bold>BOUNTY"), Msg.mm("<white>" + t.getName() + " <gray>is the target"),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofMillis(700)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showBossBar(bar);
            p.showTitle(title);
            p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.5f, 1.2f);
        }
        Msg.broadcast("<red><bold><name></bold> has a bounty! Their live coordinates are in the boss bar. Kill them for <yellow>double Elo</yellow>.",
                Msg.p("name", t.getName()));
        Msg.send(t, "<dark_red>You are the bounty target. Survive and every kill you get earns extra Elo. You can't log out!");
    }

    private void updateBar() {
        if (bar == null || target == null) return;
        Player t = Bukkit.getPlayer(target);
        if (t == null) return;
        Location l = t.getLocation();
        long left = Math.max(0, endAt - System.currentTimeMillis());
        String time = String.format("%d:%02d", left / 60000, (left / 1000) % 60);
        String dim = switch (l.getWorld().getEnvironment()) {
            case NETHER -> "Nether";
            case THE_END -> "The End";
            default -> "Overworld";
        };
        bar.name(Msg.mm("<red>☠ BOUNTY: <white><name></white> <gray>| <yellow>X: <x> Y: <y> Z: <z></yellow> | <aqua><dim></aqua> | <white><time></white> left",
                Msg.p("name", t.getName()), Msg.p("x", l.getBlockX()), Msg.p("y", l.getBlockY()), Msg.p("z", l.getBlockZ()),
                Msg.p("dim", dim), Msg.p("time", time)));
        float progress = (float) left / Math.max(1, endAt - startedAt);
        bar.progress(Math.max(0f, Math.min(1f, progress)));
    }

    /** Called when the target dies. killerName is null for non-PvP deaths. */
    public void onTargetDied(String killerName) {
        if (state != State.ACTIVE) return;
        PlayerData d = plugin.data().get(target);
        String name = d == null ? "The target" : d.name;
        if (killerName == null) {
            Msg.broadcast("<gray>The bounty target <white><name></white> died. The hunt is over.", Msg.p("name", name));
        } else {
            Msg.broadcast("<gold><bold><killer></bold> claimed the bounty on <bold><name></bold>!",
                    Msg.p("killer", killerName), Msg.p("name", name));
        }
        end();
    }

    private void survived() {
        PlayerData d = plugin.data().get(target);
        int bonus = Math.min(cfg().getInt("bounty.survive-bonus-cap", 50),
                targetKills * cfg().getInt("bounty.survive-bonus-per-kill", 10));
        if (d != null) {
            if (bonus > 0) {
                d.elo += bonus;
                plugin.data().eloChanged(d);
            }
            Msg.broadcast("<green><bold><name></bold> survived the bounty with <kills> kill(s)<bonus>!",
                    Msg.p("name", d.name), Msg.p("kills", targetKills),
                    Msg.p("bonus", bonus > 0 ? " and earned +" + bonus + " bonus Elo" : ""));
        }
        end();
    }

    public void stop() {
        if (state == State.IDLE) return;
        Msg.broadcast("<gray>The bounty event was stopped by an admin.");
        end();
    }

    private void end() {
        if (bar != null) {
            for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
            bar = null;
        }
        if (target != null) lastTarget = target;
        target = null;
        targetKills = 0;
        state = State.IDLE;
        scheduleNext();
    }

    public String status() {
        long now = System.currentTimeMillis();
        return switch (state) {
            case IDLE -> nextStartAt == Long.MAX_VALUE ? "disabled"
                    : "idle, next attempt in " + Math.max(0, (nextStartAt - now) / 60000) + " min";
            case WARNING -> "starting in " + Math.max(0, (warnEndsAt - now) / 1000) + "s";
            case ACTIVE -> {
                PlayerData d = plugin.data().get(target);
                yield "active, target " + (d == null ? "?" : d.name) + ", " + targetKills + " kills, "
                        + Math.max(0, (endAt - now) / 1000) + "s left";
            }
        };
    }

    public void shutdown() {
        if (bar != null) for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (state == State.ACTIVE && bar != null) e.getPlayer().showBossBar(bar);
    }

    /** If the target somehow left without the combat-log death (e.g. creative mode), end the hunt. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        if (isTarget(e.getPlayer().getUniqueId())) {
            Msg.broadcast("<gray>The bounty target left the server. The hunt is over.");
            end();
        }
    }
}
