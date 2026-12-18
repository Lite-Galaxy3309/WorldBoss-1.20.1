package com.minecraftwork.worldboss.util;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.WeekFields;
import java.util.Locale;

/** 时间与周编号工具。 */
public final class TimeFormat {

    public static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm");

    private TimeFormat() {
    }

    public static ZoneId zone(String id) {
        try {
            return id == null || id.isBlank() ? DEFAULT_ZONE : ZoneId.of(id);
        } catch (RuntimeException exception) {
            return DEFAULT_ZONE;
        }
    }

    public static String iso(long epochMillis, ZoneId zone) {
        return java.time.OffsetDateTime.ofInstant(
                java.time.Instant.ofEpochMilli(epochMillis), zone).format(ISO);
    }

    public static String shortDateTime(long epochMillis, ZoneId zone) {
        return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(epochMillis), zone).format(SHORT);
    }

    public static String eventId(long epochMillis, ZoneId zone) {
        return "evt-" + LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(epochMillis), zone).format(ID);
    }

    public static String today(ZoneId zone) {
        return LocalDate.now(zone).toString();
    }

    /** ISO 周编号，例如 2026-W47。 */
    public static String weekId(LocalDate date) {
        WeekFields fields = WeekFields.ISO;
        int week = date.get(fields.weekOfWeekBasedYear());
        int year = date.get(fields.weekBasedYear());
        return String.format("%d-W%02d", year, week);
    }

    public static String currentWeek(ZoneId zone) {
        return weekId(LocalDate.now(zone));
    }

    public static String hhmm(long epochMillis, ZoneId zone) {
        return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(epochMillis), zone)
                .format(DateTimeFormatter.ofPattern("HH:mm"));
    }

    public static String dayKey(LocalDate date) {
        return date.toString();
    }

    public static boolean sameDay(long epochMillis, long other, ZoneId zone) {
        return LocalDate.ofInstant(java.time.Instant.ofEpochMilli(epochMillis), zone)
                .equals(LocalDate.ofInstant(java.time.Instant.ofEpochMilli(other), zone));
    }

    public static String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
