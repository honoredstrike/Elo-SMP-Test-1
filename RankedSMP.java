package com.rankedsmp;

import com.rankedsmp.bounty.BountyManager;
import com.rankedsmp.combat.CombatManager;
import com.rankedsmp.combat.DamageTracker;
import com.rankedsmp.data.DataManager;
import com.rankedsmp.data.PlayerData;
import com.rankedsmp.data.Rank;
import com.rankedsmp.data.Storage;
import com.rankedsmp.elo.EloService;
import com.rankedsmp.perks.BackpackManager;
import com.rankedsmp.perks.TopPerksManager;
import com.rankedsmp.rules.LungeLimiter;
import com.rankedsmp.rules.TotemLimiter;
import com.rankedsmp.welcome.WelcomeManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class RankedSMP extends JavaPlugin {
    private static final long DAY_MS = 86_400_000L;

    private Storage storage;
    private DataManager data;
    private DamageTracker damage;
    private CombatManager combat;
    private EloService elo;
    private BountyManager bounty;
    private TopPerksManager perks;
    private BackpackManager backpacks;
    private WelcomeManager welcome;
    private TotemLimiter totems;
    private final Map<UUID, Component> tags = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        applyConfig();

        try {
            if (!getDataFolder().exists() && !getDataFolder().mkdirs()) throw new IllegalStateException("Can't create data folder");
            storage = new Storage(new File(getDataFolder(), "data.db"), getLogger());
            data = new DataManager(this, storage, storage.loadAll());
        } catch (Exception e) {
            getLogger().severe("Could not open the database: " + e.getMessage());
            e.printStackTrace();
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        damage = new DamageTracker();
        bounty = new BountyManager(this);
        combat = new CombatManager(this);
        elo = new EloService(this);
        backpacks = new BackpackManager(this);
        perks = new TopPerksManager(this);
        welcome = new WelcomeManager(this);
        totems = new TotemLimiter(this);

        var pm = Bukkit.getPluginManager();
        pm.registerEvents(new PlayerListener(this), this);
        pm.registerEvents(combat, this);
        pm.registerEvents(bounty, this);
        pm.registerEvents(backpacks, this);
        pm.registerEvents(totems, this);
        pm.registerEvents(new LungeLimiter(this), this);

        Commands commands = new Commands(this);
        for (String name : List.of("elo", "leaderboard", "backpack", "rankedadmin")) {
            PluginCommand c = getCommand(name);
            if (c != null) {
                c.setExecutor(commands);
                c.setTabCompleter(commands);
            }
        }

        if (storage.getMeta("season_start") == null) storage.setMeta("season_start", String.valueOf(System.currentTimeMillis()));
        if (storage.getMeta("season_number") == null) storage.setMeta("season_number", "1");

        var sched = Bukkit.getScheduler();
        sched.runTaskTimer(this, combat::tick, 10L, 10L);
        sched.runTaskTimer(this, bounty::tick, 20L, 20L);
        sched.runTaskTimer(this, () -> perks.refresh(), 40L, 40L);
        sched.runTaskTimer(this, totems::enforceAll, 100L, 100L);
        sched.runTaskTimer(this, this::maintenance, 20L * 60, 20L * 60 * 60);

        for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
        getLogger().info("RankedSMP enabled with " + data.all().size() + " players.");
    }

    @Override
    public void onDisable() {
        if (backpacks != null) backpacks.closeAll();
        if (perks != null) perks.clearAll();
        if (bounty != null) bounty.shutdown();
        if (storage != null) storage.close();
    }

    private void applyConfig() {
        Rank.load(getConfig().getConfigurationSection("ranks"));
        Msg.setPrefix(getConfig().getString("message-prefix", ""));
    }

    public void reload() {
        reloadConfig();
        applyConfig();
        refreshAll();
    }

    // ------------------------------------------------------------ name tags

    public Component tagFor(UUID uuid) {
        return tags.getOrDefault(uuid, Component.text("[Unranked]", NamedTextColor.WHITE));
    }

    public void removeTag(UUID uuid) {
        tags.remove(uuid);
    }

    private Component buildTag(PlayerData d) {
        Rank r = d.rank();
        Component c = Component.empty();
        int pos = data.position(d.uuid);
        if (pos >= 1 && pos <= 3) c = c.append(Component.text("#" + pos + " ", NamedTextColor.GOLD, TextDecoration.BOLD));
        c = c.append(Component.text("[" + r.display() + "]", r.color()));
        if (d.badges > 0) c = c.append(Component.text(" ★" + (d.badges > 1 ? d.badges : ""), NamedTextColor.GOLD));
        return c;
    }

    /** Update one player's perks, chat tag and tab name. */
    public void refresh(Player p) {
        PlayerData d = data.get(p.getUniqueId());
        if (d == null) return;
        Component tag = d.initialized ? buildTag(d) : Component.text("[New]", NamedTextColor.GRAY);
        tags.put(p.getUniqueId(), tag);
        p.playerListName(tag.append(Component.space()).append(Component.text(p.getName(), NamedTextColor.WHITE)));
        perks.refresh(p);
    }

    public void refreshAll() {
        for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
    }

    // ------------------------------------------------------------ decay + seasons

    private void maintenance() {
        long now = System.currentTimeMillis();
        var c = getConfig();

        if (c.getBoolean("decay.enabled", true)) {
            int minElo = c.getInt("decay.min-elo", 1500);
            long offlineMs = c.getInt("decay.offline-days", 3) * DAY_MS;
            int amount = c.getInt("decay.amount-per-day", 10);
            boolean changed = false;
            for (PlayerData d : data.all()) {
                if (!d.initialized || d.elo <= minElo || Bukkit.getPlayer(d.uuid) != null) continue;
                if (now - d.lastSeen < offlineMs || now - d.lastDecay < DAY_MS) continue;
                d.elo = Math.max(minElo, d.elo - amount);
                d.lastDecay = now;
                data.save(d);
                changed = true;
            }
            if (changed) {
                data.resort();
                refreshAll();
            }
        }

        if (c.getBoolean("seasons.auto-reset", true)) {
            long start = parseLong(storage.getMeta("season_start"), now);
            long length = c.getInt("seasons.length-weeks", 6) * 7L * DAY_MS;
            if (now - start >= length) seasonReset();
        }
    }

    public void seasonReset() {
        var c = getConfig();
        int center = c.getInt("seasons.reset-center", 800);
        double keep = c.getDouble("seasons.keep", 0.5);
        int season = (int) parseLong(storage.getMeta("season_number"), 1);

        List<PlayerData> top = data.top(3);
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < top.size(); i++) {
            top.get(i).badges++;
            if (i > 0) names.append(", ");
            names.append("#").append(i + 1).append(" ").append(top.get(i).name);
        }
        for (PlayerData d : data.all()) {
            if (d.initialized) d.elo = (int) Math.round(center + (d.elo - center) * keep);
        }
        data.saveAllAndRefresh();
        storage.setMeta("season_start", String.valueOf(System.currentTimeMillis()));
        storage.setMeta("season_number", String.valueOf(season + 1));

        Msg.broadcast("<gold><bold>Season <n> is over!</bold></gold> <yellow><top></yellow> <gray>earned a season badge. Everyone's Elo has been pulled toward <center>. Season <next> starts now!",
                Msg.p("n", season), Msg.p("top", names.length() == 0 ? "Nobody" : names.toString()),
                Msg.p("center", center), Msg.p("next", season + 1));
    }

    public String seasonInfo() {
        long start = parseLong(storage.getMeta("season_start"), System.currentTimeMillis());
        long length = getConfig().getInt("seasons.length-weeks", 6) * 7L * DAY_MS;
        long left = Math.max(0, start + length - System.currentTimeMillis());
        return "Season " + storage.getMeta("season_number") + ", " + (left / DAY_MS) + " days left";
    }

    private static long parseLong(String s, long fallback) {
        try {
            return s == null ? fallback : Long.parseLong(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // ------------------------------------------------------------ accessors

    public Storage storage() { return storage; }
    public DataManager data() { return data; }
    public DamageTracker damage() { return damage; }
    public CombatManager combat() { return combat; }
    public EloService elo() { return elo; }
    public BountyManager bounty() { return bounty; }
    public TopPerksManager perks() { return perks; }
    public BackpackManager backpacks() { return backpacks; }
    public WelcomeManager welcome() { return welcome; }
    public TotemLimiter totems() { return totems; }
}
