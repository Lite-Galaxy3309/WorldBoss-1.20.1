package com.minecraftwork.worldboss.boss;

import org.bukkit.entity.EntityType;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 第一版世界 Boss 的三种基底。
 *
 * <p>全部使用原版生物，靠编号 / 技能 / 数值扩展，不做资源包模型：</p>
 * <ul>
 *   <li>{@link #WITHER} 凋零：飞行 Boss，但飞行高度被限制在离地五格</li>
 *   <li>{@link #RAVAGER} 劫掠兽：地面冲锋型</li>
 *   <li>{@link #WARDEN} 循声守卫：音波远程型</li>
 * </ul>
 */
public enum BossType {

    WITHER("wither", "凋零", "&5凋零 · 虚空之翼", EntityType.WITHER,
            List.of("凋零", "wither_boss", "witherboss", "witherboss")),

    RAVAGER("ravager", "劫掠兽", "&c劫掠兽 · 破城者", EntityType.RAVAGER,
            List.of("劫掠兽", "ravager_boss", "raider")),

    WARDEN("warden", "循声守卫", "&3循声守卫 · 深渊回响", EntityType.WARDEN,
            List.of("循声守卫", "warden_boss", "sculk", "sonic"));

    private final String id;
    private final String shortName;
    private final String defaultName;
    private final EntityType entityType;
    private final List<String> aliases;

    BossType(String id, String shortName, String defaultName, EntityType entityType, List<String> aliases) {
        this.id = id;
        this.shortName = shortName;
        this.defaultName = defaultName;
        this.entityType = entityType;
        this.aliases = aliases;
    }

    public String id() {
        return id;
    }

    public String shortName() {
        return shortName;
    }

    public String defaultName() {
        return defaultName;
    }

    public EntityType entityType() {
        return entityType;
    }

    public List<String> aliases() {
        return aliases;
    }

    /** 大小写 / 中英文别名均可。 */
    public static BossType parse(String input) {
        if (input == null || input.isBlank()) {
            return null;
        }
        String normalized = input.trim().toLowerCase(Locale.ROOT);
        for (BossType type : values()) {
            if (type.id.equals(normalized)
                    || type.name().toLowerCase(Locale.ROOT).equals(normalized)
                    || type.shortName.equals(input.trim())
                    || type.aliases.stream().anyMatch(alias -> alias.equalsIgnoreCase(input.trim()))) {
                return type;
            }
        }
        return null;
    }

    public static List<String> ids() {
        return Arrays.stream(values()).map(BossType::id).toList();
    }
}
