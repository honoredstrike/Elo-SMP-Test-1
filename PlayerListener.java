package com.rankedsmp;

import com.rankedsmp.data.PlayerData;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Join, quit, death and chat formatting. */
public final class PlayerListener implements Listener {
    private final RankedSMP plugin;

    public PlayerListener(RankedSMP plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        PlayerData d = plugin.data().getOrCreate(p);
        d.name = p.getName();
        d.lastSeen = System.currentTimeMillis();
        if (p.getAddress() != null) d.lastIp = p.getAddress().getAddress().getHostAddress();
        plugin.data().save(d);

        if (!d.initialized) plugin.welcome().start(p);
        plugin.refresh(p);
        plugin.totems().enforceLater(p);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        plugin.welcome().cancel(p.getUniqueId());
        PlayerData d = plugin.data().get(p.getUniqueId());
        if (d != null) {
            d.lastSeen = System.currentTimeMillis();
            plugin.data().save(d);
        }
        plugin.removeTag(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        boolean combatLog = plugin.combat().consumeCombatLog(victim.getUniqueId());
        plugin.elo().handleDeath(victim, combatLog);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onChat(AsyncChatEvent e) {
        Component tag = plugin.tagFor(e.getPlayer().getUniqueId());
        e.renderer((source, displayName, message, viewer) -> tag
                .append(Component.space())
                .append(displayName.color(NamedTextColor.WHITE))
                .append(Component.text(": ", NamedTextColor.DARK_GRAY))
                .append(message.colorIfAbsent(NamedTextColor.WHITE)));
    }
}
