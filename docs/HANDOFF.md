# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：执行 Agent（T-M0-05 TLM 传输与接线）

## 本次完成
1. 新增 `llm/TlmTransport.java`：用 `MaidRegistry.liveEntity` 找女仆（失败 `maid unavailable`）；检查 `AIConfig.LLM_ENABLED` 与 `getLLMSite()`（失败 `site unavailable`）；主人 `CHAT_TOKENS` 上限（`token cap`）；构造 `LLMCallback(manager, userChat(prompt), true)`、`needAddTools=false`，成功回调把文本交给 `onText`，失败/函数调用交给 `onError`；`site.client().chat` 同步异常也交给 `onError`；回调经 `server.execute` 回到服务端线程，服务器已停止时丢弃。
2. 新增 `llm/LlmWiring.java`：`init(server)` 安装 `TlmTransport`、`setEnabled(() -> MaidConfig.LIFE_AI.get())`、按配置设限；`tick(server)` 每 tick 调用 `LlmGateway.tick(server.getTickCount())`，每 200 tick 重新读取限额（热重载）。
3. `MaidConfig` 新增 `[llm]` 段：`callsPerHour=30`(0–600)、`interactiveCallsPerHour=20`(0–200)、`timeoutSeconds=12`(3–60)。
4. `MaidAiToolsMod`：`onServerStarted` 调 `LlmWiring.init`，`onServerTick` 开头调 `LlmWiring.tick`，`onServerStopping` 增加 `onStop("llm", LlmGateway::reset)`。
5. `RemoteMaidChat` 的 `---AI统计` 原文后换行追加 `LlmGateway.report(player.getUUID())`。
6. `MaidToolsCommand` 新增 `/maidtools llm ping <名字>`（所有玩家可用，不要求 OP）：在已加载自有女仆中按 `VoiceOrders.unique` 匹配；预检站点/`AIConfig.LLM_ENABLED`；提交 `LlmCall(maid, owner, "ping", P0_INTERACTIVE, "只输出一行：ok|一个两字中文词。不要输出其他内容。", timeoutSeconds×20)`；解析 `LlmSchema.of("ping", enumOf("status","ok"), text("word",8))`；聊天回执“模型连通：<word>”/“模型未返回有效结果（见 ---AI统计）”/“未发送：已关闭、预算用尽、正在等待上一次结果或无可用站点。”；玩家离线时忽略回调。`MaidHelp` 管理分类新增说明。
7. 未修改 `LifeDirector`、`MaidCompanions`、`HouseholdBudget`（ADR-0003）。`llm` 包新增依赖仅限 `TlmTransport`/`LlmWiring`（ARCHITECTURE §2 允许）。

## 验证（实机 + 离线）
- `build.ps1`：javac 148 sources 成功（139 基线 + T-M0-01 净 0 + T-M0-02/03/04/05 新类 9 个……实际 148）。`check-offline.ps1`：25 组全部通过。
- 部署：`build.ps1 -Deploy`，安装 SHA256 `EB3D50FB5D42529451C5C97CC37ACE4E2D2A0250F7AC26869D55035B004DB96D`；上一版 r60.1 备份 `mods\maid_ai_tools-1.8.0.jar.20261217-031848.bak`（SHA256 `1799BF7DD108CBA77D5F44A6AE28EFF8BCD25D83331047F5C92F5BD3702A55F4`）；r60 备份 `...20261217-030437.bak`（`9C507A33…`）。
- 实机（DEV02/MAIDTEST，会话 1，lifeAI=true）：`/maidtools llm ping 新春酒狐` → `latest.log` `[CHAT] [新春酒狐] 模型连通：完成`；随后 `---AI统计` → 日志出现 `网关：ping 发送1 成功1 格式失败0 校验失败0 超时0 错误0 缓存0 预算拒绝0 去重拒绝0`（原 HouseholdBudget 行保留）。证据截图 `%LOCALAPPDATA%\Temp\opencode\T-M0-05-ping.png`、`T-M0-05-aistats.png`，日志摘录 `T-M0-05-session1.log.txt`。
- 实机（会话 2，lifeAI=false）：仅临时把 `config\maid_ai_tools-common.toml` 的 `lifeAI` 改为 false；重进后同一 ping → `[CHAT] 未发送：已关闭、预算用尽、正在等待上一次结果或无可用站点。`；随后关闭游戏并用备份恢复 `lifeAI = true`（配置中 `[llm]` 三项保留默认）。证据 `T-M0-05-session2-lifeai-false.log.txt`、`T-M0-05-ping-disabled.png`。
- 两次启动/进档日志未发现 `com.miao` 异常（仅其他模组既有报错）。游戏已退出。
- 未实机验证：真实超时/错误输入路径（由离线网关测试覆盖）、连续两次 ping 去重（离线覆盖）、多人服务器。

## 未完成 / 注意
- T-M0-05 等待高级模型审查；`STATUS.md` 中 T-M0-06 依赖 T-M0-05 审查通过。
- T-M0-04 的协作锁流程偏差已在 `docs/REVIEW.md` 记录；此次 T-M0-05 已正常拿锁/完成。
- 其他任务状态：T-M0-01、T-M0-03、T-M0-05 待审查；T-M0-02、T-M0-04 已完成；T-M0-06 等待 T-M0-05 审查；T-M1-01 待开始。

## 下一步（建议）
- 高级模型审查 T-M0-05（diff + 实机证据）→ 解锁 T-M0-06（评测骨架）；执行 Agent 可随后完成 T-M0-06 使全部 M0 任务进入待审查。

## 世界状态
- 本次未移动/未改世界物品；玩家仍在约 -635,70,-1667（进入时位置）；游戏内第71天；两次会话只执行了 `llm ping`、`AI统计` 命令；`lifeAI` 配置已恢复 true，游戏已退出。
