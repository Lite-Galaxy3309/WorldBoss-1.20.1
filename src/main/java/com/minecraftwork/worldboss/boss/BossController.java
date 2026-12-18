package com.minecraftwork.worldboss.boss;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.config.BossTier;
import com.minecraftwork.worldboss.config.Config;
import com.minecraftwork.worldboss.event.EventSession;
import com.minecraftwork.worldboss.player.Participant;
import com.minecraftwork.worldboss.util.Formulas;
import com.minecraftwork.worldboss.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Warden;
import org.bukkit.entity.Wither;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.util.Vector;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Common boss controller: attributes, bossbar, targeting, phases, minions,
 * leash/stuck recovery and presentation.
 */
public abstract class BossController {

    /** Internal vanilla health cap in 1.20.1. */
    public static final double INTERNAL_CAP = 1024.0D;

    protected final WorldBossPlugin plugin;
    protected final BossManager manager;
    protected final EventSession session;
    protected final LivingEntity entity;
    protected final BossType type;

    private final List<UUID> minions = new ArrayList<>();
    private final NamespacedKey minionKey;

    protected BossBar bar;
    protected boolean usingNativeBar;
    protected double effectiveMax;
    protected double internalMax;
    protected double damageScale = 1.0D;
    protected double bossDamage;

    protected long nextAbilityAt;
    protected long shieldUntil;
    protected boolean enraged;
    protected boolean activated;

    private Location lastPosition;
    private long lastMoveCheck;
    private long lastActionBar;
    private UUID speedModifier;

    protected BossController(WorldBossPlugin plugin, BossManager manager,
                             EventSession session, LivingEntity entity) {
        this.plugin = plugin;
        this.manager = manager;
        this.session = session;
        this.entity = entity;
        this.type = session.type();
        this.minionKey = new NamespacedKey(plugin, "minion");
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    /** Locks stats for this fight, enables AI, creates the bar, spawns minions. */
    public void activate() {
        if (activated) {
            return;
        }
        session.phases().clear();
        this.enraged = false;
        this.shieldUntil = 0L;
        if (bar != null) {
            bar.removeAll();
            bar.setVisible(false);
            bar = null;
        }
        Config.TierSettings tier = plugin.config().tier(session.tier());
        int totalChars = Math.max(1, session.totalChars());
        this.effectiveMax = Formulas.hp(tier.baseHp(), totalChars, tier.charsMin(), tier.hpPerChar());
        this.internalMax = Formulas.internalHealth(effectiveMax, INTERNAL_CAP);
        this.damageScale = Formulas.damageScale(effectiveMax, internalMax);
        this.bossDamage = Formulas.damage(tier.baseDamage(), totalChars, tier.charsMin(), tier.damagePerChar())
                * plugin.config().bossDamageMultiplier();

        session.effectiveMaxHp(effectiveMax);
        session.internalMaxHp(internalMax);
        session.damageScale(damageScale);
        session.bossDamage(bossDamage);
        session.minionTarget(Formulas.minions(tier.baseMinions(), totalChars, tier.charsMin()));

        configureAttributes(internalMax, bossDamage);
        entity.setHealth(internalMax);
        entity.setAI(true);
        entity.setInvulnerable(false);
        entity.setSilent(false);
        entity.setMaximumNoDamageTicks(0);
        if (entity instanceof Mob mob) {
            mob.setAware(true);
        }
        createBar();
        spawnMinions(session.minionTarget());
        nextAbilityAt = System.currentTimeMillis() + 4000L;
        lastPosition = entity.getLocation().clone();
        lastMoveCheck = System.currentTimeMillis();
        broadcast("&6" + Text.plain(session.type().shortName()) + " 已苏醒！&7血量 &f"
                + Text.number(effectiveMax) + " &7· 伤害 &f"
                + String.format(Locale.ROOT, "%.1f", bossDamage));
        entity.getWorld().playSound(entity.getLocation(), Sound.ENTITY_WITHER_SPAWN, 1.2F, 0.8F);
        this.activated = true;
    }

    /** Called every 10 ticks. */
    public void tick() {
        if (!activated) {
            return;
        }
        if (entity == null || !entity.isValid() || entity.isDead()) {
            return;
        }
        updateBar();
        selectTarget();
        long now = System.currentTimeMillis();
        if (shieldUntil > now) {
            shieldParticles();
            sendActionBar(now);
            return;
        }
        phaseCheck(now);
        if (now >= nextAbilityAt) {
            nextAbilityAt = now + abilityCooldownMillis();
            try {
                useAbility(now);
            } catch (RuntimeException exception) {
                plugin.getLogger().warning("Boss ability failed for " + type.id() + ": " + exception);
            }
        }
        try {
            tickExtra(now);
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Boss tick failed for " + type.id() + ": " + exception);
        }
        leash();
        sendActionBar(now);
    }

    protected long abilityCooldownMillis() {
        long base = plugin.config().boss(type).abilityCooldown() * 1000L;
        return enraged ? (long) (base * 0.8D) : base;
    }

    public void cleanup() {
        this.activated = false;
        if (bar != null) {
            bar.removeAll();
            bar.setVisible(false);
            bar = null;
        }
        removeMinions();
        if (speedModifier != null) {
            var speed = entity.getAttribute(Attribute.GENERIC_MOVEMENT_SPEED);
            if (speed != null) {
                removeModifier(speed, speedModifier);
            }
            speedModifier = null;
        }
        plugin.getPassives().clearVulnerability(entity.getUniqueId());
    }

    // ------------------------------------------------------------------
    // Attributes
    // ------------------------------------------------------------------

    protected void configureAttributes(double health, double damage) {
        attribute(Attribute.GENERIC_MAX_HEALTH, health);
        attribute(Attribute.GENERIC_ATTACK_DAMAGE, damage);
        attribute(Attribute.GENERIC_KNOCKBACK_RESISTANCE, 1.0D);
        attribute(Attribute.GENERIC_ARMOR, 0.0D);
        attribute(Attribute.GENERIC_ARMOR_TOUGHNESS, 0.0D);
        attribute(Attribute.GENERIC_FOLLOW_RANGE, 96.0D);
        entity.setMaximumNoDamageTicks(0);
        entity.setCollidable(true);
        entity.setPersistent(true);
        entity.setRemoveWhenFarAway(false);
        entity.setCustomNameVisible(true);
        entity.setCustomName(Text.raw(bossName()));
        entity.setGlowing(true);
    }

    private void attribute(Attribute attribute, double value) {
        var instance = entity.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    private void removeModifier(org.bukkit.attribute.AttributeInstance instance, UUID uuid) {
        for (AttributeModifier modifier : new ArrayList<>(instance.getModifiers())) {
            if (modifier.getUniqueId().equals(uuid)) {
                instance.removeModifier(modifier);
            }
        }
    }

    public double effectiveHealth() {
        if (internalMax <= 0.0D) {
            return 0.0D;
        }
        return Math.max(0.0D, Math.min(effectiveMax, entity.getHealth() / internalMax * effectiveMax));
    }

    public double effectiveHealthRatio() {
        if (internalMax <= 0.0D) {
            return 0.0D;
        }
        return Math.max(0.0D, Math.min(1.0D, entity.getHealth() / internalMax));
    }

    // ------------------------------------------------------------------
    // BossBar
    // ------------------------------------------------------------------

    protected void createBar() {
        String title = Text.raw(bossName());
        BarColor color = barColor();
        if (entity instanceof Wither wither && wither.getBossBar() != null) {
            this.bar = wither.getBossBar();
            this.usingNativeBar = true;
            bar.setColor(color);
            bar.setStyle(BarStyle.SOLID);
            bar.setTitle(title);
        } else {
            this.bar = Bukkit.createBossBar(title, color, BarStyle.SOLID);
            this.usingNativeBar = false;
        }
        bar.setVisible(true);
        for (Player player : Bukkit.getOnlinePlayers()) {
            bar.addPlayer(player);
        }
    }

    private BarColor barColor() {
        try {
            return BarColor.valueOf(plugin.config().boss(type).barColor().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return BarColor.PURPLE;
        }
    }

    protected void updateBar() {
        if (bar == null) {
            return;
        }
        bar.setProgress(effectiveHealthRatio());
        bar.setColor(shielded() ? BarColor.WHITE : barColor());
        if (!usingNativeBar) {
            bar.setTitle(Text.raw(bossName()) + Text.raw(" &7[" + (shielded() ? "护盾" : "战斗中") + "]"));
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!bar.getPlayers().contains(player)) {
                bar.addPlayer(player);
            }
        }
    }

    private void shieldParticles() {
        Location center = entity.getLocation().add(0, entity.getHeight() / 2.0D, 0);
        entity.getWorld().spawnParticle(Particle.END_ROD, center, 12, 1.2D, 1.2D, 1.2D, 0.01D);
        entity.getWorld().spawnParticle(Particle.ENCHANTMENT_TABLE, center, 8, 1.4D, 1.4D, 1.4D, 0.1D);
    }

    // ------------------------------------------------------------------
    // Target / phases
    // ------------------------------------------------------------------

    protected void selectTarget() {
        Participant nearest = null;
        double best = Double.MAX_VALUE;
        for (Participant participant : session.participants()) {
            Player player = Bukkit.getPlayer(participant.uuid());
            if (player == null || !player.isOnline() || player.isDead()
                    || player.getWorld() != entity.getWorld()) {
                continue;
            }
            double distance = player.getLocation().distanceSquared(entity.getLocation());
            if (distance < best) {
                best = distance;
                nearest = participant;
            }
        }
        if (nearest == null) {
            setTarget(null);
            return;
        }
        setTarget(Bukkit.getPlayer(nearest.uuid()));
    }

    protected void setTarget(LivingEntity target) {
        if (entity instanceof Wither wither) {
            wither.setTarget(target);
        } else if (entity instanceof Mob mob) {
            mob.setTarget(target);
        }
        if (entity instanceof Warden warden && target != null) {
            warden.setAnger(target, 150);
        }
    }

    protected Player currentTarget() {
        if (entity instanceof Mob mob && mob.getTarget() instanceof Player player) {
            return player;
        }
        return null;
    }

    protected void phaseCheck(long now) {
        double ratio = effectiveHealthRatio();
        if (ratio <= 0.5D && session.phases().add("enrage")) {
            this.enraged = true;
            var speed = entity.getAttribute(Attribute.GENERIC_MOVEMENT_SPEED);
            if (speed != null) {
                this.speedModifier = UUID.nameUUIDFromBytes(
                        ("worldboss:speed:" + entity.getUniqueId()).getBytes(StandardCharsets.UTF_8));
                removeModifier(speed, speedModifier);
                speed.addModifier(new AttributeModifier(speedModifier, "worldboss_enrage", 0.2D,
                        AttributeModifier.Operation.ADD_SCALAR, EquipmentSlot.HAND));
            }
            broadcast("&c" + Text.plain(session.type().shortName()) + " 进入狂暴！&7移速 +20%，技能冷却 -20%");
            entity.getWorld().playSound(entity.getLocation(), Sound.ENTITY_WARDEN_ROAR, 1.4F, 0.7F);
            entity.getWorld().spawnParticle(Particle.FLAME, entity.getLocation(), 40, 1.5D, 1.5D, 1.5D, 0.05D);
        }
        BossTier tier = session.tier();
        if (ratio <= 0.5D && tier.level() >= 2 && session.phases().add("summon50")) {
            int extra = Math.max(1, session.minionTarget() / 2);
            spawnMinions(extra);
            broadcast("&e" + Text.plain(session.type().shortName()) + " 召唤了增援！&7（" + extra + " 只）");
        }
        if (ratio <= 0.7D && tier.level() >= 3 && session.phases().add("shield70")) {
            startShield(3);
        }
        if (ratio <= 0.4D && tier.level() >= 3 && session.phases().add("shield40")) {
            startShield(3);
        }
    }

    protected void startShield(int seconds) {
        this.shieldUntil = System.currentTimeMillis() + seconds * 1000L;
        broadcast("&b" + Text.plain(session.type().shortName()) + " 展开了护盾！&7（" + seconds + " 秒无敌）");
        entity.getWorld().playSound(entity.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1.2F, 1.6F);
    }

    public boolean shielded() {
        return System.currentTimeMillis() < shieldUntil;
    }

    // ------------------------------------------------------------------
    // Minions
    // ------------------------------------------------------------------

    protected void spawnMinions(int count) {
        if (count <= 0) {
            return;
        }
        EntityType minionType;
        try {
            minionType = EntityType.valueOf(plugin.config().boss(type).minion().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            minionType = EntityType.ZOMBIE;
        }
        for (int i = 0; i < count; i++) {
            Location location = entity.getLocation().clone().add(
                    (Math.random() - 0.5D) * 6.0D, 1.0D, (Math.random() - 0.5D) * 6.0D);
            location = safeGround(location);
            try {
                @SuppressWarnings("unchecked")
                Class<? extends Entity> clazz = (Class<? extends Entity>) minionType.getEntityClass();
                if (clazz == null) {
                    continue;
                }
                Entity spawned = entity.getWorld().spawn(location, clazz);
                if (!(spawned instanceof LivingEntity living)) {
                    continue;
                }
                living.setPersistent(true);
                living.setRemoveWhenFarAway(false);
                living.setCustomName(Text.raw("&8爪牙 · " + session.type().shortName()));
                living.setCustomNameVisible(false);
                living.setMaximumNoDamageTicks(0);
                living.getPersistentDataContainer().set(minionKey, PersistentDataType.STRING, session.id());
                double health = Math.max(20.0D, internalMax * 0.35D);
                var maxHealth = living.getAttribute(Attribute.GENERIC_MAX_HEALTH);
                if (maxHealth != null) {
                    maxHealth.setBaseValue(health);
                    living.setHealth(health);
                }
                var attack = living.getAttribute(Attribute.GENERIC_ATTACK_DAMAGE);
                if (attack != null) {
                    attack.setBaseValue(Math.max(3.0D, bossDamage * 0.4D));
                }
                var armor = living.getAttribute(Attribute.GENERIC_ARMOR);
                if (armor != null) {
                    armor.setBaseValue(0.0D);
                }
                minions.add(living.getUniqueId());
            } catch (RuntimeException exception) {
                plugin.getLogger().fine("Could not spawn minion: " + exception);
            }
        }
    }

    private Location safeGround(Location location) {
        var world = location.getWorld();
        int y = world.getHighestBlockYAt(location);
        Location result = new Location(world, location.getX() + 0.5D, y + 1.0D, location.getZ() + 0.5D,
                location.getYaw(), 0.0F);
        if (result.getBlock().getType().isSolid()) {
            result.add(0, 1, 0);
        }
        return result;
    }

    public List<UUID> minions() {
        return new ArrayList<>(minions);
    }

    public boolean isMinion(Entity candidate) {
        return candidate.getPersistentDataContainer().has(minionKey, PersistentDataType.STRING);
    }

    protected void removeMinions() {
        for (UUID uuid : minions) {
            Entity minion = Bukkit.getEntity(uuid);
            if (minion != null && minion.isValid()) {
                minion.remove();
            }
        }
        minions.clear();
    }

    // ------------------------------------------------------------------
    // Leash / unstuck
    // ------------------------------------------------------------------

    private void leash() {
        Location center = session.center();
        Location location = entity.getLocation();
        double leash = plugin.config().leashRadius();
        if (location.getWorld() != center.getWorld() || location.distanceSquared(center) > leash * leash) {
            Location back = safeGround(center.clone().add((Math.random() - 0.5D) * 3.0D, 0.0D,
                    (Math.random() - 0.5D) * 3.0D));
            entity.teleport(back);
            entity.setVelocity(new Vector(0, 0, 0));
            return;
        }

        long now = System.currentTimeMillis();
        if (lastPosition == null) {
            lastPosition = location.clone();
            lastMoveCheck = now;
            return;
        }
        if (now - lastMoveCheck < plugin.config().stuckSeconds() * 1000L) {
            return;
        }
        double moved = lastPosition.distance(location);
        Player target = currentTarget();
        if (moved < 1.0D && target != null && target.getLocation().distance(location) > 8.0D) {
            Location near = target.getLocation().clone().add(
                    (Math.random() - 0.5D) * 3.0D, 0.0D, (Math.random() - 0.5D) * 3.0D);
            entity.teleport(safeGround(near));
            entity.setVelocity(new Vector(0, 0, 0));
        }
        lastPosition = location.clone();
        lastMoveCheck = now;
    }

    // ------------------------------------------------------------------
    // Presentation
    // ------------------------------------------------------------------

    private void sendActionBar(long now) {
        if (now - lastActionBar < 900L) {
            return;
        }
        lastActionBar = now;
        String text = "&d" + Text.plain(bossName()) + " &7| &f"
                + Text.number(effectiveHealth()) + "&7/&f" + Text.number(effectiveMax)
                + (enraged ? " &c[狂暴]" : "") + (shielded() ? " &b[护盾]" : "");
        for (Participant participant : session.participants()) {
            Player player = Bukkit.getPlayer(participant.uuid());
            if (player != null && player.isOnline()) {
                player.sendActionBar(Text.c(text + " &7| &e你的伤害 &f"
                        + Text.number(participant.damage())));
            }
        }
    }

    protected void broadcast(String message) {
        for (Participant participant : session.participants()) {
            Player player = Bukkit.getPlayer(participant.uuid());
            if (player != null && player.isOnline()) {
                plugin.msg(player, message);
            }
        }
    }

    protected void damageParticipants(Location center, double radius, double damage, boolean knockback) {
        for (Participant participant : session.participants()) {
            Player player = Bukkit.getPlayer(participant.uuid());
            if (player == null || !player.isOnline() || player.isDead()
                    || player.getWorld() != center.getWorld()) {
                continue;
            }
            if (player.getLocation().distanceSquared(center) > radius * radius) {
                continue;
            }
            player.damage(damage, entity);
            if (knockback) {
                Vector direction = player.getLocation().toVector().subtract(center.toVector());
                if (direction.lengthSquared() < 0.01D) {
                    direction = new Vector(0, 1, 0);
                }
                direction.normalize().multiply(0.8D).setY(0.45D);
                player.setVelocity(player.getVelocity().add(direction));
            }
        }
    }

    protected void effectParticipants(Location center, double radius, PotionEffect effect) {
        for (Participant participant : session.participants()) {
            Player player = Bukkit.getPlayer(participant.uuid());
            if (player == null || !player.isOnline() || player.getWorld() != center.getWorld()) {
                continue;
            }
            if (player.getLocation().distanceSquared(center) <= radius * radius) {
                player.addPotionEffect(effect);
            }
        }
    }

    protected List<Player> nearbyParticipants(double radius) {
        List<Player> result = new ArrayList<>();
        Location center = entity.getLocation();
        for (Participant participant : session.participants()) {
            Player player = Bukkit.getPlayer(participant.uuid());
            if (player != null && player.isOnline() && player.getWorld() == center.getWorld()
                    && player.getLocation().distanceSquared(center) <= radius * radius) {
                result.add(player);
            }
        }
        return result;
    }

    protected void particleLine(Location from, Location to, Particle particle, double step, double spread) {
        Vector direction = to.toVector().subtract(from.toVector());
        double length = direction.length();
        if (length <= 0.01D) {
            return;
        }
        Vector normalized = direction.normalize();
        for (double traveled = 0.0D; traveled <= length; traveled += step) {
            Location point = from.clone().add(normalized.clone().multiply(traveled));
            point.getWorld().spawnParticle(particle, point, 1, spread, spread, spread, 0.0D);
        }
    }

    // ------------------------------------------------------------------
    // Subclass hooks
    // ------------------------------------------------------------------

    protected abstract void useAbility(long now);

    protected abstract void tickExtra(long now);

    // ------------------------------------------------------------------
    // Accessors
    // ------------------------------------------------------------------

    public LivingEntity entity() {
        return entity;
    }

    public EventSession session() {
        return session;
    }

    public BossType type() {
        return type;
    }

    public BossBar bar() {
        return bar;
    }

    public double effectiveMax() {
        return effectiveMax;
    }

    public double internalMax() {
        return internalMax;
    }

    public double damageScale() {
        return damageScale;
    }

    public double bossDamage() {
        return bossDamage;
    }

    public boolean isActivated() {
        return activated;
    }

    protected String bossName() {
        return plugin.config().boss(type).name();
    }
}
