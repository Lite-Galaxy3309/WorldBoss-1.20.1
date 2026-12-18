package com.minecraftwork.worldboss.boss;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.event.EventSession;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Warden;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.List;

/** Warden boss: sonic boom, darkness pulse, melee slam. */
public final class WardenBoss extends BossController {

    private int abilityIndex;
    private int ambientTick;

    public WardenBoss(WorldBossPlugin plugin, BossManager manager,
                      EventSession session, LivingEntity entity) {
        super(plugin, manager, session, entity);
    }

    @Override
    protected void useAbility(long now) {
        switch (abilityIndex++ % 3) {
            case 0 -> sonicBoom();
            case 1 -> darknessPulse();
            default -> slam();
        }
    }

    private void sonicBoom() {
        Player target = currentTarget();
        if (target == null) {
            List<Player> nearby = nearbyParticipants(32.0D);
            if (nearby.isEmpty()) {
                return;
            }
            target = nearby.get(0);
        }
        Location from = entity.getEyeLocation();
        Location to = target.getEyeLocation();
        int range = plugin.config().boss(type).sonicRange();
        Vector direction = to.toVector().subtract(from.toVector());
        if (direction.lengthSquared() < 0.01D) {
            return;
        }
        direction.normalize();

        RayTraceResult blockHit = from.getWorld().rayTraceBlocks(from, direction, range);
        double maxDistance = blockHit == null ? range : blockHit.getHitPosition().distance(from.toVector());
        for (double traveled = 0.5D; traveled <= maxDistance; traveled += 0.4D) {
            Location point = from.clone().add(direction.clone().multiply(traveled));
            boolean hit = false;
            for (Player player : nearbyParticipants(range + 2.0D)) {
                if (player.getLocation().add(0, 1, 0).distanceSquared(point) <= 1.44D) {
                    player.damage(bossDamage + plugin.config().boss(type).sonicDamage()
                            * plugin.config().bossDamageMultiplier(), entity);
                    player.setVelocity(player.getVelocity().add(direction.clone().multiply(0.8D).setY(0.25D)));
                    player.addPotionEffect(new PotionEffect(PotionEffectType.SLOW, 40, 2,
                            false, true, true));
                    maxDistance = traveled;
                    hit = true;
                    break;
                }
            }
            if (hit) {
                break;
            }
        }

        for (double traveled = 0.0D; traveled <= maxDistance; traveled += 0.5D) {
            Location point = from.clone().add(direction.clone().multiply(traveled));
            entity.getWorld().spawnParticle(traveled < 1.0D ? Particle.SONIC_BOOM : Particle.SOUL_FIRE_FLAME,
                    point, 1, 0.02D, 0.02D, 0.02D, 0.0D);
        }
        entity.getWorld().playSound(from, Sound.ENTITY_WARDEN_SONIC_BOOM, 1.4F, 1.0F);
        broadcast("&3循声守卫 · 深渊回响&7 释放了 &b音波炮&7！");
    }

    private void darknessPulse() {
        Location center = entity.getLocation();
        double radius = plugin.config().boss(type).darknessRadius();
        effectParticipants(center, radius, new PotionEffect(PotionEffectType.DARKNESS, 120, 0,
                false, true, true));
        effectParticipants(center, radius, new PotionEffect(PotionEffectType.SLOW, 60, 0,
                false, true, true));
        entity.getWorld().spawnParticle(Particle.SCULK_SOUL, center, 50, radius / 2, 1.0D, radius / 2, 0.02D);
        entity.getWorld().playSound(center, Sound.ENTITY_WARDEN_NEARBY_CLOSEST, 1.5F, 0.7F);
        broadcast("&3循声守卫 · 深渊回响&7 释放了 &8黑暗脉冲&7！");
    }

    private void slam() {
        Location center = entity.getLocation();
        damageParticipants(center, 4.5D, bossDamage * 1.3D, true);
        entity.getWorld().spawnParticle(Particle.EXPLOSION_LARGE, center, 1, 0, 0, 0, 0);
        entity.getWorld().playSound(center, Sound.ENTITY_WARDEN_ATTACK_IMPACT, 1.4F, 0.8F);
        if (entity instanceof Warden warden) {
            Player target = currentTarget();
            if (target != null) {
                warden.setAnger(target, 150);
            }
            warden.swingMainHand();
        }
        broadcast("&3循声守卫 · 深渊回响&7 重击地面！");
    }

    @Override
    protected void tickExtra(long now) {
        if (entity instanceof Warden warden) {
            Player target = currentTarget();
            if (target != null) {
                warden.setAnger(target, 150);
            }
            if (++ambientTick % 4 == 0) {
                Location chest = entity.getLocation().add(0, 1.2D, 0);
                entity.getWorld().spawnParticle(Particle.SCULK_CHARGE_POP, chest, 2, 0.4D, 0.4D, 0.4D, 0.0D);
            }
        }
    }
}
