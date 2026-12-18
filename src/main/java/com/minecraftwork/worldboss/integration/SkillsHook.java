package com.minecraftwork.worldboss.integration;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/**
 * BlueArchiveSkills 桥接层（纯反射，不产生编译期依赖）。
 *
 * <p>目标：入场时把玩家的 EX 冷却清空，避免刚进事件就要等 60 秒。
 * 优先调用 {@code SkillManager#resetCooldowns(Player)}；若服务器上的旧版
 * 插件没有这个方法，则直接清空其私有冷却表的玩家条目作为兜底。</p>
 */
public final class SkillsHook {

    private final Plugin skillsPlugin;

    public SkillsHook() {
        this.skillsPlugin = Bukkit.getPluginManager().getPlugin("BlueArchiveSkills");
    }

    public boolean available() {
        return skillsPlugin != null && skillsPlugin.isEnabled();
    }

    public void resetCooldowns(Player player) {
        if (!available() || player == null) {
            return;
        }
        try {
            Object manager = skillsPlugin.getClass().getMethod("skills").invoke(skillsPlugin);
            if (manager == null) {
                return;
            }
            try {
                Method reset = manager.getClass().getMethod("resetCooldowns", Player.class);
                reset.invoke(manager, player);
                return;
            } catch (NoSuchMethodException ignored) {
                // 旧版插件：直接清冷却表
            }
            Field field = manager.getClass().getDeclaredField("cooldowns");
            field.setAccessible(true);
            Object value = field.get(manager);
            if (value instanceof Map<?, ?> map) {
                map.remove(player.getUniqueId());
            }
        } catch (Throwable throwable) {
            Bukkit.getLogger().fine("WorldBoss: BlueArchiveSkills cooldown reset failed: " + throwable);
        }
    }

    public void cancelCast(Player player) {
        if (!available() || player == null) {
            return;
        }
        try {
            Object manager = skillsPlugin.getClass().getMethod("skills").invoke(skillsPlugin);
            if (manager == null) {
                return;
            }
            manager.getClass().getMethod("cancel", Player.class).invoke(manager, player);
        } catch (Throwable ignored) {
        }
    }
}
