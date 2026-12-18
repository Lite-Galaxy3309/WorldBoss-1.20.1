package com.minecraftwork.worldboss.boss;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.event.EventSession;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Ravager;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Ravager boss: charge, stomp, roar. */
public final class RavagerBoss extends BossController {

    private int abilityIndex;
    private boolean charging;
    private long chargeUntil;
    private final Set<UUID> chargeHits = new HashSet<>();

    public RavagerBoss(WorldBossPlugin plugin, BossManager manager,
                       EventSession session, LivingEntity entity) {
        super(plugin, manager, session, entity);
    }

    @Override
    protected void useAbility(long now) {
        switch (abilityIndex++ % 3) {
            case 0 -> startCharge(now);
            case 1 -> stomp();
            default -> roar();
        }
    }

    private void startCharge(long now) {
        Player target = currentTarget();
        if (target == null) {
            return;
        }
        Vector direction = target.getLocation().toVector().subtract(entity.getLocation().toVector());
        direction.setY(0);
        if (direction.lengthSquared() < 0.01D) {
            return;
        }
        direction.normalize().multiply(plugin.config().boss(type).chargeSpeed());
        entity.setVelocity(direction);
        charging = true;
        chargeUntil = now + 1600L;
        chargeHits.clear();
        entity.getWorld().playSound(entity.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 1.3F, 0.8F);
        Location from = entity.getLocation();
        for (int i = 1; i <= 8; i++) {
            Location point = from.clone().add(direction.clone().normalize().multiply(i));
            point.getWorld().spawnParticle(Particle.REDSTONE, point, 4, 0.2D, 0.1D, 0.2D, 0.0D,
                    new org.bukkit.Particle.DustOptions(org.bukkit.Color.RED, 1.2F));
        }
        broadcast("&c劫掠兽 · 破城者&7 发起冲锋！");
    }

    private void stomp() {
        Location center = entity.getLocation();
        double radius = plugin.config().boss(type).stompRadius();
        damageParticipants(center, radius, bossDamage * 1.25D, true);
        entity.getWorld().spawnParticle(Particle.BLOCK_CRACK, center, 60, radius / 2, 0.4D, radius / 2, 0.1D,
                org.bukkit.Material.STONE.createBlockData());
        entity.getWorld().playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 0.6F, 0.7F);
        if (entity instanceof Ravager ravager) {
            ravager.setAttackTicks(10);
        }
        broadcast("&c劫掠兽 · 破城者&7 践踏地面！");
    }

    private void roar() {
        Location center = entity.getLocation();
        effectParticipants(center, 12.0D, new PotionEffect(PotionEffectType.SLOW, 100, 1,
                false, true, true));
        effectParticipants(center, 12.0D, new PotionEffect(PotionEffectType.WEAKNESS, 100, 0,
                false, true, true));
        entity.getWorld().playSound(center, Sound.ENTITY_RAVAGER_ROAR, 1.6F, 0.6F);
        entity.getWorld().spawnParticle(Particle.CLOUD, center, 40, 2.0D, 1.0D, 2.0D, 0.1D);
        if (entity instanceof Ravager ravager) {
            ravager.setRoarTicks(20);
        }
        broadcast("&c劫掠兽 · 破城者&7 咆哮，范围内玩家被减速！");
    }

    @Override
    protected void tickExtra(long now) {
        if (!charging) {
            return;
        }
        if (now >= chargeUntil) {
            charging = false;
            entity.setVelocity(new Vector(0, entity.getVelocity().getY(), 0));
            return;
        }
        Location center = entity.getLocation();
        entity.getWorld().spawnParticle(Particle.CRIT, center.add(0, 0.5D, 0), 6, 0.4D, 0.3D, 0.4D, 0.01D);
        for (Player player : nearbyParticipants(3.2D)) {
            if (!chargeHits.add(player.getUniqueId())) {
                continue;
            }
            player.damage(bossDamage * 1.4D, entity);
            Vector push = player.getLocation().toVector().subtract(center.toVector());
            push.setY(0.4D);
            if (push.lengthSquared() > 0.01D) {
                push.normalize().multiply(1.1D);
            }
            player.setVelocity(player.getVelocity().add(push));
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_RAVAGER_ATTACK, 1.0F, 1.0F);
        }
    }
}
