# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：高级模型（审查 T-M1-05，解锁 T-M1-06/07/08）

## 本次完成
1. 独立审查 T-M1-05（`7696e53`）：文件均在允许列表；`LifeDirector`/`MaidCompanions`/`HouseholdBudget` 未动；`OwnerCare` 仅含 M0 已审查的 r60.1 修复；`PromiseLoop` 只经 `PromiseBridge` 等访问主包；`OwnerGifts` 仅加一行 `gifted`；`Interests`/`LifeJournal`/`MemoryWheel` 仅加枚举分支；`/maidtools promise lapse` 为 OP 2 且只作用于已加载的自有女仆。重跑全量离线测试 29 组通过。
2. 核对实机证据（`T-M1-05-session.log.txt`、`T-M1-05-a-changes.png`、`T-M1-05-d-changes.png`）：a–d 全部有 `[CHAT]`/INFO 行；落空前后 `---习惯 主人关系` 数值一致（亲近5 信任6 默契1 关怀4）；天气已恢复晴天；全程无 `com.miao` 异常。
3. `docs/REVIEW.md`：M1 审查新增 T-M1-05 通过，并记录观察（`Interests.bond` 既有 1200 tick 同原因冷却会抑制 60 秒内第二次兑现的关系加成；`PromiseLoop` 无独立离线 Check；性能仅测纯逻辑部分 1.3 µs/次）。`docs/STATUS.md`：T-M1-05 移入已完成；T-M1-06/07/08 进入“待开始”。

## 当前状态
- 已完成：M0 全部 + T-M1-00/01/02/03/04/05；待开始：**T-M1-06、T-M1-07、T-M1-08**（均只依赖 T-M1-05，已满足）；等待：T-M1-09。
- 待审查：无；阻塞：无。
- 已部署：SHA256 `4CBD29BC345A9D15C3CDFF8FD3331AB4D35FFD56AD40840C126B02D4CEF90E00`（含 T-M1-05）；备份 `mods\maid_ai_tools-1.8.0.jar.20261217-145003.bak`（`B9F2669A…`）。游戏已退出，晴天，配置未改。
- 测试世界：新春酒狐约定历史 #1 CANCELLED、#2 DECLINED、#3 CANCELLED(超时)、#4 KEPT、#5 KEPT、#6 KEPT、#7 LAPSED、#8 CANCELLED，active 空，`next=9`；她背包多 1 个苹果（并已回礼一份口粮给玩家）；主人关系 亲近5 信任6 默契1 关怀4；游戏内第 72 天白天；玩家位于约 `-633.1, 70, -1666.2`。源码最新提交为本次审查提交（revision 85）。

## T-M1-06 执行提示（建议下一个）
- 允许文件：新增 `promise/PromiseReflect.java`、`llm-eval/promise.reflect/promptfooconfig.yaml`；修改 `promise/PromisePrompts.java`（加 `REFLECT_V1` 与 `reflectV1` 逐字模板）、`promise/PromiseLoop.java`（`kept` 中本地气泡改为调 `PromiseReflect.start`；tick 中调用 `PromiseReflect.tick(server)`）、`promise/PromiseIntake.java`（仅 `reset` 加一行 `PromiseReflect.reset()`）、`PromiseIntentCheck.java`（加 ≥15 断言）、`llm-eval/README.md`。
- 契约见 `docs/tasks/T-M1-06-promise-reflect.md` 与 ARCHITECTURE §4.4/§4.5/§4.7：`PromiseBridge.recentMemories(maid, max)`、`watchlist`、`persona(maid,600)`、`gesture(maid, owner, "摇尾巴")`、`calmNear` 已实现可用；`PromiseMemo.addEcho/recallReady/usedRecall` 已有。
- 实机注意：游戏内 F2 截图存实例 `screenshots\`；`/` 命令需用 `mcchat.ps1 -Slash`（不带 Backspace）；隐藏 HUD 时先按 F1；手册界面用 `---手账 名` + 数字键切页 + F2 + Esc。上轮部署的 `%LOCALAPPDATA%\Temp\opencode\` 下已有辅助脚本 `mcchat.ps1`、`launch_mc.ps1`。
- 实机验收：做一次 DO_TOGETHER 兑现看 `promise.reflect` 发送/成功（`---AI统计` 网关行）与气泡；再满足同条件时若余韵为 RECALL 应有想起气泡（否则换一条重试或在 HANDOFF 写实际余韵与证据）；一次 GIVE_ITEM 兑现后看“约定信物”。

## 下一步（建议）
执行 Agent 按 T-M1-06 → T-M1-07 → T-M1-08 推进（07 建议在 06 之后，以便 PROPOSE_AGAIN 生效）；每到“待审查”由高级模型审查并解锁下一步；T-M1-09 需用户提供终端评测 Key。
