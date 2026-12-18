package com.minecraftwork.worldboss.reward;

import com.minecraftwork.worldboss.util.Text;
import com.minecraftwork.worldboss.util.TimeFormat;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 一条待领 / 已领奖励。 */
public final class RewardEntry {

    private String id;
    private String type;
    private long time;
    private String boss;
    private int tier;
    private int players;
    private int duration;
    private int rank;
    private double damage;
    private int medals;
    private int xpLevels;
    private boolean claimed;

    public RewardEntry() {
    }

    public RewardEntry(String id, String type, long time, String boss, int tier,
                       int players, int duration, int rank, double damage,
                       int medals, int xpLevels) {
        this.id = id;
        this.type = type;
        this.time = time;
        this.boss = boss;
        this.tier = tier;
        this.players = players;
        this.duration = duration;
        this.rank = rank;
        this.damage = damage;
        this.medals = medals;
        this.xpLevels = xpLevels;
    }

    // ------------------------------------------------------------------
    // 序列化
    // ------------------------------------------------------------------

    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("type", type);
        map.put("time", time);
        map.put("boss", boss);
        map.put("tier", tier);
        map.put("players", players);
        map.put("duration", duration);
        map.put("rank", rank);
        map.put("damage", damage);
        map.put("medals", medals);
        map.put("xp-levels", xpLevels);
        map.put("claimed", claimed);
        return map;
    }

    public static RewardEntry fromMap(Map<?, ?> map) {
        RewardEntry entry = new RewardEntry();
        entry.id = String.valueOf(value(map, "id", ""));
        entry.type = String.valueOf(value(map, "type", "participation"));
        entry.time = asLong(map.get("time"));
        entry.boss = String.valueOf(value(map, "boss", ""));
        entry.tier = (int) asLong(map.get("tier"));
        entry.players = (int) asLong(map.get("players"));
        entry.duration = (int) asLong(map.get("duration"));
        entry.rank = (int) asLong(map.get("rank"));
        entry.damage = asDouble(map.get("damage"));
        entry.medals = (int) asLong(map.get("medals"));
        entry.xpLevels = (int) asLong(map.get("xp-levels"));
        entry.claimed = Boolean.parseBoolean(String.valueOf(value(map, "claimed", false)));
        return entry;
    }

    private static Object value(Map<?, ?> map, String key, Object fallback) {
        Object value = map.get(key);
        return value == null ? fallback : value;
    }

    private static long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private static double asDouble(Object value) {
        return value instanceof Number number ? number.doubleValue() : 0.0D;
    }

    // ------------------------------------------------------------------
    // 展示
    // ------------------------------------------------------------------

    public String title(ZoneId zone) {
        String typeName = switch (type) {
            case "personal" -> "个人";
            case "team" -> "团队";
            case "weekly" -> "周榜";
            default -> "参与";
        };
        String tierPart = tier > 0 ? " · 强度 " + roman(tier) : "";
        return TimeFormat.shortDateTime(time, zone) + tierPart + " · "
                + (boss == null || boss.isBlank() ? typeName : boss);
    }

    public List<String> loreLines(ZoneId zone) {
        List<String> lines = new ArrayList<>();
        lines.add("&7类型：&f" + switch (type) {
            case "personal" -> "个人伤害";
            case "team" -> "团队速通";
            case "weekly" -> "周榜奖励";
            default -> "参与奖励";
        });
        lines.add("&7参与人数：&f" + players + " &7· 团队用时：&f" + Text.duration(duration));
        if (damage > 0) {
            lines.add("&7你的伤害：&f" + Text.number(damage)
                    + (rank > 0 ? " &7· 排名 &f" + rank : ""));
        }
        lines.add("&7奖励：&6勋章 ×" + medals + " &7· &a经验 " + xpLevels + " 级");
        lines.add(claimed ? "&8已领取" : "&a点击领取");
        return lines;
    }

    private String roman(int tier) {
        return switch (tier) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            default -> String.valueOf(tier);
        };
    }

    /** 用于成就 / 审计的一行文本。 */
    public String auditLine() {
        return id + " type=" + type + " medals=" + medals + " xp=" + xpLevels
                + " claimed=" + claimed;
    }

    // ------------------------------------------------------------------
    // Getter / Setter
    // ------------------------------------------------------------------

    public String id() {
        return id;
    }

    public String type() {
        return type;
    }

    public long time() {
        return time;
    }

    public String boss() {
        return boss;
    }

    public int tier() {
        return tier;
    }

    public int players() {
        return players;
    }

    public int duration() {
        return duration;
    }

    public int rank() {
        return rank;
    }

    public double damage() {
        return damage;
    }

    public int medals() {
        return medals;
    }

    public int xpLevels() {
        return xpLevels;
    }

    public boolean claimed() {
        return claimed;
    }

    public void claimed(boolean claimed) {
        this.claimed = claimed;
    }

    public RewardEntry copy() {
        RewardEntry copy = new RewardEntry(id, type, time, boss, tier, players, duration, rank,
                damage, medals, xpLevels);
        copy.claimed = claimed;
        return copy;
    }
}
