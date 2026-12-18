package com.minecraftwork.worldboss.shop;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.util.ItemBuilder;
import com.minecraftwork.worldboss.util.Text;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Combat medal item and recipe/beacon blocking. */
public final class MedalService implements Listener {

    private final WorldBossPlugin plugin;
    private final NamespacedKey medalKey;

    public MedalService(WorldBossPlugin plugin) {
        this.plugin = plugin;
        this.medalKey = new NamespacedKey(plugin, "medal");
    }

    public ItemStack medal(int amount) {
        int safe = Math.max(1, Math.min(64, amount));
        return ItemBuilder.of(plugin.config().medalMaterial(), safe)
                .name(plugin.config().medalName())
                .lore("&7用于在 &f/wb shop &7兑换原版物品。",
                        "&7来源：参与 / 击杀世界 Boss、每周排行榜。",
                        "&8不能用于合成。")
                .tag(medalKey, "1")
                .build();
    }

    public boolean isMedal(ItemStack item) {
        if (item == null || item.getType().isAir() || item.getItemMeta() == null) {
            return false;
        }
        return item.getItemMeta().getPersistentDataContainer().has(medalKey, PersistentDataType.STRING);
    }

    public int count(Player player) {
        int total = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (isMedal(item)) {
                total += item.getAmount();
            }
        }
        return total;
    }

    public boolean consume(Player player, int amount) {
        if (amount <= 0) {
            return true;
        }
        if (count(player) < amount) {
            return false;
        }
        int remaining = amount;
        ItemStack[] contents = player.getInventory().getContents();
        for (int slot = 0; slot < contents.length && remaining > 0; slot++) {
            ItemStack item = contents[slot];
            if (!isMedal(item)) {
                continue;
            }
            int take = Math.min(remaining, item.getAmount());
            remaining -= take;
            int left = item.getAmount() - take;
            if (left <= 0) {
                player.getInventory().setItem(slot, null);
            } else {
                item.setAmount(left);
                player.getInventory().setItem(slot, item);
            }
        }
        return remaining == 0;
    }

    /** Medals cannot be used as crafting ingredients. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCraft(PrepareItemCraftEvent event) {
        if (event.getInventory().getResult() == null) {
            return;
        }
        if (!containsMedal(event.getInventory().getMatrix())) {
            return;
        }
        event.getInventory().setResult(null);
        for (var human : event.getViewers()) {
            if (human instanceof Player player) {
                player.sendActionBar(Text.c("&c讨伐勋章不能用于合成。"));
            }
        }
    }

    /** Extra guard for custom recipe plugins that bypass PrepareItemCraftEvent. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraftResult(CraftItemEvent event) {
        if (!containsMedal(event.getInventory().getMatrix())) {
            return;
        }
        event.setCancelled(true);
        if (event.getWhoClicked() instanceof Player player) {
            player.sendActionBar(Text.c("&c讨伐勋章不能用于合成。"));
        }
    }

    /** Smithing-table recipes must not accept a medal either. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSmithing(PrepareSmithingEvent event) {
        if (!containsMedal(event.getInventory().getContents())) {
            return;
        }
        event.setResult(null);
    }

    /** Beacons consume a nether star; a medal must not be usable as payment either. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBeaconClick(InventoryClickEvent event) {
        if (event.getInventory().getType() != InventoryType.BEACON) {
            return;
        }
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        boolean top = event.getClickedInventory() != null
                && event.getClickedInventory().equals(event.getView().getTopInventory());
        ItemStack cursor = event.getCursor();
        ItemStack current = event.getCurrentItem();

        if (top && event.getRawSlot() == 0 && (isMedal(cursor) || isMedal(current))) {
            cancelBeacon(event, player);
            return;
        }
        if (event.isShiftClick() && !top && isMedal(current)) {
            cancelBeacon(event, player);
            return;
        }
        if (event.getClick() == ClickType.NUMBER_KEY && top && event.getRawSlot() == 0) {
            int hotbar = event.getHotbarButton();
            if (hotbar >= 0 && isMedal(player.getInventory().getItem(hotbar))) {
                cancelBeacon(event, player);
                return;
            }
        }
        if (event.getClick() == ClickType.SWAP_OFFHAND && top && event.getRawSlot() == 0
                && isMedal(player.getInventory().getItemInOffHand())) {
            cancelBeacon(event, player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBeaconDrag(InventoryDragEvent event) {
        if (event.getInventory().getType() != InventoryType.BEACON) {
            return;
        }
        for (ItemStack item : event.getNewItems().values()) {
            if (isMedal(item)) {
                event.setCancelled(true);
                if (event.getWhoClicked() instanceof Player player) {
                    player.sendActionBar(Text.c("&c讨伐勋章不能用于信标。"));
                }
                return;
            }
        }
    }

    private void cancelBeacon(InventoryClickEvent event, Player player) {
        event.setCancelled(true);
        player.sendActionBar(Text.c("&c讨伐勋章不能用于信标。"));
    }

    private boolean containsMedal(ItemStack[] items) {
        if (items == null) {
            return false;
        }
        for (ItemStack item : items) {
            if (isMedal(item)) {
                return true;
            }
        }
        return false;
    }
}
