package com.rankedsmp.rules;

import com.rankedsmp.Msg;
import com.rankedsmp.RankedSMP;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Limits spear Lunge to N uses per window.
 * A lunge is counted when a player swings or attacks with a Lunge-enchanted item.
 * Over the limit, the swing is cancelled and the forward dash is stopped.
 * NOTE: test this in-game on 1.21.11; spear behaviour is new.
 */
public final class LungeLimiter implements Listener {
    private final RankedSMP plugin;
    private final Enchantment lunge;
    private final Map<UUID, Deque<Long>> uses = new HashMap<>();
    private final Map<UUID, Long> lastCounted = new HashMap<>();

    public LungeLimiter(RankedSMP plugin) {
        this.plugin = plugin;
        Enchantment found = null;
        try {
            found = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).get(NamespacedKey.minecraft("lunge"));
        } catch (Exception ignored) {
        }
        this.lunge = found;
        if (lunge == null) plugin.getLogger().warning("Lunge enchantment not found; the lunge limit is disabled.");
    }

    private boolean active() {
        return lunge != null && plugin.getConfig().getBoolean("lunge.enabled", true);
    }

    private boolean hasLunge(ItemStack item) {
        return item != null && item.getEnchantmentLevel(lunge) > 0;
    }

    /** Returns true if this lunge is allowed (and records it). */
    private boolean tryUse(Player p) {
        long now = System.currentTimeMillis();
        Long last = lastCounted.get(p.getUniqueId());
        if (last != null && now - last < 200) return true; // same swing reported twice
        int max = plugin.getConfig().getInt("lunge.max-uses", 3);
        long window = plugin.getConfig().getInt("lunge.window-seconds", 30) * 1000L;
        Deque<Long> q = uses.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
        while (!q.isEmpty() && now - q.peekFirst() >= window) q.pollFirst();
        if (q.size() >= max) {
            long wait = (window - (now - q.peekFirst()) + 999) / 1000;
            Msg.actionBar(p, "<red>Lunge recharging: <white><s>s", Msg.p("s", wait));
            return false;
        }
        q.addLast(now);
        lastCounted.put(p.getUniqueId(), now);
        Msg.actionBar(p, "<aqua>Lunge: <white><n>/<max>", Msg.p("n", max - q.size()), Msg.p("max", max));
        return true;
    }

    private void stopDash(Player p) {
        for (int delay = 0; delay <= 2; delay++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Vector v = p.getVelocity();
                p.setVelocity(new Vector(0, Math.min(0, v.getY()), 0));
            }, delay);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSwing(PlayerInteractEvent e) {
        if (!active() || e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.LEFT_CLICK_AIR && e.getAction() != Action.LEFT_CLICK_BLOCK) return;
        if (!hasLunge(e.getItem())) return;
        if (!tryUse(e.getPlayer())) {
            e.setCancelled(true);
            stopDash(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent e) {
        if (!active() || !(e.getDamager() instanceof Player p)) return;
        if (!hasLunge(p.getInventory().getItemInMainHand())) return;
        if (!tryUse(p)) stopDash(p);
    }
}
