# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：高级模型（审查 T-M1-06，确认 T-M1-07/08 可领取）

## 本次完成
1. 独立审查 T-M1-06（`78067f9`）：文件均在允许列表；未改主包；`kept` 改调 `PromiseReflect.start`、`tick` 调 `PromiseReflect.tick`、`reset` 调 `PromiseReflect.reset`；FactGuard 失败上报 `reportGuardFailure("promise.reflect")` 并兜底；非赠物 KEEPSAKE→QUIET；兜底 GIVE_ITEM→KEEPSAKE、其余→QUIET；余韵只写回响/信物日志/手势/变化账本，无关系或喜恶写入；RECALL 本地文本，calmNear(10)+together+holds+recallReady。`PromiseIntentCheck` 112 断言，全量离线 29 组通过；评测配置 validate 通过、提示逐字一致、尚未实跑（无 Key）。
2. 核对实机证据（`T-M1-06-session.log.txt`、`T-M1-06-b-bubble.png`、`T-M1-06-c-memory.png`、`T-M1-06-d-changes.png`）：thread=9 雨水兑现后 `promise reflected echo=RECALL line=…` → 6 秒后 `promise recalled`；`---AI统计` 显示 `promise.reflect 发送6 成功6 格式失败0 校验失败0 超时0 错误0`；气泡截图显示模型台词；第 5 次赠物（钻石）`echo=KEEPSAKE`，记忆页出现“重要度 80 · 约定信物 · 主人送的钻石，是我们约定的信物”，`---回忆 珍藏` 同步；`/weather clear` 已恢复；无 `com.miao` 异常，游戏已退出。
3. `docs/REVIEW.md`：M1 审查新增 T-M1-06 通过（含 4 条非阻塞备注：KEEPSAKE 为模型选择分布、thread=11/12/13 的 RECALL 因气泡频繁+转晴未触发、兜底与 600 tick 过期/非赠物 KEEPSAKE 修正未实机触发、性能未单独计时）。`docs/STATUS.md`：T-M1-06 移入已完成，T-M1-07/08 列为可领取，T-M1-09 仍等待。

## 当前状态
- 已完成：M0 全部 + T-M1-00/01/02/03/04/05/06；待开始：**T-M1-07（女仆主动提议）、T-M1-08（手账区块与帮助）**；等待：T-M1-09（评测实跑与试玩，需用户在终端提供评测 Key）。
- 待审查：无；阻塞：无。
- 已部署：SHA256 `C4289E494F9FDF99027376548DD10F2469570BBC5974773F0F012A1C6CE3764A`（含 T-M1-06）；备份 `mods\maid_ai_tools-1.8.0.jar.20261217-150349.bak`（`4CBD29BC…`）。游戏已退出，晴天，配置未改。
- 测试世界：新春酒狐约定历史含 #1 CANCELLED、#2 DECLINED、#3 CANCELLED(超时)、#4–#6 KEPT、#7 LAPSED、#8 CANCELLED、#9–#14 KEPT，active 空，`next=15`；回响：RECALL #9(已用一次)/#11/#12/#13，KEEPSAKE #14；珍藏新增“约定信物：钻石”（重要度 80）；她背包多 苹果/面包/蛋糕/曲奇/钻石 各 1（并以口粮回礼多次）；玩家约 `-633, 70, -1666`；游戏内第 72 天。源码最新提交为本次审查提交（revision 87）。

## T-M1-07 执行提示（女仆主动提议）
- 允许文件：新增 `promise/PromiseCandidates.java`、`promise/PromiseProposer.java`、`PromiseCandidateCheck.java`、`llm-eval/promise.propose/promptfooconfig.yaml`；修改 `PromisePrompts`（加 `PROPOSE_V1`/`proposeV1` 逐字模板）、`PromiseLoop`（tick 中加一行调用 `PromiseProposer.tick(server)`）、`PromiseCommands`（`---约定-` 婉拒分支：`by==MAID` 时 `PromiseMemo.declined` + 变化账本“婉拒 · 主人很坦白地拒绝了（不扣关系）”；同时加“多条可续约”等已有逻辑不动）、`PromiseIntake.reset`（加一行 `PromiseProposer.reset()`）、`llm-eval/README.md`。注意：`PromiseCandidateCheck` 为纯逻辑测试，`check-offline.ps1` 会自动发现新 Check。
- 契约见 `docs/tasks/T-M1-07-promise-proposals.md` 与 ARCHITECTURE §4.5/§4.7：`PromiseBridge.wishItem`、`sites`、`recentMemories`、`persona`、`calmNear` 已可用；`PromiseMemo.declineCooling/declined/markProposed/weight` 已可用；`PromiseSense.snapshot` 可提供 weatherNow/timeNow。
- 实机注意：`/time set` 可把当天时间推过偏移点（偏移 = 2000..18000，由 `maidUUID.hashCode() ^ day` 推导）；可用 `---约定-` 婉拒后看变化页“婉拒（不扣关系）”。F2 截图记得先确认 HUD 显示（F1 切换）；`mcchat.ps1` 对 `/` 命令加 `-Slash`。若等待 2 个游戏日仍不触发，记录条件检查日志后升级。
- T-M1-08（手账近况页“约定”区块 + 帮助/补全）可在 07 之后做；其 `PromiseHandbook` 为纯逻辑，需加 `PromiseHandbookCheck`。

## 下一步（建议）
执行 Agent 领取 T-M1-07；完成后移入待审查，由高级模型审查并推进 T-M1-08；最后 T-M1-09 需用户提供评测 Key 与试玩。
