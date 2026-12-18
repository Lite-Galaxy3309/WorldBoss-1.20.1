package com.minecraftwork.worldboss.damage;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.boss.BossController;
import com.minecraftwork.worldboss.event.EventSession;
import com.minecraftwork.worldboss.player.Participant;
import com.minecraftwork.worldboss.util.Text;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;

/**
 * Damage attribution and boss virtual-health scaling.
 *
 * <p>Bosses use "effective HP": internal health is compressed to 1024, incoming
 * player damage is scaled by internal/effective, while the leaderboard records
 * the raw (visible) damage.</p>
 */
public final class DamageService implements Listener {

    private final WorldBossPlugin plugin;

    public DamageService(WorldBossPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent event) {
        BossController controller = plugin.getBossManager().controller(event.getEntity().getUniqueId());
        if (controller != null) {
            handleBoss(event, controller);
            return;
        }
        if (event instanceof EntityDamageByEntityEvent byEntity) {
            Entity owner = resolveOwner(byEntity.getDamager());
            if (owner instanceof Player attacker && event.getEntity() instanceof Player victim
                    && !attacker.equals(victim) && eventFightActive()) {
                EventSession session = plugin.getEvents().session();
                if (session != null && (session.isParticipant(attacker.getUniqueId())
                        || session.isParticipant(victim.getUniqueId()))) {
                    event.setCancelled(true);
                    return;
                }
            }
            if (owner != null && (plugin.getBossManager().isBoss(owner)
                    || plugin.getBossManager().isMinion(owner))) {
                if (event.getEntity() instanceof Player victim) {
                    if (isParticipant(victim)) {
                        event.setDamage(event.getDamage() * plugin.getPassives().incomingMultiplier(victim));
                    } else {
                        event.setCancelled(true);
                    }
                } else {
                    // Bosses / minions only ever damage event participants.
                    event.setCancelled(true);
                }
            }
        }
    }

    private boolean eventFightActive() {
        EventSession session = plugin.getEvents().session();
        return session != null;
    }

    private void handleBoss(EntityDamageEvent event, BossController controller) {
        if (!(event instanceof EntityDamageByEntityEvent byEntity)) {
            event.setCancelled(true);
            return;
        }
        Player attacker = resolvePlayer(byEntity.getDamager());
        if (attacker == null) {
            event.setCancelled(true);
            return;
        }
        if (!isParticipant(attacker)) {
            event.setCancelled(true);
            attacker.sendActionBar(Text.c("&c先进入讨伐区域并选择角色，才能对 Boss 造成伤害。"));
            return;
        }
        if (controller.shielded()) {
            event.setCancelled(true);
            attacker.sendActionBar(Text.c("&b" + Text.plain(plugin.config().boss(controller.type()).name())
                    + " 处于护盾状态，暂时无敌。"));
            return;
        }

        LivingEntity boss = controller.entity();
        double raw = event.getDamage();
        if (raw <= 0.0D) {
            return;
        }
        double distance = attacker.getEyeLocation().distance(boss.getLocation());
        raw *= plugin.getPassives().outgoingMultiplier(attacker, boss, distance);

        Participant participant = participant(attacker);
        if (participant != null) {
            controller.session().addDamage(participant, raw);
        }
        plugin.getPassives().onHit(attacker, boss);
        event.setDamage(Math.max(0.0D, raw * controller.damageScale()));
    }

    private Player resolvePlayer(Entity damager) {
        Entity owner = resolveOwner(damager);
        return owner instanceof Player player ? player : null;
    }

    /** Projectiles / primed TNT resolve back to their shooter. */
    private Entity resolveOwner(Entity damager) {
        Entity current = damager;
        int guard = 0;
        while (guard++ < 5) {
            if (current instanceof Projectile projectile) {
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

    private Participant participant(Player player) {
        EventSession session = plugin.getEvents().session();
        return session == null ? null : session.participant(player.getUniqueId());
    }

    private boolean isParticipant(Player player) {
        EventSession session = plugin.getEvents().session();
        return session != null && session.isParticipant(player.getUniqueId());
    }
}
