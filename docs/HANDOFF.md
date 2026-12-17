# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-18
- 会话：执行 Agent（T-M1-14 兑现奖励；接续 T-M1-13）
- 基线与前置：`e8ea90f`（`T-M1-13: more maid-initiated promises (two per day, right-now offers, cravings)`）。本轮按 `docs/tasks/T-M1-14-promise-rewards.md` 完成 T-M1-14。

## 上一任务 T-M1-13 摘要（保留记录）

- 提交：`e8ea90f`；部署 SHA256：`42467B5F4FFF2748BE5FCBC1128D719A1EAD80D531A7E192F62DF23BE50285E2`；离线 34 组通过；STATUS 中仍为“待审查”，本轮未改动其实现。

## 本次完成（T-M1-14）

新增：`src/main/java/com/miao/maidtools/promise/PromiseRewards.java`、`src/main/java/com/miao/maidtools/PromiseRewardGiver.java`、`src/test/java/com/miao/maidtools/PromiseRewardCheck.java`。
修改：`promise/PromiseMemo.java`、`promise/PromiseLoop.java`（仅 `kept` 末尾调用一次 `PromiseBridge.reward`）、`promise/PromiseHandbook.java`、`promise/PromiseContext.java`、`promise/PromiseMoment.java`、`PromiseBridge.java`、`PromiseRitualRunner.java`（传入 keptTotal 的两处参数 + `CURTSY -> MaidMotion.CURTSY` 映射）、`MaidAiToolsMod.java`（仅新增登录事件监听 1 行）、`MaidConfig.java`（仅新增 `promiseRewards` 开关）、`MaidHelp.java`、`PromiseMemoCheck.java`、`PromiseHandbookCheck.java`、`PromiseReplyCheck.java`、`PromiseMomentCheck.java`、`docs/STATUS.md`、`docs/HANDOFF.md`。未改 `LlmSchema.java`、`PromiseBook` 存储格式、既有提示正文、冻结系统、`VERSION`（仍为 1）；未改评测用例/配置（提示正文未变）。

1. **纯逻辑 `PromiseRewards`**：`Reward(itemId,count,xp,ownerBuff,maidBuff,title,milestone)`；`forKept` 经验 DO_TOGETHER 10 / GO_PLACE 15 / WAIT_RETURN 8 / GIVE_ITEM 5；`giftsToday < 2` 时按 `floorMod(seed, 表长)` 从条件表选中一件（数量按表），`GIVE_ITEM` 若 `givenItemId` 为花则送同种花 1 件，否则曲奇×2 / 虞美人×1；`precious` 覆核钻石/下界合金（含全部 `netherite_` 前缀、古代残骸、下界合金碎片）/附魔金苹果/金苹果/绿宝石/鞘翅/不死图腾/信标及块状形态（含金块）；`sanitize(Reward)` 命中黑名单改发曲奇，`forKept` 出口必过；`buffToday=false` 时 `ownerBuff=maidBuff=true`；`keptTotalAfter` 仅在恰为 3/7/15 时 `milestone=true`，称号依次“说到做到的人”“约定的常客”“一辈子的约定”；`titleFor` 返回已达最高称号；`extraRitualActions(keptTotal>=7)` 返回 `[CURTSY]`。
2. **存档与计数（`PromiseMemo`）**：`promiseMemo` 内新增可选字段 `keptTotal`(int)、`giftDay`(long)、`giftCount`(int)、`buffDay`(long)，旧档缺省读 0、`v>1` 只读不写；新增 `keptTotal/addKept/giftsToday/markGift/buffUsedToday/markBuff`。`addKept` 返回累计后的整数（只读档返回原值不变）；`markGift` 换日清零后 +1；`markBuff/markGift` 只读档返回 false 且不写 tag。
3. **发放（`PromiseRewardGiver`，主包，服务端）**：`PromiseLoop.kept` 现有逻辑后调用一次 `PromiseBridge.reward(ownerOrNull, maid, p)`。入口先 `addKept`；`promiseRewards=false` 或 `owner==null` / 已死亡时仅累计 `keptTotal` 后返回，不发物品/经验/增益/账本/里程碑。发放时：`owner.getInventory().add(stack)`，剩余 `stack` 非空则 `owner.drop(stack,false)`；聊天栏 `[女仆名] 把<物品名>×N塞给了你。`；同时 `PromiseBridge.ritualBubble` 显示 3 句本地台词之一（无数字/专名）；`owner.giveExperiencePoints(xp)`；主人效果 `REGENERATION` 600 tick、`LUCK` 2400 tick（I 级即 amplifier 0，`showIcon=true`）；女仆 `Attributes.MOVEMENT_SPEED` 添加 **transient** 修饰符 `maid_ai_tools:promise_warmth`，`+10%` `ADD_MULTIPLIED_BASE`，内存记录到期 `gameTime+24000`；`PromiseRewardGiver` 以 `@EventBusSubscriber` 监听 `ServerTickEvent.Post` 到期移除（重进世界时 transient 不保存，内存表由登录清理）。每次实际发放写账本 `change(maid,"约定",描述,"回礼",物品中文名或"无","good")`；里程碑额外写 `change(maid,"约定","累计兑现N次","里程碑",title,"good")` 并发聊天 `[女仆名] 我们已经一起完成了N个约定了！（手账称号：title）`。同一 tick 多次兑现写入即时持久化，回礼/余温上限按女仆每日分别生效。
4. **展示**：`PromiseHandbook` 在“最近的约定”之前新增“约定称号”块（tone good），`keptTotal>0` 时显示：未达 3 次为 `累计兑现N次（3 次后获得称号）`，达到后为 `称号 · 累计兑现N次`；无约定数据/没有已兑现记录不显示。`PromiseContext` 末尾以最低优先级追加 `我们已经一起完成了N个约定（称号：title）`，超出 260 码点则省略；即使没有进行中/最近条目，仅有称号时也会输出 header + 该句。`PromiseMoment` 在 `keptTotal>=7` 时动作清单追加 `CURTSY（屈膝礼）`（`ALL_ACTIONS`/label/schema enum 同步含 `CURTSY` 以通过严格解析；提示正文 TASK/TAIL 未改）；`PromiseRitualRunner` 读取 keptTotal 传入 `momentV1/parseOutput` 并在 `motionFor` 补 `CURTSY -> MaidMotion.CURTSY`。
5. **帮助与配置**：`MaidConfig` 新增 `promiseRewards`（boolean，默认 true，注释说明关闭后只累计）；`MaidHelp` 约定说明补充任务书原文：“兑现后她会回赠一件小礼物（每天最多两件），你会获得一小段再生与幸运和少量经验；累计兑现 3/7/15 次有手账称号。”`MaidAiToolsMod` 构造器新增 1 行登录事件监听 `PromiseRewardGiver::onPlayerLogin`。

## 测试与证据

- `build.ps1`：`javac: 178 sources`，成功；`build\maid_ai_tools-1.8.0.jar`。
- `check-offline.ps1` 全量：**35 组全部通过**（退出码 0）。
  - `PromiseRewardCheck`：**192 assertions passed**（四类经验值、全部条件回礼与数量、每日上限、确定性与边界 seed、花回赠、黑名单 `precious` 全覆盖与 `sanitize` 替换、余温每日一次且与回礼独立、3/7/15 里程碑边界（2→3、6→7、14→15、16 不触发）、`titleFor`、`extraRitualActions`、配置关闭/离线路径 `shouldGrant=false` 时只累计）。
  - `PromiseMemoCheck`：**103 assertions passed**（新增 keptTotal/addKept、gift 换日与计数、buff 每日/第 0 天/旧档默认 0、只读 v>1 读写隔离、NBT 往返、空安全）。
  - `PromiseHandbookCheck`：**64 assertions passed**（新增“约定称号”在 1/2/3/7/15 次文案、tone、位于“最近的约定”前、旧档/无已兑现记录不显示）。
  - `PromiseReplyCheck`：**128 assertions passed**（新增仅有称号/1–2 次无称号、3/7/15 称号句、位于最近条目之后、260 码点放不下时省略）。
  - `PromiseMomentCheck`：**211 assertions passed**（新增 `CURTSY` 中文标签、<7 不可用/≥7 加入白名单、prompt 仅动作清单变化且正文模板不变、低 keptTotal 仍转 QUIET）。
  - 其余 30 组未改且通过（含 `PromiseRitualCheck` 1746、`PromiseCandidateCheck` 110、`PromiseBook` 190、`LlmGateway` 354、`LlmSchema` 113 等）。
- 部署：先 `Get-Process java,javaw` 确认无 java/javaw 进程，再 `build.ps1 -Deploy` → `Deployed D52CBB43DC623446ECB693428371FFDE08044E41E16AFB9AAE4F91BB3B856172 to mods/. Start the game to load it.`；旧版备份 `maid_ai_tools-1.8.0.jar.20261218-054022.bak`（上一版 `maid_ai_tools-1.8.0.jar.20261218-052111.bak` 保留）。
- 未运行真实模型评测、未读取密钥；本任务未改 `llm-eval` 任何文件。

## 设计取舍与已知偏差

1. **边界跨越说明**：`PromiseRitualRunner` 除任务书括号允许的 `CURTSY -> MaidMotion.CURTSY` 映射外，还在 `submitMoment` 读取 `PromiseMemo.keptTotal(book)` 并传入 `PromiseMoment.momentV1(..., keptTotal)` 与 `parseOutput(..., keptTotal)`；否则动作白名单无法在运行时按实时累计兑现数追加。`PromiseLoop` 严格只在 `kept` 末尾新增一次 `PromiseBridge.reward`，未改 tick；到期移除放在 `PromiseRewardGiver` 的 `@EventBusSubscriber` `ServerTickEvent.Post` 中（任务书允许由 Giver 的 tick 移除）。`MaidAiToolsMod` 仅新增登录事件监听 1 行。
2. **`buffDay` 第 0 天兼容**：旧档该字段缺省为 0，而新世界第 0 天若直接写 0 会误判“今天已用余温”；因此 `day==0` 时用 `Long.MIN_VALUE` 哨兵存储，`day>0` 仍存原始游戏日。`giftDay` 直接用原始日，配合 `giftCount>0` 区分旧档默认 0。
3. **称号块显示门槛**：`keptTotal>0` 才显示“约定称号”，避免旧档（无兑现记录）或仅有效力记录时凭空出现 0 次块，同时保留 1/2 次提示。
4. **花回礼集合**：`GIVE_ITEM` 的“她喜欢的花”按 Minecraft 花类物品集合判定（含矮花、高花、火把花、孢子花、粉红色花簇等），命中即同种花 ×1；未命中按曲奇×2 / 虞美人×1 由 seed 决定。
5. **黑名单范围**：`precious` 覆盖任务书列出的贵重物品及其块状形态，并扩大覆盖全部 `minecraft:netherite_*`、`ancient_debris`、`gold_block`；表内普通物品全部不命中，`forKept` 出口再经 `sanitize` 兜底。
6. **配置关闭/主人离线**：按任务书只累计 `keptTotal`，不发放也不写回礼/里程碑账本与聊天；若离线期间恰好越过 3/7/15，之后线上不会补发该次里程碑（仅手账称号按累计数显示），与“只累计”一致。
7. **等级解释**：主人再生/幸运“一级”按 Minecraft 效果等级 I = amplifier 0 实现；`showIcon=true`。
8. **无提示模板改动**：`PromiseMoment` 的 `TASK`/`TAIL` 文本保持原样；`MOMENT_V1` 枚举包含 `CURTSY` 仅用于严格解析，`keptTotal<7` 仍会被 `fixWhitelist` 还原为 `QUIET`。

## 未实测（交审查方）

按任务书明确禁止启动或操作游戏，**本任务未实机实测**，真实模型评测也未跑。请审查方在 DEV02 / MAIDTEST 复验：
- 一次 DO_TOGETHER 仪式兑现后：背包新增回礼与聊天行、效果栏出现再生（30 秒 I）与幸运（120 秒 I）、经验条增加、`/attribute` 可见 `maid_ai_tools:promise_warmth` +10% transient 修饰符、约 2 分钟后修饰符消失。
- 同一游戏日第 3 次兑现不再回礼；次日恢复；同一 tick 两次兑现各自按上限计算。
- 连续兑现到 3/7/15 次：手账“约定称号”更新、里程碑聊天与账本出现、仪式动作白名单出现 `CURTSY` 并在 ≥7 后可用（含 Runner 动作播放）。
- 落空/婉拒/取消不发物品/经验/增益且不扣分；主人离线/死亡仅 `keptTotal` 增加；`promiseRewards=false` 时仅累计。
- 重进世界后无残留 `promise_warmth` 修饰符；登录清理逻辑正常。

## 世界状态

未启动游戏，未切换/新建世界；仅 `build.ps1 -Deploy` 替换 DEV02 `mods` 内 JAR（新版 SHA `D52CBB43…`，旧版备份 `maid_ai_tools-1.8.0.jar.20261218-054022.bak`）。DEV02/MAIDTEST 世界与存档未改动。

## 下一步

1. 审查方按 `docs/tasks/T-M1-14-promise-rewards.md` 验收，并与 T-M1-13 一并安排实机复验；通过后把 STATUS 的 T-M1-13、T-M1-14 移到“已完成”。
2. T-M1-15 复测与第二轮试玩。
3. 本任务 Git 提交信息：`T-M1-14: promise rewards (return gifts, warmth, xp, milestones)`。

## 风险

- `PromiseRewardGiver` 的到期移除依赖 `ServerTickEvent.Post` 的 `@EventBusSubscriber` 注册；若服务端事件总线未加载该类（例如极端模组加载顺序问题），修饰符会直到下次登录清理或世界重载前残留；登录事件显式清理已兜底。
- 回礼/里程碑账本受 `GrowthChanges` 同域同名同原因 600 tick 合并规则影响，极短时间内重复相同描述/相同物品的回礼可能合并为一条；不影响实际物品、经验与增益。
- `PromiseContext` 在只有称号、无活跃/历史条目时仍输出 header+称号句；若模型上下文预算紧张，这是最低优先级外的额外约 50 字，但总长仍受 260 码点硬上限约束。
- `precious` 对 `minecraft:netherite_*` 使用前缀匹配，未来新增同前缀普通物品也会被保守拦截为曲奇；符合不发贵重物品的安全边界。
