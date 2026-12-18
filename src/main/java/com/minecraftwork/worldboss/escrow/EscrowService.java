package com.minecraftwork.worldboss.escrow;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.util.ItemCodec;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 物品栏托管。
 *
 * <p>原则：<b>先落盘、再清空；退出整包覆盖；绝不逐件追踪。</b></p>
 *
 * <p>快照包含主背包 36 + 护甲 4 + 副手 1 = 41 格，以及光标物品。
 * 文件写到 {@code plugins/WorldBoss/escrow/<uuid>.yml}，base64 编码。
 * 还原是幂等的：文件不存在时直接返回 false，不改动玩家背包。</p>
 */
public final class EscrowService {

    private final WorldBossPlugin plugin;
    private final File folder;

    public EscrowService(WorldBossPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "escrow");
        if (!folder.exists() && !folder.mkdirs()) {
            plugin.getLogger().severe("Could not create escrow directory: " + folder);
        }
    }

    /** 玩家是否有未还原的托管快照。 */
    public boolean has(UUID uuid) {
        return file(uuid).isFile();
    }

    public List<UUID> pending() {
        List<UUID> result = new ArrayList<>();
        File[] files = folder.listFiles();
        if (files == null) {
            return result;
        }
        for (File file : files) {
            String name = file.getName();
            if (!name.endsWith(".yml")) {
                continue;
            }
            try {
                result.add(UUID.fromString(name.substring(0, name.length() - 4)));
            } catch (IllegalArgumentException ignored) {
                // 非 UUID 文件不属于托管系统
            }
        }
        return result;
    }

    /**
     * 先落盘。
     *
     * @return true 表示写入成功；false 表示写入失败，调用方必须中止进入事件
     */
    public boolean snapshot(Player player, String eventId) {
        UUID uuid = player.getUniqueId();
        ItemStack[] contents = player.getInventory().getContents();
        ItemStack[] normalized = new ItemStack[41];
        System.arraycopy(contents, 0, normalized, 0, Math.min(contents.length, normalized.length));

        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("uuid", uuid.toString());
        yaml.set("event", eventId);
        yaml.set("time", java.time.OffsetDateTime.now().toString());
        yaml.set("name", player.getName());
        try {
            yaml.set("contents", ItemCodec.encode(normalized));
            yaml.set("cursor", ItemCodec.encodeItem(player.getItemOnCursor()));
        } catch (Exception exception) {
            plugin.getLogger().severe("Failed to serialize inventory of " + player.getName() + ": " + exception);
            return false;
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
            plugin.audit("ESCROW_SNAPSHOT " + player.getName() + " " + uuid + " event=" + eventId);
            return true;
        } catch (IOException exception) {
            plugin.getLogger().severe("Failed to write escrow for " + player.getName() + ": " + exception);
            temp.delete();
            return false;
        }
    }

    /**
     * 整包还原并删除快照。
     *
     * @return true 表示执行了还原；false 表示没有快照或快照损坏（损坏文件会改名 .corrupt）
     */
    public boolean restore(Player player) {
        File file = file(player.getUniqueId());
        if (!file.isFile()) {
            return false;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        String encoded = yaml.getString("contents", "");
        if (encoded == null || encoded.isEmpty()) {
            quarantine(file, player, "missing contents");
            return false;
        }
        ItemStack[] contents;
        ItemStack cursor;
        try {
            contents = ItemCodec.decode(encoded, 41);
            cursor = ItemCodec.decodeItem(yaml.getString("cursor", ""));
        } catch (Exception exception) {
            quarantine(file, player, exception.toString());
            return false;
        }

        player.closeInventory();
        ItemStack[] normalized = new ItemStack[41];
        System.arraycopy(contents, 0, normalized, 0, Math.min(contents.length, normalized.length));
        player.getInventory().setContents(normalized);
        player.setItemOnCursor(cursor);
        player.updateInventory();

        if (!file.delete()) {
            plugin.getLogger().warning("Escrow file could not be deleted: " + file.getName());
        }
        plugin.audit("ESCROW_RESTORE " + player.getName() + " " + player.getUniqueId());
        return true;
    }

    /** 只删除快照（用于已经确认空背包的情况）。 */
    public void delete(UUID uuid) {
        File file = file(uuid);
        if (file.isFile() && !file.delete()) {
            plugin.getLogger().warning("Could not delete escrow " + file.getName());
        }
    }

    /**
     * 启动扫描：损坏文件改名；在线玩家立即还原。
     *
     * @return 还原数量
     */
    public int recoverOnStart() {
        int restored = 0;
        for (UUID uuid : pending()) {
            Player online = plugin.getServer().getPlayer(uuid);
            if (online != null && restore(online)) {
                restored++;
            }
        }
        File[] files = folder.listFiles();
        if (files != null) {
            for (File file : files) {
                if (!file.getName().endsWith(".yml")) {
                    continue;
                }
                YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
                if (yaml.getString("contents", "").isEmpty()) {
                    File corrupt = new File(folder, file.getName() + ".corrupt");
                    file.renameTo(corrupt);
                    plugin.getLogger().warning("Incomplete escrow quarantined: " + corrupt.getName());
                }
            }
        }
        return restored;
    }

    /** 上线时还原离线托管。 */
    public boolean restoreOnJoin(Player player) {
        if (!has(player.getUniqueId())) {
            return false;
        }
        return restore(player);
    }

    private File file(UUID uuid) {
        return new File(folder, uuid + ".yml");
    }

    private void quarantine(File file, Player player, String reason) {
        File corrupt = new File(folder, file.getName() + ".corrupt");
        if (file.renameTo(corrupt)) {
            plugin.getLogger().severe("Corrupt escrow renamed to " + corrupt.getName()
                    + " (player " + player.getName() + "): " + reason);
        }
    }
}
