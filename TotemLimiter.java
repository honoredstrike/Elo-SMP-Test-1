package com.rankedsmp.rules;

import com.rankedsmp.Msg;
import com.rankedsmp.RankedSMP;
import com.rankedsmp.perks.BackpackManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Max totems carried: inventory + offhand + usable backpack slots.
 * Totems inside shulker boxes and the ender chest don't count.
 */
public final class TotemLimiter implements Listener {
    private static final Set<InventoryType> RETURN_TO = EnumSet.of(
            InventoryType.CHEST, InventoryType.BARREL, InventoryType.ENDER_CHEST, InventoryType.SHULKER_BOX,
            InventoryType.HOPPER, InventoryType.DISPENSER, InventoryType.DROPPER);

    private final RankedSMP plugin;
    private final Map<UUID, Long> lastWarn = new HashMap<>();

    public TotemLimiter(RankedSMP plugin) {
        this.plugin = plugin;
    }

    private int limit() {
        return plugin.getConfig().getInt("totems.max-carried", 4);
    }

    private static int countIn(ItemStack[] items) {
        int n = 0;
        for (ItemStack it : items) {
            if (it != null && it.getType() == Material.TOTEM_OF_UNDYING) n += it.getAmount();
        }
        return n;
    }

    public int carried(Player p) {
        int n = countIn(p.getInventory().getContents());
        Inventory top = p.getOpenInventory().getTopInventory();
        if (top.getHolder() instanceof BackpackManager.Holder) n += countIn(top.getContents());
        else n += plugin.backpacks().usableTotems(p);
        return n;
    }

    private void warn(Player p) {
        long now = System.currentTimeMillis();
        Long last = lastWarn.get(p.getUniqueId());
        if (last != null && now - last < 2000) return;
        lastWarn.put(p.getUniqueId(), now);
        Msg.actionBar(p, "<red>You can only carry " + limit() + " totems. Store extras in a shulker box.");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Item entity = e.getItem();
        ItemStack stack = entity.getItemStack();
        if (stack.getType() != Material.TOTEM_OF_UNDYING) return;
        int allowed = limit() - carried(p);
        if (allowed >= stack.getAmount()) return;
        e.setCancelled(true);
        if (allowed <= 0) {
            warn(p);
            return;
        }
        ItemStack give = stack.clone();
        give.setAmount(allowed);
        int notAdded = 0;
        for (ItemStack left : p.getInventory().addItem(give).values()) notAdded += left.getAmount();
        int added = allowed - notAdded;
        stack.setAmount(stack.getAmount() - added);
        entity.setItemStack(stack);
        warn(p);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p) enforceLater(p);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        if (e.getWhoClicked() instanceof Player p) enforceLater(p);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent e) {
        if (e.getPlayer() instanceof Player p) enforceLater(p);
    }

    public void enforceLater(Player p) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) enforce(p);
        });
    }

    public void enforceAll() {
        for (Player p : Bukkit.getOnlinePlayers()) enforce(p);
    }

    /** Moves any totems over the limit back into the open container, or drops them. */
    public void enforce(Player p) {
        int excess = carried(p) - limit();
        if (excess <= 0) return;

        Inventory top = p.getOpenInventory().getTopInventory();
        boolean backpackOpen = top.getHolder() instanceof BackpackManager.Holder;
        Inventory dest = !backpackOpen && RETURN_TO.contains(top.getType()) ? top : null;

        PlayerInventory inv = p.getInventory();
        // Main inventory first (from the end), then offhand.
        for (int slot = 35; slot >= 0 && excess > 0; slot--) excess = take(inv, slot, excess, dest, p);
        if (excess > 0) excess = take(inv, 40, excess, dest, p);
        if (excess > 0 && backpackOpen) {
            for (int slot = top.getSize() - 1; slot >= 0 && excess > 0; slot--) excess = take(top, slot, excess, dest, p);
        }
        warn(p);
    }

    private int take(Inventory from, int slot, int excess, Inventory dest, Player p) {
        ItemStack it = from.getItem(slot);
        if (it == null || it.getType() != Material.TOTEM_OF_UNDYING) return excess;
        int n = Math.min(excess, it.getAmount());
        ItemStack moved = it.clone();
        moved.setAmount(n);
        if (it.getAmount() == n) from.setItem(slot, null);
        else it.setAmount(it.getAmount() - n);

        if (dest != null) {
            for (ItemStack left : dest.addItem(moved).values()) drop(p, left);
        } else {
            drop(p, moved);
        }
        return excess - n;
    }

    private static void drop(Player p, ItemStack item) {
        Location l = p.getLocation();
        Item dropped = l.getWorld().dropItem(l, item);
        dropped.setPickupDelay(40);
    }
}
