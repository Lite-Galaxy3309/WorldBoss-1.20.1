package com.minecraftwork.worldboss.shop;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.config.Config;
import com.minecraftwork.worldboss.util.ItemBuilder;
import com.minecraftwork.worldboss.util.MenuHolder;
import com.minecraftwork.worldboss.util.Text;
import com.minecraftwork.worldboss.util.TimeFormat;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Medal shop: vanilla items only, weekly purchase limits. */
public final class ShopMenu {

    private static final int PAGE_SIZE = 36;

    private final WorldBossPlugin plugin;
    private final File folder;
    private final Map<UUID, PurchaseData> cache = new HashMap<>();

    private static final class PurchaseData {
        String week;
        final Map<String, Integer> counts = new LinkedHashMap<>();
    }

    public ShopMenu(WorldBossPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "shop");
        if (!folder.exists() && !folder.mkdirs()) {
            plugin.getLogger().severe("Could not create shop directory.");
        }
    }

    public void open(Player player, int page) {
        List<Config.ShopItem> items = plugin.config().shopItems();
        int maxPage = Math.max(0, (items.size() - 1) / PAGE_SIZE);
        page = Math.max(0, Math.min(maxPage, page));

        MenuHolder holder = new MenuHolder(MenuHolder.Kind.SHOP, page, "");
        Inventory inventory = Bukkit.createInventory(holder, 54, Text.c("&8勋章商店"));
        holder.inventory(inventory);

        PurchaseData data = data(player.getUniqueId());
        int start = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE && start + i < items.size(); i++) {
            Config.ShopItem shopItem = items.get(start + i);
            int bought = data.counts.getOrDefault(shopItem.id(), 0);
            int left = Math.max(0, shopItem.weeklyLimit() - bought);
            List<String> lore = new ArrayList<>();
            lore.add("&7价格：&6" + shopItem.price() + " 枚讨伐勋章");
            lore.add("&7数量：&f" + shopItem.amount());
            lore.add("&7本周限购：&f" + shopItem.weeklyLimit()
                    + " &7（已购 &f" + bought + "&7，剩余 &f" + left + "&7）");
            lore.add("");
            lore.add(left <= 0 ? "&c本周已售罄" : "&a点击购买");
            inventory.setItem(i, ItemBuilder.of(shopItem.material(), Math.min(64, shopItem.amount()))
                    .name("&f" + pretty(shopItem.material()))
                    .lore(lore.toArray(new String[0]))
                    .build());
        }

        inventory.setItem(45, ItemBuilder.of(Material.ARROW).name("&e上一页").build());
        inventory.setItem(46, ItemBuilder.of(Material.ARROW).name("&e下一页").build());
        inventory.setItem(49, ItemBuilder.of(plugin.config().medalMaterial(), 1)
                .name("&6讨伐勋章")
                .lore("&7当前持有：&f" + plugin.getMedals().count(player) + " 枚")
                .build());
        inventory.setItem(53, ItemBuilder.of(Material.BARRIER).name("&c关闭").build());
        player.openInventory(inventory);
        player.playSound(player.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 0.6F, 1.2F);
    }

    public void click(Player player, MenuHolder holder, int slot, InventoryClickEvent event) {
        List<Config.ShopItem> items = plugin.config().shopItems();
        if (slot >= 0 && slot < PAGE_SIZE) {
            int index = holder.page() * PAGE_SIZE + slot;
            if (index < items.size()) {
                buy(player, items.get(index));
                open(player, holder.page());
            }
            return;
        }
        switch (slot) {
            case 45 -> open(player, holder.page() - 1);
            case 46 -> open(player, holder.page() + 1);
            case 53 -> player.closeInventory();
            default -> {
            }
        }
    }

    private void buy(Player player, Config.ShopItem shopItem) {
        PurchaseData data = data(player.getUniqueId());
        int bought = data.counts.getOrDefault(shopItem.id(), 0);
        if (bought >= shopItem.weeklyLimit()) {
            plugin.msg(player, "&c该商品本周已售罄。");
            return;
        }
        int balance = plugin.getMedals().count(player);
        if (balance < shopItem.price()) {
            plugin.msg(player, "&c勋章不足，需要 &f" + shopItem.price()
                    + "&c 枚，你有 &f" + balance + "&c 枚。");
            return;
        }
        ItemStack item = new ItemStack(shopItem.material(), shopItem.amount());
        if (!canFit(player, item)) {
            plugin.msg(player, "&c背包空间不足。");
            return;
        }
        if (!plugin.getMedals().consume(player, shopItem.price())) {
            plugin.msg(player, "&c勋章扣除失败。");
            return;
        }
        player.getInventory().addItem(item);
        data.counts.put(shopItem.id(), bought + 1);
        save(player.getUniqueId(), data);
        plugin.msg(player, "&a已购买：&f" + pretty(shopItem.material()) + " ×" + shopItem.amount()
                + " &7（消耗 " + shopItem.price() + " 勋章）");
        plugin.audit("SHOP_BUY " + player.getName() + " " + player.getUniqueId()
                + " item=" + shopItem.id() + " amount=" + shopItem.amount()
                + " price=" + shopItem.price() + " week=" + data.week);
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0F, 1.2F);
    }

    private boolean canFit(Player player, ItemStack item) {
        Inventory temp = Bukkit.createInventory(null, 36);
        ItemStack[] storage = player.getInventory().getStorageContents();
        ItemStack[] copy = new ItemStack[36];
        System.arraycopy(storage, 0, copy, 0, Math.min(storage.length, 36));
        temp.setContents(copy);
        return temp.addItem(item).isEmpty();
    }

    private String pretty(Material material) {
        String name = material.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    // ------------------------------------------------------------------
    // Weekly limits
    // ------------------------------------------------------------------

    private PurchaseData data(UUID uuid) {
        String week = TimeFormat.currentWeek(plugin.config().zone());
        PurchaseData cached = cache.get(uuid);
        if (cached != null && cached.week.equals(week)) {
            return cached;
        }
        PurchaseData data = new PurchaseData();
        data.week = week;
        File file = file(uuid);
        if (file.isFile()) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            String storedWeek = yaml.getString("week", "");
            if (week.equals(storedWeek)) {
                var section = yaml.getConfigurationSection("purchases");
                if (section != null) {
                    for (String key : section.getKeys(false)) {
                        data.counts.put(key, section.getInt(key));
                    }
                }
            } else {
                save(uuid, data);
            }
        }
        cache.put(uuid, data);
        return data;
    }

    private void save(UUID uuid, PurchaseData data) {
        cache.put(uuid, data);
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("week", data.week);
        for (Map.Entry<String, Integer> entry : data.counts.entrySet()) {
            yaml.set("purchases." + entry.getKey(), entry.getValue());
        }
        File target = file(uuid);
        File temp = new File(folder, uuid + ".yml.tmp");
        try {
            yaml.save(temp);
            try {
                Files.move(temp.toPath(), target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailure) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not save shop data for " + uuid + ": " + exception);
        }
    }

    private File file(UUID uuid) {
        return new File(folder, uuid + ".yml");
    }

    public void clearCache() {
        cache.clear();
    }
}
