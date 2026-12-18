package com.minecraftwork.worldboss.board;

import com.minecraftwork.worldboss.config.BossTier;
import com.minecraftwork.worldboss.util.TimeFormat;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 单场结果（只读模型）与结果文件读取。 */
public final class ResultStore {

    public record ParticipantResult(UUID uuid, String name, double damage, int rank, int entries) {
    }

    public record Result(String eventId, String type, BossTier tier, long startEpoch, int duration,
                         boolean success, double totalDamage, Map<UUID, ParticipantResult> participants) {

        public int players() {
            return participants.size();
        }
    }

    private final File folder;
    private final ZoneId zone;

    public ResultStore(File pluginFolder, ZoneId zone) {
        this.folder = new File(pluginFolder, "results");
        this.zone = zone;
    }

    public List<Result> all() {
        List<Result> results = new ArrayList<>();
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) {
            return results;
        }
        for (File file : files) {
            Result result = read(file);
            if (result != null) {
                results.add(result);
            }
        }
        results.sort((a, b) -> Long.compare(a.startEpoch(), b.startEpoch()));
        return results;
    }

    public Result read(File file) {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        String eventId = yaml.getString("event", file.getName().replace(".yml", ""));
        String type = yaml.getString("type", "wither");
        BossTier tier = BossTier.parse(yaml.getString("tier", "I"));
        if (tier == null) {
            tier = BossTier.I;
        }
        long start = parseStart(yaml.getString("start", ""), eventId);
        int duration = yaml.getInt("duration", 0);
        boolean success = yaml.getBoolean("success", false);
        double totalDamage = yaml.getDouble("total-damage", 0.0D);
        Map<UUID, ParticipantResult> participants = new LinkedHashMap<>();
        var section = yaml.getConfigurationSection("participants");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                UUID uuid;
                try {
                    uuid = UUID.fromString(key);
                } catch (IllegalArgumentException exception) {
                    continue;
                }
                participants.put(uuid, new ParticipantResult(uuid,
                        section.getString(key + ".name", "?"),
                        section.getDouble(key + ".damage", 0.0D),
                        section.getInt(key + ".rank", 0),
                        section.getInt(key + ".entries", 1)));
            }
        }
        return new Result(eventId, type, tier, start, duration, success, totalDamage, participants);
    }

    private long parseStart(String iso, String eventId) {
        if (iso != null && !iso.isBlank()) {
            try {
                return OffsetDateTime.parse(iso).toInstant().toEpochMilli();
            } catch (RuntimeException ignored) {
            }
        }
        // 兜底：从 evt-yyyyMMdd-HHmm 解析
        try {
            String trimmed = eventId.replace("evt-", "");
            var formatter = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmm");
            return java.time.LocalDateTime.parse(trimmed, formatter).atZone(zone).toInstant().toEpochMilli();
        } catch (RuntimeException ignored) {
            return 0L;
        }
    }

    public static boolean sameWeek(long epochMillis, String weekId, ZoneId zone) {
        LocalDate date = LocalDate.ofInstant(java.time.Instant.ofEpochMilli(epochMillis), zone);
        return TimeFormat.weekId(date).equals(weekId);
    }
}
