package com.rankedsmp.data;

import org.bukkit.inventory.ItemStack;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite storage. Every database call runs on one background thread so the
 * connection is never used from two threads at once.
 */
public final class Storage {
    private final Logger log;
    private final Connection conn;
    private final ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "RankedSMP-DB");
        t.setDaemon(true);
        return t;
    });

    public Storage(File file, Logger log) throws Exception {
        this.log = log;
        Class.forName("org.sqlite.JDBC");
        conn = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS players ("
                    + "uuid TEXT PRIMARY KEY, name TEXT, elo INTEGER, fights INTEGER, last_seen INTEGER,"
                    + "last_decay INTEGER, protection_until INTEGER, last_ip TEXT, badges INTEGER, initialized INTEGER)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS backpacks (uuid TEXT PRIMARY KEY, data BLOB)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS meta (k TEXT PRIMARY KEY, v TEXT)");
        }
    }

    /** Called once at startup, before anything else uses the connection. */
    public Map<UUID, PlayerData> loadAll() throws SQLException {
        Map<UUID, PlayerData> map = new HashMap<>();
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT * FROM players")) {
            while (rs.next()) {
                PlayerData d = new PlayerData(UUID.fromString(rs.getString("uuid")), rs.getString("name"));
                d.elo = rs.getInt("elo");
                d.fights = rs.getInt("fights");
                d.lastSeen = rs.getLong("last_seen");
                d.lastDecay = rs.getLong("last_decay");
                d.protectionUntil = rs.getLong("protection_until");
                d.lastIp = rs.getString("last_ip");
                d.badges = rs.getInt("badges");
                d.initialized = rs.getInt("initialized") == 1;
                map.put(d.uuid, d);
            }
        }
        return map;
    }

    public void savePlayer(PlayerData live) {
        PlayerData d = live.copy();
        exec.execute(() -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT OR REPLACE INTO players VALUES (?,?,?,?,?,?,?,?,?,?)")) {
                ps.setString(1, d.uuid.toString());
                ps.setString(2, d.name);
                ps.setInt(3, d.elo);
                ps.setInt(4, d.fights);
                ps.setLong(5, d.lastSeen);
                ps.setLong(6, d.lastDecay);
                ps.setLong(7, d.protectionUntil);
                ps.setString(8, d.lastIp);
                ps.setInt(9, d.badges);
                ps.setInt(10, d.initialized ? 1 : 0);
                ps.executeUpdate();
            } catch (SQLException e) {
                log.log(Level.SEVERE, "Could not save player " + d.uuid, e);
            }
        });
    }

    public ItemStack[] loadBackpack(UUID uuid, int size) {
        try {
            byte[] data = exec.submit(() -> {
                try (PreparedStatement ps = conn.prepareStatement("SELECT data FROM backpacks WHERE uuid = ?")) {
                    ps.setString(1, uuid.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? rs.getBytes(1) : null;
                    }
                }
            }).get(5, TimeUnit.SECONDS);
            return data == null ? new ItemStack[size] : deserialize(data, size);
        } catch (Exception e) {
            log.log(Level.SEVERE, "Could not load backpack " + uuid, e);
            return new ItemStack[size];
        }
    }

    public void saveBackpack(UUID uuid, ItemStack[] items) {
        byte[] data = serialize(items); // serialize on the calling (main) thread
        exec.execute(() -> {
            try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO backpacks VALUES (?,?)")) {
                ps.setString(1, uuid.toString());
                ps.setBytes(2, data);
                ps.executeUpdate();
            } catch (SQLException e) {
                log.log(Level.SEVERE, "Could not save backpack " + uuid, e);
            }
        });
    }

    public String getMeta(String key) {
        try {
            return exec.submit(() -> {
                try (PreparedStatement ps = conn.prepareStatement("SELECT v FROM meta WHERE k = ?")) {
                    ps.setString(1, key);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? rs.getString(1) : null;
                    }
                }
            }).get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.log(Level.SEVERE, "Could not read meta " + key, e);
            return null;
        }
    }

    public void setMeta(String key, String value) {
        exec.execute(() -> {
            try (PreparedStatement ps = conn.prepareStatement("INSERT OR REPLACE INTO meta VALUES (?,?)")) {
                ps.setString(1, key);
                ps.setString(2, value);
                ps.executeUpdate();
            } catch (SQLException e) {
                log.log(Level.SEVERE, "Could not save meta " + key, e);
            }
        });
    }

    public void close() {
        exec.shutdown();
        try {
            if (!exec.awaitTermination(10, TimeUnit.SECONDS)) {
                log.warning("Database writes did not finish within 10 seconds.");
            }
            conn.close();
        } catch (Exception e) {
            log.log(Level.SEVERE, "Error closing database", e);
        }
    }

    private static byte[] serialize(ItemStack[] items) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bos);
            out.writeInt(items.length);
            for (ItemStack it : items) {
                if (it == null || it.getType().isAir() || it.getAmount() <= 0) {
                    out.writeInt(0);
                } else {
                    byte[] b = it.serializeAsBytes();
                    out.writeInt(b.length);
                    out.write(b);
                }
            }
            out.flush();
            return bos.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ItemStack[] deserialize(byte[] data, int size) throws IOException {
        ItemStack[] items = new ItemStack[size];
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        int n = in.readInt();
        for (int i = 0; i < n; i++) {
            int len = in.readInt();
            if (len == 0) continue;
            byte[] b = new byte[len];
            in.readFully(b);
            if (i < size) items[i] = ItemStack.deserializeBytes(b);
        }
        return items;
    }
}
