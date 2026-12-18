package com.minecraftwork.worldboss.reward;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.util.ItemBuilder;
import com.minecraftwork.worldboss.util.MenuHolder;
import com.minecraftwork.worldboss.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Reward inbox GUI (54 slots, 45 entries per page). */
public final class RewardMenu {

    public static final int PAGE_SIZE = 45;
    private final WorldBossPlugin plugin;

    public RewardMenu(WorldBossPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player player, int page) {
        List<RewardEntry> entries = plugin.getRewards().unclaimed(player.getUniqueId());
        int maxPage = Math.max(0, (entries.size() - 1) / PAGE_SIZE);
        page = Math.max(0, Math.min(maxPage, page));

        MenuHolder holder = new MenuHolder(MenuHolder.Kind.MAIL, page, "");
        Inventory inventory = Bukkit.createInventory(holder, 54, Text.c("&8奖励邮箱"));
        holder.inventory(inventory);

        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < entries.size(); i++) {
            inventory.setItem(i, icon(entries.get(start + i)));
        }

        inventory.setItem(45, button(Material.ARROW, "&e上一页", "&7点击翻页"));
        inventory.setItem(46, button(Material.CHEST, "&a领取", "&7领取第 1 条未领奖励"));
        inventory.setItem(47, button(Material.HOPPER, "&a全部领取",
                "&7一次性领取全部", "&7背包放不下会整单拒绝"));
        inventory.setItem(48, button(Material.BOOK, "&b历史", "&7查看最近已领取"));
        inventory.setItem(49, button(Material.COMPASS, "&b排行榜", "&7打开伤害 / 用时榜"));
        inventory.setItem(50, button(Material.EMERALD, "&6勋章商店", "&7用讨伐勋章兑换原版物品"));
        inventory.setItem(51, button(Material.ARROW, "&e下一页", "&7点击翻页"));
        inventory.setItem(52, button(Material.BARRIER, "&c关闭", "&7关闭界面"));
        inventory.setItem(53, button(Material.PAPER, "&7未领奖励：&f" + entries.size(),
                "&7满背包时奖励会保留。", "&7第 " + (page + 1) + "/" + (maxPage + 1) + " 页"));
        player.openInventory(inventory);
        player.playSound(player.getLocation(), Sound.BLOCK_CHEST_OPEN, 0.6F, 1.2F);
    }

    private ItemStack icon(RewardEntry entry) {
        Material material = entry.medals() > 0 ? plugin.config().medalMaterial() : Material.PAPER;
        return ItemBuilder.of(material)
                .name("&f" + entry.title(plugin.config().zone()))
                .lore(entry.loreLines(plugin.config().zone()).toArray(new String[0]))
                .build();
    }

    private ItemStack button(Material material, String name, String... lore) {
        return ItemBuilder.of(material).name(name).lore(lore).build();
    }

    public void click(Player player, MenuHolder holder, int slot, InventoryClickEvent event) {
        List<RewardEntry> entries = plugin.getRewards().unclaimed(player.getUniqueId());
        if (slot >= 0 && slot < PAGE_SIZE) {
            int index = holder.page() * PAGE_SIZE + slot;
            if (index < entries.size()) {
                plugin.getRewards().claim(player, entries.get(index));
                open(player, holder.page());
            }
            return;
        }
        switch (slot) {
            case 45 -> open(player, holder.page() - 1);
            case 51 -> open(player, holder.page() + 1);
            case 46 -> {
                if (!entries.isEmpty()) {
                    plugin.getRewards().claim(player, entries.get(0));
                }
                open(player, holder.page());
            }
            case 47 -> {
                plugin.getRewards().claimAll(player);
                open(player, holder.page());
            }
            case 48 -> plugin.getRewards().openHistory(player);
            case 49 -> plugin.getLeaderboardMenu().open(player, 0, "weekly", "damage");
            case 50 -> plugin.getShopMenu().open(player, 0);
            case 52 -> player.closeInventory();
            default -> {
            }
        }
    }
}
