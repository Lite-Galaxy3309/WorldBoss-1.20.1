package com.minecraftwork.worldboss.util;

/**
 * 纯数学公式（不依赖 Bukkit），便于离线探针直接验证。
 */
public final class Formulas {

    private Formulas() {
    }

    /** clamp(1 + perChar × (totalChars - minChars), 1.0, cap)。 */
    public static double multiplier(int totalChars, int minChars, double perChar, double cap) {
        double value = 1.0D + perChar * Math.max(0, totalChars - minChars);
        return Math.max(1.0D, Math.min(cap, value));
    }

    public static double hp(double baseHp, int totalChars, int minChars, double perChar) {
        return baseHp * multiplier(totalChars, minChars, perChar, 3.0D);
    }

    public static double damage(double baseDamage, int totalChars, int minChars, double perChar) {
        return baseDamage * multiplier(totalChars, minChars, perChar, 2.0D);
    }

    /** 小怪数量 = base + floor((totalChars - minChars) / 4)，上限 8。 */
    public static int minions(int base, int totalChars, int minChars) {
        return Math.min(8, base + Math.max(0, totalChars - minChars) / 4);
    }

    /** 经验值 = base × 强度系数，四舍五入；base 为 0 时不发放。 */
    public static int xp(int baseLevels, double rewardMult) {
        if (baseLevels <= 0 || rewardMult <= 0.0D) {
            return 0;
        }
        return Math.max(1, (int) Math.round(baseLevels * rewardMult));
    }

    /**
     * 周榜单场得分。
     *
     * <pre>
     *   score = 个人伤害占比 × shareWeight × 强度系数
     *         + 速通奖励（duration &lt;= target 时） × timeBonus × 强度系数
     * </pre>
     *
     * @param share      个人伤害占比（0..1）
     * @param tierMult   强度系数（1.0 / 1.5 / 2.0）
     * @param duration   团队用时（秒）
     * @param target     目标秒数
     * @param shareWeight 占比权重
     * @param timeBonus  速通权重
     */
    public static double weeklyScore(double share, double tierMult, int duration, int target,
                                     double shareWeight, double timeBonus) {
        double score = Math.max(0.0D, Math.min(1.0D, share)) * shareWeight * tierMult;
        if (target > 0 && duration > 0 && duration <= target) {
            score += (target - duration) / (double) target * timeBonus * tierMult;
        }
        return score;
    }

    /** 有效血量 → 内部原版血量（1.20.1 生物最大血量上限 1024）。 */
    public static double internalHealth(double effectiveMax, double internalCap) {
        return Math.max(1.0D, Math.min(internalCap, effectiveMax));
    }

    /** 原始伤害 → 内部实际扣血比例。 */
    public static double damageScale(double effectiveMax, double internalHealth) {
        if (effectiveMax <= 0.0D || internalHealth <= 0.0D) {
            return 1.0D;
        }
        return internalHealth / effectiveMax;
    }
}
