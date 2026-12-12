package com.rankedsmp.combat;

import com.destroystokyo.paper.event.player.PlayerElytraBoostEvent;
import com.rankedsmp.Msg;
import com.rankedsmp.RankedSMP;
import com.rankedsmp.data.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRiptideEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Combat tag, movement restrictions, combat logging, new-player protection and blocked commands. */
public final class CombatManager implements Listener {
    private final RankedSMP plugin;
    private final Map<UUID, Long> tags = new HashMap<>();
    private final Set<UUID> combatLogging = new HashSet<>();

    public CombatManager(RankedSMP plugin) {
        this.plugin = plugin;
    }

    public long tagMs() {
        return plugin.getConfig().getInt("combat.tag-seconds", 20) * 1000L;
    }

    public void tag(Player p) {
        boolean wasTagged = isTagged(p);
        tags.put(p.getUniqueId(), System.currentTimeMillis() + tagMs());
        if (plugin.getConfig().getBoolean("combat.block-elytra", true) && p.isGliding()) {
            p.setGliding(false);
        }
        if (!wasTagged) Msg.send(p, "<red>You are in combat. Don't log out!");
    }

    public void untag(Player p) {
        tags.remove(p.getUniqueId());
    }

    /** True while tagged, and always true for the active bounty target. */
    public boolean isTagged(Player p) {
        if (plugin.bounty().isTarget(p.getUniqueId())) return true;
        return tags.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    /** Consumes the combat-log flag for a player who is dying because they logged out. */
    public boolean consumeCombatLog(UUID uuid) {
        return combatLogging.remove(uuid);
    }

    /** Runs every 10 ticks: action bar timer and tag expiry. */
    public void tick() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, Long>> it = tags.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Long> e = it.next();
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null) { it.remove(); continue; }
            long left = e.getValue() - now;
            if (left <= 0) {
                it.remove();
                if (!plugin.bounty().isTarget(p.getUniqueId())) {
                    Msg.actionBar(p, "<green>You are no longer in combat.");
                }
            } else if (!plugin.bounty().isTarget(p.getUniqueId())) {
                Msg.actionBar(p, "<red>⚔ In Combat: <white><s>s", Msg.p("s", (left + 999) / 1000));
            }
        }
        UUID target = plugin.bounty().targetId();
        if (target != null) {
            Player t = Bukkit.getPlayer(target);
            if (t != null) Msg.actionBar(t, "<dark_red>☠ You are the bounty target. Survive!");
        }
    }

    public static Player attackerOf(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        if (damager instanceof TNTPrimed tnt && tnt.getSource() instanceof Player p) return p;
        return null;
    }

    // ------------------------------------------------------------ protection + tagging

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPvpCheck(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player attacker = attackerOf(e.getDamager());
        if (attacker == null || attacker.equals(victim)) return;

        PlayerData ad = plugin.data().get(attacker.getUniqueId());
        PlayerData vd = plugin.data().get(victim.getUniqueId());

        if (ad == null || !ad.initialized) {
            e.setCancelled(true);
            return;
        }
        if (vd == null || !vd.initialized || vd.isProtected()) {
            e.setCancelled(true);
            Msg.actionBar(attacker, "<yellow>That player has new-player protection.");
            return;
        }
        if (ad.isProtected()) {
            ad.protectionUntil = 0;
            plugin.data().save(ad);
            Msg.send(attacker, "<yellow>Your new-player protection ended because you attacked someone.");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPvpDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player attacker = attackerOf(e.getDamager());
        if (attacker == null || attacker.equals(victim)) return;
        tag(victim);
        tag(attacker);
        plugin.damage().record(victim.getUniqueId(), attacker.getUniqueId(), e.getFinalDamage());
    }

    // ------------------------------------------------------------ movement rules

    @EventHandler(ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent e) {
        if (!e.isGliding() || !(e.getEntity() instanceof Player p)) return;
        if (plugin.getConfig().getBoolean("combat.block-elytra", true) && isTagged(p)) {
            e.setCancelled(true);
            Msg.actionBar(p, "<red>You can't use an elytra in combat.");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBoost(PlayerElytraBoostEvent e) {
        if (plugin.getConfig().getBoolean("combat.block-firework-boost", true) && isTagged(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = false)
    public void onRiptideCharge(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!plugin.getConfig().getBoolean("combat.block-riptide", true)) return;
        ItemStack item = e.getItem();
        if (item == null || item.getType() != Material.TRIDENT || item.getEnchantmentLevel(Enchantment.RIPTIDE) <= 0) return;
        if (isTagged(e.getPlayer())) {
            e.setUseItemInHand(Event.Result.DENY);
            Msg.actionBar(e.getPlayer(), "<red>You can't use riptide in combat.");
        }
    }

    /** Backup in case a riptide launch still happens: cancel the movement. */
    @EventHandler
    public void onRiptide(PlayerRiptideEvent e) {
        Player p = e.getPlayer();
        if (!plugin.getConfig().getBoolean("combat.block-riptide", true) || !isTagged(p)) return;
        for (int delay = 0; delay <= 2; delay++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Vector v = p.getVelocity();
                p.setVelocity(new Vector(0, Math.min(0, v.getY()), 0));
            }, delay);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPearlThrow(ProjectileLaunchEvent e) {
        if (!(e.getEntity() instanceof EnderPearl pearl) || !(pearl.getShooter() instanceof Player p)) return;
        if (plugin.getConfig().getBoolean("combat.block-ender-pearls", true) && isTagged(p)) {
            e.setCancelled(true);
            Msg.actionBar(p, "<red>You can't use ender pearls in combat.");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPearlTeleport(PlayerTeleportEvent e) {
        if (e.getCause() != PlayerTeleportEvent.TeleportCause.ENDER_PEARL) return;
        if (plugin.getConfig().getBoolean("combat.block-ender-pearls", true) && isTagged(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------ combat logging

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        if (!isTagged(p) || p.isDead()) return;
        if (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE) return;
        combatLogging.add(p.getUniqueId());
        Msg.broadcast("<red><name> logged out in combat and died.", Msg.p("name", p.getName()));
        p.setHealth(0.0);
        tags.remove(p.getUniqueId());
        combatLogging.remove(p.getUniqueId()); // in case the death event didn't consume it
    }

    // ------------------------------------------------------------ teleport commands

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (e.getPlayer().hasPermission("rankedsmp.bypass.teleport")) return;
        String msg = e.getMessage();
        if (msg.length() < 2) return;
        String label = msg.substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        int colon = label.indexOf(':');
        if (colon >= 0) label = label.substring(colon + 1);
        if (plugin.getConfig().getStringList("blocked-commands").contains(label)) {
            e.setCancelled(true);
            Msg.send(e.getPlayer(), "<red>Teleport commands are disabled on this server.");
        }
    }
}
