package com.minecraftwork.worldboss.reward;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.util.ItemBuilder;
import com.minecraftwork.worldboss.util.MenuHolder;
import com.minecraftwork.worldboss.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;

import java.util.List;

/** Claimed reward history (read-only). */
public final class HistoryMenu {

    private static final int PAGE_SIZE = 45;
    private final WorldBossPlugin plugin;

    public HistoryMenu(WorldBossPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player player, int page) {
        List<RewardEntry> entries = plugin.getRewards().claimed(player.getUniqueId());
        int maxPage = Math.max(0, (entries.size() - 1) / PAGE_SIZE);
        page = Math.max(0, Math.min(maxPage, page));

        MenuHolder holder = new MenuHolder(MenuHolder.Kind.HISTORY, page, "");
        Inventory inventory = Bukkit.createInventory(holder, 54, Text.c("&8奖励历史"));
        holder.inventory(inventory);

        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < entries.size(); i++) {
            RewardEntry entry = entries.get(start + i);
            inventory.setItem(i, ItemBuilder.of(Material.MAP)
                    .name("&7" + entry.title(plugin.config().zone()))
                    .lore(entry.loreLines(plugin.config().zone()).toArray(new String[0]))
                    .build());
        }
        inventory.setItem(45, ItemBuilder.of(Material.ARROW).name("&e上一页").build());
        inventory.setItem(46, ItemBuilder.of(Material.BOOK).name("&b返回邮箱").build());
        inventory.setItem(47, ItemBuilder.of(Material.ARROW).name("&e下一页").build());
        inventory.setItem(49, ItemBuilder.of(Material.BARRIER).name("&c关闭").build());
        inventory.setItem(53, ItemBuilder.of(Material.PAPER)
                .name("&7已领取：&f" + entries.size())
                .lore("&7只保留最近 " + plugin.config().historySize() + " 条。")
                .build());
        player.openInventory(inventory);
    }

    public void click(Player player, MenuHolder holder, int slot, InventoryClickEvent event) {
        switch (slot) {
            case 45 -> open(player, holder.page() - 1);
            case 46 -> plugin.getRewards().openMail(player);
            case 47 -> open(player, holder.page() + 1);
            case 49 -> player.closeInventory();
            default -> {
            }
        }
    }
}
