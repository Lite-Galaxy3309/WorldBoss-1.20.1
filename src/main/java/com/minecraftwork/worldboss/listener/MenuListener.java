package com.minecraftwork.worldboss.listener;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.util.MenuHolder;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

/** 自定义 GUI 的点击 / 拖拽拦截与分发。 */
public final class MenuListener implements Listener {

    private final WorldBossPlugin plugin;

    public MenuListener(WorldBossPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof MenuHolder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getClickedInventory() == null
                || event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }
        int slot = event.getRawSlot();
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.4F, 1.4F);
        switch (holder.kind()) {
            case MAIL -> plugin.getRewardMenu().click(player, holder, slot, event);
            case HISTORY -> plugin.getHistoryMenu().click(player, holder, slot, event);
            case SHOP -> plugin.getShopMenu().click(player, holder, slot, event);
            case TOP -> plugin.getLeaderboardMenu().click(player, holder, slot, event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof MenuHolder) {
            event.setCancelled(true);
        }
    }
}
