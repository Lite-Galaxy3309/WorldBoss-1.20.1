package com.minecraftwork.worldboss.event;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.boss.BossController;
import com.minecraftwork.worldboss.boss.BossType;
import com.minecraftwork.worldboss.config.BossTier;
import com.minecraftwork.worldboss.config.Config;
import com.minecraftwork.worldboss.player.Participant;
import com.minecraftwork.worldboss.util.Text;
import com.minecraftwork.worldboss.util.TimeFormat;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Event state machine: IDLE -> ANNOUNCED -> FIGHT -> SETTLE / CANCEL -> RESTORE.
 */
public final class EventManager {

    private final WorldBossPlugin plugin;
    private final File stateFile;
    private final Random random = new Random();

    private EventSession session;
    private EventState state = EventState.IDLE;

    private int bossTaskId = -1;
    private int logicTaskId = -1;
    private int markerTaskId = -1;

    private long prepDeadline;
    private long fightDeadline;
    private long lateJoinDeadline;
    private long settleUntil;
    private long emptySince;
    private long nextRollAttempt;
    private String lastRollDate = "";
    private String lastWeekly = "";

    public EventManager(WorldBossPlugin plugin) {
        this.plugin = plugin;
        this.stateFile = new File(plugin.getDataFolder(), "state.yml");
    }

    public void start() {
        loadState();
        stopTasks();
        bossTaskId = Bukkit.getScheduler().runTaskTimer(plugin,
                () -> plugin.getBossManager().tick(), 10L, 10L).getTaskId();
        logicTaskId = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L).getTaskId();
        markerTaskId = Bukkit.getScheduler().runTaskTimer(plugin, this::tickMarker, 10L, 10L).getTaskId();
    }

    public void stop() {
        stopTasks();
        restoreAll();
        plugin.getParticipants().clearSelections();
        this.session = null;
        this.state = EventState.IDLE;
        saveState();
    }

    private void stopTasks() {
        if (bossTaskId != -1) {
            Bukkit.getScheduler().cancelTask(bossTaskId);
            bossTaskId = -1;
        }
        if (logicTaskId != -1) {
            Bukkit.getScheduler().cancelTask(logicTaskId);
            logicTaskId = -1;
        }
        if (markerTaskId != -1) {
            Bukkit.getScheduler().cancelTask(markerTaskId);
            markerTaskId = -1;
        }
    }

    public EventState state() {
        return state;
    }

    public EventSession session() {
        return session;
    }

    public boolean isActive() {
        return state == EventState.ANNOUNCED || state == EventState.FIGHT;
    }

    public boolean isFighting() {
        return state == EventState.FIGHT;
    }

    public boolean joinWindowOpen() {
        return session != null && state == EventState.FIGHT
                && System.currentTimeMillis() <= lateJoinDeadline;
    }

    // ------------------------------------------------------------------
    // Periodic logic
    // ------------------------------------------------------------------

    private void tick() {
        long now = System.currentTimeMillis();
        switch (state) {
            case ANNOUNCED -> {
                if (now >= prepDeadline) {
                    if (session != null && session.participantCount() == 0) {
                        cancel("准备期结束，无人参战", true);
                    } else if (session != null) {
                        beginFight();
                    }
                }
            }
            case FIGHT -> {
                if (session == null) {
                    reset();
                    return;
                }
                if (plugin.getBossManager().controller(session.bossUuid()) == null) {
                    fail("Boss 已消失");
                    return;
                }
                if (session.participantCount() == 0) {
                    boolean selecting = plugin.getParticipants().selectionCount() > 0;
                    if (!selecting) {
                        // Deaths get a short grace window for the one allowed re-entry.
                        if (emptySince == 0L) {
                            emptySince = now;
                            plugin.broadcast("&e当前没有参与者，&f" + plugin.config().emptyGraceSeconds()
                                    + "&e 秒内可重新进入；否则讨伐取消。");
                        } else if (now - emptySince >= plugin.config().emptyGraceSeconds() * 1000L) {
                            fail("全员已离场");
                            return;
                        }
                    } else {
                        emptySince = 0L;
                    }
                } else {
                    emptySince = 0L;
                }
                if (now >= fightDeadline) {
                    fail("战斗超时");
                }
            }
            case SETTLE -> {
                if (now >= settleUntil) {
                    finishSettle();
                }
            }
            default -> {
            }
        }
        if (state == EventState.IDLE) {
            maybeDailyRoll(now);
        }
    }

    private void maybeDailyRoll(long now) {
        if (!plugin.config().eventEnabled() || session != null) {
            return;
        }
        var zone = plugin.config().zone();
        var localNow = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone);
        var parts = plugin.config().dailyTime().split(":");
        int hour;
        int minute;
        try {
            hour = Integer.parseInt(parts[0]);
            minute = Integer.parseInt(parts[1]);
        } catch (RuntimeException exception) {
            hour = 20;
            minute = 30;
        }
        var daily = localNow.toLocalDate().atTime(hour, minute);
        if (localNow.isBefore(daily) || localNow.isAfter(daily.plusHours(2))) {
            return;
        }
        String today = localNow.toLocalDate().toString();
        if (today.equals(lastRollDate) || now < nextRollAttempt) {
            return;
        }
        if (Bukkit.getOnlinePlayers().size() < plugin.config().minOnline()) {
            nextRollAttempt = now + 5 * 60_000L;
            return;
        }
        lastRollDate = today;
        saveState();
        if (random.nextDouble() > plugin.config().chance()) {
            plugin.getLogger().info("Daily world boss roll failed (chance), skipping today.");
            return;
        }
        BossType type = BossType.values()[random.nextInt(BossType.values().length)];
        if (!spawn(type, randomTier(), null)) {
            plugin.getLogger().warning("Daily world boss spawn failed.");
        }
    }

    private BossTier randomTier() {
        int online = Bukkit.getOnlinePlayers().size();
        if (online >= 6 && random.nextDouble() < 0.5D) {
            return BossTier.III;
        }
        if (online >= 3 && random.nextDouble() < 0.5D) {
            return BossTier.II;
        }
        return random.nextDouble() < 0.3D ? BossTier.II : BossTier.I;
    }

    /** Admin /wb roll: bypass day/time/chance. */
    public void forceRoll(CommandSender sender) {
        if (state != EventState.IDLE || session != null) {
            plugin.msg(sender, "&c已有事件进行中，先 &f/wb stop&c。");
            return;
        }
        BossType type = BossType.values()[random.nextInt(BossType.values().length)];
        BossTier tier = randomTier();
        plugin.msg(sender, "&7强制判定：&f" + type.id() + " &7· 强度 &f" + tier.id());
        spawn(type, tier, sender);
    }

    // ------------------------------------------------------------------
    // Spawn / fight / settle
    // ------------------------------------------------------------------

    public boolean spawn(BossType type, BossTier tier, CommandSender sender) {
        if (state != EventState.IDLE || session != null) {
            if (sender != null) {
                plugin.msg(sender, "&c已有事件进行中，先 &f/wb stop&c。");
            }
            return false;
        }
        World world = Bukkit.getWorld(plugin.config().worldName());
        if (world == null) {
            if (sender != null) {
                plugin.msg(sender, "&c世界不存在：" + plugin.config().worldName());
            }
            return false;
        }
        Location center = new SpawnFinder(plugin).find(world);
        if (center == null) {
            if (sender != null) {
                plugin.msg(sender, "&c找不到合适的刷新点，请稍后再试。");
            }
            return false;
        }

        long now = System.currentTimeMillis();
        Config.TierSettings tierSettings = plugin.config().tier(tier);
        String id = TimeFormat.eventId(now, plugin.config().zone());
        this.session = new EventSession(id, type, tier, center, now,
                tierSettings.targetSeconds(), tierSettings.charsMin(), tierSettings.charsMax());
        this.state = EventState.ANNOUNCED;
        this.prepDeadline = now + plugin.config().prepMinutes() * 60_000L;

        try {
            plugin.getBossManager().spawn(session);
        } catch (RuntimeException exception) {
            plugin.getLogger().severe("Boss spawn failed: " + exception);
            reset();
            if (sender != null) {
                plugin.msg(sender, "&cBoss 生成失败，详见控制台。");
            }
            return false;
        }

        announce(session);
        if (sender != null) {
            plugin.msg(sender, "&a已开启：" + type.shortName() + " · 强度 " + tier.id()
                    + " · 坐标 " + center.getBlockX() + ", " + center.getBlockY() + ", "
                    + center.getBlockZ());
        }
        return true;
    }

    private void announce(EventSession session) {
        plugin.broadcast("&6" + Text.plain(plugin.config().boss(session.type()).name())
                + " &7· 强度 &f" + session.tier().id()
                + " &7· 坐标 &f(" + session.center().getBlockX() + ", "
                + session.center().getBlockY() + ", " + session.center().getBlockZ() + ")"
                + " &7· 名额 &f0/5"
                + " &7· &e" + plugin.config().prepMinutes() + " 分钟后开战");
        plugin.broadcast("&7前往坐标进入 48 格范围即可选择角色（" + session.minChars()
                + (session.maxChars() > session.minChars() ? "–" + session.maxChars() : "")
                + " 名）。");
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.playSound(player.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1.0F, 1.2F);
        }
    }

    public void beginFight() {
        if (session == null || state != EventState.ANNOUNCED) {
            return;
        }
        this.state = EventState.FIGHT;
        session.state(EventState.FIGHT);
        long now = System.currentTimeMillis();
        session.fightStartAt(now);
        session.totalCharsAtStart(Math.max(1, session.totalChars()));
        this.fightDeadline = now + plugin.config().fightTimeoutMinutes() * 60_000L;
        this.lateJoinDeadline = now + plugin.config().lateJoinMinutes() * 60_000L;
        this.emptySince = 0L;
        try {
            if (!plugin.getBossManager().activate(session)) {
                plugin.getLogger().severe("Boss activation failed: controller missing for " + session.id());
                fail("Boss 激活失败");
                return;
            }
        } catch (Throwable throwable) {
            plugin.getLogger().severe("Boss activation failed: " + throwable);
            fail("Boss 激活失败");
            return;
        }
        plugin.broadcast("&c&l讨伐开始！&7" + Text.plain(plugin.config().boss(session.type()).name())
                + " 已激活，队伍 " + session.participantCount() + "/5。");
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.8F, 1.0F);
        }
    }

    public void onBossDeath(BossController controller) {
        if (session == null || state != EventState.FIGHT) {
            return;
        }
        long now = System.currentTimeMillis();
        session.endedAt(now);
        session.success(true);
        int duration = session.durationSeconds();

        List<Participant> ranking = session.ranking();
        try {
            plugin.getRewards().createForSession(session, ranking);
        } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not create rewards for " + session.id() + ": " + exception);
        }
        writeResultSafely(session);

        this.state = EventState.SETTLE;
        session.state(EventState.SETTLE);
        this.settleUntil = now + Math.max(20, plugin.config().settleBlindnessTicks()) * 50L;

        for (Participant participant : session.participants()) {
            Player player = Bukkit.getPlayer(participant.uuid());
            if (player == null) {
                continue;
            }
            if (plugin.config().settleBlindnessTicks() > 0) {
                player.addPotionEffect(new org.bukkit.potion.PotionEffect(
                        org.bukkit.potion.PotionEffectType.BLINDNESS,
                        plugin.config().settleBlindnessTicks(), 0, false, false, false));
            }
            player.playSound(player.getLocation(), Sound.ENTITY_WITHER_DEATH, 1.0F, 1.0F);
            player.showTitle(net.kyori.adventure.title.Title.title(
                    Text.c("&6&l讨伐成功"),
                    Text.c("&7用时 &f" + Text.duration(duration) + " &7· 总伤害 &f"
                            + Text.number(session.totalDamage()))));
        }

        plugin.broadcast("&6&l讨伐成功！&7用时 &f" + Text.duration(duration)
                + " &7· 团队总伤害 &f" + Text.number(session.totalDamage()));
        StringBuilder top = new StringBuilder();
        for (int i = 0; i < Math.min(3, ranking.size()); i++) {
            Participant participant = ranking.get(i);
            if (i > 0) {
                top.append(" &7· ");
            }
            top.append("&f").append(i + 1).append(". ").append(participant.name())
                    .append(" &7").append(Text.number(participant.damage()));
        }
        plugin.broadcast("&7伤害榜：" + top);
        plugin.broadcast("&7奖励已发送到邮箱，输入 &f/wb mail&7 查看。");
    }

    private void finishSettle() {
        restoreAll();
        plugin.broadcast("&7讨伐结束，参与者物品栏已还原。");
        reset();
    }

    public void fail(String reason) {
        if (session == null) {
            reset();
            return;
        }
        long now = System.currentTimeMillis();
        session.endedAt(now);
        session.success(false);
        session.failureReason(reason);
        this.state = EventState.CANCEL;
        session.state(EventState.CANCEL);
        writeResultSafely(session);
        plugin.broadcast("&c&l讨伐失败&7：" + reason + "，队伍已撤离。");
        plugin.getBossManager().despawn(session.bossUuid());
        restoreAll();
        reset();
    }

    public void cancel(String reason, boolean announce) {
        if (announce) {
            plugin.broadcast("&e讨伐取消&7：" + reason);
        }
        if (session != null) {
            session.endedAt(System.currentTimeMillis());
            session.success(false);
            session.failureReason(reason);
            plugin.getBossManager().despawn(session.bossUuid());
        }
        restoreAll();
        reset();
    }

    // ------------------------------------------------------------------
    // Restore
    // ------------------------------------------------------------------

    /** Restores online participants; offline escrow files stay for next login. */
    public void restoreAll() {
        if (session == null) {
            return;
        }
        for (Participant participant : session.participants()) {
            Player player = Bukkit.getPlayer(participant.uuid());
            if (player != null) {
                restorePlayer(player);
            } else {
                plugin.getLogger().info("Participant " + participant.name()
                        + " is offline; escrow kept for next login.");
            }
        }
        for (Participant participant : new ArrayList<>(session.participants())) {
            session.removeParticipant(participant.uuid());
        }
    }

    public void restorePlayer(Player player) {
        if (player == null) {
            return;
        }
        plugin.getPassives().remove(player);
        plugin.getLoadout().removeDefaultEffects(player);
        plugin.getSkills().cancelCast(player);
        plugin.getHalos().restore(player);
        plugin.resetGuns(player);
        if (!plugin.getEscrow().restore(player)) {
            plugin.getLogger().warning("No escrow file for " + player.getName()
                    + "; inventory left untouched to avoid data loss.");
        }
        player.removePotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS);
        player.setFireTicks(0);
        player.setFallDistance(0.0F);
        var maxHealth = player.getAttribute(org.bukkit.attribute.Attribute.GENERIC_MAX_HEALTH);
        if (maxHealth != null) {
            player.setHealth(Math.min(player.getHealth(), maxHealth.getValue()));
        }
    }

    private void reset() {
        this.session = null;
        this.state = EventState.IDLE;
        this.prepDeadline = 0L;
        this.fightDeadline = 0L;
        this.lateJoinDeadline = 0L;
        this.settleUntil = 0L;
        this.emptySince = 0L;
        this.nextRollAttempt = 0L;
        plugin.getParticipants().clearSelections();
    }

    // ------------------------------------------------------------------
    // Marker beam
    // ------------------------------------------------------------------

    private void tickMarker() {
        if (session == null || !plugin.config().marker()
                || (state != EventState.ANNOUNCED && state != EventState.FIGHT)) {
            return;
        }
        Location center = session.center();
        if (center.getWorld() == null) {
            return;
        }
        for (int i = 1; i <= 12; i++) {
            center.getWorld().spawnParticle(Particle.END_ROD,
                    center.clone().add(0, i * 1.2D, 0), 1, 0.05D, 0.0D, 0.05D, 0.0D);
        }
        center.getWorld().spawnParticle(Particle.FIREWORKS_SPARK,
                center.clone().add(0, 1.0D, 0), 6, 1.2D, 0.2D, 1.2D, 0.01D);
    }

    // ------------------------------------------------------------------
    // Persistence
    // ------------------------------------------------------------------

    private void loadState() {
        if (!stateFile.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(stateFile);
        this.lastRollDate = yaml.getString("last-roll-date", "");
        this.lastWeekly = yaml.getString("last-weekly", "");
        if (yaml.getBoolean("active-event", false)) {
            plugin.getLogger().warning("Previous world boss event was interrupted; escrow entries will be restored.");
        }
    }

    public void saveState() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("last-roll-date", lastRollDate);
        yaml.set("last-weekly", lastWeekly);
        yaml.set("active-event", session != null);
        File temp = new File(stateFile.getParentFile(), "state.yml.tmp");
        try {
            yaml.save(temp);
            try {
                Files.move(temp.toPath(), stateFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailure) {
                Files.move(temp.toPath(), stateFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not save state.yml: " + exception);
        }
    }

    public String lastWeekly() {
        return lastWeekly;
    }

    public void lastWeekly(String week) {
        this.lastWeekly = week;
        saveState();
    }

    // ------------------------------------------------------------------
    // Result file
    // ------------------------------------------------------------------

    private void writeResultSafely(EventSession session) {
        try {
            writeResult(session);
        } catch (Throwable throwable) {
            plugin.getLogger().warning("Could not write result for " + session.id() + ": " + throwable);
        }
    }

    private void writeResult(EventSession session) {
        File folder = new File(plugin.getDataFolder(), "results");
        if (!folder.exists() && !folder.mkdirs()) {
            plugin.getLogger().warning("Could not create results directory.");
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("event", session.id());
        yaml.set("boss", Text.plain(plugin.config().boss(session.type()).name()));
        yaml.set("type", session.type().id());
        yaml.set("tier", session.tier().id());
        yaml.set("start", TimeFormat.iso(session.fightStartAt(), plugin.config().zone()));
        yaml.set("end", TimeFormat.iso(session.endedAt(), plugin.config().zone()));
        yaml.set("duration", session.durationSeconds());
        yaml.set("success", session.success());
        yaml.set("failure-reason", session.failureReason());
        yaml.set("total-damage", session.totalDamage());
        yaml.set("players", session.participantCount());
        yaml.set("total-chars", session.totalCharsAtStart());

        List<Participant> ranking = new ArrayList<>(session.participants());
        ranking.sort(Comparator.comparingDouble(Participant::damage).reversed());
        int rank = 1;
        for (Participant participant : ranking) {
            String path = "participants." + participant.uuid();
            yaml.set(path + ".name", participant.name());
            List<String> characters = new ArrayList<>();
            participant.characters().forEach(choice -> characters.add(choice.id()));
            yaml.set(path + ".characters", characters);
            yaml.set(path + ".damage", participant.damage());
            yaml.set(path + ".rank", rank++);
            yaml.set(path + ".entries", participant.entries());
        }

        File temp = new File(folder, session.id() + ".yml.tmp");
        File target = new File(folder, session.id() + ".yml");
        try {
            yaml.save(temp);
            try {
                Files.move(temp.toPath(), target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailure) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not write result " + target.getName() + ": " + exception);
        }
    }

    public void sendStatus(CommandSender sender) {
        plugin.msg(sender, "&6WorldBoss &7状态：&f" + state);
        if (session == null) {
            plugin.msg(sender, "&7当前没有事件。下次判定：每天 &f" + plugin.config().dailyTime());
            return;
        }
        plugin.msg(sender, "&7Boss：&f" + Text.plain(plugin.config().boss(session.type()).name())
                + " &7· 强度 &f" + session.tier().id());
        plugin.msg(sender, "&7坐标：&f" + session.center().getBlockX() + ", "
                + session.center().getBlockY() + ", " + session.center().getBlockZ()
                + " &7· 参与者 &f" + session.participantCount() + "/5"
                + " &7· 再进上限 &f" + plugin.config().reentryMax());
        if (session.effectiveMaxHp() > 0) {
            plugin.msg(sender, "&7血量：&f" + Text.number(session.effectiveMaxHp())
                    + " &7· 伤害 &f" + String.format(Locale.ROOT, "%.1f", session.bossDamage())
                    + " &7· 团队伤害 &f" + Text.number(session.totalDamage()));
        }
        if (state == EventState.FIGHT) {
            long left = Math.max(0L, (fightDeadline - System.currentTimeMillis()) / 1000L);
            plugin.msg(sender, "&7剩余时间：&f" + Text.duration((int) left));
        }
    }
}
