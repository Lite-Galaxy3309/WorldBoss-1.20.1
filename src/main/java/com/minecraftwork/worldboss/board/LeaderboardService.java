package com.minecraftwork.worldboss.board;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.util.TimeFormat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Aggregates all-time / current-week damage and best-time leaderboards. */
public final class LeaderboardService {

    public record Entry(UUID uuid, String name, double value, int clears) {
    }

    private final WorldBossPlugin plugin;

    public LeaderboardService(WorldBossPlugin plugin) {
        this.plugin = plugin;
    }

    public List<Entry> top(boolean weekly, boolean byDamage, int limit) {
        String week = TimeFormat.currentWeek(plugin.config().zone());
        Map<UUID, MutableEntry> map = new LinkedHashMap<>();
        for (ResultStore.Result result : plugin.getResults().all()) {
            if (!result.success() || result.duration() <= 0) {
                continue;
            }
            if (weekly && !ResultStore.sameWeek(result.startEpoch(), week, plugin.config().zone())) {
                continue;
            }
            for (ResultStore.ParticipantResult participant : result.participants().values()) {
                MutableEntry entry = map.computeIfAbsent(participant.uuid(),
                        uuid -> new MutableEntry(uuid, participant.name()));
                entry.name = participant.name();
                entry.clears++;
                if (byDamage) {
                    entry.value += participant.damage();
                } else if (entry.value <= 0 || result.duration() < entry.value) {
                    entry.value = result.duration();
                }
            }
        }
        List<MutableEntry> sorted = new ArrayList<>(map.values());
        if (byDamage) {
            sorted.sort(Comparator.comparingDouble((MutableEntry entry) -> entry.value).reversed());
        } else {
            sorted.sort(Comparator.comparingDouble(entry -> entry.value));
        }
        List<Entry> result = new ArrayList<>();
        for (MutableEntry entry : sorted) {
            if (result.size() >= limit) {
                break;
            }
            result.add(new Entry(entry.uuid, entry.name, entry.value, entry.clears));
        }
        return result;
    }

    private static final class MutableEntry {
        final UUID uuid;
        String name;
        double value;
        int clears;

        MutableEntry(UUID uuid, String name) {
            this.uuid = uuid;
            this.name = name;
        }
    }
}
