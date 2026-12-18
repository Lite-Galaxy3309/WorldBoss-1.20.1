package com.minecraftwork.worldboss.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.ChatColor;

import java.util.ArrayList;
import java.util.List;

/**
 * 统一的文本工具：把配置 / 代码里的 {@code &} 颜色码转成 Adventure 组件。
 *
 * <p>插件内部所有聊天文本、GUI 名称、Lore 都走这里，避免同一段文字出现
 * 两套颜色处理（§ 与 &amp;）而显示不一致。</p>
 */
public final class Text {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private Text() {
    }

    /** 把 {@code &} 颜色码解析成组件。 */
    public static Component c(String text) {
        return LEGACY.deserialize(text == null ? "" : text);
    }

    /** 把 {@code &} 颜色码解析成旧的 § 字符串（用于 BossBar 标题等 legacy API）。 */
    public static String raw(String text) {
        return ChatColor.translateAlternateColorCodes('&', text == null ? "" : text);
    }

    /** 去掉颜色码后的纯文本（用于日志与审计）。 */
    public static String plain(String text) {
        return ChatColor.stripColor(raw(text));
    }

    /** 可点击按钮：[label] 执行 command，悬停显示 hover。 */
    public static Component button(String label, String command, String hover) {
        Component component = c(label);
        if (command != null && !command.isEmpty()) {
            component = component.clickEvent(ClickEvent.clickEvent(ClickEvent.Action.RUN_COMMAND, command));
        }
        if (hover != null && !hover.isEmpty()) {
            component = component.hoverEvent(HoverEvent.showText(c(hover)));
        }
        return component;
    }

    /** 把多行 Lore 转成组件列表。 */
    public static List<Component> lore(String... lines) {
        List<Component> result = new ArrayList<>();
        if (lines == null) {
            return result;
        }
        for (String line : lines) {
            result.add(c(line));
        }
        return result;
    }

    /** 秒数 → {@code m:ss}。 */
    public static String duration(int seconds) {
        if (seconds < 0) {
            seconds = 0;
        }
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    /** 10999 → "11,000"。 */
    public static String number(double value) {
        return String.format("%,.0f", value);
    }

    /** 0.425 → "42.5%"。 */
    public static String percent(double value) {
        return String.format("%.1f%%", value * 100.0D);
    }
}
