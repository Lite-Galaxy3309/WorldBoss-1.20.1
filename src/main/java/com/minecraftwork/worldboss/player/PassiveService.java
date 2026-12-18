package com.minecraftwork.worldboss.player;

import com.minecraftwork.worldboss.WorldBossPlugin;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Character passives.
 *
 * <ul>
 *   <li>Hina: +8% outgoing damage</li>
 *   <li>Nagisa: stacking +5% vulnerability (2 stacks, 5s)</li>
 *   <li>Aris: +2% per 10 blocks, cap +10%</li>
 *   <li>Mika: kill heal 4% max health; +2 max health</li>
 *   <li>Yuuka: -8% incoming damage; +2 armor</li>
 * </ul>
 */
public final class PassiveService {

    private record Vulnerability(int stacks, long until, double value) {
    }

    private final WorldBossPlugin plugin;
    private final Map<UUID, Set<CharacterChoice>> applied = new HashMap<>();
    private final Map<UUID, Vulnerability> vulnerabilities = new HashMap<>();

    public PassiveService(WorldBossPlugin plugin) {
        this.plugin = plugin;
    }

    public void apply(Player player, Set<CharacterChoice> characters) {
        remove(player);
        applied.put(player.getUniqueId(), Set.copyOf(characters));

        int extraHealth = 0;
        int extraArmor = 0;
        for (CharacterChoice choice : characters) {
            var passive = plugin.config().character(choice).passive();
            if ("kill-heal".equals(passive.type())) {
                extraHealth += passive.maxHealth();
            } else if ("damage-reduction".equals(passive.type())) {
                extraArmor += passive.armor();
            }
        }
        if (extraHealth > 0) {
            addModifier(player, Attribute.GENERIC_MAX_HEALTH, "bonus_health", extraHealth);
            var attribute = player.getAttribute(Attribute.GENERIC_MAX_HEALTH);
            if (attribute != null) {
                player.setHealth(Math.min(attribute.getValue(), player.getHealth() + extraHealth));
            }
        }
        if (extraArmor > 0) {
            addModifier(player, Attribute.GENERIC_ARMOR, "bonus_armor", extraArmor);
        }
    }

    public void remove(Player player) {
        if (player == null) {
            return;
        }
        Set<CharacterChoice> previous = applied.remove(player.getUniqueId());
        if (previous == null) {
            return;
        }
        removeModifier(player, Attribute.GENERIC_MAX_HEALTH, "bonus_health");
        removeModifier(player, Attribute.GENERIC_ARMOR, "bonus_armor");
        var maxHealth = player.getAttribute(Attribute.GENERIC_MAX_HEALTH);
        if (maxHealth != null) {
            player.setHealth(Math.min(player.getHealth(), maxHealth.getValue()));
        }
    }

    private void addModifier(Player player, Attribute attribute, String key, double amount) {
        var instance = player.getAttribute(attribute);
        if (instance == null) {
            return;
        }
        UUID uuid = modifierId(player.getUniqueId(), key);
        for (AttributeModifier modifier : new java.util.ArrayList<>(instance.getModifiers())) {
            if (modifier.getUniqueId().equals(uuid)) {
                instance.removeModifier(modifier);
            }
        }
        instance.addModifier(new AttributeModifier(uuid, "worldboss_" + key, amount,
                AttributeModifier.Operation.ADD_NUMBER, EquipmentSlot.HAND));
    }

    private void removeModifier(Player player, Attribute attribute, String key) {
        var instance = player.getAttribute(attribute);
        if (instance == null) {
            return;
        }
        UUID uuid = modifierId(player.getUniqueId(), key);
        for (AttributeModifier modifier : new java.util.ArrayList<>(instance.getModifiers())) {
            if (modifier.getUniqueId().equals(uuid)) {
                instance.removeModifier(modifier);
            }
        }
    }

    private UUID modifierId(UUID player, String key) {
        return UUID.nameUUIDFromBytes(("worldboss:" + player + ":" + key).getBytes(StandardCharsets.UTF_8));
    }

    public double outgoingMultiplier(Player attacker, LivingEntity target, double distance) {
        Set<CharacterChoice> choices = applied.get(attacker.getUniqueId());
        if (choices == null || choices.isEmpty()) {
            return 1.0D;
        }
        double multiplier = 1.0D;
        for (CharacterChoice choice : choices) {
            var passive = plugin.config().character(choice).passive();
            switch (passive.type()) {
                case "damage" -> multiplier += passive.value();
                case "distance-damage" -> multiplier += Math.min(passive.cap(),
                        Math.floor(distance / 10.0D) * passive.per10Blocks());
                default -> {
                }
            }
        }
        multiplier *= vulnerabilityMultiplier(target);
        return Math.max(0.1D, multiplier);
    }

    public void onHit(Player attacker, LivingEntity target) {
        Set<CharacterChoice> choices = applied.get(attacker.getUniqueId());
        if (choices == null) {
            return;
        }
        var passive = choices.stream()
                .map(choice -> plugin.config().character(choice).passive())
                .filter(p -> "vulnerability".equals(p.type()))
                .findFirst()
                .orElse(null);
        if (passive == null) {
            return;
        }
        long now = System.currentTimeMillis();
        Vulnerability current = vulnerabilities.get(target.getUniqueId());
        int stacks = current == null || current.until() < now ? 0 : current.stacks();
        stacks = Math.min(passive.maxStacks(), stacks + 1);
        double value = Math.max(passive.value(), current == null ? 0.0D : current.value());
        vulnerabilities.put(target.getUniqueId(),
                new Vulnerability(stacks, now + passive.seconds() * 1000L, value));
    }

    private double vulnerabilityMultiplier(LivingEntity target) {
        Vulnerability vulnerability = vulnerabilities.get(target.getUniqueId());
        if (vulnerability == null) {
            return 1.0D;
        }
        if (vulnerability.until() < System.currentTimeMillis()) {
            vulnerabilities.remove(target.getUniqueId());
            return 1.0D;
        }
        return 1.0D + vulnerability.value() * vulnerability.stacks();
    }

    public double incomingMultiplier(Player victim) {
        Set<CharacterChoice> choices = applied.get(victim.getUniqueId());
        if (choices == null) {
            return 1.0D;
        }
        double reduction = 0.0D;
        for (CharacterChoice choice : choices) {
            var passive = plugin.config().character(choice).passive();
            if ("damage-reduction".equals(passive.type())) {
                reduction += passive.value();
            }
        }
        return Math.max(0.0D, 1.0D - Math.min(0.8D, reduction));
    }

    public void onKill(Player killer) {
        Set<CharacterChoice> choices = applied.get(killer.getUniqueId());
        if (choices == null) {
            return;
        }
        var passive = choices.stream()
                .map(choice -> plugin.config().character(choice).passive())
                .filter(p -> "kill-heal".equals(p.type()))
                .findFirst()
                .orElse(null);
        if (passive == null) {
            return;
        }
        var maxHealth = killer.getAttribute(Attribute.GENERIC_MAX_HEALTH);
        double max = maxHealth == null ? 20.0D : maxHealth.getValue();
        killer.setHealth(Math.min(max, killer.getHealth() + max * passive.value()));
        killer.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 40, 0,
                false, false, false));
    }

    public void clearVulnerability(UUID target) {
        vulnerabilities.remove(target);
    }

    public void clearAll() {
        vulnerabilities.clear();
        applied.clear();
    }

    public Map<CharacterChoice, Double> describe(Player player) {
        Map<CharacterChoice, Double> result = new EnumMap<>(CharacterChoice.class);
        Set<CharacterChoice> choices = applied.get(player.getUniqueId());
        if (choices != null) {
            for (CharacterChoice choice : choices) {
                result.put(choice, plugin.config().character(choice).passive().value());
            }
        }
        return result;
    }
}
