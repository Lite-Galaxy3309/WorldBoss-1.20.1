package com.minecraftwork.worldboss.player;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.util.ItemBuilder;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Event loadout: character guns, ammo, unified armor, food and buff effects. */
public final class LoadoutService {

    private record SavedEffect(PotionEffect effect, long capturedAt) {
    }

    private static final class SavedEffects {
        final Map<PotionEffectType, SavedEffect> previous = new HashMap<>();
        final Set<PotionEffectType> applied = new HashSet<>();
    }

    private final WorldBossPlugin plugin;
    private final NamespacedKey eventItemKey;
    private final Map<UUID, SavedEffects> savedEffects = new HashMap<>();

    public LoadoutService(WorldBossPlugin plugin) {
        this.plugin = plugin;
        this.eventItemKey = new NamespacedKey(plugin, "event_item");
    }

    public void apply(Player player, Set<CharacterChoice> characters) {
        clear(player);
        int gunSlot = 0;
        List<String> missing = new ArrayList<>();
        for (CharacterChoice choice : characters) {
            ItemStack gun = plugin.getGuns() == null ? null : plugin.getGuns().createGun(choice.gun());
            if (gun == null) {
                missing.add(choice.displayName());
                continue;
            }
            player.getInventory().setItem(gunSlot++, mark(gun));
        }
        for (CharacterChoice choice : characters) {
            int stacks = plugin.config().character(choice).ammoStacks();
            if (plugin.getGuns() != null) {
                plugin.getGuns().giveAmmo(player, choice.bullet(), stacks);
            }
        }

        equipArmor(player);

        int food = plugin.config().foodAmount();
        if (food > 0) {
            player.getInventory().addItem(new ItemStack(plugin.config().foodMaterial(), Math.min(64, food)));
        }
        int apples = plugin.config().goldenApples();
        if (apples > 0) {
            player.getInventory().addItem(new ItemStack(Material.GOLDEN_APPLE, Math.min(64, apples)));
        }
        applyDefaultEffects(player);
        player.updateInventory();

        if (!missing.isEmpty()) {
            plugin.msg(player, "&eGunSystem 未安装或缺少枪械配置，以下角色没有发枪：&f"
                    + String.join("、", missing));
        }
    }

    /**
     * 参与者默认获得抗性提升 + 生命恢复 + 伤害吸收 + 生命提升。
     *
     * <p>等级来自 {@code loadout.effects.*-level}，0 表示关闭。入场前已有的同类
     * 药水效果会被记录，离场时按剩余时间还原，避免覆盖玩家自己的药水。</p>
     */
    private void applyDefaultEffects(Player player) {
        Map<PotionEffectType, Integer> planned = new LinkedHashMap<>();
        putEffect(planned, PotionEffectType.DAMAGE_RESISTANCE, plugin.config().resistanceLevel());
        putEffect(planned, PotionEffectType.REGENERATION, plugin.config().regenerationLevel());
        putEffect(planned, PotionEffectType.ABSORPTION, plugin.config().absorptionLevel());
        putEffect(planned, PotionEffectType.HEALTH_BOOST, plugin.config().healthBoostLevel());
        if (planned.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();
        SavedEffects saved = new SavedEffects();
        for (PotionEffectType type : planned.keySet()) {
            PotionEffect old = player.getPotionEffect(type);
            if (old != null) {
                saved.previous.put(type, new SavedEffect(old, now));
            }
        }

        int duration = effectDurationTicks();
        for (Map.Entry<PotionEffectType, Integer> entry : planned.entrySet()) {
            player.addPotionEffect(new PotionEffect(entry.getKey(), duration,
                    entry.getValue() - 1, false, false, true));
            saved.applied.add(entry.getKey());
        }
        savedEffects.put(player.getUniqueId(), saved);
    }

    private void putEffect(Map<PotionEffectType, Integer> planned, PotionEffectType type, int level) {
        if (level > 0) {
            planned.put(type, level);
        }
    }

    /** 离场：移除事件效果，并还原入场前已有的同类效果。 */
    public void removeDefaultEffects(Player player) {
        if (player == null) {
            return;
        }
        SavedEffects saved = savedEffects.remove(player.getUniqueId());
        if (saved == null) {
            return;
        }
        for (PotionEffectType type : saved.applied) {
            player.removePotionEffect(type);
        }
        for (SavedEffect effect : saved.previous.values()) {
            restore(player, effect);
        }
    }

    /** 死亡 / 进入失败：直接丢弃事件效果，不还原旧效果。 */
    public void discardDefaultEffects(Player player) {
        if (player == null) {
            return;
        }
        SavedEffects saved = savedEffects.remove(player.getUniqueId());
        if (saved == null) {
            return;
        }
        for (PotionEffectType type : saved.applied) {
            player.removePotionEffect(type);
        }
    }

    private void restore(Player player, SavedEffect saved) {
        if (saved == null) {
            return;
        }
        int elapsedTicks = (int) ((System.currentTimeMillis() - saved.capturedAt()) / 50L);
        int remaining = saved.effect().getDuration() - Math.max(0, elapsedTicks);
        if (remaining <= 0) {
            return;
        }
        PotionEffect old = saved.effect();
        player.addPotionEffect(new PotionEffect(old.getType(), remaining, old.getAmplifier(),
                old.isAmbient(), old.hasParticles()));
    }

    private int effectDurationTicks() {
        int minutes = plugin.config().prepMinutes() + plugin.config().fightTimeoutMinutes() + 5;
        return Math.max(20 * 60, minutes * 60 * 20);
    }

    private void equipArmor(Player player) {
        String base = plugin.config().armorName();
        ItemStack helmet = armor(base + "_HELMET");
        ItemStack chest = armor(base + "_CHESTPLATE");
        ItemStack legs = armor(base + "_LEGGINGS");
        ItemStack boots = armor(base + "_BOOTS");
        if (helmet != null) {
            player.getInventory().setHelmet(helmet);
        }
        if (chest != null) {
            player.getInventory().setChestplate(chest);
        }
        if (legs != null) {
            player.getInventory().setLeggings(legs);
        }
        if (boots != null) {
            player.getInventory().setBoots(boots);
        }
    }

    private ItemStack armor(String materialName) {
        Material material = Material.matchMaterial(materialName.toUpperCase(Locale.ROOT));
        if (material == null) {
            return null;
        }
        ItemBuilder builder = ItemBuilder.of(material)
                .unbreakable(plugin.config().armorUnbreakable())
                .enchant(Enchantment.PROTECTION_ENVIRONMENTAL, plugin.config().protectionLevel());
        if (materialName.toUpperCase(Locale.ROOT).endsWith("_BOOTS")) {
            builder.enchant(Enchantment.PROTECTION_FALL, plugin.config().featherFallingLevel());
        }
        return builder.build();
    }

    public void clear(Player player) {
        player.closeInventory();
        player.getInventory().clear();
        player.getInventory().setArmorContents(new ItemStack[4]);
        player.getInventory().setItemInOffHand(null);
        player.setItemOnCursor(null);
        player.updateInventory();
    }

    public ItemStack mark(ItemStack item) {
        if (item == null || !plugin.config().tagEventItems()) {
            return item;
        }
        ItemStack copy = item.clone();
        var meta = copy.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(eventItemKey, PersistentDataType.STRING, "1");
            copy.setItemMeta(meta);
        }
        return copy;
    }

    public boolean isEventItem(ItemStack item) {
        if (item == null || item.getType().isAir() || item.getItemMeta() == null) {
            return false;
        }
        return item.getItemMeta().getPersistentDataContainer().has(eventItemKey, PersistentDataType.STRING);
    }
}
