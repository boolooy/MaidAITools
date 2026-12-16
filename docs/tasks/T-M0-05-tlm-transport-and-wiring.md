# T-M0-05 TLM 传输、接线、配置与 `llm ping`

| 项 | 内容 |
|---|---|
| 里程碑 | M0 |
| 前置依赖 | T-M0-02、T-M0-04（已审查通过） |
| 预计规模 | 新增 2 个文件约 160 行；修改 4 个文件各 ≤25 行 |
| 允许修改的文件 | 新增 `llm/TlmTransport.java`、`llm/LlmWiring.java`；修改 `MaidConfig.java`（新增 `[llm]` 段）、`MaidAiToolsMod.java`（启动/tick/停止各一行）、`RemoteMaidChat.java`（`AI统计` 分支追加一行）、`MaidToolsCommand.java`（新增 `llm ping` 子命令）、`MaidHelp.java`（管理分类一行说明） |

## 目标
把网关接到 TLM 的女仆模型站点，使服务器上新代码可以通过网关真实调用模型；提供 `/maidtools llm ping <女仆名>` 在实机验证整条链路。

## 必读文档
- `docs/ARCHITECTURE.md` §1.1、§2、§4.1、§4.2、§5、§9
- 现有参考实现：`LifeDirector.java` 的 `submit` 方法（只读，学习 TLM 调用方式；不要修改它）

## 接口契约
- `TlmTransport implements LlmTransport`，构造参数 `MinecraftServer`。
- `LlmWiring`：`public static void init(MinecraftServer server)`、`public static void tick(MinecraftServer server)`。
- 配置（`MaidConfig`，新段 `llm`）：`callsPerHour`（默认 30，0–600）、`interactiveCallsPerHour`（默认 20，0–200）、`timeoutSeconds`（默认 12，3–60），字段名 `LLM_CALLS_PER_HOUR`、`LLM_INTERACTIVE_PER_HOUR`、`LLM_TIMEOUT_SECONDS`。

## 必须满足的行为
1. `TlmTransport.send`（服务端线程）：
   - 用 `MaidRegistry.liveEntity(server, call.maid())` 找女仆；找不到 → `onError("maid unavailable")`。
   - `AIConfig.LLM_ENABLED` 为 false、`getLLMSite()` 为 null 或未启用 → `onError("site unavailable")`。
   - 主人在线且其 `CHAT_TOKENS` 附件值 ≥ `AIConfig.MAX_TOKENS_PER_PLAYER` → `onError("token cap")`（主人离线时跳过此检查）。
   - 构造 `LLMCallback(manager, List.of(LLMMessage.userChat(maid, call.prompt())), true)`，设置 `needAddTools=false`；覆盖 `onSuccess` → `onText.accept(response.getChatText())`，`onFailure` 与 `onFunctionCall` → `onError`。
   - 调用 `site.client().chat(cb)`；同步异常 → `onError`。
2. `LlmWiring.init`：`setTransport(new TlmTransport(server))`、`setEnabled(() -> MaidConfig.LIFE_AI.get())`、按配置 `setLimits`。
3. `LlmWiring.tick`：每 tick 调用 `LlmGateway.tick(server.getTickCount())`；每 200 tick 重新 `setLimits`（支持配置热重载）。
4. `MaidAiToolsMod`：`onServerStarted` 调用 `LlmWiring.init(server)`；`onServerTick` 调用 `LlmWiring.tick(server)`；`onServerStopping` 中增加 `onStop("llm", LlmGateway::reset)`。
5. `---AI统计` 输出在原文后换行追加 `LlmGateway.report(player.getUUID())`。
6. `/maidtools llm ping <名字>`：仅玩家可用（不需要 OP）；在其已加载的女仆中按 `VoiceOrders.unique` 匹配；提交 `LlmCall(maid, owner, "ping", P0_INTERACTIVE, "只输出一行：ok|一个两字中文词。不要输出其他内容。", timeout)`，解析用 `LlmSchema.of("ping", enumOf("status","ok"), text("word",8))`；
   - 成功：`[女仆名] 模型连通：<word>`
   - 兜底：`[女仆名] 模型未返回有效结果（见 ---AI统计）`
   - 未发送：`未发送：已关闭、预算用尽、正在等待上一次结果或无可用站点。`
   - 名字不唯一/未找到：沿用 `---手账` 的提示风格。
7. `MaidHelp` 管理分类加一行说明 `llm ping`。

## 明确禁止
1. 修改 `LifeDirector`、`MaidCompanions`、`HouseholdBudget` 的行为（ADR-0003）。
2. 修改 T-M0-02/04 的公共签名；如必须修改，停止并升级。
3. 在 TLM 回调线程访问世界或 NBT。
4. 引入新依赖。

## 边界情况
1. ping 期间女仆被卸载：传输已发出时，回调到达后只给玩家发消息（玩家可能已离线 → 忽略）。
2. `lifeAI=false`：ping 返回“未发送”。
3. 连续两次 ping：第二次因去重“未发送”。

## 性能要求
`LlmWiring.tick` 在无请求时 ≤0.01 ms。

## 验收标准
1. 构建与全部离线测试通过。
2. 部署后实机：`/maidtools llm ping 新春酒狐` 收到“模型连通：…”；`---AI统计` 显示 `ping 发送1 成功1`；把配置 `lifeAI=false` 后再 ping 显示“未发送”（测试完恢复为 true）。证据：`latest.log` `[CHAT]` 行。
3. 启动与进入存档日志无 `com.miao` 异常。
4. 提交 `T-M0-05: wire LlmGateway to TLM sites with llm ping`；记录部署 SHA256。

## 测试方法
见 `AGENTS.md` §4、§10。修改配置文件只允许 `lifeAI` 临时切换并恢复。

## 完成后文档更新
- `docs/STATUS.md`、`docs/HANDOFF.md`（含部署哈希与 `.bak` 路径）。