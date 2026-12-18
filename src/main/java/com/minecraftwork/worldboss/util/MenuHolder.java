package com.minecraftwork.worldboss.util;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/**
 * 自定义 GUI 的持有者。
 *
 * <p>用 holder 而不是标题来判断菜单类型：玩家可以用铁砧等方式伪造标题，
 * 但 holder 由服务端对象引用决定，无法伪造。</p>
 */
public final class MenuHolder implements InventoryHolder {

    public enum Kind {
        MAIL,
        HISTORY,
        SHOP,
        TOP
    }

    private final Kind kind;
    private final String extra;
    private int page;
    private Inventory inventory;

    public MenuHolder(Kind kind, int page, String extra) {
        this.kind = kind;
        this.page = Math.max(0, page);
        this.extra = extra == null ? "" : extra;
    }

    public Kind kind() {
        return kind;
    }

    public int page() {
        return page;
    }

    public void page(int page) {
        this.page = Math.max(0, page);
    }

    public String extra() {
        return extra;
    }

    public void inventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
