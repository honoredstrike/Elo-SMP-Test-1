package com.rankedsmp.data;

import java.util.UUID;

/** Everything stored about one player. */
public final class PlayerData {
    public final UUID uuid;
    public String name;
    public int elo;
    public int fights;
    public long lastSeen;
    public long lastDecay;
    public long protectionUntil;
    public String lastIp;
    public int badges;
    /** False until the player has finished the first-join rank spin. */
    public boolean initialized;

    public PlayerData(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name;
    }

    public PlayerData copy() {
        PlayerData c = new PlayerData(uuid, name);
        c.elo = elo;
        c.fights = fights;
        c.lastSeen = lastSeen;
        c.lastDecay = lastDecay;
        c.protectionUntil = protectionUntil;
        c.lastIp = lastIp;
        c.badges = badges;
        c.initialized = initialized;
        return c;
    }

    public boolean isProtected() {
        return protectionUntil > System.currentTimeMillis();
    }

    public Rank rank() {
        return Rank.of(elo);
    }
}
