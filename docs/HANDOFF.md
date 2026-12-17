# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：高级模型（审查 T-M1-04，解锁 T-M1-05）

## 本次完成
1. 独立审查 T-M1-04（`86d0f07`）：文件范围在允许列表内；`LifeDirector`/`MaidCompanions`/`HouseholdBudget` 与冻结系统自基线未改；`promise` 包新类只经 `PromiseBridge`/`MaidConfig`/`MaidRegistry` 访问主包；挂钩不拦截原聊天。
2. 核对实机证据（`%LOCALAPPDATA%\Temp\opencode\T-M1-04-session.log.txt` 与 `T-M1-04-list.png`、`T-M1-04-history.png`、`T-M1-04-expire-cancel.png`）：验收 a–f 全部有 `[CHAT]`/INFO 行；全程无 `com.miao` 异常。
3. `docs/REVIEW.md`：M1 审查新增 T-M1-04 通过；新登记 R-009（超时未确认在历史中显示“取消”而不是“过期未确认”）——裁定为低严重度已知外观偏差，M1 原型接受，按试玩需要另开小任务。`docs/STATUS.md`：T-M1-04 移入已完成，T-M1-05 进入“待开始”。

## 当前状态
- 已完成：M0 全部 + T-M1-00/01/02/03/04；待开始：**T-M1-05**；等待：T-M1-06/07/08（等 T-M1-05）、T-M1-09。
- 已部署：SHA256 `B9F2669A29B036AA969F69A8148EF3B5C7510AA04636B9E68D96180BCEBD8A25`（含 T-M1-04）；上一版备份 `mods\maid_ai_tools-1.8.0.jar.20261217-142148.bak`（`EB3D50FB…`）。游戏已退出；配置未改（`lifeAI=true`，`[llm]` 默认）。
- 离线测试 29 组；源码最新提交为本次审查提交（revision 83）。
- 测试世界：新春酒狐的 `book.promises` 现有 history 三条（#1 CANCELLED、#2 DECLINED、#3 CANCELLED(超时)）、active 空、`next=4`；玩家约 `-634.6,70,-1666.6`；实例 `screenshots\` 新增 3 张 F2 截图。游戏内当前为夜晚。

## T-M1-05 执行提示
- 文件范围：新增 `promise/PromiseLoop.java`；修改 `promise/PromiseCommands.java`（续约分支 + 可调整 R-009 文案，但不能改 PromiseBook）、`MaidAiToolsMod.java`（onServerTick 调 `PromiseLoop.tick(server)`）、`OwnerGifts.java`（成功分支末尾 `PromiseLoop.gifted(p, m, id)`）、`Interests.java`（bond 加 `约定兑现` 信任+2 亲近+1）、`LifeJournal.java`（仅 `describe` switch 加 约定兑现/约定落空/约定信物）、`MemoryWheel.java`（仅 `preserve` switch 加 约定兑现 72 / 约定信物 80）、`MaidToolsCommand.java`（OP 2：`/maidtools promise lapse <女仆名>`）、`MaidHelp.java`。
- 兑现判定依赖 `PromiseSense.snapshot` + `PromisePredicates.delta` + `PromiseBook.addProgress/resolve`；`kept(...)` 作为唯一兑现后果入口（T-M1-06 会替换其中的本地气泡为解读）。落空提及用 `PromiseMemo.nextMention`/`mentioned`，续约用 `renewable`/`clearRenew`。
- 实机注意：隐藏 HUD（F1）会导致截图无聊天/无 HUD，先按 F1 恢复；游戏内 F2 截图保存在实例 `screenshots\`（可复制到 temp）；`CopyFromScreen` 不可靠。实机验收里的 `/weather rain`、`/time set` 需要 OP（自建存档单人应可用）；`---约定 取消` 可用于清理；测试后 `/weather clear`。
- 落空测试：用 `/maidtools promise lapse 新春酒狐`；主包指令注册方式参考 `MaidToolsCommand` 中 `llm ping` 的写法（`Commands.literal("maidtools").requires(s -> s.hasPermission(2))`）。

## 下一步（建议）
执行 Agent 领取 T-M1-05；完成后移入待审查，由高级模型审查并解锁 T-M1-06/07/08。
