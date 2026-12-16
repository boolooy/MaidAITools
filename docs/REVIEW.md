# REVIEW — 里程碑审查记录

> 审查由高级模型执行，依据：Git 提交与 diff、`build.ps1` 输出、`check-offline.ps1` 输出、实机证据（日志行/截图）、与 VISION/GDD/ARCHITECTURE 的一致性。不以执行 Agent 的自述为依据。

## 审查清单（每个里程碑使用）

1. 每个任务一个提交；diff 只涉及任务允许的文件。
2. 公共签名与 ARCHITECTURE §4 一致；未引入禁止依赖（`llm` 包不得 import MC/NeoForge/TLM/MaidConfig，除 TlmTransport/LlmWiring）。
3. 构建成功；离线测试全部通过，新 Check 断言数达到任务要求，且断言确实覆盖所列行为（抽查）。
4. 存档：新数据有 `v`、上限、旧档兼容测试。
5. LLM：解析、FactGuard、兜底、预算齐全；违规文本不展示。
6. 实机证据真实可核对；未实测项被如实标注。
7. 文档更新（STATUS/HANDOFF/本文件）完整，无重复维护的事实。
8. 是否偏离 PROJECT_VISION（数值膨胀、编造事实、惩罚玩家、破坏沙盒）。

## M0 准备（2026-12-16）

- Git 基线 `9149b0d`（r60，169 个文件）。
- 文档体系建立完成，见 HANDOFF。
- 项目调查结论（已核实/未核实）见 `ARCHITECTURE.md` §1、§12。

## M0 审查

### T-M0-02 LlmSchema — 通过（2026-12-17）

- 审查依据：提交 `c095084`；`git show --stat` 仅含 `llm/LlmSchema.java`、主测试包 `LlmSchemaCheck.java` 与 STATUS/HANDOFF；`javap` 确认 `of/id/formatHint/parse` 与契约一致（嵌套 `Kind`/`Field` 亦为 public，源码核对）。
- 依赖：无 MC/NeoForge/TLM/MaidConfig import（grep 证实）。
- 测试：`LlmSchemaCheck` 113 断言（≥25 要求）；`check-offline.ps1` 全部通过；先前单独运行 2000 次解析 9–10ms。
- 偏差（可接受）：测试文件按任务“测试方法”的明确说明放在主测试包而非“允许修改文件”列的 `llm/` 子包，已由任务自身说明覆盖。
- 结论：接受，移入已完成。

### T-M0-04 LlmGateway 核心 — 通过（2026-12-17）

- 审查依据：提交 `1eb86c6`；文件均在任务允许列表内（5 个新类 + 主测试包 `LlmGatewayCheck.java` + STATUS/HANDOFF）；`javap` 确认 `LlmGateway` 全部公共静态方法签名与 ARCHITECTURE §4.1 一致，`LlmCall`/`LlmPriority`/`LlmTransport` 一致；`LlmLedger` 为包内类。
- 依赖：`llm` 包除日志外仅 JDK；grep 无禁止 import。
- 行为核对（抽查源码 + 354 断言）：拒绝条件（禁用/无传输/去重/预算）返回 false 且不回调；预算分 P1–P3 与 P0 两桶、按主人隔离、72000 tick 滑动窗口；缓存先于预算与去重、TTL 12000 tick、上限 256、不调用传输、不计预算；发送回调只入 `ConcurrentLinkedQueue`，`tick` 先处理到达再处理超时（到达优先），每个请求恰好一次结果或兜底；回调/兜底/解析异常隔离；`reset` 清空运行时状态并丢弃迟到回调；报告字段齐全。测试含跨线程断言、竞态断言与 256 淘汰验证。
- 流程偏差（须记录）：执行 Agent 在 T-M0-04 时段未重新 `begin` 锁（T-M0-01 finish 后锁已空闲），因此没有该任务的协作 finish 回执；代码、测试与 git 提交完整。今后每任务必须重新拿锁；本审查补记于 revision 69。
- 结论：接受，移入已完成；T-M0-05 的依赖 T-M0-02、T-M0-04 至此均已审查通过。

### T-M0-05 TLM 传输与接线 — 通过（2026-12-17）

- 审查依据：提交 `bbc1d0d`；`git show --stat` 仅改动任务允许的 7 个源码文件 + STATUS/HANDOFF；新增 `LlmWiring`、`TlmTransport`。`git diff 7ee7ac2..HEAD` 证实 `LifeDirector`、`MaidCompanions`、`HouseholdBudget` 未被改动（ADR-0003）。
- 依赖边界：`llm` 包中仅 `TlmTransport`、`LlmWiring` import MC/TLM/NeoForge，其余网关/解析/事实类保持纯 Java（grep 证实）。
- 契约核对：`MaidConfig [llm]` 键名/默认值/范围与任务一致（实机生成的配置段确认 `callsPerHour=30`、`interactiveCallsPerHour=20`、`timeoutSeconds=12`）；`TlmTransport` 检查顺序与错误原因符合任务；回调经 `server.execute` 回主线程且设置 `needAddTools=false`；`MaidAiToolsMod` start/tick/stop 接线完整；`---AI统计` 追加网关报告；`/maidtools llm ping` 为所有玩家可用（无 OP 要求），无站点/关闭时输出“未发送”，成功/兜底/离线忽略逻辑符合要求；帮助已更新。
- 实机证据核对：`T-M0-05-session1.log.txt` 含 `[CHAT] [新春酒狐] 模型连通：完成` 与 `网关：ping 发送1 成功1 …`；`T-M0-05-session2-lifeai-false.log.txt` 含 `[CHAT] 未发送：已关闭、预算用尽、正在等待上一次结果或无可用站点。`；配置文件已恢复 `lifeAI=true`（`[llm]` 段保留默认）。截图 `T-M0-05-ping.png`、`T-M0-05-aistats.png`、`T-M0-05-ping-disabled.png`。
- 备注（非阻塞）：token 上限在传输层异步失败，ping 时表现为“模型未返回有效结果”而非“未发送”；P0 超时/错误路径暂只有离线覆盖，实机未触发；帮助说明放在“管理”分类并注明无需 OP。可接受。
- 结论：接受，移入已完成；T-M0-06 依赖解除。

### 证据附录

T-M0-01 执行 Agent 实机证据（2026-12-17，DEV02 / MAIDTEST，游戏全程未切世界；截图位于 `%LOCALAPPDATA%\Temp\opencode\`）：

1. **赠礼后回礼：通过。** 世界状态承接前一日（新春有“回礼心愿：想给主人留一份口粮，记着海晶灯”，背包有面包）；主人与女仆位于干燥草地且空闲。`02:55:16`（测试会话 1）日志出现 `companion meal donor=cc79d3de-c77f-4aba-b4d0-d72f2fb17fab recipient=4e57ee38-2d81-4051-a353-feb6870a8c60 food=minecraft:bread amount=1`（收件人为玩家 UUID）；玩家快捷栏出现面包。`T-M0-01-returngift-changes.png` 显示变化页“主人关系 · 回礼 · 把口粮递给主人（原因：记得主人送过海晶灯）”“主人关系 · 主人 · 关怀+2（献上）”及献上相关喜恶变化。`T-M0-01-session1.log.txt` 保存原始日志行。
2. **主动说出心愿：通过（持久化记录 + 二次触发）。** 新春的 `desire.askedAt=2030646`，`changes` 首条为 `心愿 · 附魔金苹果 · 向主人提起（只表达愿望，不会自己拿取）`；`T-M0-01-wish-asked.png`（03:03 会话）显示变化页同时存在“向主人提起”与新一次“想用（根据个人喜恶自然想起）”；重新进入后等待期间再次出现“1分钟前 · 心愿 · 附魔金苹果 · 向主人提起 / 想用”两张卡片（`T-M0-01-quiet-confirmed.png`）。说明每一条新心愿只在空闲可见时主动提起一次并写入账本。未逐帧截到头顶气泡瞬间，但记录由 `LifeEvents.bubble` 成功后才写入（`OwnerCare.expressWish`）。
3. **安静陪伴：首测未触发，修复后通过。** 首测等待约5分钟后变化页无“安静陪伴”；从实体数据看到 `quietProgress` 长期停在 200 左右。原因：`OwnerCare.quietCompany` 在任意 `!eligible`（空闲女仆的日常小动作/互动/进食都会短暂触发）时立即把 `quietProgress` 清零，5分钟连续计数几乎不可能达成。r60.1 修复：普通中断暂停累计（不清零）；仅当距离上次合格超过 1200 tick（60 秒，覆盖离线/任务/分离/重载）时清零；`quietUntil` 冷却期间仍清零。重新构建部署（SHA256 `1799BF7DD108CBA77D5F44A6AE28EFF8BCD25D83331047F5C92F5BD3702A55F4`），重进 MAIDTEST 在干燥平地空闲陪伴约5分钟后，`T-M0-01-quiet-scroll.png` 显示“1分钟前 · 主人关系 · 主人 · 亲近+1、默契+1 · 原因：安静陪伴”。同游戏日不重复由 `quietUntil=now+24000` 保证，本次未跨日等待复验。
4. 测试造成的世界状态变化：玩家获得新春递回的面包×1（快捷栏可见）；新春背包面包由3变为2（另在等待期间实际使用了附魔金苹果使心愿实现）；玩家位置约 `-635.9, 70, -1668`；游戏内日期到第71天。未改原版好感，未使用 `/give` 给女仆伪造条件。

缺陷与修复提交见 `T-M0-01` 提交；r60 回滚点 `mods\maid_ai_tools-1.8.0.jar.20261217-030437.bak`（SHA256 `9C507A33…`）。

### 模型评测

| 模板 | 用例数 | 格式合规 | FactGuard 违规 | 拒答 | 模型 | 日期 |
|---|---|---|---|---|---|---|
| `ping`（`llm-eval/ping/promptfooconfig.yaml`） | 10 | 未评测：环境未配置 `DEEPSEEK_API_KEY`/`OPENAI_API_KEY`，且不读取游戏内密钥 | 不适用（ping 无 FactGuard 校验） | 未评测 | 示例配置 `openai:chat:deepseek-chat` @ `api.deepseek.com/v1` | 2026-12-17 |

- `ping` 配置已通过本地 `promptfoo validate config -c llm-eval/ping/promptfooconfig.yaml`（promptfoo 0.127.0）：`Configuration is valid.`。运行方法见 `llm-eval/README.md`；有评测 Key 后运行并把实际结果替换上表“未评测”。

## 问题清单

| 编号 | 发现于 | 描述 | 严重度 | 状态 |
|---|---|---|---|---|
| R-001 | 调查 | 既有 LLM 调用未走网关（TD-2） | 中 | 计划于 M2 前 |
| R-002 | 调查 | TLM JAR 补丁内容未复查（TD-3） | 中 | 发布前 |
| R-003 | 调查 | 未做多人/专用服务器测试（TD-4） | 中 | 发布前 |
| R-004 | r60 | 回礼递交、主动心愿、安静陪伴无实机成功证据 | 中 | T-M0-01 |