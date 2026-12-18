package com.minecraftwork.worldboss.boss;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.event.EventSession;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wither;
import org.bukkit.entity.WitherSkull;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.List;

/**
 * Wither boss. Its flight height is clamped to {@code bosses.wither.flight-height}
 * (default 5) blocks above the ground.
 */
public final class WitherBoss extends BossController {

    private int abilityIndex;

    public WitherBoss(WorldBossPlugin plugin, BossManager manager,
                      EventSession session, LivingEntity entity) {
        super(plugin, manager, session, entity);
    }

    @Override
    protected void useAbility(long now) {
        if (!(entity instanceof Wither wither)) {
            return;
        }
        switch (abilityIndex++ % 3) {
            case 0 -> skullVolley(wither);
            case 1 -> decayField();
            default -> dive();
        }
    }

    private void skullVolley(Wither wither) {
        List<Player> targets = nearbyParticipants(48.0D);
        if (targets.isEmpty()) {
            return;
        }
        int count = Math.max(1, plugin.config().boss(type).skullVolley());
        Location origin = entity.getEyeLocation();
        for (int i = 0; i < count; i++) {
            Player target = targets.get(i % targets.size());
            Vector direction = target.getEyeLocation().toVector()
                    .subtract(origin.toVector()).normalize();
            direction.add(new Vector((Math.random() - 0.5D) * 0.06D,
                    (Math.random() - 0.5D) * 0.04D,
                    (Math.random() - 0.5D) * 0.06D)).normalize();
            try {
                WitherSkull skull = entity.getWorld().spawn(
                        origin.clone().add(direction.clone().multiply(1.2D)), WitherSkull.class);
                skull.setShooter(wither);
                skull.setDirection(direction);
                skull.setCharged(false);
                skull.setYield(0.0F);
                skull.setIsIncendiary(false);
                skull.setVelocity(direction.clone().multiply(1.15D));
            } catch (RuntimeException exception) {
                plugin.getLogger().fine("Wither skull spawn failed: " + exception);
            }
        }
        entity.getWorld().playSound(origin, Sound.ENTITY_WITHER_SHOOT, 1.0F, 1.1F);
        broadcast("&5凋零 · 虚空之翼&7 发射了 &c" + count + "&7 枚凋零之首！");
    }

    private void decayField() {
        double radius = plugin.config().boss(type).decayRadius();
        Location center = entity.getLocation();
        effectParticipants(center, radius, new PotionEffect(PotionEffectType.WITHER, 120, 1,
                false, true, true));
        effectParticipants(center, radius, new PotionEffect(PotionEffectType.SLOW, 80, 0,
                false, true, true));
        entity.getWorld().spawnParticle(Particle.SQUID_INK, center, 80, radius / 2, 1.5D, radius / 2, 0.05D);
        entity.getWorld().playSound(center, Sound.ENTITY_WITHER_AMBIENT, 1.4F, 0.7F);
        broadcast("&5凋零 · 虚空之翼&7 展开了 &8凋零领域&7！");
    }

    private void dive() {
        Player target = currentTarget();
        if (target == null) {
            List<Player> nearby = nearbyParticipants(40.0D);
            if (nearby.isEmpty()) {
                return;
            }
            target = nearby.get(0);
        }
        Location destination = target.getLocation().clone();
        int ground = destination.getWorld().getHighestBlockYAt(destination);
        destination.setY(Math.min(ground + flightHeight(), destination.getY() + 3.0D));
        entity.teleport(destination);
        entity.getWorld().playSound(destination, Sound.ENTITY_WITHER_HURT, 1.5F, 0.6F);
        entity.getWorld().spawnParticle(Particle.EXPLOSION_HUGE, destination, 1, 0, 0, 0, 0);
        damageParticipants(destination, 3.5D, bossDamage * 1.6D, true);
        broadcast("&5凋零 · 虚空之翼&7 俯冲砸地！");
    }

    @Override
    protected void tickExtra(long now) {
        if (entity instanceof Wither wither) {
            // Clear vanilla half-health invulnerability so only our shields apply.
            wither.setInvulnerableTicks(0);
            wither.setInvulnerabilityTicks(0);
        }
        clampFlight();
    }

    /** Keeps the wither at most five blocks above the surface. */
    private void clampFlight() {
        Location location = entity.getLocation();
        int ground = location.getWorld().getHighestBlockYAt(location);
        double cap = ground + flightHeight();
        double floor = ground + 1.0D;
        if (location.getY() > cap) {
            Location clamped = location.clone();
            clamped.setY(cap);
            entity.teleport(clamped);
            Vector velocity = entity.getVelocity();
            if (velocity.getY() > 0) {
                entity.setVelocity(new Vector(velocity.getX(), 0.0D, velocity.getZ()));
            }
        } else if (location.getY() < floor) {
            Location lifted = location.clone();
            lifted.setY(floor);
            entity.teleport(lifted);
        }
    }

    private int flightHeight() {
        return plugin.config().boss(type).flightHeight();
    }
}
