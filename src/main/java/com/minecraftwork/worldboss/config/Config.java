package com.minecraftwork.worldboss.config;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.boss.BossType;
import com.minecraftwork.worldboss.player.CharacterChoice;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 全部配置的读取与兜底。
 *
 * <p>所有键名与 {@code config.yml} 一致；读取失败一律回退默认值，
 * 保证配置写错时插件仍能启动。</p>
 */
public final class Config {

    public record TierSettings(BossTier tier, int charsMin, int charsMax,
                               double baseHp, double baseDamage, int baseMinions,
                               int targetSeconds, double rewardMult,
                               double hpPerChar, double damagePerChar) {
    }

    public record PassiveSettings(String type, double value, double cap, int seconds,
                                  int maxStacks, double per10Blocks, int maxHealth,
                                  int capHealth, int armor) {
    }

    public record CharacterSettings(CharacterChoice choice, String gun, String bullet,
                                    int ammoStacks, PassiveSettings passive) {
    }

    public record BossSettings(BossType type, String name, String barColor,
                               int flightHeight, int abilityCooldown, int skullVolley,
                               double decayRadius, double chargeSpeed, double stompRadius,
                               int sonicRange, double sonicDamage, double darknessRadius,
                               String minion) {
    }

    public record RewardSettings(int medals, int xpLevels) {
    }

    public record ShopItem(String id, Material material, int amount, int price, int weeklyLimit) {
    }

    private final WorldBossPlugin plugin;
    private FileConfiguration raw;

    private final Map<BossTier, TierSettings> tiers = new EnumMap<>(BossTier.class);
    private final Map<CharacterChoice, CharacterSettings> characters = new EnumMap<>(CharacterChoice.class);
    private final Map<BossType, BossSettings> bosses = new EnumMap<>(BossType.class);
    private final List<ShopItem> shopItems = new ArrayList<>();
    private final List<String> blockCommands = new ArrayList<>();

    private RewardSettings participation = new RewardSettings(1, 1);
    private final Map<Integer, RewardSettings> personal = new LinkedHashMap<>();
    private RewardSettings team = new RewardSettings(1, 1);
    private final Map<Integer, RewardSettings> weekly = new LinkedHashMap<>();
    private String xpMode = "levels";

    public Config(WorldBossPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.saveDefaultConfig();
        plugin.reloadConfig();
        this.raw = plugin.getConfig();
        tiers.clear();
        characters.clear();
        bosses.clear();
        shopItems.clear();
        blockCommands.clear();
        personal.clear();
        weekly.clear();

        for (BossTier tier : BossTier.values()) {
            ConfigurationSection section = raw.getConfigurationSection("tiers." + tier.id());
            int min = section == null ? Math.max(1, tier.level() - 1) : section.getInt("chars-min", tier.level());
            int max = section == null ? Math.min(3, tier.level()) : section.getInt("chars-max", tier.level());
            int target = section == null ? 300 + tier.level() * 100 : section.getInt("target-seconds", 300);
            tiers.put(tier, new TierSettings(
                    tier,
                    Math.max(1, Math.min(3, min)),
                    Math.max(1, Math.min(3, Math.max(min, max))),
                    section == null ? 6000.0D * tier.level() : section.getDouble("base-hp", 6000.0D * tier.level()),
                    section == null ? 10.0D + 6.0D * tier.level() : section.getDouble("base-damage", 10.0D + 6.0D * tier.level()),
                    section == null ? tier.level() : section.getInt("base-minions", tier.level()),
                    Math.max(30, target),
                    section == null ? 1.0D : section.getDouble("reward-mult", 1.0D),
                    section == null ? 0.22D : section.getDouble("hp-per-char", 0.22D),
                    section == null ? 0.08D : section.getDouble("damage-per-char", 0.08D)));
        }

        for (CharacterChoice choice : CharacterChoice.values()) {
            ConfigurationSection section = raw.getConfigurationSection("characters." + choice.id());
            String gun = section == null ? choice.gun() : section.getString("gun", choice.gun());
            String bullet = section == null ? choice.bullet() : section.getString("bullet", choice.bullet());
            int ammo = section == null ? 6 : section.getInt("ammo-stacks", 6);
            ConfigurationSection passive = section == null ? null : section.getConfigurationSection("passive");
            String type = passive == null ? defaultPassiveType(choice) : passive.getString("type", defaultPassiveType(choice));
            characters.put(choice, new CharacterSettings(
                    choice, gun, bullet, Math.max(1, ammo),
                    passive == null ? defaultPassive(choice) : readPassive(type, passive)));
        }

        for (BossType type : BossType.values()) {
            ConfigurationSection section = raw.getConfigurationSection("bosses." + type.id());
            String name = section == null ? type.defaultName() : section.getString("name", type.defaultName());
            bosses.put(type, new BossSettings(
                    type, name, section == null ? "PURPLE" : section.getString("bar-color", "PURPLE"),
                    Math.max(1, section == null ? 5 : section.getInt("flight-height", 5)),
                    Math.max(2, section == null ? 10 : section.getInt("ability-cooldown", 10)),
                    Math.max(1, section == null ? 3 : section.getInt("skull-volley", 3)),
                    section == null ? 8.0D : section.getDouble("decay-radius", 8.0D),
                    section == null ? 1.15D : section.getDouble("charge-speed", 1.15D),
                    section == null ? 4.5D : section.getDouble("stomp-radius", 4.5D),
                    section == null ? 20 : section.getInt("sonic-range", 20),
                    section == null ? 14.0D : section.getDouble("sonic-damage", 14.0D),
                    section == null ? 12.0D : section.getDouble("darkness-radius", 12.0D),
                    section == null ? defaultMinion(type) : section.getString("minion", defaultMinion(type))));
        }

        ConfigurationSection rewards = raw.getConfigurationSection("rewards");
        if (rewards != null) {
            xpMode = rewards.getString("xp-mode", "levels");
            participation = readReward(rewards.getConfigurationSection("participation"), 1, 1);
            team = readReward(rewards.getConfigurationSection("team"), 1, 1);
            ConfigurationSection personalSection = rewards.getConfigurationSection("personal");
            if (personalSection != null) {
                for (String key : personalSection.getKeys(false)) {
                    try {
                        int rank = Integer.parseInt(key);
                        personal.put(rank, readReward(personalSection.getConfigurationSection(key), 1, 1));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            ConfigurationSection weeklySection = rewards.getConfigurationSection("weekly");
            if (weeklySection != null) {
                for (String key : weeklySection.getKeys(false)) {
                    try {
                        int rank = Integer.parseInt(key);
                        weekly.put(rank, readReward(weeklySection.getConfigurationSection(key), 1, 1));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        if (personal.isEmpty()) {
            personal.put(1, new RewardSettings(2, 3));
            personal.put(2, new RewardSettings(1, 2));
            personal.put(3, new RewardSettings(1, 1));
        }
        if (weekly.isEmpty()) {
            weekly.put(1, new RewardSettings(3, 5));
            weekly.put(2, new RewardSettings(2, 3));
            weekly.put(3, new RewardSettings(1, 2));
        }

        ConfigurationSection shop = raw.getConfigurationSection("shop.items");
        if (shop != null) {
            for (String key : shop.getKeys(false)) {
                ConfigurationSection item = shop.getConfigurationSection(key);
                if (item == null) {
                    continue;
                }
                Material material = Material.matchMaterial(item.getString("material", key));
                if (material == null) {
                    plugin.getLogger().warning("Unknown shop material for " + key);
                    continue;
                }
                shopItems.add(new ShopItem(key, material,
                        Math.max(1, item.getInt("amount", 1)),
                        Math.max(1, item.getInt("price", 1)),
                        Math.max(0, item.getInt("weekly-limit", 1))));
            }
        }

        blockCommands.addAll(raw.getStringList("integration.block-commands"));
        if (blockCommands.isEmpty()) {
            blockCommands.addAll(List.of("home", "sethome", "delhome",
                    "tpa", "tpahere", "tpaccept", "tpyes", "accept",
                    "tpdeny", "tpno", "deny", "tpcancel", "back",
                    "spawn", "warp", "wild", "rtp",
                    "tpahereall", "tpauto", "tpaignore", "tpignore",
                    "tpblock", "tpablock", "tpatoggle"));
        }
    }

    private PassiveSettings readPassive(String type, ConfigurationSection section) {
        double value = section == null ? 0.0D : section.getDouble("value", 0.0D);
        double cap = section == null ? 0.0D : section.getDouble("cap", 0.0D);
        int seconds = section == null ? 5 : section.getInt("seconds", 5);
        int maxStacks = section == null ? 2 : section.getInt("max-stacks", 2);
        double per10 = section == null ? 0.02D : section.getDouble("per-10-blocks", 0.02D);
        int maxHealth = section == null ? 2 : section.getInt("max-health", 2);
        int capHealth = section == null ? 4 : section.getInt("cap-health", 4);
        int armor = section == null ? 2 : section.getInt("armor", 2);
        return new PassiveSettings(type, value, cap, seconds, maxStacks, per10, maxHealth, capHealth, armor);
    }

    private RewardSettings readReward(ConfigurationSection section, int medals, int levels) {
        if (section == null) {
            return new RewardSettings(medals, levels);
        }
        return new RewardSettings(Math.max(0, section.getInt("medals", medals)),
                Math.max(0, section.getInt("xp-levels", levels)));
    }

    private static String defaultPassiveType(CharacterChoice choice) {
        return switch (choice) {
            case HINA, SHIROKO, WAKAMO, CHERINO -> "damage";
            case NAGISA, MUTSUKI -> "vulnerability";
            case ARIS, SERIKA -> "distance-damage";
            case MIKA -> "kill-heal";
            case YUUKA, HOSHINO, SHUN -> "damage-reduction";
        };
    }

    private static PassiveSettings defaultPassive(CharacterChoice choice) {
        String type = defaultPassiveType(choice);
        return switch (choice) {
            case HINA, SHIROKO -> new PassiveSettings(type, 0.08D, 0.24D, 5, 2, 0.02D, 2, 4, 2);
            case WAKAMO -> new PassiveSettings(type, 0.09D, 0.27D, 5, 2, 0.02D, 2, 4, 2);
            case CHERINO -> new PassiveSettings(type, 0.06D, 0.18D, 5, 2, 0.02D, 2, 4, 2);
            case NAGISA, MUTSUKI -> new PassiveSettings(type, 0.05D, 0.0D, 5, 2, 0.02D, 2, 4, 2);
            case ARIS, SERIKA -> new PassiveSettings(type, 0.0D, 0.10D, 5, 2, 0.02D, 2, 4, 2);
            case MIKA -> new PassiveSettings(type, 0.04D, 0.0D, 5, 2, 0.02D, 2, 4, 2);
            case YUUKA, HOSHINO -> new PassiveSettings(type, 0.08D, 0.16D, 5, 2, 0.02D, 2, 4, 2);
            case SHUN -> new PassiveSettings(type, 0.06D, 0.16D, 5, 2, 0.02D, 1, 4, 1);
        };
    }

    private static String defaultMinion(BossType type) {
        return switch (type) {
            case WITHER -> "WITHER_SKELETON";
            case RAVAGER -> "PILLAGER";
            case WARDEN -> "HUSK";
        };
    }

    // ------------------------------------------------------------------
    // event
    // ------------------------------------------------------------------

    public boolean eventEnabled() {
        return raw.getBoolean("event.enabled", true);
    }

    public String dailyTime() {
        return raw.getString("event.daily-time", "20:30");
    }

    public double chance() {
        return raw.getDouble("event.chance", 0.6D);
    }

    public int minOnline() {
        return raw.getInt("event.min-online", 3);
    }

    public String worldName() {
        return raw.getString("event.world", "world");
    }

    public int spawnMinDistance() {
        return raw.getInt("event.spawn.min-distance", 300);
    }

    public int spawnMaxDistance() {
        return raw.getInt("event.spawn.max-distance", 800);
    }

    public int spawnBlacklistRadius() {
        return raw.getInt("event.spawn.blacklist-radius", 200);
    }

    public int spawnAttempts() {
        return raw.getInt("event.spawn.attempts", 10);
    }

    public int prepMinutes() {
        return raw.getInt("event.prep-minutes", 10);
    }

    public int fightTimeoutMinutes() {
        return raw.getInt("event.fight-timeout-minutes", 30);
    }

    public int lateJoinMinutes() {
        return raw.getInt("event.late-join-minutes", 5);
    }

    public int maxPlayers() {
        return Math.min(5, Math.max(1, raw.getInt("event.max-players", 5)));
    }

    public double enterRadius() {
        return raw.getDouble("event.radius.enter", 48.0D);
    }

    public double leaveRadius() {
        return raw.getDouble("event.radius.leave", 80.0D);
    }

    public int leaveTimeoutSeconds() {
        return raw.getInt("event.radius.leave-timeout-seconds", 600);
    }

    public boolean entryBlindness() {
        return raw.getBoolean("event.blindness.entry", true);
    }

    public int settleBlindnessTicks() {
        return raw.getInt("event.blindness.settle-ticks", 100);
    }

    public int reentryMax() {
        return Math.max(0, raw.getInt("event.reentry.max", 1));
    }

    public int selectionTimeoutSeconds() {
        return raw.getInt("event.selection-timeout-seconds", 30);
    }

    /** Delay after the last selector confirms before the fight starts. */
    public int readySeconds() {
        return Math.max(0, raw.getInt("event.ready-seconds", 5));
    }

    /** How long an empty fight stays alive for the one allowed re-entry. */
    public int emptyGraceSeconds() {
        return Math.max(0, raw.getInt("event.empty-grace-seconds", 60));
    }

    public double leashRadius() {
        return raw.getDouble("event.ai.leash-radius", 100.0D);
    }

    public int stuckSeconds() {
        return raw.getInt("event.ai.stuck-seconds", 5);
    }

    public boolean marker() {
        return raw.getBoolean("event.marker", true);
    }

    public ZoneId zone() {
        return com.minecraftwork.worldboss.util.TimeFormat.zone(
                raw.getString("weekly.timezone", "Asia/Shanghai"));
    }

    public String prefix() {
        return raw.getString("messages.prefix", "&8[&6讨伐&8] &7");
    }

    // ------------------------------------------------------------------
    // 其余分组
    // ------------------------------------------------------------------

    public TierSettings tier(BossTier tier) {
        return tiers.get(tier);
    }

    public CharacterSettings character(CharacterChoice choice) {
        return characters.get(choice);
    }

    public Map<CharacterChoice, CharacterSettings> characters() {
        return characters;
    }

    public BossSettings boss(BossType type) {
        return bosses.get(type);
    }

    /** Normalized armor base: NETHERITE / DIAMOND / IRON. */
    public String armorName() {
        String value = raw.getString("loadout.armor", "NETHERITE").toUpperCase(Locale.ROOT);
        // v1 configs used DIAMOND by default. Upgrade the old default in memory so
        // existing servers get the survivable netherite loadout without editing.
        if (raw.getInt("config-version", 1) < 2
                && (value.equals("DIAMOND") || value.equals("IRON"))) {
            return "NETHERITE";
        }
        if (!value.equals("NETHERITE") && !value.equals("DIAMOND") && !value.equals("IRON")) {
            return "NETHERITE";
        }
        return value;
    }

    public int protectionLevel() {
        return Math.max(0, Math.min(4, raw.getInt("loadout.protection-level", 4)));
    }

    public int featherFallingLevel() {
        return Math.max(0, Math.min(4, raw.getInt("loadout.feather-falling-level", 4)));
    }

    public boolean armorUnbreakable() {
        return raw.getBoolean("loadout.unbreakable", true);
    }

    public Material foodMaterial() {
        Material material = Material.matchMaterial(raw.getString("loadout.food", "COOKED_BEEF"));
        return material == null ? Material.COOKED_BEEF : material;
    }

    public int foodAmount() {
        return Math.max(0, raw.getInt("loadout.food-amount", 16));
    }

    public int goldenApples() {
        return Math.max(0, raw.getInt("loadout.golden-apples", 1));
    }

    /** Resistance amplifier level (1 = Resistance I); 0 disables. */
    public int resistanceLevel() {
        int configured = raw.getInt("loadout.effects.resistance-level", 2);
        if (raw.getInt("config-version", 1) < 2) {
            configured = Math.max(2, configured);
        }
        return Math.max(0, configured);
    }

    /** Regeneration amplifier level (1 = Regeneration I); 0 disables. */
    public int regenerationLevel() {
        return Math.max(0, raw.getInt("loadout.effects.regeneration-level", 1));
    }

    /** Absorption amplifier level (1 = Absorption I); 0 disables. */
    public int absorptionLevel() {
        return Math.max(0, raw.getInt("loadout.effects.absorption-level", 1));
    }

    /** Health Boost amplifier level (1 = Health Boost I); 0 disables. */
    public int healthBoostLevel() {
        return Math.max(0, raw.getInt("loadout.effects.health-boost-level", 1));
    }

    /** Global multiplier applied to boss melee / ability damage. */
    public double bossDamageMultiplier() {
        return Math.max(0.1D, raw.getDouble("event.boss-damage-multiplier", 0.8D));
    }

    public boolean tagEventItems() {
        return raw.getBoolean("loadout.tag-event-items", true);
    }

    public RewardSettings participation() {
        return participation;
    }

    public RewardSettings personal(int rank) {
        return personal.getOrDefault(rank, new RewardSettings(0, 0));
    }

    public RewardSettings team() {
        return team;
    }

    public RewardSettings weekly(int rank) {
        return weekly.getOrDefault(rank, new RewardSettings(0, 0));
    }

    public String xpMode() {
        return xpMode;
    }

    public int historySize() {
        return raw.getInt("rewards.inbox.history-size", 20);
    }

    public Material medalMaterial() {
        Material material = Material.matchMaterial(raw.getString("shop.medal-item", "NETHER_STAR"));
        return material == null ? Material.NETHER_STAR : material;
    }

    public String medalName() {
        return raw.getString("shop.medal-name", "&6讨伐勋章");
    }

    public List<ShopItem> shopItems() {
        return new ArrayList<>(shopItems);
    }

    public String weeklyDay() {
        return raw.getString("weekly.day", "MONDAY");
    }

    public String weeklyTime() {
        return raw.getString("weekly.time", "00:05");
    }

    public double scoreShareWeight() {
        return raw.getDouble("weekly.score.share-weight", 100.0D);
    }

    public double scoreTimeBonus() {
        return raw.getDouble("weekly.score.time-bonus", 20.0D);
    }

    public List<String> blockCommands() {
        return new ArrayList<>(blockCommands);
    }

    public boolean protectNamedEntities() {
        return raw.getBoolean("integration.protect-named-entities", true);
    }

    public boolean resetSkills() {
        return raw.getBoolean("integration.reset-skills", true);
    }

    public boolean halo() {
        return raw.getBoolean("integration.halo", true);
    }

    public String describe() {
        return "WorldBoss " + plugin.getDescription().getVersion()
                + " | event=" + eventEnabled()
                + " daily=" + dailyTime()
                + " chance=" + String.format(Locale.ROOT, "%.2f", chance())
                + " minOnline=" + minOnline()
                + " bosses=" + BossType.ids()
                + " tiers=" + tiers.size()
                + " shopItems=" + shopItems.size();
    }

    /** 供脚本 / 调试读取原始 YAML（只读用途）。 */
    public FileConfiguration raw() {
        return raw;
    }

    public File dataFolder() {
        return plugin.getDataFolder();
    }
}
