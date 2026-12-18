package com.minecraftwork.worldboss.config;

import java.util.Locale;

/** 强度 I / II / III。 */
public enum BossTier {

    I("I", 1),
    II("II", 2),
    III("III", 3);

    private final String id;
    private final int level;

    BossTier(String id, int level) {
        this.id = id;
        this.level = level;
    }

    public String id() {
        return id;
    }

    public int level() {
        return level;
    }

    public static BossTier parse(String input) {
        if (input == null || input.isBlank()) {
            return null;
        }
        String value = input.trim().toUpperCase(Locale.ROOT);
        switch (value) {
            case "1", "I", "LOW", "弱":
                return I;
            case "2", "II", "MID", "MEDIUM", "中":
                return II;
            case "3", "III", "HIGH", "强":
                return III;
            default:
                return null;
        }
    }
}
