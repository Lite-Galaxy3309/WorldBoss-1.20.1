package com.minecraftwork.worldboss.integration;

import com.yourname.gunsystem.GunSystem;
import com.yourname.gunsystem.bullet.BulletType;
import com.yourname.gunsystem.weapon.Gun;
import com.yourname.gunsystem.weapon.GunType;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.Map;

/**
 * GunSystem 桥接层。
 *
 * <p><b>只有 GunSystem 已启用时才会实例化本类。</b>它 import 了 GunSystem 的
 * 类型，所以构造必须放在 {@code isPluginEnabled("GunSystem")} 的判断之后，
 * 否则缺少 GunSystem 的服务器会在加载类时抛 NoClassDefFoundError。</p>
 */
public final class GunHook {

    private final GunSystem gunSystem;

    public GunHook() {
        Plugin found = Bukkit.getPluginManager().getPlugin("GunSystem");
        this.gunSystem = found instanceof GunSystem system ? system : null;
    }

    public boolean available() {
        return gunSystem != null;
    }

    /** 创建角色枪；失败返回 null。 */
    public ItemStack createGun(String gunId) {
        if (gunSystem == null) {
            return null;
        }
        GunType type = GunType.fromString(gunId);
        return type == null ? null : gunSystem.getGunManager().createGun(type);
    }

    /** 是否是 GunSystem 的枪。 */
    public boolean isGun(ItemStack item) {
        return gunSystem != null && gunSystem.getGunManager().isGun(item);
    }

    /** 枪械显示名（去颜色）。 */
    public String gunName(String gunId) {
        if (gunSystem == null) {
            return gunId;
        }
        GunType type = GunType.fromString(gunId);
        if (type == null) {
            return gunId;
        }
        Gun gun = gunSystem.getGunManager().getGun(type);
        if (gun == null) {
            return gunId;
        }
        return org.bukkit.ChatColor.stripColor(
                org.bukkit.ChatColor.translateAlternateColorCodes('&', gun.getDisplayName()));
    }

    /**
     * 发放弹药（按 64 一组）。
     *
     * @return 实际放入背包的组数
     */
    public int giveAmmo(Player player, String bulletId, int stacks) {
        if (gunSystem == null || stacks <= 0) {
            return 0;
        }
        BulletType type = BulletType.fromString(bulletId);
        if (type == null) {
            return 0;
        }
        int given = 0;
        for (int i = 0; i < stacks; i++) {
            ItemStack bullet = gunSystem.getBulletManager().createBullet(type, 64);
            Map<Integer, ItemStack> leftover = player.getInventory().addItem(bullet);
            for (ItemStack drop : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), drop);
            }
            given++;
        }
        return given;
    }

    /** 清理 GunSystem 的冷却 / 换弹缓存（入场、离场都调用）。 */
    public void reset(Player player) {
        if (gunSystem == null || player == null) {
            return;
        }
        gunSystem.getGunManager().cancelReload(player);
        gunSystem.getGunManager().clearPlayerState(player);
    }

    /** 供 ActionBar 使用的弹药数。 */
    public int ammo(Player player) {
        if (gunSystem == null || player == null) {
            return 0;
        }
        return gunSystem.getGunManager().getAmmo(player.getInventory().getItemInMainHand());
    }
}
