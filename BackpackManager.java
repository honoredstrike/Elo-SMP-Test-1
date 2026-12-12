package com.rankedsmp.perks;

import com.rankedsmp.Msg;
import com.rankedsmp.RankedSMP;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** The top-5 backpack: a chest menu whose size depends on leaderboard position. */
public final class BackpackManager implements Listener {
    public static final int MAX_SLOTS = 27;

    private final RankedSMP plugin;
    private final Map<UUID, ItemStack[]> cache = new HashMap<>();

    public BackpackManager(RankedSMP plugin) {
        this.plugin = plugin;
    }

    public int sizeFor(int pos) {
        if (pos < 1) return 0;
        int size = plugin.getConfig().getInt("backpack.sizes." + pos, 0);
        size = Math.max(0, Math.min(MAX_SLOTS, size));
        return size - (size % 9);
    }

    public ItemStack[] contents(UUID uuid) {
        return cache.computeIfAbsent(uuid, id -> plugin.storage().loadBackpack(id, MAX_SLOTS));
    }

    public void open(Player p) {
        int pos = plugin.data().position(p.getUniqueId());
        int size = sizeFor(pos);
        if (size == 0) {
            boolean hasItems = false;
            for (ItemStack it : contents(p.getUniqueId())) {
                if (it != null && it.getType() != Material.AIR) { hasItems = true; break; }
            }
            Msg.send(p, hasItems
                    ? "<red>Your backpack is locked. Get back into the top 5 to open it. Your items are safe."
                    : "<red>Only the top 5 players get a backpack.");
            return;
        }
        Holder holder = new Holder(p.getUniqueId(), size);
        Inventory inv = Bukkit.createInventory(holder, size, Msg.mm("<gold>Backpack <gray>(#" + pos + ")"));
        holder.inventory = inv;
        ItemStack[] c = contents(p.getUniqueId());
        for (int i = 0; i < size; i++) inv.setItem(i, c[i]);
        p.openInventory(inv);
    }

    public boolean isOpen(Player p) {
        return p.getOpenInventory().getTopInventory().getHolder() instanceof Holder;
    }

    /** Totems in the slots this player can currently use. */
    public int usableTotems(Player p) {
        int size = sizeFor(plugin.data().position(p.getUniqueId()));
        if (size == 0) return 0;
        Inventory top = p.getOpenInventory().getTopInventory();
        if (top.getHolder() instanceof Holder) return 0; // counted live by the totem limiter
        int n = 0;
        ItemStack[] c = contents(p.getUniqueId());
        for (int i = 0; i < size; i++) {
            if (c[i] != null && c[i].getType() == Material.TOTEM_OF_UNDYING) n += c[i].getAmount();
        }
        return n;
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        ItemStack[] c = contents(h.owner);
        for (int i = 0; i < h.size; i++) c[i] = e.getInventory().getItem(i);
        plugin.storage().saveBackpack(h.owner, c);
    }

    public void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (isOpen(p)) p.closeInventory();
        }
    }

    public static final class Holder implements InventoryHolder {
        final UUID owner;
        final int size;
        Inventory inventory;

        Holder(UUID owner, int size) {
            this.owner = owner;
            this.size = size;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
