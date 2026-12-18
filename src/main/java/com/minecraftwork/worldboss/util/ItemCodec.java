package com.minecraftwork.worldboss.util;

import org.bukkit.inventory.ItemStack;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Base64;

/**
 * 物品栏序列化：{@link BukkitObjectOutputStream} + Base64。
 *
 * <p>用于 escrow 快照。整包序列化 / 整包还原，不做逐件追踪。</p>
 */
public final class ItemCodec {

    private ItemCodec() {
    }

    /** 序列化一个物品数组。 */
    public static String encode(ItemStack[] items) throws Exception {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
             BukkitObjectOutputStream out = new BukkitObjectOutputStream(bytes)) {
            out.writeInt(items.length);
            for (ItemStack item : items) {
                out.writeObject(item);
            }
            out.flush();
            return Base64.getEncoder().encodeToString(bytes.toByteArray());
        }
    }

    /** 反序列化物品数组；长度不足时补 null 到 expectedLength。 */
    public static ItemStack[] decode(String base64, int expectedLength) throws Exception {
        if (base64 == null || base64.isEmpty()) {
            return new ItemStack[expectedLength];
        }
        byte[] data = Base64.getDecoder().decode(base64);
        try (ByteArrayInputStream bytes = new ByteArrayInputStream(data);
             BukkitObjectInputStream in = new BukkitObjectInputStream(bytes)) {
            int length = in.readInt();
            ItemStack[] items = new ItemStack[Math.max(length, expectedLength)];
            for (int i = 0; i < length; i++) {
                items[i] = (ItemStack) in.readObject();
            }
            return items;
        }
    }

    /** 序列化单个物品（光标）。 */
    public static String encodeItem(ItemStack item) throws Exception {
        return encode(new ItemStack[]{item});
    }

    /** 反序列化单个物品。 */
    public static ItemStack decodeItem(String base64) throws Exception {
        ItemStack[] items = decode(base64, 1);
        return items.length == 0 ? null : items[0];
    }
}
