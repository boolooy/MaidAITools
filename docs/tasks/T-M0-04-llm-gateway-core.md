# T-M0-04 LlmGateway 核心（纯 Java）

| 项 | 内容 |
|---|---|
| 里程碑 | M0 |
| 前置依赖 | 无 |
| 预计规模 | 新增 6 个文件，约 350 行代码 + 250 行测试 |
| 允许修改的文件 | 新增 `llm/LlmPriority.java`、`llm/LlmCall.java`、`llm/LlmTransport.java`、`llm/LlmGateway.java`、`llm/LlmLedger.java`、`src/test/java/com/miao/maidtools/LlmGatewayCheck.java` |

## 目标
实现所有新 LLM 请求的唯一出口：预算、去重、缓存、超时、线程收口、统计。传输通过接口注入；离线测试用假传输验证全部规则，不联网、不启动游戏。

## 必读文档
- `docs/ARCHITECTURE.md` §2 规则 1、§4.1（LlmPriority、LlmCall、LlmTransport、LlmGateway）、§4.2（行为规则，逐条实现）、§5、§9
- `docs/adr/ADR-0003-minimal-llm-gateway.md`

## 接口契约
严格实现 §4.1 签名。`LlmLedger` 为包内类，形式自定，但须支持 §4.1 列出的 9 个计数，按 kind 与主人分组。

## 必须满足的行为
1. `submit` 只在服务端线程调用（不需要检测线程，但所有状态修改只发生在 `submit`/`tick`/`reset` 中）。
2. 拒绝条件（返回 false，不调用任何回调）：未启用（`setEnabled` 返回 false 或未设置）、无传输、同 `(maid, kind)` 在途（计 `dedupeDenied`）、预算不足（计 `budgetDenied`）。
3. 预算：按主人维护最近的发送时间戳（tick）；窗口 72000 tick；P1–P3 合计上限 `callsPerHour`，P0 单独上限 `interactiveCallsPerHour`；缓存命中不计入预算。
4. 缓存：键 `kind + "\n" + prompt`；值为原始文本与时间；未超过 12000 tick 则命中，不调用传输，在下一次 `tick()` 中走解析流程；最多保存 256 条，超出删除最旧。
5. 发送：记录在途项（截止 tick = 提交时最近一次 tick 值 + timeoutTicks）；调用 `transport.send`；传输回调可在任意线程，只把结果放入 `ConcurrentLinkedQueue`。`transport.send` 同步抛出异常 → 视为 error，下一次 tick 调用 `onFallback`。
6. `tick(now)`：先处理队列中到达的结果（对应在途项仍存在才处理）：
   - `onText`：调用 `parse`；返回非空 → `onResult`，计 `ok`，并写入缓存；返回空 → `onFallback`，计 `formatFail`。
   - `onError`：`onFallback`，计 `error`。
   然后处理超时：`now ≥ 截止` 的在途项 → `onFallback`，计 `timeout`，移除；之后到达的迟到结果直接丢弃。
7. 每个请求**恰好**调用一次 `onResult` 或 `onFallback`（被拒绝的除外）。
8. 回调抛出的异常被捕获并用 log4j 记录 WARN，不影响同一 tick 内其他请求。
9. `reportGuardFailure(kind)` 计 `guardFail`。
10. `report(owner)`：一行或多行中文，如 `网关：ping 发送3 成功2 格式失败0 校验失败0 超时1 错误0 缓存1 预算拒绝0 去重拒绝0`；无数据时 `网关：暂无请求`。
11. `reset()`：清空在途、队列、缓存、预算与统计；之后到达的回调被丢弃。

## 明确禁止
1. import Minecraft/NeoForge/TLM/MaidConfig；使用 `Thread.sleep`、定时器、线程池。
2. 在传输回调线程中执行 `parse`/`onResult`/`onFallback`。
3. 重试请求。
4. 修改已有文件。

## 边界情况
1. 同一 tick 内到达结果且已超时：先处理到达结果（结果优先）。
2. `reset()` 后旧传输回调到达：丢弃，不抛异常。
3. `timeoutTicks ≤ 0`：使用 240。
4. `tick` 从未调用就 `submit`：当前 tick 视为 0。
5. 不同主人的预算互不影响；`owner` 为 null 时按一个共享桶计算。

## 性能要求
在途 ≤64、队列 ≤64 时单次 `tick` ≤0.2 ms。

## 验收标准
1. `LlmGatewayCheck` 使用可手动触发回调的假传输，至少覆盖：成功、格式失败、传输错误、同步异常、超时、迟到结果丢弃、去重、P1 预算耗尽而 P0 仍可发、窗口滑过后预算恢复、缓存命中不调用传输且不计预算、回调异常隔离、`reset` 后丢弃、恰好一次回调（计数断言）、`report` 文本包含计数。≥30 个断言。
2. 用另一线程调用假传输的 `onText`，断言回调直到 `tick` 才执行（证明线程收口）。
3. 构建与全部离线测试通过；提交 `T-M0-04: LlmGateway core with fake-transport checks`。

## 测试方法
同 T-M0-02。

## 完成后文档更新
- `docs/STATUS.md`、`docs/HANDOFF.md`。