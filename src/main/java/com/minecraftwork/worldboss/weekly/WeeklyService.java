package com.minecraftwork.worldboss.weekly;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.board.ResultStore;
import com.minecraftwork.worldboss.config.Config;
import com.minecraftwork.worldboss.util.Formulas;
import com.minecraftwork.worldboss.util.TimeFormat;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Weekly settlement: ISO week, Monday 00:05 (or delayed on next start),
 * idempotent, no broadcast/rewards when there were zero clears.
 */
public final class WeeklyService {

    private final WorldBossPlugin plugin;
    private final File folder;
    private int taskId = -1;

    private static final class Aggregate {
        String name;
        double score;
        double shareSum;
        double totalDamage;
        int clears;
        int bestTime = Integer.MAX_VALUE;
    }

    public WeeklyService(WorldBossPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "weekly");
        if (!folder.exists() && !folder.mkdirs()) {
            plugin.getLogger().severe("Could not create weekly directory.");
        }
    }

    public void start() {
        stop();
        taskId = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L * 30L, 20L * 60L).getTaskId();
    }

    public void stop() {
        if (taskId != -1) {
            Bukkit.getScheduler().cancelTask(taskId);
            taskId = -1;
        }
    }

    private void tick() {
        ZoneId zone = plugin.config().zone();
        LocalDateTime now = LocalDateTime.now(zone);
        LocalTime settleTime;
        try {
            settleTime = LocalTime.parse(plugin.config().weeklyTime());
        } catch (RuntimeException exception) {
            settleTime = LocalTime.of(0, 5);
        }
        if (now.getDayOfWeek().name().equalsIgnoreCase(plugin.config().weeklyDay())
                && now.toLocalTime().isBefore(settleTime)) {
            return;
        }
        String previous = TimeFormat.weekId(LocalDate.now(zone).minusWeeks(1));
        if (previous.equals(plugin.getEvents().lastWeekly())) {
            return;
        }
        File archive = new File(folder, previous + ".yml");
        if (archive.isFile()) {
            plugin.getEvents().lastWeekly(previous);
            return;
        }
        settle(previous);
    }

    public boolean settle(String weekId) {
        File archive = new File(folder, weekId + ".yml");
        if (archive.isFile()) {
            plugin.getEvents().lastWeekly(weekId);
            return false;
        }

        ZoneId zone = plugin.config().zone();
        Map<UUID, Aggregate> aggregates = new LinkedHashMap<>();
        int events = 0;
        double shareWeight = plugin.config().scoreShareWeight();
        double timeBonus = plugin.config().scoreTimeBonus();

        for (ResultStore.Result result : plugin.getResults().all()) {
            if (!result.success() || result.duration() <= 0
                    || !ResultStore.sameWeek(result.startEpoch(), weekId, zone)) {
                continue;
            }
            events++;
            Config.TierSettings tier = plugin.config().tier(result.tier());
            double total = Math.max(1.0E-9D, result.totalDamage());
            for (ResultStore.ParticipantResult participant : result.participants().values()) {
                Aggregate aggregate = aggregates.computeIfAbsent(participant.uuid(), uuid -> new Aggregate());
                aggregate.name = participant.name();
                double share = Math.min(1.0D, participant.damage() / total);
                aggregate.score += Formulas.weeklyScore(share, tier.rewardMult(), result.duration(),
                        tier.targetSeconds(), shareWeight, timeBonus);
                aggregate.shareSum += share;
                aggregate.totalDamage += participant.damage();
                aggregate.clears++;
                aggregate.bestTime = Math.min(aggregate.bestTime, result.duration());
            }
        }

        List<Map.Entry<UUID, Aggregate>> ranking = new ArrayList<>(aggregates.entrySet());
        ranking.sort(Comparator.comparingDouble(
                (Map.Entry<UUID, Aggregate> entry) -> entry.getValue().score).reversed());

        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < ranking.size(); i++) {
            Map.Entry<UUID, Aggregate> entry = ranking.get(i);
            Aggregate aggregate = entry.getValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("uuid", entry.getKey().toString());
            row.put("name", aggregate.name);
            row.put("score", round(aggregate.score));
            row.put("damage-share", round(aggregate.shareSum / Math.max(1, aggregate.clears)));
            row.put("clears", aggregate.clears);
            row.put("best-time", aggregate.bestTime == Integer.MAX_VALUE ? 0 : aggregate.bestTime);
            rows.add(row);
        }

        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("week", weekId);
        yaml.set("settled", true);
        yaml.set("events", events);
        yaml.set("ranking", rows);
        File temp = new File(folder, weekId + ".yml.tmp");
        try {
            yaml.save(temp);
            try {
                Files.move(temp.toPath(), archive.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailure) {
                Files.move(temp.toPath(), archive.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not write weekly archive " + archive.getName() + ": " + exception);
            return false;
        }

        plugin.getEvents().lastWeekly(weekId);
        if (events == 0) {
            plugin.getLogger().info("Weekly settlement " + weekId + ": no successful clears, skipped rewards.");
            return true;
        }

        for (int i = 0; i < Math.min(3, ranking.size()); i++) {
            Map.Entry<UUID, Aggregate> entry = ranking.get(i);
            plugin.getRewards().createWeekly(entry.getKey(), entry.getValue().name, i + 1, weekId);
        }
        plugin.broadcast("&6本周排行榜（" + weekId + "）：");
        for (int i = 0; i < Math.min(3, ranking.size()); i++) {
            Aggregate aggregate = ranking.get(i).getValue();
            plugin.broadcast("&7" + (i + 1) + ". &f" + aggregate.name + " &7得分 &f"
                    + String.format(Locale.ROOT, "%.1f", aggregate.score)
                    + " &7· 通关 &f" + aggregate.clears + " &7场");
        }
        plugin.broadcast("&7前三名奖励已发送到邮箱。");
        return true;
    }

    private double round(double value) {
        return Math.round(value * 100.0D) / 100.0D;
    }
}
