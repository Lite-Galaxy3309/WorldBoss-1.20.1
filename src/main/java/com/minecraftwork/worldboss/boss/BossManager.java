package com.minecraftwork.worldboss.boss;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.event.EventSession;
import com.minecraftwork.worldboss.player.Participant;
import com.minecraftwork.worldboss.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wither;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Spawns, ticks, kills and cleans up bosses and their minions. */
public final class BossManager implements Listener {

    private final WorldBossPlugin plugin;
    private final Map<UUID, BossController> controllers = new HashMap<>();
    private final Map<UUID, Chunk> bossTickets = new HashMap<>();
    private final NamespacedKey bossKey;
    private final NamespacedKey minionKey;

    public BossManager(WorldBossPlugin plugin) {
        this.plugin = plugin;
        this.bossKey = new NamespacedKey(plugin, "boss");
        this.minionKey = new NamespacedKey(plugin, "minion");
    }

    public BossController spawn(EventSession session) {
        Location center = session.center();
        Entity spawned;
        switch (session.type()) {
            case WITHER -> {
                Wither wither = center.getWorld().spawn(center, Wither.class);
                wither.setInvulnerableTicks(0);
                wither.setCanTravelThroughPortals(false);
                // The vanilla wither boss bar appears immediately; keep it hidden
                // until the fight actually starts (BossController.activate).
                if (wither.getBossBar() != null) {
                    wither.getBossBar().removeAll();
                    wither.getBossBar().setVisible(false);
                }
                spawned = wither;
            }
            case RAVAGER -> spawned = center.getWorld().spawn(center, org.bukkit.entity.Ravager.class);
            case WARDEN -> spawned = center.getWorld().spawn(center, org.bukkit.entity.Warden.class);
            default -> throw new IllegalStateException("Unknown boss type " + session.type());
        }

        if (!(spawned instanceof LivingEntity living)) {
            spawned.remove();
            throw new IllegalStateException("Spawned entity is not living: " + session.type());
        }
        living.setPersistent(true);
        living.setRemoveWhenFarAway(false);
        living.setCustomNameVisible(true);
        living.setCustomName(Text.raw(plugin.config().boss(session.type()).name()));
        living.setGlowing(true);
        living.setAI(false);
        living.setInvulnerable(true);
        living.setSilent(true);
        living.setMaximumNoDamageTicks(0);
        living.getPersistentDataContainer().set(bossKey, PersistentDataType.STRING, session.id());

        BossController controller = switch (session.type()) {
            case WITHER -> new WitherBoss(plugin, this, session, living);
            case RAVAGER -> new RavagerBoss(plugin, this, session, living);
            case WARDEN -> new WardenBoss(plugin, this, session, living);
        };
        controllers.put(living.getUniqueId(), controller);
        session.bossUuid(living.getUniqueId());
        holdChunk(living);
        return controller;
    }

    private BossController createController(EventSession session, LivingEntity living) {
        BossController controller = switch (session.type()) {
            case WITHER -> new WitherBoss(plugin, this, session, living);
            case RAVAGER -> new RavagerBoss(plugin, this, session, living);
            case WARDEN -> new WardenBoss(plugin, this, session, living);
        };
        controllers.put(living.getUniqueId(), controller);
        session.bossUuid(living.getUniqueId());
        holdChunk(living);
        return controller;
    }

    /**
     * Keeps the boss chunk loaded while the event is in its dormant phase.
     * Without this ticket the chunk can unload before players teleport in,
     * which removes the entity and leaves the event with a missing controller.
     */
    private void holdChunk(LivingEntity living) {
        Chunk chunk = living.getChunk();
        Chunk old = bossTickets.put(living.getUniqueId(), chunk);
        if (old != null && !old.equals(chunk)) {
            old.removePluginChunkTicket(plugin);
        }
        chunk.addPluginChunkTicket(plugin);
    }

    private void releaseChunk(UUID uuid) {
        Chunk chunk = bossTickets.remove(uuid);
        if (chunk != null) {
            chunk.removePluginChunkTicket(plugin);
        }
    }

    /**
     * Makes sure the session has a live boss controller.
     *
     * <p>If another plugin or an unloaded chunk removed the entity, re-attach to
     * the tagged entity when it still exists; otherwise spawn a fresh one.</p>
     */
    public BossController ensureBoss(EventSession session) {
        BossController controller = controller(session.bossUuid());
        if (controller != null) {
            Entity entity = controller.entity();
            if (entity != null && entity.isValid() && !entity.isDead()) {
                return controller;
            }
            plugin.getLogger().warning("Boss entity for " + session.id()
                    + " is invalid; dropping controller and respawning.");
            controllers.remove(session.bossUuid());
            releaseChunk(session.bossUuid());
            controller.cleanup();
        }
        LivingEntity existing = findTaggedBoss(session.id());
        if (existing != null) {
            plugin.getLogger().warning("Re-attached existing boss entity for " + session.id() + ".");
            return createController(session, existing);
        }
        plugin.getLogger().warning("Boss controller missing for " + session.id() + "; spawning a new boss.");
        return spawn(session);
    }

    private LivingEntity findTaggedBoss(String eventId) {
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (!(entity instanceof LivingEntity living)) {
                    continue;
                }
                if (living.isDead() || !living.isValid()) {
                    continue;
                }
                String tag = living.getPersistentDataContainer()
                        .get(bossKey, PersistentDataType.STRING);
                if (eventId.equals(tag)) {
                    return living;
                }
            }
        }
        return null;
    }

    public boolean activate(EventSession session) {
        BossController controller = ensureBoss(session);
        if (controller == null) {
            return false;
        }
        controller.activate();
        return controller.isActivated();
    }

    public BossController controller(UUID uuid) {
        return uuid == null ? null : controllers.get(uuid);
    }

    public boolean isBoss(Entity entity) {
        if (entity == null) {
            return false;
        }
        return controllers.containsKey(entity.getUniqueId())
                || entity.getPersistentDataContainer().has(bossKey, PersistentDataType.STRING);
    }

    public boolean isMinion(Entity entity) {
        if (entity == null) {
            return false;
        }
        if (entity.getPersistentDataContainer().has(minionKey, PersistentDataType.STRING)) {
            return true;
        }
        for (BossController controller : controllers.values()) {
            if (controller.isMinion(entity)) {
                return true;
            }
        }
        return false;
    }

    public void tick() {
        List<UUID> dead = new ArrayList<>();
        for (Map.Entry<UUID, BossController> entry : new ArrayList<>(controllers.entrySet())) {
            BossController controller = entry.getValue();
            Entity entity = Bukkit.getEntity(entry.getKey());
            if (entity == null || !entity.isValid() || entity.isDead()) {
                plugin.getLogger().warning("Dropping boss controller " + entry.getKey()
                        + " (entity=" + entity + ")");
                releaseChunk(entry.getKey());
                dead.add(entry.getKey());
                continue;
            }
            if (entity instanceof LivingEntity living) {
                holdChunk(living);
            }
            controller.tick();
            tickMinions(controller);
        }
        for (UUID uuid : dead) {
            BossController controller = controllers.remove(uuid);
            if (controller != null) {
                controller.cleanup();
            }
        }
    }

    private void tickMinions(BossController controller) {
        for (UUID uuid : controller.minions()) {
            Entity entity = Bukkit.getEntity(uuid);
            if (!(entity instanceof Mob mob)) {
                continue;
            }
            Player target = nearestParticipant(controller.session(), entity.getLocation());
            if (mob.getTarget() != target) {
                mob.setTarget(target);
            }
        }
    }

    private Player nearestParticipant(EventSession session, Location from) {
        Player nearest = null;
        double best = Double.MAX_VALUE;
        for (Participant participant : session.participants()) {
            Player player = Bukkit.getPlayer(participant.uuid());
            if (player == null || !player.isOnline() || player.isDead()
                    || player.getWorld() != from.getWorld()) {
                continue;
            }
            double distance = player.getLocation().distanceSquared(from);
            if (distance < best) {
                best = distance;
                nearest = player;
            }
        }
        return nearest;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(EntityDeathEvent event) {
        LivingEntity entity = event.getEntity();
        BossController controller = controllers.get(entity.getUniqueId());
        if (controller != null) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            controller.cleanup();
            controllers.remove(entity.getUniqueId());
            releaseChunk(entity.getUniqueId());
            plugin.getEvents().onBossDeath(controller);
            return;
        }
        if (isMinion(entity)) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            Player killer = entity.getKiller();
            if (killer != null) {
                plugin.getPassives().onKill(killer);
            }
        }
    }

    public void despawnAll() {
        for (BossController controller : new ArrayList<>(controllers.values())) {
            controller.cleanup();
            if (controller.entity() != null && controller.entity().isValid()) {
                controller.entity().remove();
            }
        }
        for (UUID uuid : new ArrayList<>(bossTickets.keySet())) {
            releaseChunk(uuid);
        }
        controllers.clear();
    }

    public void despawn(UUID uuid) {
        BossController controller = controllers.remove(uuid);
        releaseChunk(uuid);
        if (controller == null) {
            return;
        }
        controller.cleanup();
        if (controller.entity() != null && controller.entity().isValid()) {
            controller.entity().remove();
        }
    }

    public int activeCount() {
        return controllers.size();
    }

    /**
     * Removes bosses / minions left behind by a crash or a failed shutdown.
     * Called once on enable before any new event starts.
     */
    public int removeOrphans() {
        int removed = 0;
        EventSession current = plugin.getEvents() == null ? null : plugin.getEvents().session();
        String currentId = current == null ? null : current.id();
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (controllers.containsKey(entity.getUniqueId())) {
                    continue;
                }
                String bossTag = entity.getPersistentDataContainer()
                        .get(bossKey, PersistentDataType.STRING);
                String minionTag = entity.getPersistentDataContainer()
                        .get(minionKey, PersistentDataType.STRING);
                if (currentId != null && (currentId.equals(bossTag) || currentId.equals(minionTag))) {
                    continue;
                }
                if (bossTag != null || minionTag != null) {
                    plugin.getLogger().warning("Removing orphan boss/minion "
                            + entity.getType() + " " + entity.getUniqueId()
                            + " (event tag=" + (bossTag != null ? bossTag : minionTag) + ")");
                    entity.remove();
                    removed++;
                }
            }
        }
        return removed;
    }

    /** Bosses and minions may only target event participants. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (!isBoss(event.getEntity()) && !isMinion(event.getEntity())) {
            return;
        }
        EventSession session = plugin.getEvents().session();
        if (session != null && event.getTarget() instanceof Player player
                && session.isParticipant(player.getUniqueId())) {
            return;
        }
        event.setCancelled(true);
        if (event.getEntity() instanceof Mob mob) {
            mob.setTarget(null);
        }
    }
}
