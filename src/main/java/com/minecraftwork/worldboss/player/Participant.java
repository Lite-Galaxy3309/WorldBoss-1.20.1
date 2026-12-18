package com.minecraftwork.worldboss.player;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** 一名已确认的参与者。 */
public final class Participant {

    private final UUID uuid;
    private final String name;
    private final Set<CharacterChoice> characters = new LinkedHashSet<>();
    private final long joinedAt;
    private final int entries;
    private double damage;

    public Participant(UUID uuid, String name, Set<CharacterChoice> characters, long joinedAt, int entries) {
        this.uuid = uuid;
        this.name = name;
        this.characters.addAll(characters);
        this.joinedAt = joinedAt;
        this.entries = entries;
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public Set<CharacterChoice> characters() {
        return characters;
    }

    public long joinedAt() {
        return joinedAt;
    }

    /** 本场进入次数（含本次）。 */
    public int entries() {
        return entries;
    }

    public double damage() {
        return damage;
    }

    public void addDamage(double amount) {
        if (amount > 0) {
            this.damage += amount;
        }
    }

    public boolean has(CharacterChoice choice) {
        return characters.contains(choice);
    }
}
