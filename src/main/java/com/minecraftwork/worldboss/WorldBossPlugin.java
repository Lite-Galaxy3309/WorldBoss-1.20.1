package com.minecraftwork.worldboss;

import com.minecraftwork.worldboss.board.LeaderboardMenu;
import com.minecraftwork.worldboss.board.LeaderboardService;
import com.minecraftwork.worldboss.board.ResultStore;
import com.minecraftwork.worldboss.boss.BossManager;
import com.minecraftwork.worldboss.command.WbCommand;
import com.minecraftwork.worldboss.config.Config;
import com.minecraftwork.worldboss.damage.DamageService;
import com.minecraftwork.worldboss.escrow.EscrowService;
import com.minecraftwork.worldboss.event.EventManager;
import com.minecraftwork.worldboss.integration.GunHook;
import com.minecraftwork.worldboss.integration.HaloHook;
import com.minecraftwork.worldboss.integration.SkillsHook;
import com.minecraftwork.worldboss.listener.MenuListener;
import com.minecraftwork.worldboss.listener.ProtectionListener;
import com.minecraftwork.worldboss.player.LoadoutService;
import com.minecraftwork.worldboss.player.ParticipantManager;
import com.minecraftwork.worldboss.player.PassiveService;
import com.minecraftwork.worldboss.reward.HistoryMenu;
import com.minecraftwork.worldboss.reward.RewardMenu;
import com.minecraftwork.worldboss.reward.RewardService;
import com.minecraftwork.worldboss.shop.MedalService;
import com.minecraftwork.worldboss.shop.ShopMenu;
import com.minecraftwork.worldboss.util.Text;
import com.minecraftwork.worldboss.weekly.WeeklyService;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * WorldBoss 主类。
 *
 * <p>第一版三个 Boss：凋零（离地五格）/ 劫掠兽 / 循声守卫。
 * 事件、托管、奖励、商店、周榜全部内置；GunSystem / BlueArchiveSkills /
 * BlueArchiveHalo / EntityCleaner 都是软依赖。</p>
 */
public final class WorldBossPlugin extends JavaPlugin {

    private Config config;
    private EscrowService escrow;
    private LoadoutService loadout;
    private PassiveService passives;
    private ParticipantManager participants;
    private BossManager bossManager;
    private EventManager events;
    private DamageService damage;
    private RewardService rewards;
    private RewardMenu rewardMenu;
    private HistoryMenu historyMenu;
    private MedalService medals;
    private ShopMenu shopMenu;
    private LeaderboardService leaderboard;
    private LeaderboardMenu leaderboardMenu;
    private WeeklyService weekly;
    private ResultStore results;
    private GunHook guns;
    private SkillsHook skills;
    private HaloHook halos;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        createDirectories();

        this.config = new Config(this);
        this.config.load();
        this.results = new ResultStore(getDataFolder(), config.zone());

        // GunSystem 是编译期软依赖：只有它已启用时才加载 GunHook 的类。
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("GunSystem")) {
                this.guns = new GunHook();
            }
        } catch (Throwable throwable) {
            getLogger().warning("GunSystem hook unavailable: " + throwable);
        }
        this.skills = new SkillsHook();
        this.halos = new HaloHook();

        this.escrow = new EscrowService(this);
        int recovered = escrow.recoverOnStart();
        if (recovered > 0) {
            getLogger().info("Restored " + recovered + " escrow inventories on startup.");
        }

        this.loadout = new LoadoutService(this);
        this.passives = new PassiveService(this);
        this.medals = new MedalService(this);
        this.rewards = new RewardService(this);
        this.rewardMenu = new RewardMenu(this);
        this.historyMenu = new HistoryMenu(this);
        this.shopMenu = new ShopMenu(this);
        this.leaderboard = new LeaderboardService(this);
        this.leaderboardMenu = new LeaderboardMenu(this);

        this.bossManager = new BossManager(this);
        int orphans = bossManager.removeOrphans();
        if (orphans > 0) {
            getLogger().warning("Removed " + orphans + " orphaned boss/minion entities from a previous run.");
        }
        // Worlds may finish loading after onEnable on some server forks; scan again shortly after.
        Bukkit.getScheduler().runTaskLater(this, () -> {
            int late = bossManager.removeOrphans();
            if (late > 0) {
                getLogger().warning("Removed " + late + " late-loaded orphaned boss/minion entities.");
            }
        }, 100L);
        this.participants = new ParticipantManager(this);
        this.events = new EventManager(this);
        this.damage = new DamageService(this);
        this.weekly = new WeeklyService(this);

        getServer().getPluginManager().registerEvents(participants, this);
        getServer().getPluginManager().registerEvents(bossManager, this);
        getServer().getPluginManager().registerEvents(damage, this);
        getServer().getPluginManager().registerEvents(new ProtectionListener(this), this);
        getServer().getPluginManager().registerEvents(new MenuListener(this), this);
        getServer().getPluginManager().registerEvents(medals, this);

        PluginCommand command = getCommand("wb");
        if (command == null) {
            getLogger().severe("Command 'wb' is missing from plugin.yml!");
        } else {
            WbCommand executor = new WbCommand(this);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        }

        participants.start();
        events.start();
        weekly.start();

        getLogger().info("WorldBoss enabled: " + config.describe());
        Bukkit.getScheduler().runTaskLater(this, () -> getLogger().info("Integrations: GunSystem="
                + (guns != null && guns.available())
                + " BlueArchiveSkills=" + skills.available()
                + " BlueArchiveHalo=" + halos.available()
                + " EntityCleaner=" + Bukkit.getPluginManager().isPluginEnabled("EntityCleaner")), 40L);
        audit("ENABLE " + getDescription().getVersion());
    }

    @Override
    public void onDisable() {
        try {
            if (events != null) {
                events.stop();
            }
        } catch (RuntimeException exception) {
            getLogger().warning("Failed to stop event manager: " + exception);
        }
        if (participants != null) {
            participants.stop();
        }
        if (weekly != null) {
            weekly.stop();
        }
        if (bossManager != null) {
            bossManager.despawnAll();
        }
        if (escrow != null) {
            // 在线玩家已在 events.stop() 中还原；离线玩家的文件保留。
            getLogger().info("Pending escrow files: " + escrow.pending().size());
        }
        audit("DISABLE");
    }

    private void createDirectories() {
        for (String name : new String[]{"escrow", "rewards", "shop", "results", "weekly"}) {
            File folder = new File(getDataFolder(), name);
            if (!folder.exists() && !folder.mkdirs()) {
                getLogger().severe("Could not create directory: " + folder);
            }
        }
    }

    // ------------------------------------------------------------------
    // 重载 / 消息 / 审计
    // ------------------------------------------------------------------

    public void reloadEverything() {
        config.load();
        rewards.clearCache();
        shopMenu.clearCache();
        this.results = new ResultStore(getDataFolder(), config.zone());
        getLogger().info("Reloaded WorldBoss configuration.");
    }

    public void msg(CommandSender sender, String message) {
        if (sender == null) {
            return;
        }
        Component component = Text.c(config == null ? message : config.prefix() + message);
        sender.sendMessage(component);
    }

    public void broadcast(String message) {
        Component component = Text.c(config.prefix() + message);
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendMessage(component);
        }
        getLogger().info(Text.plain(message));
    }

    /** GunSystem 状态清理的安全包装（未安装时为空操作）。 */
    public void resetGuns(Player player) {
        if (guns != null && player != null) {
            guns.reset(player);
        }
    }

    /** 审计日志：plugins/WorldBoss/audit.log。 */
    public void audit(String line) {
        File file = new File(getDataFolder(), "audit.log");
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        try (FileWriter writer = new FileWriter(file, true)) {
            writer.write("[" + stamp + "] " + line + System.lineSeparator());
        } catch (IOException exception) {
            getLogger().warning("Could not write audit log: " + exception);
        }
    }

    // ------------------------------------------------------------------
    // Getter
    // ------------------------------------------------------------------

    public Config config() {
        return config;
    }

    public EscrowService getEscrow() {
        return escrow;
    }

    public LoadoutService getLoadout() {
        return loadout;
    }

    public PassiveService getPassives() {
        return passives;
    }

    public ParticipantManager getParticipants() {
        return participants;
    }

    public BossManager getBossManager() {
        return bossManager;
    }

    public EventManager getEvents() {
        return events;
    }

    public DamageService getDamageService() {
        return damage;
    }

    public RewardService getRewards() {
        return rewards;
    }

    public RewardMenu getRewardMenu() {
        return rewardMenu;
    }

    public HistoryMenu getHistoryMenu() {
        return historyMenu;
    }

    public MedalService getMedals() {
        return medals;
    }

    public ShopMenu getShopMenu() {
        return shopMenu;
    }

    public LeaderboardService getLeaderboard() {
        return leaderboard;
    }

    public LeaderboardMenu getLeaderboardMenu() {
        return leaderboardMenu;
    }

    public WeeklyService getWeekly() {
        return weekly;
    }

    public ResultStore getResults() {
        return results;
    }

    public GunHook getGuns() {
        return guns;
    }

    public SkillsHook getSkills() {
        return skills;
    }

    public HaloHook getHalos() {
        return halos;
    }
}
