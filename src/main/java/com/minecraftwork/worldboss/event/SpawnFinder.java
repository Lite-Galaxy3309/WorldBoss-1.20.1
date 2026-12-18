package com.minecraftwork.worldboss.event;

import com.minecraftwork.worldboss.WorldBossPlugin;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.Random;

/** Picks a surface spawn point 300-800 blocks from world spawn. */
public final class SpawnFinder {

    private final WorldBossPlugin plugin;
    private final Random random = new Random();

    public SpawnFinder(WorldBossPlugin plugin) {
        this.plugin = plugin;
    }

    /** Returns null when no suitable point was found. */
    public Location find(World world) {
        if (world == null) {
            return null;
        }
        Location spawn = world.getSpawnLocation();
        int attempts = Math.max(1, plugin.config().spawnAttempts());
        int min = plugin.config().spawnMinDistance();
        int max = Math.max(min + 1, plugin.config().spawnMaxDistance());
        int blacklist = plugin.config().spawnBlacklistRadius();

        for (int attempt = 0; attempt < attempts; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0D;
            double distance = min + random.nextDouble() * (max - min);
            int x = (int) Math.round(spawn.getX() + Math.cos(angle) * distance);
            int z = (int) Math.round(spawn.getZ() + Math.sin(angle) * distance);
            if (Math.hypot(x - spawn.getX(), z - spawn.getZ()) < Math.max(min, blacklist)) {
                continue;
            }
            Location candidate = surface(world, x, z);
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    private Location surface(World world, int x, int z) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            world.getChunkAt(x >> 4, z >> 4);
        }
        int y = world.getHighestBlockYAt(x, z);
        Block ground = world.getBlockAt(x, y, z);
        Material type = ground.getType();
        if (type.isAir() || ground.isLiquid() || !type.isSolid() || type == Material.MAGMA_BLOCK
                || type == Material.CACTUS || type == Material.CAMPFIRE) {
            return null;
        }
        Block feet = world.getBlockAt(x, y + 1, z);
        Block head = world.getBlockAt(x, y + 2, z);
        if (!feet.isPassable() || !head.isPassable() || feet.isLiquid() || head.isLiquid()) {
            return null;
        }
        return new Location(world, x + 0.5D, y + 1.0D, z + 0.5D);
    }
}
