package com.minecraftwork.worldboss.integration;

import com.minecraftwork.worldboss.player.CharacterChoice;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * BlueArchiveHalo / BlueArchiveHaloParticles bridge (pure reflection).
 *
 * <p>The workspace and the live server may run either plugin name. Both expose
 * {@code preset(UUID)} and {@code setPreset(UUID, String)} with the same
 * semantics; the plugin is resolved lazily so load order cannot break it.</p>
 */
public final class HaloHook {

    private static final Map<CharacterChoice, String> PRESET_IDS = Map.of(
            CharacterChoice.HINA, "hina",
            CharacterChoice.NAGISA, "nagisa",
            CharacterChoice.ARIS, "arisu",
            CharacterChoice.MIKA, "mika",
            CharacterChoice.YUUKA, "yuuka");

    private Plugin haloPlugin;
    private final Map<UUID, String> previous = new HashMap<>();

    public HaloHook() {
        this.haloPlugin = findPlugin();
    }

    private Plugin findPlugin() {
        Plugin found = Bukkit.getPluginManager().getPlugin("BlueArchiveHaloParticles");
        if (found == null) {
            found = Bukkit.getPluginManager().getPlugin("BlueArchiveHalo");
        }
        return found;
    }

    /** Resolves the plugin each time so a late enable still works. */
    private Plugin activePlugin() {
        if (haloPlugin != null && haloPlugin.isEnabled()) {
            return haloPlugin;
        }
        haloPlugin = findPlugin();
        return haloPlugin != null && haloPlugin.isEnabled() ? haloPlugin : null;
    }

    public boolean available() {
        return activePlugin() != null;
    }

    public void apply(Player player, Set<CharacterChoice> characters) {
        Plugin plugin = activePlugin();
        if (plugin == null || characters.isEmpty()) {
            return;
        }
        try {
            Object current = invokePreset(plugin, player.getUniqueId());
            previous.put(player.getUniqueId(), current == null ? "" : current.toString());
            CharacterChoice first = characters.iterator().next();
            String preset = PRESET_IDS.getOrDefault(first, first.id());
            setPreset(plugin, player.getUniqueId(), preset);
        } catch (Throwable throwable) {
            Bukkit.getLogger().fine("WorldBoss: halo apply failed: " + throwable);
        }
    }

    public void restore(Player player) {
        Plugin plugin = activePlugin();
        if (plugin == null) {
            return;
        }
        String old = previous.remove(player.getUniqueId());
        if (old == null) {
            return;
        }
        try {
            setPreset(plugin, player.getUniqueId(), old.isEmpty() ? null : old);
        } catch (Throwable throwable) {
            Bukkit.getLogger().fine("WorldBoss: halo restore failed: " + throwable);
        }
    }

    private Object invokePreset(Plugin plugin, UUID uuid) {
        try {
            Method method = plugin.getClass().getMethod("preset", UUID.class);
            return method.invoke(plugin, (Object) uuid);
        } catch (Throwable throwable) {
            return null;
        }
    }

    private void setPreset(Plugin plugin, UUID uuid, String preset) throws Exception {
        Method method = plugin.getClass().getMethod("setPreset", UUID.class, String.class);
        method.invoke(plugin, uuid, preset);
    }
}
