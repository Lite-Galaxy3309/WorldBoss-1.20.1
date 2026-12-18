package com.minecraftwork.worldboss.command;

import com.minecraftwork.worldboss.WorldBossPlugin;
import com.minecraftwork.worldboss.boss.BossType;
import com.minecraftwork.worldboss.config.BossTier;
import com.minecraftwork.worldboss.player.CharacterChoice;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** /wb command and tab completion. */
public final class WbCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of(
            "choose", "confirm", "leave", "mail", "history", "shop", "top",
            "status", "start", "spawn", "stop", "roll", "reload", "restore", "help");

    private final WorldBossPlugin plugin;

    public WbCommand(WorldBossPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            help(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        try {
            switch (sub) {
                case "choose" -> choose(sender, args);
                case "confirm" -> confirm(sender);
                case "leave" -> leave(sender, args);
                case "mail" -> mail(sender);
                case "history" -> history(sender);
                case "shop" -> shop(sender);
                case "top" -> top(sender, args);
                case "status" -> plugin.getEvents().sendStatus(sender);
                case "start" -> start(sender);
                case "spawn" -> spawn(sender, args);
                case "stop" -> stop(sender);
                case "roll" -> roll(sender);
                case "reload" -> reload(sender);
                case "restore" -> restore(sender, args);
                case "help" -> help(sender);
                default -> help(sender);
            }
        } catch (RuntimeException exception) {
            plugin.msg(sender, "&c命令执行失败：" + exception.getMessage());
            plugin.getLogger().warning("Command /wb " + sub + " failed: " + exception);
        }
        return true;
    }

    private void choose(CommandSender sender, String[] args) {
        Player player = player(sender);
        if (player == null) {
            return;
        }
        if (args.length < 2) {
            plugin.msg(player, "&e用法：&f/wb choose <hina|nagisa|aris|mika|yuuka>");
            return;
        }
        CharacterChoice choice = CharacterChoice.parse(args[1]);
        if (choice == null) {
            plugin.msg(player, "&c未知角色：&f" + args[1]);
            return;
        }
        plugin.getParticipants().choose(player, choice);
    }

    private void confirm(CommandSender sender) {
        Player player = player(sender);
        if (player != null) {
            plugin.getParticipants().confirm(player);
        }
    }

    private void leave(CommandSender sender, String[] args) {
        if (args.length >= 2) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                plugin.msg(sender, "&c玩家必须在线；离线玩家的托管会在上线时自动还原。");
                return;
            }
            if (!target.equals(sender) && !requireAdmin(sender)) {
                return;
            }
            plugin.getParticipants().leave(target, target.equals(sender) ? "主动退出" : "管理员协助退出");
            plugin.msg(sender, "&a已处理 &f" + target.getName() + "&a 的退出。");
            return;
        }
        Player player = player(sender);
        if (player != null) {
            plugin.getParticipants().leave(player, "主动退出");
        }
    }

    private void mail(CommandSender sender) {
        Player player = player(sender);
        if (player != null) {
            plugin.getRewards().openMail(player);
        }
    }

    private void history(CommandSender sender) {
        Player player = player(sender);
        if (player != null) {
            plugin.getRewards().openHistory(player);
        }
    }

    private void shop(CommandSender sender) {
        Player player = player(sender);
        if (player != null) {
            plugin.getShopMenu().open(player, 0);
        }
    }

    private void top(CommandSender sender, String[] args) {
        Player player = player(sender);
        if (player == null) {
            return;
        }
        String scope = "weekly";
        String metric = "damage";
        if (args.length >= 2) {
            String value = args[1].toLowerCase(Locale.ROOT);
            if (value.equals("all") || value.equals("total")) {
                scope = "all";
            }
        }
        if (args.length >= 3 && args[2].equalsIgnoreCase("time")) {
            metric = "time";
        }
        plugin.getLeaderboardMenu().open(player, 0, scope, metric);
    }

    private void spawn(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length < 2) {
            plugin.msg(sender, "&e用法：&f/wb spawn <wither|ravager|warden> <I|II|III>");
            return;
        }
        BossType type = BossType.parse(args[1]);
        if (type == null) {
            plugin.msg(sender, "&c未知 Boss：&f" + args[1] + "&c（可用：wither / ravager / warden）");
            return;
        }
        BossTier tier = args.length >= 3 ? BossTier.parse(args[2]) : BossTier.I;
        if (tier == null) {
            plugin.msg(sender, "&c未知强度：&f" + args[2] + "&c（可用：I / II / III）");
            return;
        }
        plugin.getEvents().spawn(type, tier, sender);
    }

    private void stop(CommandSender sender) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (!plugin.getEvents().isActive()) {
            plugin.msg(sender, "&7当前没有进行中的事件。");
            return;
        }
        plugin.getEvents().cancel("管理员停止", true);
        plugin.msg(sender, "&a已停止当前事件。");
    }

    /** Force the fight to start now (bypasses the all-selectors-ready countdown). */
    private void start(CommandSender sender) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (plugin.getEvents().session() == null) {
            plugin.msg(sender, "&7当前没有事件。");
            return;
        }
        if (plugin.getEvents().state() == com.minecraftwork.worldboss.event.EventState.ANNOUNCED) {
            if (plugin.getEvents().session().participantCount() == 0) {
                plugin.msg(sender, "&e还没有参与者。先让玩家进入 48 格，选人并 /wb confirm。");
                return;
            }
            plugin.getEvents().beginFight();
            if (plugin.getEvents().state() == com.minecraftwork.worldboss.event.EventState.FIGHT) {
                plugin.msg(sender, "&a已强制开战。");
            } else {
                plugin.msg(sender, "&c开战失败，详见控制台。");
            }
            return;
        }
        if (plugin.getEvents().state() == com.minecraftwork.worldboss.event.EventState.FIGHT) {
            boolean activated = plugin.getBossManager().activate(plugin.getEvents().session());
            plugin.msg(sender, activated ? "&aBoss 已重新激活。"
                    : "&cBoss 激活失败，详见控制台。");
            return;
        }
        plugin.msg(sender, "&7当前状态不能开战：" + plugin.getEvents().state());
    }

    private void roll(CommandSender sender) {
        if (requireAdmin(sender)) {
            plugin.getEvents().forceRoll(sender);
        }
    }

    private void reload(CommandSender sender) {
        if (!requireAdmin(sender)) {
            return;
        }
        plugin.reloadEverything();
        plugin.msg(sender, "&a配置已重载。");
        plugin.msg(sender, "&7" + plugin.config().describe());
    }

    private void restore(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length < 2) {
            plugin.msg(sender, "&e用法：&f/wb restore <玩家>");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.msg(sender, "&c玩家必须在线（离线玩家会在上线时自动还原）。");
            return;
        }
        boolean restored = plugin.getEscrow().restore(target);
        plugin.getPassives().remove(target);
        plugin.resetGuns(target);
        plugin.msg(sender, restored ? "&a已还原 " + target.getName() + " 的物品栏。"
                : "&e" + target.getName() + " 没有托管记录。");
    }

    private void help(CommandSender sender) {
        plugin.msg(sender, "&6WorldBoss &7命令：");
        plugin.msg(sender, "&f/wb choose <角色> &7选择角色（也可点击聊天栏）");
        plugin.msg(sender, "&f/wb confirm &7确认选择 / &f/wb leave &7退出");
        plugin.msg(sender, "&f/wb mail &7奖励邮箱 / &f/wb history &7领取历史");
        plugin.msg(sender, "&f/wb shop &7勋章商店 / &f/wb top [weekly|all] [damage|time]");
        plugin.msg(sender, "&f/wb status &7当前事件状态");
        if (sender.hasPermission("worldboss.admin")) {
            plugin.msg(sender, "&c管理：&f/wb start &7立即开战（不等倒计时）");
            plugin.msg(sender, "&c管理：&f/wb leave <玩家> &7强制某玩家退出并还原");
            plugin.msg(sender, "&c管理：&f/wb spawn <wither|ravager|warden> <I|II|III>");
            plugin.msg(sender, "&c管理：&f/wb stop&7 / &f/wb roll&7 / &f/wb reload&7 / &f/wb restore <玩家>");
        }
        plugin.msg(sender, "&8别名：/worldboss /boss");
    }

    private Player player(CommandSender sender) {
        if (sender instanceof Player player) {
            return player;
        }
        plugin.msg(sender, "&c该命令只能由玩家执行。");
        return null;
    }

    private boolean requireAdmin(CommandSender sender) {
        if (sender.hasPermission("worldboss.admin")) {
            return true;
        }
        plugin.msg(sender, "&c你没有权限。");
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(SUBCOMMANDS, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("choose") && args.length == 2) {
            return filter(CharacterChoice.ids(), args[1]);
        }
        if (sub.equals("spawn")) {
            if (args.length == 2) {
                return filter(BossType.ids(), args[1]);
            }
            if (args.length == 3) {
                return filter(List.of("I", "II", "III"), args[2]);
            }
        }
        if (sub.equals("top")) {
            if (args.length == 2) {
                return filter(List.of("weekly", "all"), args[1]);
            }
            if (args.length == 3) {
                return filter(List.of("damage", "time"), args[2]);
            }
        }
        if (sub.equals("restore") && args.length == 2) {
            List<String> names = new ArrayList<>();
            Bukkit.getOnlinePlayers().forEach(player -> names.add(player.getName()));
            return filter(names, args[1]);
        }
        if (sub.equals("leave") && args.length == 2) {
            List<String> names = new ArrayList<>();
            Bukkit.getOnlinePlayers().forEach(player -> names.add(player.getName()));
            return filter(names, args[1]);
        }
        return Collections.emptyList();
    }

    private List<String> filter(List<String> candidates, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String candidate : candidates) {
            if (candidate.toLowerCase(Locale.ROOT).startsWith(lower)) {
                result.add(candidate);
            }
        }
        return result;
    }
}
