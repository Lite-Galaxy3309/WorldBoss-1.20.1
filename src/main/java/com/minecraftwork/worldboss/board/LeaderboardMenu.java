package com.minecraftwork.worldboss.board;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.util.ItemBuilder;
import com.minecraftwork.worldboss.util.MenuHolder;
import com.minecraftwork.worldboss.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.List;

/** 排行榜 GUI：头颅 + 伤害/用时 + 本周/总榜。 */
public final class LeaderboardMenu {

    private static final int PAGE_SIZE = 18;
    private final WorldBossPlugin plugin;

    public LeaderboardMenu(WorldBossPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player player, int page, String scope, String metric) {
        boolean weekly = "weekly".equalsIgnoreCase(scope);
        boolean byDamage = "damage".equalsIgnoreCase(metric);
        List<LeaderboardService.Entry> entries = plugin.getLeaderboard().top(weekly, byDamage, 100);
        int maxPage = Math.max(0, (entries.size() - 1) / PAGE_SIZE);
        page = Math.max(0, Math.min(maxPage, page));

        MenuHolder holder = new MenuHolder(MenuHolder.Kind.TOP, page, scope + ":" + metric);
        String title = (weekly ? "&8本周" : "&8总榜") + " · " + (byDamage ? "伤害" : "用时");
        Inventory inventory = Bukkit.createInventory(holder, 54, Text.c(title));
        holder.inventory(inventory);

        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < entries.size(); i++) {
            LeaderboardService.Entry entry = entries.get(start + i);
            int rank = start + i + 1;
            String value = byDamage ? Text.number(entry.value()) : Text.duration((int) entry.value());
            inventory.setItem(i, head(entry, rank, byDamage, value));
        }

        inventory.setItem(45, button(Material.IRON_SWORD, "&c伤害榜", byDamage ? "&a当前" : "&7点击切换"));
        inventory.setItem(46, button(Material.CLOCK, "&e用时榜", !byDamage ? "&a当前" : "&7点击切换"));
        inventory.setItem(47, button(Material.COMPASS, "&b本周", weekly ? "&a当前" : "&7点击切换"));
        inventory.setItem(48, button(Material.NETHER_STAR, "&6总榜", !weekly ? "&a当前" : "&7点击切换"));
        inventory.setItem(49, button(Material.ARROW, "&e上一页", "&7第 " + (page + 1) + " 页"));
        inventory.setItem(50, button(Material.ARROW, "&e下一页", "&7第 " + (page + 1) + " 页"));
        inventory.setItem(53, button(Material.BARRIER, "&c关闭", ""));
        player.openInventory(inventory);
    }

    private ItemStack head(LeaderboardService.Entry entry, int rank, boolean byDamage, String value) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        if (item.getItemMeta() instanceof SkullMeta skull) {
            skull.setOwningPlayer(Bukkit.getOfflinePlayer(entry.uuid()));
            skull.displayName(Text.c("&f#" + rank + " &e" + entry.name()));
            skull.lore(Text.lore(
                    "&7" + (byDamage ? "总伤害" : "最快用时") + "：&f" + value,
                    "&7参与场次：&f" + entry.clears(),
                    "&7ID：&8" + entry.uuid().toString().substring(0, 8)));
            item.setItemMeta(skull);
        }
        return item;
    }

    private ItemStack button(Material material, String name, String lore) {
        return ItemBuilder.of(material).name(name).lore(lore).build();
    }

    public void click(Player player, MenuHolder holder, int slot, InventoryClickEvent event) {
        String[] extra = holder.extra().split(":");
        String scope = extra.length > 0 ? extra[0] : "weekly";
        String metric = extra.length > 1 ? extra[1] : "damage";
        switch (slot) {
            case 45 -> open(player, 0, scope, "damage");
            case 46 -> open(player, 0, scope, "time");
            case 47 -> open(player, 0, "weekly", metric);
            case 48 -> open(player, 0, "all", metric);
            case 49 -> open(player, holder.page() - 1, scope, metric);
            case 50 -> open(player, holder.page() + 1, scope, metric);
            case 53 -> player.closeInventory();
            default -> {
            }
        }
    }
}
