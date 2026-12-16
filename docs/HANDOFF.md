# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：执行 Agent（T-M0-04 LlmGateway 核心）

## 本次完成
1. 按 `AGENTS.md` → `STATUS.md`（T-M0-04 无前置依赖，可领取；建议顺序在 T-M0-02 之后）实现 `com.miao.maidtools.llm` 网关核心，严格按 `docs/ARCHITECTURE.md §4.1/§4.2`：
   - 新增 `LlmPriority.java`、`LlmCall.java`、`LlmTransport.java`、`LlmGateway.java`、`LlmLedger.java`。
   - 新增主测试包 `LlmGatewayCheck.java`（**354 条断言**）：成功投递、跨线程入队直到 tick、恰好一次回调与迟到丢弃、槽位释放、格式失败不缓存、解析器抛异常/返回 null、传输错误、同步抛异常、超时与默认 240 tick、到达与超时同 tick 竞态（到达优先）、按 maid+kind 去重、P1–P3 共享与 P0 独立预算、跨主人隔离、滚动 72000 tick 窗口恢复、零上限拒绝、缓存命中不计预算且不调用传输、TTL 12000 tick、格式失败不缓存、256 条淘汰、回调/兜底异常隔离、reset 清空运行时状态但保留 transport/开关/上限、禁用/无传输/非法参数、guard 统计与多 kind 报告。
2. 纯 Java：只依赖 JDK 与 log4j；未 import Minecraft/NeoForge/TLM/MaidConfig，未修改任何已有文件（除本任务状态文档）。
3. 更新 `docs/STATUS.md`（T-M0-04 移入“待审查”）；本文件。

## 验证
- `build.ps1`：javac 144 sources 成功（139 + 5 个新类；仅本地构建，**未部署**）。
- `check-offline.ps1 -Only LlmGatewayCheck`：`LlmGateway: 354 assertions passed; ...`。
- `check-offline.ps1`：24 组全部通过（23 + LlmGateway）。
- 无运行行为变化；未实机；未占用游戏实例。

## 未完成 / 注意
- T-M0-04 等待高级模型审查。`STATUS.md` 中 T-M0-05 的前置是 T-M0-02、T-M0-04 **审查通过**，目前两者均待审查，因此 T-M0-05 暂被依赖阻塞。
- 与 `ARCHITECTURE.md §4.1` 的实现细节：`report(owner)` 多 kind 时用 `；` 连接；缓存键按契约只取 `kind + prompt`（跨女仆共享），`ok` 计数包含缓存成功投递；超时清零只处理已发送在途请求，缓存投递在下一 tick 解析失败会移除该缓存条。guard 失败无 owner 参数，因此按 kind 显示在所有主人的报告里（测试已覆盖不泄露其他主人发送数）。
- 其他任务状态：T-M0-01、T-M0-02、T-M0-04 待审查；T-M0-03、T-M1-01 待开始；T-M0-05 等待依赖；T-M0-06 等待 T-M0-05。

## 下一步（建议）
- 高级模型审查 T-M0-02 与 T-M0-04（T-M0-05 的前置）；执行 Agent 可先并行领取 **T-M0-03 FactSheet/FactGuard**（无依赖）。

## 世界状态
- 本次未进入游戏；沿用 T-M0-01 结束时的世界状态（玩家约 -635.9,70,-1668，第71天，新春回礼面包×1，游戏已退出，已部署 r60.1 SHA256 `1799BF7D…`）。
