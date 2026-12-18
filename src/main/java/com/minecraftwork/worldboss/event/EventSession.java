package com.minecraftwork.worldboss.event;

import com.minecraftwork.worldboss.boss.BossType;
import com.minecraftwork.worldboss.config.BossTier;
import com.minecraftwork.worldboss.player.Participant;
import org.bukkit.Location;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 一场世界 Boss 事件的运行期数据（不直接落盘，结算时写 results）。 */
public final class EventSession {

    private final String id;
    private final BossType type;
    private final BossTier tier;
    private final Location center;
    private final long announcedAt;
    private final int targetSeconds;
    private final int minChars;
    private final int maxChars;

    private EventState state = EventState.ANNOUNCED;
    private long fightStartAt;
    private long endedAt;
    private UUID bossUuid;
    private double effectiveMaxHp;
    private double internalMaxHp;
    private double bossDamage;
    private int minionTarget;
    private double damageScale = 1.0D;

    private final Map<UUID, Participant> participants = new LinkedHashMap<>();
    private final Map<UUID, Integer> entryCounts = new HashMap<>();
    private final Set<String> phases = new HashSet<>();

    private double totalDamage;
    private int totalCharsAtStart;
    private boolean success;
    private String failureReason = "";

    public EventSession(String id, BossType type, BossTier tier, Location center,
                        long announcedAt, int targetSeconds, int minChars, int maxChars) {
        this.id = id;
        this.type = type;
        this.tier = tier;
        this.center = center.clone();
        this.announcedAt = announcedAt;
        this.targetSeconds = targetSeconds;
        this.minChars = minChars;
        this.maxChars = maxChars;
    }

    // ------------------------------------------------------------------
    // 基本字段
    // ------------------------------------------------------------------

    public String id() {
        return id;
    }

    public BossType type() {
        return type;
    }

    public BossTier tier() {
        return tier;
    }

    public Location center() {
        return center.clone();
    }

    public long announcedAt() {
        return announcedAt;
    }

    public int targetSeconds() {
        return targetSeconds;
    }

    public int minChars() {
        return minChars;
    }

    public int maxChars() {
        return maxChars;
    }

    public EventState state() {
        return state;
    }

    public void state(EventState state) {
        this.state = state;
    }

    public long fightStartAt() {
        return fightStartAt;
    }

    public void fightStartAt(long fightStartAt) {
        this.fightStartAt = fightStartAt;
    }

    public long endedAt() {
        return endedAt;
    }

    public void endedAt(long endedAt) {
        this.endedAt = endedAt;
    }

    public UUID bossUuid() {
        return bossUuid;
    }

    public void bossUuid(UUID bossUuid) {
        this.bossUuid = bossUuid;
    }

    public double effectiveMaxHp() {
        return effectiveMaxHp;
    }

    public void effectiveMaxHp(double effectiveMaxHp) {
        this.effectiveMaxHp = effectiveMaxHp;
    }

    public double internalMaxHp() {
        return internalMaxHp;
    }

    public void internalMaxHp(double internalMaxHp) {
        this.internalMaxHp = internalMaxHp;
    }

    public double bossDamage() {
        return bossDamage;
    }

    public void bossDamage(double bossDamage) {
        this.bossDamage = bossDamage;
    }

    public int minionTarget() {
        return minionTarget;
    }

    public void minionTarget(int minionTarget) {
        this.minionTarget = minionTarget;
    }

    public double damageScale() {
        return damageScale;
    }

    public void damageScale(double damageScale) {
        this.damageScale = damageScale;
    }

    public boolean success() {
        return success;
    }

    public void success(boolean success) {
        this.success = success;
    }

    public String failureReason() {
        return failureReason;
    }

    public void failureReason(String failureReason) {
        this.failureReason = failureReason == null ? "" : failureReason;
    }

    public Set<String> phases() {
        return phases;
    }

    public int totalCharsAtStart() {
        return totalCharsAtStart;
    }

    public void totalCharsAtStart(int totalCharsAtStart) {
        this.totalCharsAtStart = totalCharsAtStart;
    }

    /** 战斗用时（秒）；未开战返回 0。 */
    public int durationSeconds() {
        if (fightStartAt <= 0L) {
            return 0;
        }
        long end = endedAt > 0L ? endedAt : System.currentTimeMillis();
        return (int) Math.max(0L, (end - fightStartAt) / 1000L);
    }

    // ------------------------------------------------------------------
    // 参与者
    // ------------------------------------------------------------------

    public Collection<Participant> participants() {
        return new ArrayList<>(participants.values());
    }

    public List<Participant> participantList() {
        return new ArrayList<>(participants.values());
    }

    public int participantCount() {
        return participants.size();
    }

    public boolean isParticipant(UUID uuid) {
        return participants.containsKey(uuid);
    }

    public Participant participant(UUID uuid) {
        return participants.get(uuid);
    }

    public void addParticipant(Participant participant) {
        participants.put(participant.uuid(), participant);
    }

    public Participant removeParticipant(UUID uuid) {
        return participants.remove(uuid);
    }

    public boolean isFull() {
        return participants.size() >= 5;
    }

    public int totalChars() {
        int total = 0;
        for (Participant participant : participants.values()) {
            total += participant.characters().size();
        }
        return total;
    }

    // ------------------------------------------------------------------
    // 再进次数
    // ------------------------------------------------------------------

    public int entries(UUID uuid) {
        return entryCounts.getOrDefault(uuid, 0);
    }

    public int incrementEntries(UUID uuid) {
        int next = entries(uuid) + 1;
        entryCounts.put(uuid, next);
        return next;
    }

    // ------------------------------------------------------------------
    // 伤害
    // ------------------------------------------------------------------

    public double totalDamage() {
        return totalDamage;
    }

    public void addDamage(Participant participant, double amount) {
        if (participant == null || amount <= 0) {
            return;
        }
        participant.addDamage(amount);
        totalDamage += amount;
    }

    /** 按伤害从高到低排序的参与者。 */
    public List<Participant> ranking() {
        List<Participant> list = new ArrayList<>(participants.values());
        list.sort((a, b) -> Double.compare(b.damage(), a.damage()));
        return list;
    }

    /** 名称列表（用于广播）。 */
    public List<String> names() {
        List<String> names = new ArrayList<>();
        for (Participant participant : participants.values()) {
            names.add(participant.name());
        }
        return names;
    }
}
