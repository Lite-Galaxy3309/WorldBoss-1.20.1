# WorldBoss · 世界 Boss（Paper 1.20.1）

> 第一版三个 Boss：**凋零（离地五格）** / **劫掠兽** / **循声守卫**。
> 纯原版生物 + 插件技能，无自定义模型 / 资源包。
> 事件、物品栏托管、角色套装、奖励邮箱、勋章商店、周榜全部内置。
> 目标服务端：Paper 1.20.1，Java 21+（与 GunSystem 一致）。

---

## 1. 快速安装

1. 构建（或直接使用 `target/WorldBoss-1.0.0.jar`）：

   ```bat
   scripts\build-worldboss.cmd
   ```

   - JDK：`C:\Program Files\Java\jdk-21.0.12.1`
   - Maven：`tools\maven\apache-maven-3.10.0\bin\mvn.cmd`
   - 本地仓库：`tools\repos\m2repo`
   - 产物：`plugins\WorldBoss-1.20.1\target\WorldBoss-1.0.0.jar`

2. 把 jar 放进 `server/plugins/`，重启服务器。

3. 软依赖（全部可选，装了才启用对应功能）：

   | 插件 | 作用 |
   |---|---|
   | **GunSystem** | 角色枪 + 弹药（hina/nagisa/aris/mika/yuuka） |
   | **BlueArchiveSkills** | EX 技能；入场自动清空 EX 冷却 |
   | **BlueArchiveHalo / BlueArchiveHaloParticles** | 按所选角色切换光环，离场还原（两个插件名都支持） |
   | **EntityCleaner** | Boss / 小怪有自定义名，会被命名实体规则保护 |
   | **SimpleHomes / SimpleTpa** | 事件内拦截 `/home` `/tpa` 等命令 |
   | **Guide** | 第一版未接菜单入口（预留 `integration.guide-menu-button`） |
   | ProtocolLib | 不需要 |

4. 首次启动会生成：

   ```
   plugins/WorldBoss/
   ├─ config.yml
   ├─ state.yml
   ├─ escrow/<uuid>.yml      # 托管快照
   ├─ rewards/<uuid>.yml     # 奖励邮箱
   ├─ shop/<uuid>.yml        # 商店周限购
   ├─ results/<eventId>.yml  # 单场结果
   ├─ weekly/<weekId>.yml    # 周榜归档
   └─ audit.log
   ```

---

## 2. 三个 Boss 的机制

所有 Boss 都是原版生物基底，带自定义技能循环、阶段、护盾、小怪与脱困。
血量使用“有效血量”：内部按 1.20.1 的 1024 上限压缩，BossBar / ActionBar /
排行榜显示的都是有效数字，玩家看到的伤害数字也是有效伤害。

### 2.1 凋零 · 虚空之翼（Wither）

- **核心限制：离地最多五格**（`bosses.wither.flight-height: 5`）。
  每 10 tick 检查脚下地面高度，超过上限就压回 `地面 + 5`，并把向上速度清零。
  这样地面角色、近战和枪械都能正常参与。
- 技能循环（默认 10 秒一次）：
  1. **三连凋零之首**：向最近的参与者各射一枚凋零之首（不点火、不破坏地形）。
  2. **凋零领域**：范围凋零 + 缓慢，黑色粒子。
  3. **俯冲**：瞬移到目标上方（仍在五格限制内）并砸地，范围伤害 + 击退。
- 半血：进入狂暴（移速 +20%，技能冷却 -20%）；II 及以上召唤一波增援；
  III 在 70% / 40% 各开一次 3 秒护盾（护盾期间伤害被取消）。
- 原版凋零半血的无敌阶段会被持续清零，避免卡无敌。

### 2.2 劫掠兽 · 破城者（Ravager）

- 地面型，技能循环：
  1. **冲锋**：红色粒子预警，随后向目标冲锋 1.6 秒，命中造成伤害 + 击退。
  2. **践踏**：半径 4.5 的 AoE 伤害 + 向上击退。
  3. **咆哮**：半径 12 的缓慢 + 虚弱，播放原版咆哮动画。
- 半血狂暴；II 及以上召唤劫掠者增援；III 有两次护盾。

### 2.3 循声守卫 · 深渊回响（Warden）

- 远程型，技能循环：
  1. **音波炮**：沿视线发射 20 格，命中第一个参与者，伤害 + 击退 + 缓慢。
  2. **黑暗脉冲**：半径 12 的黑暗 + 缓慢（不造成伤害）。
  3. **近身重击**：半径 4.5 的 AoE 伤害 + 击退。
- 每 10 tick 用 `setAnger` 锁住最近参与者，避免跑去追村民 / 铁傀儡。
- 半血狂暴；II 及以上召唤增援；III 有两次护盾。

### 2.4 通用数值

```
hp     = baseHp[tier]   × clamp(1 + 0.22 × (totalChars - minChars), 1.0, 3.0)
damage = baseDamage[tier] × clamp(1 + 0.08 × (totalChars - minChars), 1.0, 2.0)
minions = baseMinions[tier] + floor((totalChars - minChars) / 4)，上限 8
```

- 开战时锁定；补位不重算。
- 小怪血量 = Boss 内部血量 × 0.35，伤害 = Boss 伤害 × 0.4。
- 默认 `base-hp`：I 6000 / II 15000 / III 30000；可在 `config.yml` 里按实测调。
- 默认 `target-seconds`：300 / 420 / 600（团队速通奖励线）。

---

## 3. 事件流程

```
IDLE
 └─ 每天 20:30 判定（60% / 在线 ≥3 / 当日未开）
     ↓
ANNOUNCED   10 分钟准备期；Boss 休眠；广播坐标；进入 48 格开始选人
     ↓ 在场玩家全部选完 + 5 秒倒计时（或 /wb start）
FIGHT       最多 30 分钟；开战后 5 分钟内可补位；最多 5 人
     ↓ Boss 死亡 / 超时 / 全员离场 / 管理员停止
SETTLE（5 秒失明结算） / CANCEL
     ↓
RESTORE     逐个还原物品栏
     ↓
IDLE
```

### 玩家流程

1. 进入 48 格 → 失明 + 聊天栏可点击选项：
   ```
   [选择 日奈] [选择 渚] [选择 爱丽丝] [选择 未花] [选择 优香]
   [确认] [退出]
   ```
2. 强度 I 选 1–2 名；II 选 2–3 名；III 必须 3 名。
3. 确认 → 快照并清空原物品栏 → 发角色枪 / 弹药 / 保护合金套装 / 食物 → 上被动 →
   失明立即解除；等**所有在场选人者**都确认后，再等 5 秒开战（`/wb start` 可立即开战）。
4. 离开 80 格 10 分钟自动退出；死亡后本场只有 1 次再进机会；第 2 次死亡仍然还原物品栏。
5. 击杀 → 5 秒失明结算 → 广播伤害榜 → 奖励进邮箱 → 还原物品栏。

### 事件内的保护（用户要求）

- **Boss 不能破坏方块**：
  - 凋零之首 / 爆炸的 `EntityExplodeEvent` 清空方块列表并 `yield=0`；
  - 凋零吃方块（`EntityChangeBlockEvent`）取消；
  - 事件范围内点火、方块爆炸也取消。
- **玩家不能放置 / 挖掘方块**：
  - 参与者在事件内全程禁止；
  - 任何玩家在事件范围（80 格）内、事件进行中也被禁止；
  - 水桶 / 岩浆桶、展示框、盔甲架一并拦截。
- 参与者还不能：丢弃物品、打开容器 / 末影箱、拾取地面物品、使用 `/home` `/sethome`
  `/tpa` `/tpaccept` `/back` `/spawn` `/warp` 等（`integration.block-commands` 可配）。
- 事件内 PvP 关闭；非参与者不能对 Boss 造成伤害，Boss 也不会攻击非参与者。

---

## 4. 命令与权限

| 命令 | 说明 | 权限 |
|---|---|---|
| `/wb choose <hina\|nagisa\|aris\|mika\|yuuka>` | 选择角色 | `worldboss.use` |
| `/wb confirm` | 确认选择 | `worldboss.use` |
| `/wb leave` | 退出选人 / 退出事件 | `worldboss.use` |
| `/wb leave <玩家>` | 管理员强制某玩家退出并还原 | `worldboss.admin` |
| `/wb mail` | 奖励邮箱 | `worldboss.use` |
| `/wb history` | 领取历史 | `worldboss.use` |
| `/wb shop` | 勋章商店 | `worldboss.use` |
| `/wb top [weekly\|all] [damage\|time]` | 排行榜 | `worldboss.use` |
| `/wb status` | 当前事件状态 | `worldboss.use` |
| `/wb spawn <wither\|ravager\|warden> <I\|II\|III>` | 手动开启 | `worldboss.admin` |
| `/wb start` | 跳过选人倒计时，立即开战 | `worldboss.admin` |
| `/wb stop` | 强制取消 | `worldboss.admin` |
| `/wb roll` | 立即随机判定一场 | `worldboss.admin` |
| `/wb reload` | 重载配置 | `worldboss.admin` |
| `/wb restore <玩家>` | 手动还原托管 | `worldboss.admin` |

别名：`/worldboss`、`/boss`。

> 人工测试建议：
> ```
> /wb spawn wither I
> /wb spawn ravager II
> /wb spawn warden III
> ```
> 分别验证飞行高度、冲锋/践踏、音波/黑暗，以及事件结束后的物品栏还原。

---

## 5. 角色与被动

| 角色 | 枪（GunSystem） | 被动 |
|---|---|---|
| 日奈 | `hina` The End: Destroyer | 造成伤害 +8% |
| 渚 | `nagisa` Royal Blend | 命中使目标易伤 +5%，5 秒，最多 2 层（全队共享） |
| 爱丽丝 | `aris` Sword of Light | 距目标每 10 格伤害 +2%，最多 +10% |
| 未花 | `mika` Quis ut Deus | 击杀回复 4% 最大生命；最大生命 +2 |
| 优香 | `yuuka` Logic & Reason | 受到伤害 -8%；护甲 +2 |
| 白子 | `shiroko` WHITE FANG | 造成伤害 +8% |
| 芹香 | `serika` SENTINEL | 距目标每 10 格伤害 +2%，最多 +10% |
| 睦月 | `mutsuki` MRS. CROSSBOW | 命中使目标易伤 +5%，5 秒，最多 2 层 |
| 星野 | `hoshino` EYE OF THE STORM | 受到伤害 -8%；护甲 +2 |
| 若藻 | `wakamo` CRIMSON CALAMITY | 造成伤害 +9% |
| 切里诺 | `cherino` RED WINTER | 造成伤害 +6% |
| 瞬 | `shun` DRUNKEN FIST | 受到伤害 -6%；护甲 +1 |

- 被动只作用于本人；伤害类挂在 `EntityDamageByEntityEvent`（GunSystem 不走攻击力属性）。
- 属性修饰符使用唯一 UUID，退出时精确移除；最大生命变化时先加后回满、退出先移除再 clamp。
- **参与者默认获得抗性提升 II + 生命恢复 I + 伤害吸收 I + 生命提升 I**，
  配置在 `loadout.effects`；离场时移除，入场前已有的同名效果按剩余时间还原。
- 事件套装：角色枪放快捷栏 0–2，弹药 6 组/角色，**下界合金保护 IV 四件套**
  （靴子额外摔落保护 IV、Unbreakable），16 个熟牛肉 + 1 个金苹果；
  全部带 `worldboss:event_item` PDC 便于排查。旧配置里的 `DIAMOND` / `IRON`
  会在 `config-version < 2` 时自动按 `NETHERITE` 处理，不需要手改配置。

---

## 6. 奖励 / 邮箱 / 商店 / 周榜

- **奖励只有两种**：讨伐勋章（NETHER_STAR + PDC）和原版经验。
- 单场基础奖项（勋章不乘强度系数，经验乘 `tiers.<tier>.reward-mult`）：

  | 奖项 | 勋章 | 基础经验 | I (×1.0) | II (×1.5) | III (×2.0) |
  |---|---|---|---|---|---|
  | 参与奖 | 1 | 1 级 | 1 级 | 2 级 | 2 级 |
  | 个人第 1 | 2 | 3 级 | 3 级 | 5 级 | 6 级 |
  | 个人第 2 | 1 | 2 级 | 2 级 | 3 级 | 4 级 |
  | 个人第 3 | 1 | 1 级 | 1 级 | 2 级 | 2 级 |
  | 团队速通（用时 ≤ 目标秒数） | 1 | 1 级 | 1 级 | 2 级 | 2 级 |

- 单场勋章上限：参与 1 + 个人最高 2 + 团队 1 = **4 枚**；第 2/3 名最多 3 枚。
- 团队速通目标秒数：I 300 / II 420 / III 600（`tiers.*.target-seconds`）。
- 奖励先进入 `rewards/<uuid>.yml`；登录只发可点击消息，**不自动打开**。
- 邮箱 54 格、45 条/页；点击条目或“领取”领取；“全部领取”整单模拟背包；
  背包放不下则整单拒绝并保留。
- 历史页保留最近 20 条已领取；排行榜分本周/总榜、伤害/用时；头颅离线可用。
- 勋章商店只卖原版物品（金苹果、钻石、绿宝石、下界合金锭、潜影壳、图腾、鞘翅、
  经验瓶、命名牌），按 ISO 周限购。
- **勋章不能用于任何合成配方**：合成台、玩家 2×2、锻造台、自定义 CraftItemEvent 全部拦截；
  **也不能作为信标支付**（点击/Shift/数字键/拖拽全拦）。普通原版下界之星不受影响。
- 周榜：ISO 周，周一 00:05（Asia/Shanghai）结算；服务器不在线则下次启动补结算；
  0 场成功击杀只写 `settled: true`，不广播不发奖；前 3 名勋章 3/2/1 + 经验 5/3/2 级。

---

## 7. 配置要点

完整键见 `src/main/resources/config.yml`。最常改的：

```yaml
event:
  daily-time: "20:30"     # 每日判定时间
  chance: 0.6             # 判定概率
  min-online: 3
  prep-minutes: 10
  fight-timeout-minutes: 30
  late-join-minutes: 5
  max-players: 5
  radius: { enter: 48, leave: 80, leave-timeout-seconds: 600 }
  blindness: { entry: true, settle-ticks: 100 }
  reentry: { max: 1 }
  ready-seconds: 5           # 全员选完后的开战倒计时
  empty-grace-seconds: 60    # 全员死亡后保留再进的时间

tiers:
  I:   { base-hp: 6000,  base-damage: 10, base-minions: 1, target-seconds: 300 }
  II:  { base-hp: 15000, base-damage: 16, base-minions: 3, target-seconds: 420 }
  III: { base-hp: 30000, base-damage: 22, base-minions: 5, target-seconds: 600 }

bosses:
  wither:
    flight-height: 5       # 用户要求：离地不超过五格
    ability-cooldown: 10
    skull-volley: 3
  ravager:
    ability-cooldown: 9
    charge-speed: 1.15
    stomp-radius: 4.5
  warden:
    ability-cooldown: 8
    sonic-range: 20
    sonic-damage: 14
    darkness-radius: 12
```

- 强度血量/伤害按总角色数缩放，`hp-per-char` / `damage-per-char` 可调。
- `loadout.effects.resistance-level` / `regeneration-level` / `absorption-level` /
  `health-boost-level`：参与者默认效果等级，0 关闭。
- `loadout.armor` 支持 `NETHERITE` / `DIAMOND` / `IRON`；旧配置（无 `config-version: 2`）
  的钻石/铁会自动按合金处理。
- `loadout.protection-level`（默认 4）和 `loadout.feather-falling-level`（默认 4）
  控制事件护甲附魔。
- `event.boss-damage-multiplier`（默认 0.8）统一缩放 Boss 近战与技能伤害；
  觉得还是疼可以继续调到 0.7，觉得太软就调回 1.0。
- `integration.block-commands` 控制事件内禁用的命令前缀。
- `integration.reset-skills` / `halo` 可关掉对应软依赖。
- 改完执行 `/wb reload`；正在进行的战斗数值不会重算（避免刷血）。

---

## 8. 数据与崩溃恢复

- **托管快照**：进入前写 `escrow/<uuid>.yml`（base64，临时文件 + 原子重命名），
  写盘失败直接中止进入，绝不改背包。
- **还原**：整包覆盖（41 格 + 光标），然后删除文件；不逐件追踪事件物品。
- **崩溃 / 强杀**：启动扫描 escrow；在线立即还原，离线在 `PlayerJoinEvent` 还原；
  损坏文件改名 `*.corrupt`，不覆盖玩家当前背包。
- **事件中断**：启动时删除残留的 Boss / 小怪实体（PDC 标记），避免上一场凋零继续拆家。
- **第 2 次死亡**：仍然还原（禁止再进 ≠ 不还原）；物品栏在重生时还原，避免被死亡清空覆盖。
- 所有领取/发放/购买写 `audit.log`。

---

## 9. 已知限制 / 备注

- 需要 **Java 21+**（因为编译期软依赖 GunSystem 是 Java 21；Paper 1.20.1 本身支持 17+）。
- 凋零使用原版 BossBar（Paper 没有隐藏原版凋零血条的 API），Ravager / Warden 使用插件创建的 BossBar。
- 有效血量内部压缩到 1024；实际扣血按比例缩放，排行榜记录玩家看到的原始伤害。
- 周结算只补结算“上一周”；如果服务器连续停服多周，中间周不会逐周补写归档。
- 不接 Guide 菜单入口（第一版按 spec 跳过）；`integration.guide-menu-button` 预留。
- 不做独立副本 / 多 Boss 轮换 / 多阶段变身 / 资源包模型。
- 事件范围内禁止方块改动会影响围观玩家的建筑；如不需要可把
  `ProtectionListener#canModify` 的 `inArena` 判断去掉（只保留参与者限制）。

---

## 10. 构建脚本与离线探针

```
scripts\build-worldboss.cmd          # Maven clean package
scripts\check-worldboss.cmd          # 离线公式探针（不需要开服）
plugins\WorldBoss-1.20.1\pom.xml     # Java 21 / paper-api 1.20.1 / GunSystem system scope
plugins\WorldBoss-1.20.1\probe\WorldBossProbe.java
```

`check-worldboss.cmd` 校验：强度缩放（6000/15000/30000 → 最多 3 倍）、
伤害缩放（最多 2 倍）、小怪数量上限 8、经验系数、周榜得分、1024 内部血量压缩、
单场勋章上限 4 枚。全部通过会输出 `PROBE OK`。

`target/WorldBoss-1.0.0.jar` 已包含 `plugin.yml` 与 `config.yml`。

---

## 11. 人工验收清单

- [ ] `/wb spawn wither I`：凋零全程离地 ≤5 格；三连凋零之首 / 凋零领域 / 俯冲都能触发。
- [ ] `/wb spawn ravager II`：冲锋预警、践踏击退、咆哮减速；不破坏方块。
- [ ] `/wb spawn warden III`：音波炮、黑暗脉冲、重击；不追非参与者。
- [ ] 事件内玩家不能挖掘/放置/倒桶；Boss 爆炸不破坏地形。
- [ ] 参与者入场自带抗性 II + 生命恢复 I + 伤害吸收 I + 生命提升 I，离场后消失。
- [ ] 勋章不能放进合成台/锻造台，也不能作为信标支付。
- [ ] 进入 48 格失明；选人确认后失明解除；30 秒不确认自动退出。
- [ ] 强度 III 少选被拒；第 6 人提示队伍已满。
- [ ] 首次死亡可再进 1 次；第 2 次死亡仍还原物品栏。
- [ ] 退出 / 下线 / 超时 / 管理员停止都能还原；强杀进程后重启上线还原。
- [ ] 奖励邮箱：满背包整单拒绝；登录只提醒不自动开；历史/商店/排行榜正常。
- [ ] GunSystem 枪能开火、EX 技能冷却已清空、光环按角色切换（装了对应插件时）。
