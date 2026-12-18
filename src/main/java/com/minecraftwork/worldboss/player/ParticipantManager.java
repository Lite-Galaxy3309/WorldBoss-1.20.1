package com.minecraftwork.worldboss.player;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.event.EventSession;
import com.minecraftwork.worldboss.event.EventState;
import com.minecraftwork.worldboss.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Selection, enter/leave, death, quit and re-entry budget. */
public final class ParticipantManager implements Listener {

    private final WorldBossPlugin plugin;
    private final Map<UUID, LinkedHashSet<CharacterChoice>> selections = new HashMap<>();
    private final Map<UUID, Long> selectionDeadlines = new HashMap<>();
    private final Map<UUID, Long> leaveDeadlines = new HashMap<>();
    private final Set<UUID> pendingRespawn = new LinkedHashSet<>();
    private final Map<UUID, Long> messageCooldown = new HashMap<>();
    private long readySince;

    private int taskId = -1;

    public ParticipantManager(WorldBossPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        taskId = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L).getTaskId();
    }

    public void stop() {
        if (taskId != -1) {
            Bukkit.getScheduler().cancelTask(taskId);
            taskId = -1;
        }
        selections.clear();
        selectionDeadlines.clear();
        leaveDeadlines.clear();
    }

    // ------------------------------------------------------------------
    // Tick
    // ------------------------------------------------------------------

    public void tick() {
        EventSession session = plugin.getEvents().session();
        if (session == null) {
            return;
        }
        EventState state = plugin.getEvents().state();
        if (state != EventState.ANNOUNCED && state != EventState.FIGHT) {
            return;
        }
        Location center = session.center();
        long now = System.currentTimeMillis();

        for (Player player : new ArrayList<>(Bukkit.getOnlinePlayers())) {
            UUID uuid = player.getUniqueId();
            if (session.isParticipant(uuid) && player.getWorld() != center.getWorld()) {
                leave(player, "离开事件世界");
                continue;
            }
            if (player.getWorld() != center.getWorld()) {
                if (selections.containsKey(uuid)) {
                    cancelSelection(player, true);
                }
                continue;
            }
            double distance = player.getLocation().distance(center);

            if (session.isParticipant(uuid)) {
                if (distance > plugin.config().leaveRadius()) {
                    leaveDeadlines.putIfAbsent(uuid, now);
                    long since = leaveDeadlines.get(uuid);
                    if (now - since >= plugin.config().leaveTimeoutSeconds() * 1000L) {
                        leave(player, "离开区域超时");
                    } else if (now - since < 2000L) {
                        plugin.msg(player, "&e你已离开讨伐区域，&f"
                                + plugin.config().leaveTimeoutSeconds() / 60
                                + "&e 分钟后自动退出。");
                    }
                } else if (leaveDeadlines.remove(uuid) != null) {
                    plugin.msg(player, "&a已回到区域，退出计时取消。");
                }
                continue;
            }

            if (selections.containsKey(uuid)) {
                if (now >= selectionDeadlines.getOrDefault(uuid, 0L)) {
                    cancelSelection(player, true);
                    plugin.msg(player, "&e选人超时，已退出并解除失明。");
                    continue;
                }
                if (distance > plugin.config().leaveRadius()) {
                    cancelSelection(player, true);
                    plugin.msg(player, "&7你已离开选人区域。");
                    continue;
                }
                if (plugin.config().entryBlindness() && !player.hasPotionEffect(PotionEffectType.BLINDNESS)) {
                    applyBlindness(player);
                }
                continue;
            }

            if (distance <= plugin.config().enterRadius()) {
                tryBeginSelection(player);
            }
        }
        if (state == EventState.ANNOUNCED) {
            updateReadyState();
        }
    }

    // ------------------------------------------------------------------
    // Selection
    // ------------------------------------------------------------------

    private void tryBeginSelection(Player player) {
        EventSession session = plugin.getEvents().session();
        if (session == null) {
            return;
        }
        if (player.getGameMode() == org.bukkit.GameMode.CREATIVE
                || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
            throttled(player, "&c创造 / 旁观模式不能参与讨伐。");
            return;
        }
        if (plugin.getEvents().state() == EventState.FIGHT && !plugin.getEvents().joinWindowOpen()) {
            throttled(player, "&c战斗已锁门，无法再加入。");
            return;
        }
        if (session.participantCount() >= plugin.config().maxPlayers()) {
            throttled(player, "&c队伍已满（5/5）。");
            return;
        }
        if (session.entries(player.getUniqueId()) >= 1 + plugin.config().reentryMax()) {
            throttled(player, "&c本场再进次数已用尽。");
            return;
        }
        LinkedHashSet<CharacterChoice> choices = new LinkedHashSet<>();
        selections.put(player.getUniqueId(), choices);
        selectionDeadlines.put(player.getUniqueId(),
                System.currentTimeMillis() + plugin.config().selectionTimeoutSeconds() * 1000L);
        if (readySince != 0L) {
            readySince = 0L;
            plugin.broadcast("&e有新的玩家正在选择，开战倒计时已暂停。");
        }
        if (plugin.config().entryBlindness()) {
            applyBlindness(player);
        }
        player.closeInventory();
        player.playSound(player.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 0.8F, 1.4F);
        plugin.msg(player, "&7你已进入讨伐区域" + (plugin.config().entryBlindness() ? "并失明" : "")
                + "，请点击选择角色。");
        prompt(player);
    }

    private void applyBlindness(Player player) {
        int seconds = plugin.config().selectionTimeoutSeconds() + 60;
        player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, seconds * 20, 0,
                false, false, false));
    }

    public void choose(Player player, CharacterChoice choice) {
        LinkedHashSet<CharacterChoice> choices = selections.get(player.getUniqueId());
        if (choices == null) {
            plugin.msg(player, "&c你当前不在选人状态。");
            return;
        }
        EventSession session = plugin.getEvents().session();
        int max = session == null ? 3 : session.maxChars();
        if (choices.contains(choice)) {
            choices.remove(choice);
        } else if (choices.size() >= max) {
            plugin.msg(player, "&e本强度最多选择 &f" + max + "&e 名角色。");
            return;
        } else {
            choices.add(choice);
        }
        prompt(player);
    }

    public void confirm(Player player) {
        LinkedHashSet<CharacterChoice> choices = selections.get(player.getUniqueId());
        if (choices == null) {
            plugin.msg(player, "&c你当前不在选人状态。");
            return;
        }
        if (player.getGameMode() == org.bukkit.GameMode.CREATIVE
                || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
            plugin.msg(player, "&c创造 / 旁观模式不能参与讨伐。");
            cancelSelection(player, true);
            return;
        }
        EventSession session = plugin.getEvents().session();
        if (session == null) {
            cancelSelection(player, true);
            return;
        }
        if (choices.size() < session.minChars()) {
            plugin.msg(player, "&c强度 " + session.tier().id() + " 至少需要选择 "
                    + session.minChars() + " 名角色。");
            return;
        }
        if (choices.size() > session.maxChars()) {
            plugin.msg(player, "&c本强度最多选择 " + session.maxChars() + " 名角色。");
            return;
        }
        if (session.participantCount() >= plugin.config().maxPlayers()) {
            plugin.msg(player, "&c队伍已满（5/5）。");
            return;
        }
        if (plugin.getEvents().state() == EventState.FIGHT && !plugin.getEvents().joinWindowOpen()) {
            plugin.msg(player, "&c战斗已锁门，无法再加入。");
            return;
        }
        if (session.entries(player.getUniqueId()) >= 1 + plugin.config().reentryMax()) {
            plugin.msg(player, "&c本场再进次数已用尽。");
            return;
        }

        // Snapshot first; never touch the inventory if the write fails.
        if (!plugin.getEscrow().snapshot(player, session.id())) {
            plugin.msg(player, "&c托管物品栏失败，已取消进入（你的背包没有被修改）。");
            return;
        }
        int entries = session.incrementEntries(player.getUniqueId());
        Participant participant = new Participant(player.getUniqueId(), player.getName(),
                EnumSet.copyOf(choices), System.currentTimeMillis(), entries);
        session.addParticipant(participant);

        try {
            plugin.getLoadout().apply(player, choices);
            plugin.getPassives().apply(player, choices);
            plugin.resetGuns(player);
            if (plugin.config().resetSkills()) {
                plugin.getSkills().resetCooldowns(player);
            }
            if (plugin.config().halo()) {
                plugin.getHalos().apply(player, choices);
            }
            var maxHealth = player.getAttribute(Attribute.GENERIC_MAX_HEALTH);
            if (maxHealth != null) {
                player.setHealth(maxHealth.getValue());
            }
            player.setFoodLevel(20);
            player.setSaturation(10.0F);
            player.removePotionEffect(PotionEffectType.BLINDNESS);
        } catch (RuntimeException exception) {
            session.removeParticipant(player.getUniqueId());
            plugin.getPassives().remove(player);
            plugin.getLoadout().discardDefaultEffects(player);
            plugin.getEscrow().restore(player);
            plugin.msg(player, "&c进入事件失败，物品栏已还原。");
            plugin.getLogger().warning("Could not apply loadout for " + player.getName() + ": " + exception);
            return;
        }

        selections.remove(player.getUniqueId());
        selectionDeadlines.remove(player.getUniqueId());
        leaveDeadlines.remove(player.getUniqueId());

        StringBuilder names = new StringBuilder();
        for (CharacterChoice choice : choices) {
            if (names.length() > 0) {
                names.append(" / ");
            }
            names.append(choice.displayName());
        }
        plugin.msg(player, "&a已选择 &f" + names + "&a，失明解除。");
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0F, 1.2F);
        plugin.broadcast("&e" + player.getName() + "&7 加入了讨伐（&f"
                + session.participantCount() + "/5&7）。");

        if (plugin.getEvents().state() == EventState.ANNOUNCED) {
            readySince = 0L;
            if (!selections.isEmpty()) {
                plugin.msg(player, "&7还有 &f" + selections.size()
                        + "&7 人正在选择，全部选完后开战。");
            }
            updateReadyState();
        }
    }

    /**
     * Starts the fight only after every player currently selecting has finished.
     * A short ready delay gives late arrivals one last chance to join the draft.
     */
    private void updateReadyState() {
        EventSession session = plugin.getEvents().session();
        if (session == null || plugin.getEvents().state() != EventState.ANNOUNCED) {
            readySince = 0L;
            return;
        }
        if (session.participantCount() == 0) {
            readySince = 0L;
            return;
        }
        if (!selections.isEmpty()) {
            if (readySince != 0L) {
                readySince = 0L;
                plugin.broadcast("&e还有玩家在选择，开战倒计时已暂停。");
            }
            return;
        }
        int seconds = plugin.config().readySeconds();
        if (seconds <= 0) {
            readySince = 0L;
            plugin.getEvents().beginFight();
            return;
        }
        long now = System.currentTimeMillis();
        if (readySince == 0L) {
            readySince = now;
            plugin.broadcast("&e全员已选完，&f" + seconds + "&e 秒后开战。"
                    + "&7（管理员可用 /wb start 立即开始）");
            return;
        }
        if (now - readySince >= seconds * 1000L) {
            readySince = 0L;
            plugin.getEvents().beginFight();
        }
    }

    /** Ends the event when the last participant/selector has voluntarily left. */
    private void cancelIfNobody(EventSession session) {
        if (session == null) {
            return;
        }
        EventState state = plugin.getEvents().state();
        if ((state == EventState.ANNOUNCED || state == EventState.FIGHT)
                && session.participantCount() == 0 && selections.isEmpty()) {
            plugin.getEvents().cancel("全员已离场", true);
        }
    }

    public void cancelSelection(Player player, boolean clearBlindness) {
        selections.remove(player.getUniqueId());
        selectionDeadlines.remove(player.getUniqueId());
        if (clearBlindness) {
            player.removePotionEffect(PotionEffectType.BLINDNESS);
        }
    }

    private void prompt(Player player) {
        EventSession session = plugin.getEvents().session();
        LinkedHashSet<CharacterChoice> choices = selections.get(player.getUniqueId());
        if (session == null || choices == null) {
            return;
        }
        plugin.msg(player, "&6" + Text.plain(plugin.config().boss(session.type()).name())
                + " &7· 强度 &f" + session.tier().id()
                + " &7（可选 " + session.minChars()
                + (session.maxChars() > session.minChars() ? "–" + session.maxChars() : "")
                + " 名角色，已选 &f" + choices.size() + "&7/&f" + session.maxChars() + "&7）");

        Component line = Component.empty();
        int buttons = 0;
        for (CharacterChoice choice : CharacterChoice.values()) {
            boolean selected = choices.contains(choice);
            String label = selected
                    ? "&a✔ " + choice.displayName()
                    : "&8[&b选择 " + choice.displayName() + "&8]";
            line = line.append(Text.button(label, "/wb choose " + choice.id(),
                    "点击" + (selected ? "取消" : "选择") + choice.displayName()));
            line = line.append(Component.text(" "));
            buttons++;
            if (buttons % 5 == 0) {
                player.sendMessage(line);
                line = Component.empty();
            }
        }
        if (buttons % 5 != 0) {
            player.sendMessage(line);
        }
        Component footer = Text.button("&a[确认]", "/wb confirm", "确认选择并进入战斗")
                .append(Component.text("  "))
                .append(Text.button("&c[退出]", "/wb leave", "退出选人并解除失明"));
        player.sendMessage(footer);
    }

    private void throttled(Player player, String message) {
        long now = System.currentTimeMillis();
        long last = messageCooldown.getOrDefault(player.getUniqueId(), 0L);
        if (now - last < 4000L) {
            return;
        }
        messageCooldown.put(player.getUniqueId(), now);
        plugin.msg(player, message);
    }

    // ------------------------------------------------------------------
    // Leave / death / quit / join
    // ------------------------------------------------------------------

    public void leave(Player player, String reason) {
        if (player == null) {
            return;
        }
        EventSession session = plugin.getEvents().session();
        if (selections.containsKey(player.getUniqueId())) {
            cancelSelection(player, true);
            plugin.msg(player, "&7已退出选人。");
            cancelIfNobody(session);
            return;
        }
        if (session == null || !session.isParticipant(player.getUniqueId())) {
            plugin.msg(player, "&c你当前不在讨伐中。");
            return;
        }
        leaveDeadlines.remove(player.getUniqueId());
        session.removeParticipant(player.getUniqueId());
        plugin.getEvents().restorePlayer(player);
        plugin.msg(player, "&7你已退出讨伐（" + reason + "），物品栏已还原。");
        plugin.broadcast("&7" + player.getName() + " 退出讨伐，名额释放（&f"
                + session.participantCount() + "/5&7）。");
        cancelIfNobody(session);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        EventSession session = plugin.getEvents().session();
        if (session == null || !session.isParticipant(player.getUniqueId())) {
            if (selections.containsKey(player.getUniqueId())) {
                cancelSelection(player, true);
            }
            return;
        }
        event.getDrops().clear();
        event.setDroppedExp(0);
        Participant participant = session.removeParticipant(player.getUniqueId());
        leaveDeadlines.remove(player.getUniqueId());
        if (participant == null) {
            return;
        }
        plugin.getPassives().remove(player);
        plugin.getLoadout().discardDefaultEffects(player);
        plugin.getSkills().cancelCast(player);
        plugin.getHalos().restore(player);
        plugin.resetGuns(player);
        if (plugin.getEscrow().has(player.getUniqueId())) {
            pendingRespawn.add(player.getUniqueId());
        }
        player.removePotionEffect(PotionEffectType.BLINDNESS);

        int left = 1 + plugin.config().reentryMax() - participant.entries();
        if (left > 0) {
            plugin.msg(player, "&c你已阵亡，本场还可再进入 &f" + left
                    + "&c 次（重生后自动还原物品栏）。");
        } else {
            plugin.msg(player, "&c本场已无再进机会，重生后物品栏仍会还原。");
        }
        plugin.broadcast("&7" + player.getName() + " 阵亡，名额释放（&f"
                + session.participantCount() + "/5&7）。");
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (pendingRespawn.remove(player.getUniqueId())) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) {
                    return;
                }
                plugin.getEscrow().restore(player);
                plugin.msg(player, "&a你的原物品栏已还原。");
            });
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (selections.containsKey(player.getUniqueId())) {
            cancelSelection(player, true);
        }
        selections.remove(player.getUniqueId());
        selectionDeadlines.remove(player.getUniqueId());
        leaveDeadlines.remove(player.getUniqueId());
        EventSession session = plugin.getEvents().session();
        if (session != null && session.isParticipant(player.getUniqueId())) {
            session.removeParticipant(player.getUniqueId());
            plugin.getEvents().restorePlayer(player);
            plugin.broadcast("&7" + player.getName() + " 下线，物品栏已还原。");
        }
        cancelIfNobody(session);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (plugin.getEscrow().restore(player)) {
                plugin.msg(player, "&a你上次讨伐的托管物品栏已还原。");
            }
            plugin.getRewards().remind(player);
        });
    }

    // ------------------------------------------------------------------
    // Queries
    // ------------------------------------------------------------------

    public boolean isSelecting(UUID uuid) {
        return selections.containsKey(uuid);
    }

    public Set<CharacterChoice> selection(UUID uuid) {
        return selections.containsKey(uuid) ? Set.copyOf(selections.get(uuid)) : Set.of();
    }

    public int selectionCount() {
        return selections.size();
    }

    public void clearAll() {
        clearSelections();
        pendingRespawn.clear();
    }

    /** Clears selection state / blindness without touching pending death restores. */
    public void clearSelections() {
        readySince = 0L;
        for (UUID uuid : new ArrayList<>(selections.keySet())) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                cancelSelection(player, true);
            }
        }
        selections.clear();
        selectionDeadlines.clear();
        leaveDeadlines.clear();
    }
}
