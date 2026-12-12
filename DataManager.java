package com.rankedsmp.data;

import com.rankedsmp.RankedSMP;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** In-memory player data plus the sorted leaderboard. */
public final class DataManager {
    private final RankedSMP plugin;
    private final Storage storage;
    private final Map<UUID, PlayerData> players;
    private List<PlayerData> board = new ArrayList<>();

    public DataManager(RankedSMP plugin, Storage storage, Map<UUID, PlayerData> loaded) {
        this.plugin = plugin;
        this.storage = storage;
        this.players = loaded;
        resort();
    }

    public PlayerData get(UUID uuid) {
        return players.get(uuid);
    }

    public PlayerData getOrCreate(Player p) {
        return players.computeIfAbsent(p.getUniqueId(), id -> {
            PlayerData d = new PlayerData(id, p.getName());
            d.elo = 700;
            d.lastDecay = System.currentTimeMillis();
            return d;
        });
    }

    public PlayerData byName(String name) {
        for (PlayerData d : players.values()) {
            if (d.name != null && d.name.equalsIgnoreCase(name)) return d;
        }
        return null;
    }

    public Collection<PlayerData> all() {
        return players.values();
    }

    public void resort() {
        board = players.values().stream()
                .filter(d -> d.initialized)
                .sorted(Comparator.<PlayerData>comparingInt(d -> d.elo).reversed()
                        .thenComparing(d -> d.name == null ? "" : d.name.toLowerCase()))
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
    }

    /** 1-based leaderboard position, or -1 if the player isn't ranked yet. */
    public int position(UUID uuid) {
        for (int i = 0; i < board.size(); i++) {
            if (board.get(i).uuid.equals(uuid)) return i + 1;
        }
        return -1;
    }

    public List<PlayerData> top(int n) {
        return new ArrayList<>(board.subList(0, Math.min(n, board.size())));
    }

    public void save(PlayerData d) {
        storage.savePlayer(d);
    }

    /** Save the changed players, re-sort the leaderboard and refresh perks and name tags. */
    public void eloChanged(PlayerData... changed) {
        for (PlayerData d : changed) storage.savePlayer(d);
        resort();
        plugin.refreshAll();
    }

    public void saveAllAndRefresh() {
        for (PlayerData d : players.values()) storage.savePlayer(d);
        resort();
        plugin.refreshAll();
    }
}
