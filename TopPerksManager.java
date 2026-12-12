package com.rankedsmp.perks;

import com.rankedsmp.RankedSMP;
import com.rankedsmp.data.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Extra hearts for the top 3 and the #1 glow. */
public final class TopPerksManager {
    private final RankedSMP plugin;
    private final NamespacedKey key;
    private final Set<UUID> glowingByUs = new HashSet<>();

    public TopPerksManager(RankedSMP plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "top_hearts");
    }

    public int heartsFor(int pos) {
        if (pos < 1) return 10;
        return plugin.getConfig().getInt("top-players.hearts." + pos, 10);
    }

    public void refresh() {
        for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
    }

    public void refresh(Player p) {
        PlayerData d = plugin.data().get(p.getUniqueId());
        int pos = d == null || !d.initialized ? -1 : plugin.data().position(p.getUniqueId());
        applyHearts(p, heartsFor(pos));

        boolean glow = pos == 1 && plugin.getConfig().getBoolean("top-players.glow.enabled", true) && otherPlayerNear(p);
        if (glow) {
            if (!p.isGlowing()) p.setGlowing(true);
            glowingByUs.add(p.getUniqueId());
        } else if (glowingByUs.remove(p.getUniqueId())) {
            p.setGlowing(false);
        }

        // Lock the backpack immediately if the player just left the top 5.
        if (plugin.backpacks().isOpen(p) && plugin.backpacks().sizeFor(pos) == 0) {
            p.closeInventory();
        }
    }

    private boolean otherPlayerNear(Player p) {
        double r = plugin.getConfig().getDouble("top-players.glow.radius", 64);
        double r2 = r * r;
        for (Player o : p.getWorld().getPlayers()) {
            if (o.equals(p) || o.getGameMode() == GameMode.SPECTATOR) continue;
            if (o.getLocation().distanceSquared(p.getLocation()) <= r2) return true;
        }
        return false;
    }

    private void applyHearts(Player p, int hearts) {
        AttributeInstance inst = p.getAttribute(Attribute.MAX_HEALTH);
        if (inst == null) return;
        double extra = (hearts - 10) * 2.0;
        AttributeModifier existing = null;
        for (AttributeModifier m : inst.getModifiers()) {
            if (key.equals(m.getKey())) existing = m;
        }
        if (existing != null && existing.getAmount() == extra) return;
        if (existing != null) inst.removeModifier(existing);
        if (extra != 0) {
            inst.addModifier(new AttributeModifier(key, extra, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
        }
        if (p.getHealth() > inst.getValue()) p.setHealth(inst.getValue());
    }

    /** Remove all perks (used on shutdown). */
    public void clearAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            applyHearts(p, 10);
            if (glowingByUs.remove(p.getUniqueId())) p.setGlowing(false);
        }
    }
}
