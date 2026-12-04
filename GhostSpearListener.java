package com.southpoint.ghostspear;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.UUID;

public class GhostSpearListener implements Listener {

    private final GhostSpearPlugin plugin;

    public GhostSpearListener(GhostSpearPlugin plugin) {
        this.plugin = plugin;
    }

    /** Left-click (arm swing) with a Ghost Spear: slip into the ghost state. */
    @EventHandler
    public void onSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        Player player = event.getPlayer();
        if (!plugin.isGhostSpear(player.getInventory().getItemInMainHand())) return;
        if (!player.hasPermission("ghostspear.use")) return;
        if (plugin.isGhosted(player)) return;
        plugin.enterGhostMode(player);
    }

    /** While ghosted, landing a hit with the spear triggers the lunge. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onGhostSpearHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) return;
        if (!plugin.isGhosted(player)) return;
        if (!plugin.isGhostSpear(player.getInventory().getItemInMainHand())) return;
        if (!player.hasPermission("ghostspear.use")) return;
        if (!(event.getEntity() instanceof LivingEntity target)) return;
        if (plugin.isVessel(target)) return;
        if (target.equals(player)) return;

        event.setCancelled(true);
        plugin.performLunge(player, target);
    }

    /** Hitting the decoy vessel forwards the damage to its owner. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onVesselDamaged(EntityDamageByEntityEvent event) {
        UUID ownerId = plugin.getVesselOwner(event.getEntity());
        if (ownerId == null) return;

        event.setCancelled(true);
        Player owner = plugin.getServer().getPlayer(ownerId);
        if (owner == null || !owner.isOnline()) {
            event.getEntity().remove();
            return;
        }

        double damage = event.getDamage();
        owner.damage(damage, event.getDamager());
        if (owner.isDead() || owner.getHealth() <= 0) {
            plugin.endGhostMode(owner, true);
        }
    }

    /** Players who join mid-ghost must not see the ghosted player either. */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player joining = event.getPlayer();
        for (UUID id : plugin.getGhostedPlayerIds()) {
            Player ghost = Bukkit.getPlayer(id);
            if (ghost != null && !ghost.equals(joining)) {
                joining.hidePlayer(plugin, ghost);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        plugin.endGhostMode(event.getPlayer(), true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        plugin.endGhostMode(event.getEntity(), true);
    }
}
