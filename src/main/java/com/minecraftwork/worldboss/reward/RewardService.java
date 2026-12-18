package com.minecraftwork.worldboss.reward;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.event.EventSession;
import com.minecraftwork.worldboss.player.Participant;
import com.minecraftwork.worldboss.util.Formulas;
import com.minecraftwork.worldboss.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reward inbox: create pending rewards, remind, claim, history. */
public final class RewardService {

    private final WorldBossPlugin plugin;
    private final File folder;
    private final Map<UUID, List<RewardEntry>> cache = new HashMap<>();

    public RewardService(WorldBossPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "rewards");
        if (!folder.exists() && !folder.mkdirs()) {
            plugin.getLogger().severe("Could not create rewards directory.");
        }
    }

    // ------------------------------------------------------------------
    // Create
    // ------------------------------------------------------------------

    public void createForSession(EventSession session, List<Participant> ranking) {
        if (!session.success()) {
            return;
        }
        var config = plugin.config();
        double mult = config.tier(session.tier()).rewardMult();
        String boss = Text.plain(config.boss(session.type()).name());
        long now = System.currentTimeMillis();

        for (int i = 0; i < ranking.size(); i++) {
            Participant participant = ranking.get(i);
            int rank = i + 1;

            var participation = config.participation();
            add(participant.uuid(), new RewardEntry(
                    session.id() + "-participation-" + shortId(participant.uuid()), "participation",
                    now, boss, session.tier().level(), session.participantCount(),
                    session.durationSeconds(), 0, participant.damage(),
                    participation.medals(), Formulas.xp(participation.xpLevels(), mult)));

            if (rank <= 3) {
                var personal = config.personal(rank);
                add(participant.uuid(), new RewardEntry(
                        session.id() + "-personal-" + shortId(participant.uuid()), "personal",
                        now, boss, session.tier().level(), session.participantCount(),
                        session.durationSeconds(), rank, participant.damage(),
                        personal.medals(), Formulas.xp(personal.xpLevels(), mult)));
            }

            if (session.durationSeconds() <= session.targetSeconds()) {
                var team = config.team();
                add(participant.uuid(), new RewardEntry(
                        session.id() + "-team-" + shortId(participant.uuid()), "team",
                        now, boss, session.tier().level(), session.participantCount(),
                        session.durationSeconds(), 0, participant.damage(),
                        team.medals(), Formulas.xp(team.xpLevels(), mult)));
            }
        }
        plugin.audit("REWARD_CREATE " + session.id() + " players=" + ranking.size()
                + " duration=" + session.durationSeconds());
    }

    public void createWeekly(UUID uuid, String name, int rank, String weekId) {
        var weekly = plugin.config().weekly(rank);
        RewardEntry entry = new RewardEntry(
                "weekly-" + weekId + "-" + rank + "-" + shortId(uuid), "weekly",
                System.currentTimeMillis(), "周榜 " + weekId, 0, 0, 0, rank, 0,
                weekly.medals(), weekly.xpLevels());
        add(uuid, entry);
        plugin.audit("REWARD_WEEKLY " + name + " " + uuid + " rank=" + rank + " " + entry.auditLine());
    }

    private void add(UUID uuid, RewardEntry entry) {
        List<RewardEntry> entries = load(uuid);
        entries.add(0, entry);
        save(uuid, entries);
    }

    // ------------------------------------------------------------------
    // Query
    // ------------------------------------------------------------------

    public List<RewardEntry> entries(UUID uuid) {
        return new ArrayList<>(load(uuid));
    }

    public List<RewardEntry> unclaimed(UUID uuid) {
        List<RewardEntry> result = new ArrayList<>();
        for (RewardEntry entry : load(uuid)) {
            if (!entry.claimed()) {
                result.add(entry);
            }
        }
        return result;
    }

    public List<RewardEntry> claimed(UUID uuid) {
        List<RewardEntry> result = new ArrayList<>();
        for (RewardEntry entry : load(uuid)) {
            if (entry.claimed()) {
                result.add(entry);
            }
        }
        result.sort(Comparator.comparingLong(RewardEntry::time).reversed());
        return result;
    }

    public RewardEntry byId(UUID uuid, String id) {
        for (RewardEntry entry : load(uuid)) {
            if (entry.id().equals(id)) {
                return entry;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Remind / open
    // ------------------------------------------------------------------

    public void remind(Player player) {
        int count = unclaimed(player.getUniqueId()).size();
        if (count <= 0) {
            return;
        }
        player.sendMessage(Text.c(plugin.config().prefix() + "&e你有 &f" + count
                        + "&e 条未领取的讨伐奖励 ")
                .append(Text.button("&a[打开奖励]", "/wb mail", "打开奖励邮箱")));
    }

    public void openMail(Player player) {
        plugin.getRewardMenu().open(player, 0);
    }

    public void openHistory(Player player) {
        plugin.getHistoryMenu().open(player, 0);
    }

    // ------------------------------------------------------------------
    // Claim
    // ------------------------------------------------------------------

    public boolean claim(Player player, RewardEntry entry) {
        if (entry == null || entry.claimed()) {
            return false;
        }
        if (entry.medals() > 0 && !canFit(player, entry.medals())) {
            plugin.msg(player, "&c背包空间不足，奖励已保留。");
            return false;
        }
        give(player, entry.medals(), entry.xpLevels());
        entry.claimed(true);
        save(player.getUniqueId(), load(player.getUniqueId()));
        plugin.audit("REWARD_CLAIM " + player.getName() + " " + player.getUniqueId()
                + " " + entry.auditLine() + " result=ok");
        plugin.msg(player, "&a已领取：讨伐勋章 ×" + entry.medals()
                + "、经验 " + entry.xpLevels() + " 级");
        return true;
    }

    public int claimAll(Player player) {
        List<RewardEntry> unclaimed = unclaimed(player.getUniqueId());
        if (unclaimed.isEmpty()) {
            plugin.msg(player, "&7没有未领取的奖励。");
            return 0;
        }
        int medals = 0;
        int xp = 0;
        for (RewardEntry entry : unclaimed) {
            medals += entry.medals();
            xp += entry.xpLevels();
        }
        if (medals > 0 && !canFit(player, medals)) {
            plugin.msg(player, "&c背包空间不足，全部奖励已保留。");
            return 0;
        }
        give(player, medals, xp);
        for (RewardEntry entry : unclaimed) {
            entry.claimed(true);
        }
        save(player.getUniqueId(), load(player.getUniqueId()));
        plugin.audit("REWARD_CLAIM_ALL " + player.getName() + " " + player.getUniqueId()
                + " entries=" + unclaimed.size() + " medals=" + medals + " xp=" + xp + " result=ok");
        plugin.msg(player, "&a已领取 &f" + unclaimed.size() + "&a 条奖励：勋章 ×" + medals
                + "、经验 " + xp + " 级。");
        return unclaimed.size();
    }

    private void give(Player player, int medals, int xpLevels) {
        if (medals > 0) {
            int remaining = medals;
            while (remaining > 0) {
                int amount = Math.min(64, remaining);
                remaining -= amount;
                Map<Integer, ItemStack> leftover = player.getInventory()
                        .addItem(plugin.getMedals().medal(amount));
                for (ItemStack drop : leftover.values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), drop);
                }
            }
        }
        if (xpLevels > 0) {
            if ("points".equalsIgnoreCase(plugin.config().xpMode())) {
                player.giveExp(xpLevels);
            } else {
                player.giveExpLevels(xpLevels);
            }
        }
        player.updateInventory();
    }

    /** True when the medals fit in the player's 36 storage slots. */
    public boolean canFit(Player player, int medals) {
        if (medals <= 0) {
            return true;
        }
        Inventory temp = Bukkit.createInventory(null, 36);
        ItemStack[] storage = player.getInventory().getStorageContents();
        ItemStack[] copy = new ItemStack[36];
        System.arraycopy(storage, 0, copy, 0, Math.min(storage.length, 36));
        temp.setContents(copy);
        int remaining = medals;
        while (remaining > 0) {
            int amount = Math.min(64, remaining);
            remaining -= amount;
            if (!temp.addItem(plugin.getMedals().medal(amount)).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Files
    // ------------------------------------------------------------------

    private List<RewardEntry> load(UUID uuid) {
        List<RewardEntry> cached = cache.get(uuid);
        if (cached != null) {
            return cached;
        }
        List<RewardEntry> entries = new ArrayList<>();
        File file = file(uuid);
        if (file.isFile()) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            for (Map<?, ?> map : yaml.getMapList("entries")) {
                try {
                    entries.add(RewardEntry.fromMap(map));
                } catch (RuntimeException exception) {
                    plugin.getLogger().warning("Skipping malformed reward entry for " + uuid + ": " + exception);
                }
            }
        }
        cache.put(uuid, entries);
        return entries;
    }

    private void save(UUID uuid, List<RewardEntry> entries) {
        int historySize = plugin.config().historySize();
        List<RewardEntry> kept = new ArrayList<>();
        int claimed = 0;
        for (RewardEntry entry : entries) {
            if (!entry.claimed()) {
                kept.add(entry);
            } else if (claimed < historySize) {
                kept.add(entry);
                claimed++;
            }
        }
        cache.put(uuid, kept);

        YamlConfiguration yaml = new YamlConfiguration();
        List<Map<String, Object>> maps = new ArrayList<>();
        for (RewardEntry entry : kept) {
            maps.add(entry.toMap());
        }
        yaml.set("entries", maps);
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
            plugin.getLogger().warning("Could not save rewards for " + uuid + ": " + exception);
        }
    }

    private File file(UUID uuid) {
        return new File(folder, uuid + ".yml");
    }

    private String shortId(UUID uuid) {
        return uuid.toString().substring(0, 8);
    }

    public void clearCache() {
        cache.clear();
    }
}
