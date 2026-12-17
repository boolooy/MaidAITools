# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：执行 Agent（T-M1-05 兑现循环、落空提及与续约，含部署与实机）

## 本次完成（T-M1-05）
1. 新增 `promise/PromiseLoop.java`：
   - `tick(server)` 每 20 tick 遍历已加载、有主人的女仆；无 `promises` 键直接跳过；单女仆异常节流 WARN 每 200 tick 一次；损坏条目检测后每女仆每会话 WARN 一次（`reset()` 清空）。
   - 每女仆：先 `PromiseBook.expire(now)`（LAPSED → `lapsed` 后果，超时 PROPOSED 仅 DEBUG）；再 `PromiseSense.snapshot(maid, owner)`（主人离线为 +∞ 距离）对每条 ACTIVE 求 `delta`，`>0` 时 `addProgress`，达到阈值则 `resolve(KEPT)` → `kept(owner, maid, p)`。
   - 落空提及：`PromiseMemo.nextMention` 有值且 `PromiseBridge.calmNear(maid, owner, 8)` 时，气泡 `PromiseText.lapseLine(描述)` 成功后聊天发 `[名] <同一句> 想续约的话回复 ---约定+。` 并 `mentioned`（1200 tick 续约窗口）；气泡失败下次再试。
   - `gifted(owner, maid, itemId)`：赠礼成功后推进条件为同物品 ID 的 ACTIVE GIVE_ITEM（超时的不推进，等循环过期）。
   - `kept(ownerOrNull, maid, p)`：唯一兑现后果入口——`约定兑现` 日志、`markBonded` 为该类别当日首次才 `bond(约定兑现)`、变化账本 `约定 · <描述> · 兑现`（原因：主人说到做到／主人答应了我的提议）、INFO `promise kept`、本地气泡 `PromiseText.keptLine`。T-M1-06 将在此处接入解读。
   - `lapsed(...)`：`约定落空` 日志、变化账本 `落空 · 没赶上，不扣关系`、`PromiseMemo.lapsed` 入队、INFO `promise lapsed`；**不调用 bond**。
   - `lapseNow(maid)`：把该女仆所有 ACTIVE 立即 resolve(LAPSED) 并走落空后果，返回条数。
2. `OwnerGifts.give` 成功分支末尾调用 `PromiseLoop.gifted(p, m, id)`。
3. `Interests.bond` 新增 `约定兑现` → 信任+2、亲近+1。
4. `LifeJournal.describe` 新增 约定兑现/约定落空/约定信物 文案；`MemoryWheel.preserve` 新增 约定兑现 72、约定信物 80（约定落空保持默认 24 不进珍藏）。
5. `PromiseCommands`：`---约定+` 在没有 PROPOSED 时尝试续约——找 `PromiseMemo.renewable`（窗口内）对应的历史约定，以原 by/类别/条件、3 天 `propose` 后立即 `confirm`，`clearRenew`，INFO `promise renewed maid=… thread=… previous=… category=…`，回复 `续约成立：<描述>（3天内）。`（多条可续约时提示指定女仆）；GO_PLACE 标签为空时用“那个地方”。
6. `MaidAiToolsMod`：`onServerTick` 在 `LlmWiring.tick` 后调用 `PromiseLoop.tick(server)`（try/catch，WARN 每 200 tick 最多一次）；`onServerStopping` 增加 `onStop("promise loop", PromiseLoop::reset)`。
7. `MaidToolsCommand`：新增 `/maidtools promise lapse <女仆名>`（OP 2；限定执行者自己的已加载女仆，无玩家时为全部），调用 `lapseNow` 并回复处理条数；`MaidHelp` 管理分类加说明。
8. 未改 `LifeDirector`、`MaidCompanions`、`OwnerCare`、冻结系统；`promise` 包仍只经 `PromiseBridge`/`MaidConfig`/`MaidRegistry` 访问主包。

## 构建、部署、性能
- `build.ps1`：165 源成功；`check-offline.ps1`：29 组全部通过（本任务无新增纯逻辑类）。
- 部署：安装 SHA256 `4CBD29BC345A9D15C3CDFF8FD3331AB4D35FFD56AD40840C126B02D4CEF90E00`；上一版备份 `mods\maid_ai_tools-1.8.0.jar.20261217-145003.bak`（`B9F2669A…`）。
- 性能：写临时基准 `LoopBench`（`%LOCALAPPDATA%\Temp\opencode\LoopBench.java`，未入仓库）：10000 次“从 NBT 读取 active（3 条）+ holds/delta”平均 **1.3 µs/次**；`PromiseSense.snapshot` 为固定几次字段读取 + 一次群系查询 + sites 循环，未单独在游戏内 nanoTime（如实注明）。

## 实机证据（DEV02 / MAIDTEST，一次会话 14:56–15:00，日志摘录 `T-M1-05-session.log.txt`）
- a. DO_TOGETHER（雨）：`/weather clear` → `--新春酒狐 下次下雨陪你看雨` 提议 `thread=4 cond=weather:rain days=3` → `---约定+` 成立 → 14:57:06 `/weather rain` → 约 30.8 秒后（14:57:37.708）`promise kept maid=cc79d3de-… thread=4 category=DO_TOGETHER bonded=true`。`T-M1-05-a-changes.png`（手账变化页）显示：`约定 · 下雨时一起看雨 · 兑现 · 原因：主人说到做到`、`主人关系 · 主人 · 亲近+1、信任+2 · 原因：约定兑现`、`记忆 · 约定兑现 · 下雨时一起看雨 · 珍藏 · 重要度 72`。14:57:56 `/weather clear`。
- b. GIVE_ITEM：`/item replace entity @p hotbar.8 with minecraft:apple` + 选中第 9 格 → 提议 `thread=5 GIVE_ITEM minecraft:apple days=1` → 确认 → `---赠礼 新春酒狐` → `promise kept … thread=5 … bonded=true`，聊天 `新春酒狐 已收到 苹果 ×1。`（她同日回礼一份口粮，变化页 `回礼 · 把口粮递给主人 · 原因：记得主人送过苹果`）。
- c. WAIT_RETURN：`--新春酒狐 等我回来` → `thread=6` 确认 → `/effect give @p slow_falling` → `/tp @s -633.1 150 -1666.2`（离开 80 格）→ 6 秒后 `/tp @s -633.1 70 -1666.2` 回到 8 格内 → 约 0.3 秒后 `promise kept … thread=6 category=WAIT_RETURN bonded=true`。
- d. 落空与续约：`---习惯 主人关系 新春酒狐` → `亲近5，信任6，默契1，关怀4（最近：献上）`；新建 `thread=7 一起看日落` 确认 → `/maidtools promise lapse 新春酒狐` → 聊天 `已将 新春酒狐 的 1 条进行中约定处理为落空（不扣关系）。`、INFO `promise lapsed … thread=7`；约 4 秒后 `promise mentioned … thread=7` 与聊天 `[新春酒狐] 主人，之前说好的「一起看日落」我没能赶上……有点遗憾，不过没关系的。 想续约的话回复 ---约定+。`；`---约定+` → INFO `promise renewed … thread=8 previous=7`、`续约成立：一起看日落（3天内）。`；`---约定 新春酒狐` → `#8 一起看日落（剩3天）`；再次 `---习惯 主人关系 新春酒狐` → 仍为 `亲近5，信任6，默契1，关怀4`（落空前后一致，未扣分）。`T-M1-05-d-changes.png` 变化页显示 `约定 · 一起看日落 · 落空 · 原因：没赶上，不扣关系`。最后 `---约定 取消 8` → `已取消约定 #8。`、`---约定 新春酒狐` → `现在没有约定。`
- 全程日志无 `com.miao` 异常/ERROR；游戏已退出。

## 观察（非缺陷，供审查参考）
- 同一小时内连续三次兑现时，第三次（14:59:12，距上一次 `约定兑现` 仅 33 秒）`kept` 已写日志/变化账本，但 `Interests.bond` 既有“同一原因 1200 tick 冷却”使主人关系没有再 +2/+1；即“约定兑现”的关系加成同时受 `PromiseMemo.markBonded`（每类每日一次）与 `Interests.bond`（同原因 60 秒冷却）约束。属既有系统行为，数值不会超标。
- 本次实机出现 `---习惯 主人关系` 的“最近：献上”，是她收到苹果后触发的既有关联回礼，与约定无关。
- T-M1-05 未新增纯逻辑 Check（任务未要求；`PromiseLoop` 依赖实体）。R-009（历史里超时显示“取消”）未处理，仍按高级模型裁定接受。

## 世界状态变化
- 天气：曾设雨约 50 秒后 `/weather clear`，当前晴天。
- 物品：玩家经命令在第 9 格生成 1 个苹果并 `---赠礼` 给新春酒狐（她背包 +1 苹果）；她随后回礼一份口粮给玩家；快捷栏第 9 格已空。`slow_falling` 12 秒已过期。
- 玩家位置：经两次 `/tp` 回到 `-633.1, 70, -1666.2`（与入档时基本一致）；游戏内第 72 天（白天）。
- 约定数据：历史新增 #4 KEPT、#5 KEPT、#6 KEPT、#7 LAPSED、#8 CANCELLED，active 为空，`next=9`；`promiseMemo` 有当日 bonded（DO_TOGETHER/GIVE_ITEM/WAIT_RETURN）与已消费的提及/续约记录。主人关系：亲近5、信任6、默契1、关怀4（增加来自 3 次兑现中的 2 次、苹果赠礼与她的回礼；落空/取消未改变）。
- 实例 `screenshots\` 新增 2 张 F2 截图（已复制为 `T-M1-05-a-changes.png`、`T-M1-05-d-changes.png`）。

## 下一步（建议）
高级模型审查 T-M1-05（提交 `T-M1-05: promise fulfilment loop, lapse mention and renewal`），通过后解锁 T-M1-06、T-M1-07、T-M1-08。
