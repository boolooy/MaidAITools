# T-M1-14 兑现奖励（回礼、余温增益、经验、累计里程碑）

| 项 | 内容 |
|---|---|
| 里程碑 | M1（试玩修订，GDD §3.7 第 4 条；用户 2026-12-18 选择四种奖励全部采用） |
| 前置依赖 | T-M1-13 已提交（两者都改 `PromiseMemo`，必须串行） |
| 执行者 | deepseek-v4.1-flash；设计、审查与实机：高级模型 |
| 允许修改的文件 | 新增 `promise/PromiseRewards.java`（纯逻辑）、`PromiseRewardGiver.java`（主包，发放实现）、`src/test/.../PromiseRewardCheck.java`；修改 `promise/PromiseMemo.java`（新增字段）、`promise/PromiseLoop.java`（`kept` 内调用一次）、`promise/PromiseHandbook.java`（称号行）、`promise/PromiseContext.java`（里程碑一句）、`promise/PromiseMoment.java`（里程碑后白名单追加）、`PromiseBridge.java`（转发）、`MaidAiToolsMod.java`（登录事件 1 处）、`MaidConfig.java`（1 项开关）、`MaidHelp.java`、相关 Check、STATUS/HANDOFF |

## 目标（玩家能看到什么）
每兑现一次约定：
- 她会把一件和这次约定相关的小东西塞给你，例如看日出送向日葵、看雨送睡莲。
- 你身上出现约 2 分钟的“约定的余温”（再生 + 幸运）。
- 你获得少量经验。
- 她当天走路稍快一点。

累计兑现 3、7、15 次时，手账显示新称号，她在仪式里会多出新的动作（屈膝礼）。落空、婉拒、取消什么都不发，也什么都不扣。

## 设计

### 1. 纯逻辑 `PromiseRewards`
- `record Reward(String itemId, int count, int xp, boolean ownerBuff, boolean maidBuff, String title, boolean milestone)`。
- `static Reward forKept(PromiseCategory c, PromiseCondition cond, String givenItemId, int giftsToday, boolean buffToday, int keptTotalAfter, long seed)`：
  - **经验**：DO_TOGETHER 10、GO_PLACE 15、WAIT_RETURN 8、GIVE_ITEM 5。
  - **回礼**：`giftsToday < 2` 时才给，数量 1，按 `seed` 确定性地从下表选一件（表内只能是普通物品）：

    | 条件 | 回礼候选 |
    |---|---|
    | dawn | `minecraft:sunflower`、`minecraft:dandelion` |
    | dusk | `minecraft:red_tulip`、`minecraft:sweet_berries`（数量 3） |
    | night | `minecraft:glow_berries`（数量 3）、`minecraft:glowstone_dust`（数量 2） |
    | rain | `minecraft:lily_pad`、`minecraft:kelp`（数量 2） |
    | snow | `minecraft:snowball`（数量 4）、`minecraft:blue_orchid` |
    | clear | `minecraft:dandelion`、`minecraft:oxeye_daisy` |
    | GO_PLACE | `minecraft:bread`（数量 2）、`minecraft:cookie`（数量 3） |
    | WAIT_RETURN | `minecraft:cookie`（数量 3）、`minecraft:baked_potato`（数量 2） |
    | GIVE_ITEM | `minecraft:cookie`（数量 2）、`minecraft:poppy`；若 `givenItemId` 是她喜欢的花，送同种花 |

  - **黑名单**（`static boolean precious(String id)`）：钻石、下界合金、附魔金苹果、金苹果、绿宝石、鞘翅、不死图腾、信标及其块状形态。回礼表命中黑名单时改发曲奇；断言必须覆盖。
  - **余温增益**：`buffToday` 为 false 时 `ownerBuff=true, maidBuff=true`（同一女仆每个游戏日一次）。
  - **里程碑**：`keptTotalAfter` 恰为 3 / 7 / 15 时 `milestone=true`，title 依次为“说到做到的人”“约定的常客”“一辈子的约定”。
  - `static String titleFor(int keptTotal)`：返回已达到的最高称号，未达到返回 ""。
  - `static List<String> extraRitualActions(int keptTotal)`：≥7 时追加 `CURTSY`（屈膝礼）。

### 2. 存档（`promiseMemo` 内新增可选字段，`VERSION` 不变，旧档默认 0）
`keptTotal`（int）、`giftDay`（long）、`giftCount`（int）、`buffDay`（long）。新增方法 `keptTotal/addKept/giftsToday/markGift/buffUsedToday/markBuff`；只读档不写入。必须在 `PromiseMemoCheck` 中断言旧档兼容。

### 3. 发放（`PromiseRewardGiver`，主包，服务端线程）
- 入口：`PromiseLoop.kept(...)` 在现有逻辑之后调用 `PromiseBridge.reward(owner, maid, promise)`，只调这一处。主人离线（owner==null）时只累计 `keptTotal`，不发物品、经验和增益。
- **物品**：`owner.getInventory().add(stack)`，加不进的部分在主人脚下生成掉落物（`owner.drop(stack, false)`）。聊天栏发一行：`[女仆名] 把<物品名>×N塞给了你。`，同时用 `ritualBubble` 显示一句本地台词，例如“这个给你，算是约定的纪念～”（可准备 3 句随机，台词中不含数字和专名）。
- **经验**：`owner.giveExperiencePoints(xp)`。
- **主人余温**：`MobEffects.REGENERATION` 30 秒（600 tick）一级，`MobEffects.LUCK` 120 秒（2400 tick）一级，`showIcon=true`。
- **女仆余温**：给她的 `Attributes.MOVEMENT_SPEED` 添加 **transient** 修饰符，固定 ID `maid_ai_tools:promise_warmth`，倍率 +10%（`ADD_MULTIPLIED_BASE`）；记录到期 gameTime（内存表，24000 tick），到期由 `PromiseLoop` 或 Giver 的 tick 移除。重进世界时 transient 修饰符本来就不会保存，内存表清空即可。不得修改任何冻结系统的工作效率数值。
- **里程碑**：变化账本记录 `PromiseBridge.change(maid, "约定", "累计兑现N次", "里程碑", title, "good")`；聊天栏发一行 `[女仆名] 我们已经一起完成了N个约定了！（手账称号：title）`。
- **关系**：维持原规则（每类别每日一次，已在 `kept` 内），不额外加分。
- 账本：每次发放写一条 `change(maid,"约定",描述,"回礼",物品名或“无”,"good")`；不重复写里程碑。
- `MaidConfig` 新增 `promiseRewards`（boolean，默认 true）。为 false 时只累计 `keptTotal`，不发放任何奖励。

### 4. 展示
- `PromiseHandbook`：“最近的约定”块之前新增一块“约定称号”（tone good），内容为 `称号 · 累计兑现N次`；未达到 3 次时显示“累计兑现N次（3 次后获得称号）”。无约定数据的旧档不显示。
- `PromiseContext`：已有称号时在摘要末尾加一句“我们已经一起完成了N个约定（称号：title）”。注意总长上限 260 码点，这句优先级最低，放不下就省略。
- `PromiseMoment`：动作白名单在 `keptTotal>=7` 时追加 `CURTSY`（中文“屈膝礼”）。**不改提示正文模板**，只改动作清单参数。`PromiseRitualRunner.motionFor` 已有映射时直接使用，没有则在 Runner 中补 `CURTSY -> MaidMotion.CURTSY`（允许改 Runner 的这一处映射）。

### 5. 帮助
`MaidHelp` 约定说明补充：“兑现后她会回赠一件小礼物（每天最多两件），你会获得一小段再生与幸运和少量经验；累计兑现 3/7/15 次有手账称号。”

## 明确禁止
1. 发放贵重物品；使用永久属性修饰符；修改冻结系统的效率或产出。
2. 改变落空、婉拒、取消的结果（它们不发奖励、不扣分）。
3. 修改既有提示正文、`LlmSchema`、`PromiseBook` 存储格式；读密钥、运行真实模型、启动游戏。

## 边界情况
- 同一 tick 兑现两条约定：各自计算，回礼每日上限 2 照常生效，余温每女仆每日一次。
- 主人在创造模式：照常发放（经验可忽略）。
- 主人死亡或下线：不发，只累计。
- 多只女仆：回礼上限与余温均按女仆分别计算。

## 验收标准（执行方）
1. `PromiseRewardCheck`：每类回礼、确定性 seed、黑名单替换、每日上限、余温每日一次、经验数值、里程碑 3/7/15 边界（2→3、6→7、14→15、16 不再触发）、`titleFor`、`extraRitualActions`、配置关闭时只累计。另外 `PromiseMemoCheck`、`PromiseHandbookCheck`、`PromiseReplyCheck`（Context）补充断言。全部离线通过，列出组数与断言数。
2. `build.ps1` 成功；游戏未运行时部署并记录 SHA256。
3. STATUS 移到“待审查”；覆盖写 HANDOFF；提交 `T-M1-14: promise rewards (return gifts, warmth, xp, milestones)`；锁 `finish`。

## 实机验收（审查方）
一次 DO_TOGETHER 仪式兑现后：背包新增回礼、效果栏出现再生和幸运、经验条增加、她的移动速度修饰符存在（`/attribute`）；同日第三次兑现不再回礼；用多次兑现把累计推到 3，手账出现称号；落空不发奖励。
