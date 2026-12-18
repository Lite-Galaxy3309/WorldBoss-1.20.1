package com.minecraftwork.worldboss.player;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 玩家可选的五名角色。
 *
 * <p>枪械 ID 与 GunSystem 的 {@code GunType} 一致（hina / nagisa / aris /
 * mika / yuuka），弹药 ID 为 {@code <角色>_bullet}。技能由
 * BlueArchiveSkills 按手持枪自动匹配，因此这里只负责“发哪把枪”。</p>
 */
public enum CharacterChoice {

    HINA("hina", "日奈", "&5"),
    NAGISA("nagisa", "渚", "&6"),
    ARIS("aris", "爱丽丝", "&b"),
    MIKA("mika", "未花", "&d"),
    YUUKA("yuuka", "优香", "&b"),
    SHIROKO("shiroko", "白子", "&f"),
    SERIKA("serika", "芹香", "&6"),
    MUTSUKI("mutsuki", "睦月", "&c"),
    HOSHINO("hoshino", "星野", "&e"),
    WAKAMO("wakamo", "若藻", "&5"),
    CHERINO("cherino", "切里诺", "&c"),
    SHUN("shun", "瞬", "&2");

    private final String id;
    private final String displayName;
    private final String color;

    CharacterChoice(String id, String displayName, String color) {
        this.id = id;
        this.displayName = displayName;
        this.color = color;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public String color() {
        return color;
    }

    /** GunSystem 的枪械配置键。 */
    public String gun() {
        return id;
    }

    /** GunSystem 的弹药配置键。 */
    public String bullet() {
        return id + "_bullet";
    }

    public static CharacterChoice parse(String input) {
        if (input == null || input.isBlank()) {
            return null;
        }
        String value = input.trim().toLowerCase(Locale.ROOT);
        for (CharacterChoice choice : values()) {
            if (choice.id.equals(value)
                    || choice.name().toLowerCase(Locale.ROOT).equals(value)
                    || choice.displayName.equals(input.trim())) {
                return choice;
            }
        }
        return null;
    }

    public static List<String> ids() {
        return Arrays.stream(values()).map(CharacterChoice::id).toList();
    }
}
