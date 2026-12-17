# T-M1-05 兑现循环、落空提及与续约（胶水 + 实机）

| 项 | 内容 |
|---|---|
| 里程碑 | M1 |
| 前置依赖 | T-M1-04 |
| 预计规模 | 新增 1 个类约 250 行；已有文件各 1–4 行 |
| 允许修改的文件 | 新增 `promise/PromiseLoop.java`；修改 `promise/PromiseCommands.java`、`MaidAiToolsMod.java`、`OwnerGifts.java`、`Interests.java`、`LifeJournal.java`（仅 `describe` 的 switch）、`MemoryWheel.java`（仅 `preserve` 的 switch）、`MaidToolsCommand.java`、`MaidHelp.java` |

## 目标
约定在世界里真的被实现时，程序判定兑现，写入日志、关系与变化账本，她有一个本地反应；过期时只留记忆、不扣分，下次见面温和提一次并可以续约。

## 必读文档
- `docs/GDD.md` §3.2、§3.3 第 3–4 条、§3.5
- `docs/ARCHITECTURE.md` §4.3–§4.6、§5、§8、§9

## 接口契约
- `PromiseLoop.tick(MinecraftServer server)`：每 tick 调用，内部 `server.getTickCount() % 20 == 0` 才工作。
- `PromiseLoop.gifted(ServerPlayer owner, EntityMaid maid, String itemId)`：赠礼成功后调用。
- `PromiseLoop.kept(ServerPlayer ownerOrNull, EntityMaid maid, Promise p)`：兑现后果的唯一入口（T-M1-06 会在这里接入解读）。
- `PromiseLoop.lapseNow(EntityMaid maid) → int`：调试用，把她所有 ACTIVE 立即按落空处理，返回条数。

## 必须满足的行为
循环（每 20 tick，遍历所有维度已加载、有主人的女仆；无 `promises` 的直接跳过）：
1. 先 `PromiseBook.expire(book, gameTime)`：转为 LAPSED 的条目走“落空后果”（行为 6）；转为 CANCELLED 的待确认只写 DEBUG 日志。
2. 对每条 ACTIVE：`delta = PromisePredicates.delta(p, PromiseSense.snapshot(m, owner), 20)`；`delta>0` 时 `addProgress`；返回 true → `resolve(KEPT)` 并调用 `kept(...)`。
3. 主人离线时 snapshot 中 `ownerDistance=+∞`、`together=false`（使 WAIT_RETURN 记录离开）。
4. 赠礼：`OwnerGifts.give` 成功分支末尾调用 `PromiseLoop.gifted(p, m, id)`；对条件为该物品 ID 的 ACTIVE GIVE_ITEM `addProgress(1)` → 兑现。

兑现后果 `kept`：
5. `PromiseBridge.journal(m, "约定兑现", <描述>)`；若 `PromiseMemo.markBonded(book, category, PromiseBridge.day(m))` 为 true 则 `PromiseBridge.bond(m, "约定兑现")`；`PromiseBridge.change(m, "约定", <描述>, "兑现", <by=OWNER?"主人说到做到":"主人答应了我的提议">, "good")`；本地气泡 `PromiseText.keptLine(category)`；INFO 日志 `promise kept maid=… thread=… category=…`。

落空后果：
6. `PromiseBridge.journal(m, "约定落空", <描述>)`；`PromiseBridge.change(m, "约定", <描述>, "落空", "没赶上，不扣关系", "note")`；`PromiseMemo.lapsed(book, thread)`；**不调用 bond、不改任何数值**；INFO `promise lapsed …`。
7. 落空提及：每 20 tick，若 `PromiseMemo.nextMention` 存在且 `PromiseBridge.calmNear(m, owner, 8)`：气泡 `PromiseText.lapseLine(描述)` 成功后，聊天发给主人 `[女仆名] <同一句> 想续约的话回复 ---约定+。`，然后 `PromiseMemo.mentioned`（开启 1200 tick 续约窗口）。气泡失败则下次再试。
8. 续约：`---约定+` 在没有 PROPOSED 时，若某女仆 `PromiseMemo.renewable` 有值 → 以原约定的 by、类别、条件、3 天 `propose` 后立即 `confirm`，回复 `续约成立：<描述>。`，`clearRenew`。

主包挂钩：
9. `MaidAiToolsMod.onServerTick` 调 `PromiseLoop.tick(server)`（try/catch，WARN 每 200 tick 最多一次）。
10. `Interests.bond` 新增 `case "约定兑现" -> {change(v,"信任",2);change(v,"亲近",1);}`。
11. `LifeJournal.describe` 新增：`约定兑现` → “我和主人说好的事做到了：”+d；`约定落空` → “和主人说好的事没赶上：”+d；`约定信物` → “主人送的”+d+“，是我们约定的信物”。
12. `MemoryWheel.preserve` 新增：`约定兑现` 72；`约定信物` 80；`约定落空` 不进珍藏（沿用默认）。
13. 调试：`/maidtools promise lapse <女仆名>`（需要 OP 2 级）调用 `lapseNow`，回复处理条数；`MaidHelp` 管理分类说明此调试指令。

## 明确禁止
1. 落空、取消、婉拒扣任何关系或好感数值。
2. 修改冻结系统、`LifeDirector`、`MaidCompanions`、`OwnerCare`。
3. 对未加载女仆做判定（不强制加载区块）。

## 边界情况
1. 同一类别同一天兑现两次：第二次不调用 bond，但仍写日志与变化账本。
2. DO_TOGETHER 创建时条件已成立：前 1200 tick 不计进度（由 `PromiseBook.addProgress` 保证），实机需能观察到。
3. 女仆在兑现瞬间正在说话：气泡失败不影响其他后果。
4. 主人有多位女仆同时有同类约定：各自独立判定。
5. 单条约定数据损坏：跳过并 WARN 一次，不影响其他。

## 性能要求
每主人每次检查 ≤0.1 ms（ARCHITECTURE §8）；在 HANDOFF 写出实测方法（如 1000 次 snapshot+delta 的 nanoTime）。

## 验收标准
1. 构建与全部离线测试通过；部署并记录哈希。
2. 实机证据（`[CHAT]` 行、INFO 行、手账变化页截图 `T-M1-05-*.png`）：
   a. 天晴时约定“下次下雨陪你看雨”并确认 → `/weather rain` → 两人 10 格内待满 30 秒 → `promise kept`；变化页出现“主人关系 · 主人 · 信任+2、亲近+1 · 原因：约定兑现”与“约定 · … · 兑现”。
   b. 约定“带一个苹果给你” → 确认 → 手持苹果 `---赠礼 新春酒狐` → 兑现。
   c. 约定“等我回来” → 确认 → 主人走开 ≥64 格再回到 8 格内 → 兑现。
   d. 新建一条约定并确认 → `/maidtools promise lapse 新春酒狐` → 变化页“落空 · 没赶上，不扣关系”，主人关系数值不变（截图前后对比）→ 靠近她得到提及聊天行 → `---约定+` → “续约成立”。
3. 测试造成的世界变化（天气、时间、物品）写入 HANDOFF；测试后 `/weather clear`。
4. 提交 `T-M1-05: promise fulfilment loop, lapse mention and renewal`。

## 测试方法
实机按验收 2 顺序；`/weather`、`/time` 可用于制造条件（这是世界设置，不是伪造女仆数据）。

## 完成后文档更新
- `docs/STATUS.md`、`docs/HANDOFF.md`。
