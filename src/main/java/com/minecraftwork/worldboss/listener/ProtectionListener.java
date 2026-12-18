package com.minecraftwork.worldboss.listener;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.event.EventSession;
import com.minecraftwork.worldboss.event.EventState;
import com.minecraftwork.worldboss.util.Text;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.Locale;

/**
 * Event protection rules.
 *
 * <p>Bosses cannot break blocks (explosions are cleared, block changes cancelled).
 * Players cannot break or place blocks during the event; participants also cannot
 * drop items, open containers, use ender chests, pick items up or teleport away.</p>
 */
public final class ProtectionListener implements Listener {

    private final WorldBossPlugin plugin;

    public ProtectionListener(WorldBossPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------
    // Blocks
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (!canModify(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
            deny(event.getPlayer(), "&c讨伐期间禁止挖掘方块。");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (!canModify(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
            deny(event.getPlayer(), "&c讨伐期间禁止放置方块。");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        if (!canModify(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
            deny(event.getPlayer(), "&c讨伐期间禁止使用水桶 / 岩浆桶。");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        if (!canModify(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
            deny(event.getPlayer(), "&c讨伐期间禁止使用水桶 / 岩浆桶。");
        }
    }

    private boolean canModify(Player player, Location location) {
        if (player == null) {
            return true;
        }
        if (player.hasPermission("worldboss.admin") && player.getGameMode() == GameMode.CREATIVE) {
            return true;
        }
        EventSession session = plugin.getEvents().session();
        if (session == null) {
            return true;
        }
        EventState state = plugin.getEvents().state();
        if (state != EventState.ANNOUNCED && state != EventState.FIGHT && state != EventState.SETTLE) {
            return true;
        }
        if (session.isParticipant(player.getUniqueId())) {
            return false;
        }
        return !inArena(session, location);
    }

    private boolean inArena(EventSession session, Location location) {
        if (location == null || location.getWorld() != session.center().getWorld()) {
            return false;
        }
        return location.distanceSquared(session.center())
                <= plugin.config().leaveRadius() * plugin.config().leaveRadius();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChangeBlock(EntityChangeBlockEvent event) {
        if (plugin.getBossManager().isBoss(event.getEntity())
                || plugin.getBossManager().isMinion(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        if (isBossOrMinion(event.getEntity())
                || isBossOrMinion(resolveOwner(event.getEntity()))
                || inArenaState(event.getLocation())) {
            event.blockList().clear();
            event.setYield(0.0F);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (inArenaState(event.getBlock().getLocation())) {
            event.blockList().clear();
            event.setYield(0.0F);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        if (inArenaState(event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    private boolean inArenaState(Location location) {
        EventSession session = plugin.getEvents().session();
        return session != null && inArena(session, location);
    }

    // ------------------------------------------------------------------
    // Participant restrictions
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (isParticipant(event.getPlayer())) {
            event.setCancelled(true);
            deny(event.getPlayer(), "&c讨伐期间不能丢弃物品。");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && isParticipant(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player) || !isParticipant(player)) {
            return;
        }
        // Our own reward/shop/leaderboard menus are allowed.
        if (event.getInventory().getHolder() instanceof com.minecraftwork.worldboss.util.MenuHolder) {
            return;
        }
        InventoryType type = event.getInventory().getType();
        if (type == InventoryType.CRAFTING || type == InventoryType.WORKBENCH
                || type == InventoryType.FURNACE || type == InventoryType.BLAST_FURNACE
                || type == InventoryType.SMOKER || type == InventoryType.PLAYER
                || type == InventoryType.CREATIVE || type == InventoryType.MERCHANT) {
            return;
        }
        event.setCancelled(true);
        deny(player, "&c讨伐期间不能打开容器。");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        if (!isParticipant(player)) {
            return;
        }
        Material type = event.getMaterial();
        if (type == Material.ENDER_CHEST || type == Material.SHULKER_BOX
                || type == Material.CHEST || type == Material.BARREL) {
            event.setCancelled(true);
            deny(player, "&c讨伐期间不能打开容器 / 末影箱。");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (!isParticipant(event.getPlayer())) {
            return;
        }
        Entity target = event.getRightClicked();
        if (target instanceof ArmorStand || target instanceof Hanging) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent event) {
        if (event.getRemover() instanceof Player player && isParticipant(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (!isParticipant(player)) {
            return;
        }
        String message = event.getMessage().toLowerCase(Locale.ROOT);
        String command = message.startsWith("/") ? message.substring(1) : message;
        int space = command.indexOf(' ');
        String root = space < 0 ? command : command.substring(0, space);
        int colon = root.indexOf(':');
        if (colon >= 0) {
            root = root.substring(colon + 1);
        }
        for (String blocked : plugin.config().blockCommands()) {
            if (root.equals(blocked.toLowerCase(Locale.ROOT))) {
                event.setCancelled(true);
                deny(player, "&c讨伐期间不能使用 &f/" + blocked + "&c。");
                return;
            }
        }
    }

    // ------------------------------------------------------------------
    // Combat protection
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player attacker && event.getEntity() instanceof Player victim) {
            if (isParticipant(attacker) || isParticipant(victim)
                    || inArenaState(victim.getLocation())) {
                event.setCancelled(true);
                return;
            }
        }
        if (isBossOrMinion(event.getDamager())
                && event.getEntity() instanceof Player victim
                && !isParticipant(victim)) {
            event.setCancelled(true);
        }
        if (isBossOrMinion(event.getDamager())
                && plugin.config().protectNamedEntities()
                && event.getEntity() instanceof org.bukkit.entity.LivingEntity living
                && !(event.getEntity() instanceof Player)
                && living.getCustomName() != null) {
            event.setCancelled(true);
        }
    }

    private boolean isBossOrMinion(Entity entity) {
        return entity != null
                && (plugin.getBossManager().isBoss(entity) || plugin.getBossManager().isMinion(entity));
    }

    private Entity resolveOwner(Entity entity) {
        Entity current = entity;
        int guard = 0;
        while (guard++ < 5) {
            if (current instanceof org.bukkit.entity.Projectile projectile) {
                Object shooter = projectile.getShooter();
                if (!(shooter instanceof Entity owner)) {
                    break;
                }
                current = owner;
                continue;
            }
            if (current instanceof org.bukkit.entity.TNTPrimed tnt) {
                Entity source = tnt.getSource();
                if (source == null) {
                    break;
                }
                current = source;
                continue;
            }
            break;
        }
        return current;
    }

    private boolean isParticipant(Player player) {
        EventSession session = plugin.getEvents().session();
        return session != null && session.isParticipant(player.getUniqueId());
    }

    private void deny(Player player, String message) {
        if (player != null) {
            player.sendActionBar(Text.c(message));
        }
    }
}
