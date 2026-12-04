package com.southpoint.ghostspear;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class GhostSpearPlugin extends JavaPlugin implements CommandExecutor {

    /** How long the ghost state lasts before snapping back (ticks). */
    private static final long GHOST_DURATION_TICKS = 100L;

    private final Map<UUID, GhostState> activeGhosts = new HashMap<>();
    private NamespacedKey ghostSpearKey;
    private NamespacedKey vesselOwnerKey;

    @Override
    public void onEnable() {
        ghostSpearKey = new NamespacedKey(this, "ghost_spear");
        vesselOwnerKey = new NamespacedKey(this, "vessel_owner");

        getServer().getPluginManager().registerEvents(new GhostSpearListener(this), this);

        PluginCommand makeSpear = getCommand("makespear");
        if (makeSpear != null) makeSpear.setExecutor(this);
        PluginCommand cancelGhost = getCommand("cancelghost");
        if (cancelGhost != null) cancelGhost.setExecutor(this);

        getLogger().info("GhostSpear enabled.");
    }

    @Override
    public void onDisable() {
        for (UUID id : new ArrayList<>(activeGhosts.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) endGhostMode(player, true);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only a player can use this.", NamedTextColor.RED));
            return true;
        }

        switch (command.getName().toLowerCase()) {
            case "makespear" -> {
                if (!player.hasPermission("ghostspear.craft")) {
                    player.sendMessage(Component.text("You don't have permission to do that.", NamedTextColor.RED));
                    return true;
                }
                ItemStack item = player.getInventory().getItemInMainHand();
                if (item == null || item.getType() == Material.AIR) {
                    player.sendMessage(Component.text("Hold the weapon you want to turn into a Ghost Spear first.", NamedTextColor.RED));
                    return true;
                }
                ItemMeta meta = item.getItemMeta();
                if (meta == null) {
                    player.sendMessage(Component.text("That item can't be made into a Ghost Spear.", NamedTextColor.RED));
                    return true;
                }
                meta.getPersistentDataContainer().set(ghostSpearKey, PersistentDataType.BYTE, (byte) 1);
                meta.setUnbreakable(true);
                meta.displayName(Component.text("Ghost Spear", NamedTextColor.LIGHT_PURPLE));
                List<Component> lore = new ArrayList<>();
                lore.add(Component.text("Left-click: slip into the ghost state", NamedTextColor.GRAY));
                lore.add(Component.text("Land a hit while ghosted: dash onto your target and finish them", NamedTextColor.GRAY));
                meta.lore(lore);
                item.setItemMeta(meta);
                player.sendMessage(Component.text("Your weapon is now a Ghost Spear.", NamedTextColor.LIGHT_PURPLE));
                return true;
            }
            case "cancelghost" -> {
                if (!activeGhosts.containsKey(player.getUniqueId())) {
                    player.sendMessage(Component.text("You're not in the ghost state.", NamedTextColor.RED));
                    return true;
                }
                endGhostMode(player, true);
                player.sendMessage(Component.text("Ghost state cancelled.", NamedTextColor.YELLOW));
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    public boolean isGhostSpear(ItemStack item) {
        if (item == null) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        Byte flag = meta.getPersistentDataContainer().get(ghostSpearKey, PersistentDataType.BYTE);
        return flag != null && flag == 1;
    }

    public boolean isGhosted(Player player) {
        return activeGhosts.containsKey(player.getUniqueId());
    }

    public Set<UUID> getGhostedPlayerIds() {
        return new HashSet<>(activeGhosts.keySet());
    }

    public boolean isVessel(Entity entity) {
        return getVesselOwner(entity) != null;
    }

    public UUID getVesselOwner(Entity entity) {
        if (!(entity instanceof ArmorStand stand)) return null;
        String raw = stand.getPersistentDataContainer().get(vesselOwnerKey, PersistentDataType.STRING);
        if (raw == null) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    // ------------------------------------------------------------------ ghost state

    public void enterGhostMode(Player player) {
        if (isGhosted(player)) return;

        Location origin = player.getLocation().clone();

        // Decoy vessel: an armor stand wearing the player's head, armor and held items.
        ArmorStand vessel = player.getWorld().spawn(origin, ArmorStand.class, stand -> {
            stand.setGravity(false);
            stand.setInvisible(false);
            stand.setVisible(true);
            stand.setArms(true);
            stand.setBasePlate(false);
            stand.setSmall(false);
            stand.setInvulnerable(false);
            stand.setCollidable(true);
            stand.customName(Component.text(player.getName()));
            stand.setCustomNameVisible(true);
            stand.getPersistentDataContainer().set(vesselOwnerKey, PersistentDataType.STRING,
                    player.getUniqueId().toString());
        });

        EntityEquipment standGear = vessel.getEquipment();
        EntityEquipment playerGear = player.getEquipment();
        if (standGear != null && playerGear != null) {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            ItemMeta headMeta = head.getItemMeta();
            if (headMeta instanceof SkullMeta skull) {
                skull.setOwnerProfile(player.getPlayerProfile());
                head.setItemMeta(skull);
            }
            standGear.setHelmet(head);
            standGear.setChestplate(playerGear.getChestplate());
            standGear.setLeggings(playerGear.getLeggings());
            standGear.setBoots(playerGear.getBoots());
            standGear.setItemInMainHand(playerGear.getItemInMainHand());
            standGear.setItemInOffHand(playerGear.getItemInOffHand());
        }

        // Hide the real player from everyone else.
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.equals(player)) other.hidePlayer(this, player);
        }
        player.setCollidable(false);

        player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 0.7f);
        player.sendMessage(Component.text("You slip out of your body. Land a hit with the spear to strike.",
                NamedTextColor.LIGHT_PURPLE));

        // If no strike lands in time, snap back to the vessel.
        BukkitTask timeout = Bukkit.getScheduler().runTaskLater(this, () -> {
            GhostState state = activeGhosts.get(player.getUniqueId());
            if (state != null) {
                if (state.getVessel() != null && !state.getVessel().isDead()) {
                    player.teleport(state.getVessel().getLocation());
                }
                player.sendMessage(Component.text("You snap back into your body.", NamedTextColor.GRAY));
                endGhostMode(player, true);
            }
        }, GHOST_DURATION_TICKS);

        activeGhosts.put(player.getUniqueId(), new GhostState(vessel, timeout));
    }

    public void endGhostMode(Player player, boolean removeVessel) {
        GhostState state = activeGhosts.remove(player.getUniqueId());
        if (state == null) return;

        if (state.getTimeoutTask() != null) state.getTimeoutTask().cancel();
        if (removeVessel && state.getVessel() != null && !state.getVessel().isDead()) {
            state.getVessel().remove();
        }

        for (Player other : Bukkit.getOnlinePlayers()) {
            other.showPlayer(this, player);
        }
        player.setCollidable(true);
    }

    // ------------------------------------------------------------------ lunge

    public void performLunge(Player player, LivingEntity target) {
        Location targetLoc = target.getLocation();
        Vector offset = player.getEyeLocation().getDirection().normalize().multiply(-1.2);
        Location dest = targetLoc.clone().add(offset);
        dest.setY(targetLoc.getY());
        dest.setDirection(targetLoc.toVector().subtract(dest.toVector()));

        player.teleport(dest);
        player.getWorld().playSound(dest, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.0f);
        target.getWorld().spawnParticle(Particle.PORTAL, target.getLocation().add(0, 1, 0),
                40, 0.4, 0.6, 0.4, 0.05);

        endGhostMode(player, true);

        double lethal = (target.getHealth() + target.getAbsorptionAmount() + 4.0) * 100.0;
        target.damage(lethal, player);
        // EntityEffect.HURT was removed from vanilla; use the real hurt animation API instead.
        target.playHurtAnimation(0f);
        if (!target.isDead() && target.getHealth() > 0) {
            target.setHealth(0);
        }

        player.sendMessage(Component.text("You strike from nowhere.", NamedTextColor.LIGHT_PURPLE));
    }
}
