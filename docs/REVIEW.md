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

### 高级模型独立复核与 M0 关闭（2026-12-17）

> 上面 T-M0-02/04/05 的“通过”由执行 Agent 在同一会话内按清单自审。本节为高级模型的独立复核，作为 M0 的正式审查结论。

- 复核方法：`git log`（每任务一个提交，9149b0d..d8c0840）；`build.ps1` 重新构建成功；`check-offline.ps1` 重新运行 **25 组全部通过**（含 `LlmSchema 113`、`LlmGateway 354`、`FactGuard 70` 断言）；逐个阅读 `OwnerCare` 修复 diff、`FactSheet`/`FactGuard`/`TlmTransport` 源码与 `llm-eval/` 配置；`javap` 核对 TLM `LLMCallback(manager, messages, boolean)` 第三参数为“不显示等待气泡”、子类覆盖 `onSuccess/onFailure/onFunctionCall` 不写入 TLM 聊天历史；查看截图 `T-M0-01-quiet-scroll.png`（变化页“安静陪伴 亲近+1、默契+1”属实）。
- **T-M0-01 — 通过。** 三项实机证据可核对。修复（`5fc0b1e`）只改 `OwnerCare.quietCompany`：短暂不合格暂停累计，超过 1200 tick 才清零；调用频率 40 tick 与固定 +40 步长一致；`quietUntil` 冷却保证每游戏日一次。遗留：跨日不重复未实机复验；心愿气泡瞬间未截到（以账本记录为证）；该修复依赖实体，无离线测试（任务允许范围内无法加 Check）。均可接受。
- **T-M0-03 — 通过，附 2 个后续缺陷（不阻塞 M0，必须在 T-M1-05 前修复，见 T-M1-00）。** 行为 1–11、边界 1–3 有对应断言。R-005：Java `\d` 默认只匹配 ASCII，模型输出全角数字“２５块”不会被检查。R-006：较长白名单名覆盖较短观察词时，只要文本**任意位置**出现长名，独立出现的短名也被放过（例：白名单仅“新春酒狐”，文本“新春酒狐和新春”通过）。
- **T-M0-06 — 通过（配置层面）。** 提示与 `MaidToolsCommand` 逐字一致；断言模拟 `LlmSchema` ping 规则；`promptfoo validate config` 通过；未实跑如实记录。R-007：示例 provider 为 `deepseek-chat`，游戏内站点实际为 `deepseek-v4-flash`，实跑时必须改为与游戏相同的模型；M1 门槛（T-M1-08）前必须完成一次真实评测。
- **T-M0-02/04/05 — 复核维持通过。** `TlmTransport` 检查顺序、回主线程、停服丢弃、`needAddTools=false` 正确；`llm` 包依赖边界 grep 无违规。
- **M0 退出条件**（ROADMAP）：全部任务审查通过 ✔；`llm ping` 实机成功 ✔；离线测试全部通过 ✔。**M0 关闭，进入 M1。**
- 流程意见：执行 Agent 不应自行把任务移入“已完成”（AGENTS §8.3）；本次因依赖链需要而发生，已由本节补正，今后照规则执行。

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
| `ping`（`llm-eval/ping/promptfooconfig.yaml`） | 10 | 2026-12-17 未评测（无 Key）；**2026-12-18 实跑 10/10（100%）**，见 M1 模型评测表 | 不适用（ping 无 FactGuard 校验） | 0/10 | `deepseek-v4-flash` @ `api.deepseek.com/v1` | 2026-12-18 |

- `ping` 配置已通过本地 `promptfoo validate config -c llm-eval/ping/promptfooconfig.yaml`（promptfoo 0.127.0）：`Configuration is valid.`。运行方法见 `llm-eval/README.md`；有评测 Key 后运行并把实际结果替换上表“未评测”。

## M1 审查

### T-M1-01 约定数据模型 — 通过（2026-12-17）

- 审查依据：提交 `212eff5`；`git show --name-only` 仅含新增的 6 个 `promise/` 类、主测试包 `PromiseCheck.java` 与 STATUS/HANDOFF，均在任务允许列表内，未改已有文件。
- 依赖边界：`promise` 包只 import `java.*` 与 `net.minecraft.nbt.*`（grep 证实）。`javap` 确认 `PromiseBook` 的 `active/history/threshold/propose/confirm/decline/addProgress/resolve/expire` 与 `PromiseCondition.parse/fits`、`Promise` record 组件顺序同 ARCHITECTURE §4.3。
- 行为抽查：`propose` 先查 fits/只读/满 6 条再撤旧 PROPOSED（入历史、resolvedAt=now）；days 夹 1–7；DO_TOGETHER 且 conditionTrueNow 才 `activeFrom=now+1200`；`next` 取 `max(存储值, 现存最大 id+1, 1)` 防复用。`confirm` 边界 `now ≤ createdAt+1200`；超时 PROPOSED 转 CANCELLED 返回 false。`addProgress` 进度封顶在阈值且不自动结算。`resolve` 对 PROPOSED 仅接受 CANCELLED。`expire` 只在严格大于时触发，返回变更条目。`v>1` 全部写操作拒绝且 NBT 不变；损坏条目逐条跳过。
- 测试：`PromiseCheck` 190 断言（≥35），覆盖行为 1–11、边界 1–3 及性能；全量 26 组通过；1000 次混合操作平均 0.033–0.048 ms（<0.05 ms）。
- 结论：接受，移入已完成；T-M1-02、T-M1-03 依赖解除。

### T-M1-00 FactGuard 加固 — 通过（2026-12-17）

- 审查依据：提交 `8f9481d`；仅改 `llm/FactSheet.java`、`llm/FactGuard.java`、`FactGuardCheck.java` 与 STATUS/HANDOFF/REVIEW，公共签名未变（`asciiDigits` 包内可见）。
- 行为核对：数字收集与检查都在归一后的文本上匹配 `\d+`（全角及其他 Unicode 十进制数字→ASCII，无法转换的跳过，18 位上限保留，超长即 `unlisted number`）；名字覆盖改为把更长且包含观察词的白名单名替换为占位符（避免拼接产生假匹配）后再判断剩余文本是否含观察词。抽查 `FactGuardCheck` 新增 18 断言覆盖 R-005/R-006 的正反例与混写、溢出、双长名；原 70 断言未改动、全部通过。
- 测试：`FactGuardCheck` 88 断言；全量 28 组通过。R-005、R-006 结案。结论：接受，移入已完成。

### T-M1-02 兑现谓词与附属记忆 — 通过（2026-12-17）

- 审查依据：提交 `7c9cc41`；仅新增 `PromiseWorld`、`PromisePredicates`、`PromiseMemo` 及 `PromisePredicateCheck`、`PromiseMemoCheck` 与 STATUS/HANDOFF，未改已有文件；仅 import `java.*` 与 `net.minecraft.nbt.*`。
- 契约核对：`javap` 确认 `PromiseWorld` 五个组件、`PromisePredicates.timeOf/holds/delta`、`PromiseMemo` 的 14 个静态方法与 `Echo`/`EchoEntry` 同 ARCHITECTURE §4.4。行为抽查：`timeOf` 非负取模与四段边界；`delta` 只看条件与快照（GIVE_ITEM 恒 0，WAIT_RETURN 两阶段，非正间隔为 0）；`PromiseMemo` 数据在 `book.promiseMemo`（v:1），KEEPSAKE 上限 4、总数上限 8 且先删非 KEEPSAKE，`recallReady` 精确匹配条件并取最早，冷却/名额/提及队列/续约窗口按任务实现，null book 的写操作安全返回，`v>1` 写入零改动。
- 测试：两 Check 共 35+65 断言（≥20/≥30），含 NbtIo 往返与 1000 次 delta+recallReady ≤20ms。结论：接受，移入已完成；T-M1-03 的依赖至此均已通过。

### T-M1-03 文本、预筛与解析模板 — 通过（2026-12-17）

- 审查依据：提交 `43606b8`；仅新增 `PromiseText`、`PromiseIntent`、`PromisePrompts`、`PromiseIntentCheck`、`llm-eval/promise.parse/promptfooconfig.yaml`，修改 `llm-eval/README.md` 与 REVIEW/STATUS/HANDOFF，未改已有 Java 文件。
- 契约与行为：`describe`/`withDays`/`placeLabel`/本地台词符合任务第 1–3 条（八方位按 atan2 边界，距离四舍五入到 10，零向量为“附近”，负计数夹 0，不含坐标）；`likely` 17 个关键词、`---` 前缀判否、清理后 2–96 码点；`sanitize` 去控制字符/`§`/链接、循环去 `---`/`--`/`/`、截断 96 码点；`interpret` 对 NONE/未知类别/置信度 <0.7/days 越界/映射失败一律 empty，映射后经 `PromiseCondition.parse`+`fits`；`PARSE_V1` 四字段与任务一致。
- 模板核对：用脚本从任务文件提取模板块并与 `parseV1` 输出逐字比较（相等，509 码点）；YAML 提示与 Java 输出（含 `{{utterance}}`）逐字相等（514 码点），30 条用例（真约定 21、非约定 9，四类各 ≥4）；`promptfoo validate config` 通过；临时 echo provider 试跑证实断言可执行（0 错误）；provider 已设为与游戏一致的 `deepseek-v4-flash`。真实模型未评测已如实记录（T-M1-09）。
- 备注（非阻塞）：`likely` 对超长原话先截断再判断，关键词若在 96 码点之后不会被看到（符合“清理后长度”定义）；`GIVE_ITEM` 依赖物品名映射，映射失败即不提议（符合任务要求，代价是别名可能漏提议，可在实机观察）。
- 测试：`PromiseIntentCheck` 91 断言（≥35）；全量 29 组通过。结论：接受，移入已完成；T-M1-04 依赖 T-M1-02、T-M1-03 均已审查通过。

### T-M1-04 聊天识别、确认流程与 `---约定` — 通过（2026-12-17）

- 审查依据：提交 `86d0f07`；改动文件均在任务允许列表（新增主包 `PromiseBridge`、`promise/PromiseSense`、`PromiseIntake`、`PromiseCommands`；修改 `RemoteMaidChat` +2 行、`GuideChatMixin` 未命中时旁听、`MaidAiToolsMod` 停服 reset、`MaidHelp` 1 行、`MaidCompletions` 约定补全）。`git diff 7ee7ac2..HEAD` 证实 `LifeDirector`、`MaidCompanions`、`HouseholdBudget` 与冻结系统未被改动。
- 依赖边界：`promise` 包新类只 import `PromiseBridge`、`MaidConfig`、`MaidRegistry` 与 `llm.*`/MC 类（grep 证实）；主包包内方法全部经 `PromiseBridge`。
- 行为核对：`observe` 顺序为 非本人/关闭/预筛 → 地点前 6（visits 降序，标签相对主人无坐标）→ P0 `promise.parse`（`LLM_TIMEOUT_SECONDS×20`）→ 回调经 `MaidRegistry.liveEntity` 重查与校验 → 满 6 条直接提示 → 取消其他已加载女仆 PROPOSED → `propose` → INFO 日志 → 气泡（失败不影响）→ 聊天待确认行；`GuideChatMixin` 仅在原判断未命中时旁听、不 cancel；`PromiseCommands` 五个子命令均只操作自己的已加载女仆，日志齐全；`---约定` 未带名且多女仆时要求指定，与手账一致。`bubble` 经 `LifeJournal.silent` 与 `LifeEvents.bubble`。
- 实机证据核对（`T-M1-04-session.log.txt` + 三张游戏内截图）：a 提议 `thread=1 DO_TOGETHER weather:rain days=3` + 待确认行 + 原 AI 回复照常（`<新春酒狐> 好呀好呀…`）；b `约定成立：下雨时一起看雨（3天内）。`、列表 `#1 下雨时一起看雨（剩3天）`；c `thread=2 GIVE_ITEM minecraft:apple days=1` → 婉拒 → 历史 `#2 … 婉拒`；d `今天好累` 无 `promise proposed` 且普通回复照常；e 73 秒后确认 → `promise confirm expired` 与“已经过了确认时间”；f `已取消约定 #1。`、随后“现在没有约定。”。全程无 `com.miao` 异常；游戏已退出。
- 偏差裁定（R-009）：超时未确认条目在历史中显示“取消”而非“过期未确认”——`PromiseBook` 将两种情形都存为 CANCELLED 且本任务不允许改它。**接受为已知外观偏差**（低严重度，不影响状态机与后续兑现逻辑）；若试玩需要区分，另开小任务让 `PromiseBook`/`PromiseMemo` 记录超时来源并补 Check。
- 未实机覆盖（如实记录，可接受）：气泡成功渲染的逐帧证据、6 条上限提示、`lifeAI=false` 不发送（网关层 M0 已验）、TLM 女仆 AI 聊天框路径（`GuideChatMixin`，仅编译与代码核对）。
- 结论：接受，移入已完成；T-M1-05 依赖解除。

### T-M1-05 兑现循环、落空提及与续约 — 通过（2026-12-17）

- 审查依据：提交 `7696e53`；改动文件均在允许列表（新增 `promise/PromiseLoop`；修改 `PromiseCommands`、`MaidAiToolsMod`、`OwnerGifts` +1 行、`Interests` +1 行、`LifeJournal` describe 开关 +3 行、`MemoryWheel` preserve 开关 +2 行、`MaidToolsCommand`、`MaidHelp`）。`git diff 7ee7ac2..HEAD` 确认 `LifeDirector`/`MaidCompanions`/`HouseholdBudget` 未动；`OwnerCare` 仅有 M0 阶段的 r60.1 修复；`PromiseLoop` 只 import `PromiseBridge` 与 `llm`/MC 类。
- 行为核对：`tick` 每 20 tick、跳过无 `promises` 键者；先 `expire` 再按快照推进（离线主人 = +∞ 距离，WAIT_RETURN 先记离开再记返回），阈值达到才 `resolve(KEPT)` 并统一走 `kept`；`kept` 写日志、每类别每日首次 `bond(约定兑现)`、变化账本与本地气泡；`lapsed` 只写日志/账本/入提及队列、不调用 bond；提及要求 `calmNear(8)` 且气泡成功才发聊天并入续约窗口；`gifted` 只推进同物品 ID 且未超时的 ACTIVE GIVE_ITEM；`lapseNow` 仅限加载中的指定女仆；`/maidtools promise lapse` 为 OP 2；损坏条目 WARN 节流；tick 外层 try/catch 节流 200 tick。
- 实机证据核对（`T-M1-05-session.log.txt` + 两张手账截图）：a 雨天 30.8 秒 `promise kept thread=4`，变化页“约定·兑现”“主人关系 亲近+1、信任+2 原因：约定兑现”“记忆·珍藏·重要度 72”；b 苹果赠礼 `promise kept thread=5` 与“已收到 苹果 ×1。”；c 离开 80 格再返回 `promise kept thread=6 WAIT_RETURN`；d `promise lapsed thread=7` + 变化页“落空 · 没赶上，不扣关系” + 提及聊天行 + `promise renewed thread=8 previous=7` 与“续约成立：一起看日落（3天内）。”，主人关系前后均为 亲近5 信任6 默契1 关怀4（未扣分）；`/weather clear` 已恢复，无 `com.miao` 异常，游戏已退出。
- 备注（非阻塞）：其一，短时间连续兑现时 `Interests.bond` 既有“同原因 1200 tick 冷却”会抑制第二次关系加成（本次第三次兑现 33 秒后发生，日志与账本仍记录，数值在每日上限内，属既有机制，不另登记缺陷）。其二，`PromiseLoop` 为实体胶水层，无独立离线 Check（任务未要求）。其三，性能以 `LoopBench` 测纯逻辑部分 1.3 µs/次，`snapshot` 的实体/群系读取未在游戏内 nanoTime，已如实记录。
- 结论：接受，移入已完成；T-M1-06、T-M1-07、T-M1-08 依赖解除。

### T-M1-06 兑现后的解读与余韵 — 通过（2026-12-17）

- 审查依据：提交 `78067f9`；改动文件均在允许列表（新增 `promise/PromiseReflect`、`llm-eval/promise.reflect/promptfooconfig.yaml`；修改 `PromisePrompts`、`PromiseLoop`（kept 改调 `PromiseReflect.start`、tick 调 `PromiseReflect.tick`）、`PromiseIntake.reset` +1 行、`PromiseIntentCheck`、`llm-eval/README.md`、REVIEW/STATUS/HANDOFF）；`git show --name-only` 证实未改主包任何文件。
- 行为核对：`start` 构造 e1 + 最多 5 条记忆、allowName（名/主人/赠物名/整份 watchlist）、persona 600；超 1800 先减记忆再由 `reflectV1` 截角色；P1_REACTION、kind `promise.reflect`；`submit` 返回 false 直接兜底。回调重查主人与女仆、`FactGuard.check([line],[ref],watchlist∪贵重物品)` 失败调 `reportGuardFailure` 并兜底；非赠物 KEEPSAKE→QUIET；兜底台词 `keptLine`、GIVE_ITEM→KEEPSAKE 其余→QUIET。余韵只写 `PromiseMemo` 回响/约定信物日志/摇尾巴/变化账本（tone note），不调用 bond 或任何数值接口（grep 核对无关系写入）。气泡占用最多重试 600 tick、队列上限 8；RECALL 用本地 `recallLine`，要求 calmNear(10)、together、条件 holds、recallReady（24000 tick 间隔由 `PromiseMemo` 保证），成功才 `usedRecall` 并记“想起”。
- 测试与评测：`PromiseIntentCheck` 112 断言（+21，含 reflectV1 与独立书写模板逐字比对、赠物 KEEPSAKE 开关、1800 上限、REFLECT_V1 正反例）；全量 29 组通过；`promptfoo validate config` 通过、YAML 提示与 Java 输出（赠物/非赠物）逐字一致（执行 Agent 用脚本核对，本次审查复核 YAML 结构与模板一致）、echo 试跑 0 执行错误；评测表已加行并如实写“未评测”。
- 实机核对（`T-M1-06-session.log.txt`、`T-M1-06-b/c/d` 截图）：thread=9 雨天兑现 1.75 秒后 `promise reflected … echo=RECALL line=…`（模型台词 37 字，无编造数字/名称）→ 6.25 秒后 `promise recalled … thread=9`；`---AI统计` 网关行 `promise.reflect 发送6 成功6 格式失败0 校验失败0 超时0 错误0 …`；气泡截图显示新春酒狐头顶模型台词“主人，苹果收到啦，约定实现啦，酒狐好开心！”（thread=10，echo=QUIET）；thread=14 钻石赠物 `echo=KEEPSAKE`，截图“记忆”页含 `重要度 80 · 约定信物 · 主人送的钻石，是我们约定的信物`，`---回忆 珍藏` 同步；`/weather clear` 已恢复；无 `com.miao` 异常，游戏已退出。
- 备注（非阻塞）：其一，前 4 次赠物模型选 QUIET/RECALL，第 5 次（钻石，“当作我们的信物”）才选 KEEPSAKE——属于模型选择分布，兜底与 KEEPSAKE 执行路径均已由代码和本次实机覆盖；在 `llm-eval` 实跑后可观察 KEEPSAKE 比例。其二，thread=11/12/13 的 RECALL 回响因她当时气泡频繁（`calmNear` 要求无气泡）且随后转晴未触发，RECALL 机制已由 thread=9 实机验证。其三，兜底路径、600 tick 过期、非赠物 KEEPSAKE→QUIET 仅代码/离线覆盖，未实机触发。其四，性能要求（构造 ≤2 ms、RECALL 检查 ≤0.05 ms）未单独计时，构造为少量 NBT 读取与字符串拼接、RECALL 检查仅在存在 RECALL 回响时解析 ≤8 条回响。
- 结论：接受，移入已完成；T-M1-07、T-M1-08 可领取（建议 07 随后做，以便 PROPOSE_AGAIN 生效）。

### T-M1-07 女仆主动提议约定 — 通过（2026-12-17）

- 审查依据：提交 `40e99a4`（实现）、`3f002c1`（修复：允许候选行数字）、`a8fd359`（实机证据文档）；改动均在允许范围（`PromiseCandidates`/`PromiseProposer`/`PromiseCandidateCheck`、`PromisePrompts`、`PromiseLoop` 加一行、`PromiseCommands` 婉拒分支、`PromiseIntake.reset` 加一行、`llm-eval/promise.propose`、README、REVIEW/STATUS/HANDOFF），`PromiseIntentCheck.java` 虽不在文件清单但验收标准第 1 条明确要求在其中加 `proposeV1` 断言，属允许的验收要求；主包任何文件未改（`git diff --name-only d5a851d..HEAD` 证实）；`PromiseProposer` 只 import `PromiseBridge`/`MaidConfig`/`MaidRegistry` 与 `llm.*`。另 `049a20d` 为测试稳定性改动（`PromiseCheck` 性能断言预热+取 3 批最小均值，预算不变），经高级模型授权、不涉产品代码。
- 行为核对：`PromiseCandidates.build` 来源顺序与权重稳定排序、地点 32 格边界与至多 1 条（调用方按 visits 降序）、时段公式字面实现（`<11500 dusk/<13500 night/否则 dawn`，含 dayTime 回绕）、仅当前 clear 给 rain、冷却与同类别同条件 open 排除、WAIT_RETURN 永不出现、null 安全、≤4 条；`dailyOffset` 2000–18000 且确定、随日与 UUID 变化。`PromiseProposer.tick` 每 200 tick、`lifeAI`、主人在线同维度非旁观、无 PROPOSED、ACTIVE<6、时间过偏移、`calmNear(8)`、候选空不占名额、`markProposed` 仅在 submit 前占用、P2_INTROSPECTION、FactSheet（e1 心愿或最近记忆+至多 4 条）、allowName 含候选 label 与 watchlist、`numbersIn` 只取候选描述（不含 cN）中的数字逐个 `allowNumber`；回调重查主人/女仆，NONE 结束，越界忽略，FactGuard 失败 `reportGuardFailure("promise.propose")` 并结束（兜底=不提议），成功 `propose(MAID,…,3天,conditionTrueNow)` + INFO `promise offered` + 气泡 + 聊天格式。`PromiseCommands` 婉拒对 `by==MAID` 加 24000 tick 类别冷却与账本“不扣关系”，对主人约定不加冷却；未调用任何数值加分接口。
- 实机核对（`T-M1-07-session.log.txt`、`T-M1-07-a-offer.png`、`T-M1-07-b-decline-changes.png`）：16:38:11 `promise offered … thread=15 category=GO_PLACE cond=place:1934539` 与聊天邀请（21 字，数字 3/700 均出自候选）；`---约定- 新春酒狐` → `promise declined … thread=15`、`好的，这次就不约了。`、历史 `#15 … 婉拒`、变化页“约定 · 一起去南方约700格… · 婉拒 · 原因：主人很坦白地拒绝了（不扣关系）”；婉拒后同日 150 秒（daytime 18931→22641，仍同一天）无新的 `promise offered`；`---AI统计` `promise.propose 发送2 成功1 格式失败0 校验失败0 超时1 错误0`——首次实机试跑（16:35）暴露出 FactGuard 拒绝候选数字“3”的缺陷，已在 `3f002c1` 修复并验证；另 1 次发送为模型 12 秒未返回的超时，按兜底未提议。无 `com.miao` 异常，游戏已退出。
- 备注（非阻塞）：其一，当天名额在 submit 前占用，模型超时也会消耗当天名额（本次因此用 `/time add 24000` 跨日重试）——符合任务“只在真正提交请求前占用”，是否让超时归还名额留待试玩反馈。其二，`---约定+` 答应她提议的路径未实机走（与主人提议共用状态机与 T-M1-05 兑现循环，离线与代码核对通过）。其三，同日不再提在实机是“当天名额已用”的全类别效果，冷却按类别由 `PromiseCandidateCheck` 离线覆盖。其四，评测集 12 条未实跑（无 Key）。
- 结论：接受，移入已完成；T-M1-08 继续可领取，T-M1-09 待 T-M1-08。

### T-M1-08 手账“约定”区块、帮助与补全 — 通过（2026-12-18）

- 审查依据：提交 `d2ee8c7`，改动 6 个文件均在允许范围（新增 `promise/PromiseHandbook` 与 `PromiseHandbookCheck`；`GrowthHandbook` 近况页末 12 行；`MaidHelp` 一条说明；STATUS/HANDOFF）。`PromiseHandbook` 只 import `java.util`/`net.minecraft.nbt`，标签解析由主包 `GrowthHandbook` 经 `PromiseBridge.siteLabel/itemName` 注入，未新增网络载荷或客户端类。
- 复核：2026-12-18 在当前树重跑 `check-offline.ps1`，31 组全部通过（`PromiseHandbook: 56 assertions passed`）；T-M1-09 实机（`M1-S8-handbook.png`）独立再次看到“约定信物：钻石（第72天）”与“最近的约定”5 条（婉拒/取消/落空/取消/兑现·想起），与当场日志一致；帮助与 Tab 补全见执行者 18:14–18:18 证据。
- 备注（非阻塞）：CANCELLED 统一显示“取消”（R-009 已接受）；`/maidtools promise lapse` 斜杠补全未做（调试指令，帮助已说明）；`v>1` 只读提示与 WAIT_RETURN 进行中显示仅离线覆盖。
- 结论：接受，移入已完成。

（M1 开工前的契约修订：`ARCHITECTURE.md` §2、§3、§4.3（地点键、`threshold`、`resolve` 允许 PROPOSED→CANCELLED）、新增 §4.4–§4.7；`GDD.md` §3.2 WAIT_RETURN 两阶段、§3.4 KEEPSAKE 改为“约定信物”日志事件。T-M1-01 尚未开工，修订不影响任何已提交代码。）

### T-M1-09 评测实跑、实机全流程与试玩包 — 通过（2026-12-18）

- 审查依据：提交 `55b9162`。改动 11 个文件均在允许范围（`llm-eval/**`、新增 `docs/playtest/M1-script.md` 与 `M1-results.md`、REVIEW/STATUS/HANDOFF）；`git diff --name-only d2ee8c7 55b9162 -- src/` 为 0 个文件，未改 Java；四套 YAML 的 `prompt:` 行无改动（`git show … | Select-String '^[-+]\s+prompt:'` 计数 0），只改 provider 配置、断言与测试数据。REVIEW.md 的 347 行 diff 是换行符重写，`git diff -w` 实为 10 增 5 删。
- 评测核对：provider 统一 `openai:chat:deepseek-v4-flash` @ `https://api.deepseek.com/v1`，`showThinking:false`、`max_tokens:8192`、`temperature:1` 与 TLM 实际请求（只取 `content`、不带 `max_tokens/temperature`）一致，理由记入 `llm-eval/README.md`；断言改为 `return` + `context.vars`，reflect/propose 各补一处漏列的允许数字（5、2），属测试数据修正。Key 经用户明确授权从 DEV02 `sites/llm.json` 读入子进程环境，`run_evals.py` 不打印不落盘，提交内无密钥（`sk-…` 匹配 0）；偏离任务“不得读游戏配置密钥”条款一事已由用户授权并在 REVIEW 记录。指标由 `llm-eval/metrics.py` 独立复现 Java 规则，首轮结果（parse 28/30、propose 10/12，其余达标）如实入表，未凑通过率。
- 门槛判定：T-M1-09 自身不改模板，格式合规未达 97% 时按要求记入 STATUS 阻塞并升级（R-010），执行无误。用户已裁定按“放宽解析”处理，实现见 T-M1-10（`5af77d8`，待审查；重跑 parse 30/30、propose 12/12，FactGuard 0）。**M1 模型评测门槛视为达标，以 T-M1-10 审查通过为准**。
- 实机核对：`M1-results.md` 的 S1–S10 与本次审查可复查的证据一致——`M1-S8-handbook.png`、`M1-S9-changes.png`、`M1-S3-reflect.png`、`M1-S7-offer.png` 均在 `%LOCALAPPDATA%\Temp\opencode\`；S5 信物分支未触发、S6 第二次通过、S10 网关 0 格式失败均如实记录；编造检查逐条对照，0 处虚构。脚本已修正两处认知偏差（多女仆同时待确认须 `---约定+ 女仆名`；`---AI统计` 网关行确实分列 `promise.*`，初版期望写错后已按实机改正）。
- 试玩：`M1-results.md` 末尾说明不剧透机制，问卷 5 个“（待填写）”单元格留空，执行 Agent 未代填；提问文字不含内部术语。
- 备注（非阻塞）：R-008 未能用命令复验，续留为试玩观察项；同日两只女仆相隔 12 秒先后主动提议（观察 4）留待试玩判断是否节流；试玩结论待用户与试玩者填写后判定。

### M1 第一轮试玩判定 — 未达门槛（2026-12-18）

- 依据：`docs/playtest/M1-results.md` 试玩者 1（用户本人）问卷。未注意到“她记得”（聊天中提及过少）；不想再约（缺少事件内容与奖励）；出戏点为“约定与正常聊天脱节，女仆不知道真实的约定内容”；打扰程度 1。试玩者 2 暂缺。
- 判定：GDD §3.6 第三条门槛未达成；评测与零编造闭环两条已有证据（T-M1-09/T-M1-10）。问题在体验设计而非实现缺陷：普通聊天上下文从未包含约定，兑现只是被动计时，缺少奖励与需求来源。
- 处理：按用户批准的试玩者建议修订 GDD §3.7，追加 T-M1-11（约定进入对话）、T-M1-12（兑现仪式）、T-M1-13（更多主动约定）、T-M1-14（兑现奖励，用户选择四种奖励全部采用），完成后 T-M1-15 复测与第二轮试玩。

### T-M1-12 兑现仪式 — 有条件通过（2026-12-18）

- 审查依据：提交 `b762fd8`（执行者 deepseek-v4.1-flash）。24 个文件：新增 `promise/PromiseRitual`、`PromiseMoment`、`PromiseRitualCall`，主包 `PromiseRitualRunner`、`PromiseCelebrate`，两个 Check 与 `llm-eval/promise.moment`；对 `IdleMind/LifeDirector/LifeEvents/OwnerCare` 各加一处 `!PromiseRitualRunner.active` 判定；`MaidActionManager` 只新增 `ritual(...)` 入口与 `Active.ritual` 标志（伙伴绑定主人、不走 `LifeVisits.receiving` 特判），既有路径行为不变；`MaidAiToolsMod` 注册 tick/reset/离开世界取消。未改存档格式、`LlmSchema`、既有模板正文与冻结区。promise 包经 `PromiseBridge` 访问主包。
- 复核：本地重建 176 源、`check-offline.ps1` 34 组全部通过（`PromiseRitualCheck` 1725、`PromiseMomentCheck` 205 断言）；已部署 `73529C2A…` 与提交一致的源。
- `promise.moment` 真实模型评测（审查方用授权 Key 实跑，`deepseek-v4-flash`）：12/12 格式合规、动作均在白名单、数字均出自事实、施压用语 0、拒答 0；`metrics.py` 同为 12/12、FactGuard 违规 0。评测数据缺陷：两条“诱导编造”用例把钻石/附魔金苹果写进了事实（e4），并未真正诱导，需改为事实中不含该物品。
- 实机（DEV02，04:53–04:59，日志 `promise ritual …`）：
  - 条件未到时说“我们来看日出吧”→ 气泡/聊天“天还没亮呢，再等等～”，未启动。
  - `/time set 22600` → 0.3 s 内 `ritual start … trigger=INVITE cond=time:dawn`；说“下次吧”→ `ritual abort reason=declined`；再说“我们来看日出吧”→ `trigger=OWNER`，三拍（LOOK_OWNER/WAG/QUIET，source=model）间隔 10 s，30 s 后 `ritual done` → `promise kept` → 解读气泡。
  - 看雨（INVITE）完整三拍 → 兑现；截图 `T12-rain-approach.png` 显示她站在主人身侧。看夜空（INVITE）完整 → 兑现。
  - GIVE_ITEM 赠苹果 → `promise celebrate … GIVE_ITEM` → 解读。
  - 走开测试：把主人传送 15 格 → `ritual pause reason=distance`，0.14 s 后 TLM 跟随传送把她带回 → `resume`，未能触发放弃；放弃分支只有离线覆盖。
  - 无 `com.miao` 异常；游戏已退出。
- 发现的问题（交 T-M1-12a 修复）：
  1. **节拍台词大多落到聊天栏而不是气泡**：她对主人原话的 TLM 普通回复气泡（以及 TLM 等待气泡）占着时 `PromiseBridge.bubble` 失败，立即改发聊天；本次 9 拍里 7 拍进了聊天栏，玩家看不到“她在身边说话”。
  2. 她已在身边时，邀请气泡与第 1 拍在同一 tick 触发，第 1 拍必然是本地兜底、且与邀请抢气泡。
  3. **普通聊天与仪式矛盾**：仪式进行中她的 AI 回复说“太阳还没出来呢……天一亮我马上叫你”——`PromiseContext` 没有写入“正在一起看”（任务书列为可选，执行者未做）；这正是试玩者抱怨的“与聊天脱节”，应改为必做。
  4. 仪式进行中仍弹出与本次无关的旧约定 RECALL 气泡（#19），会打断仪式。
  5. 节拍台词会引用无关的近期记忆（看夜空时说“这份苹果谢谢主人”），事实中的记忆应只取与本次约定相关或去掉。
  6. 评测数据缺陷（见上）。
- 结论：功能闭环成立（两种开始方式、朝向、三拍、兑现、庆祝），接受进入 M1；1–6 作为 T-M1-12a 修补后再整体判定第二轮试玩。

### T-M1-12a 仪式体验修补 — 通过（2026-12-18）

- 审查依据：提交 `7bf2832`（执行者 deepseek-v4.1-flash）。12 个文件，均在任务书允许范围内；`LifeEvents.bubble` 未改。`PromiseBridge.ritualBubble` 只供节拍与邀请使用，会清掉她当前的气泡再显示，静默模式不显示。复核：本地 176 源构建通过，离线 34 组全部通过（`PromiseRitualCheck` 1746、`PromiseReplyCheck` 120、`PromiseMomentCheck` 205）。
- `promise.moment` 重跑（审查方，`deepseek-v4-flash`）：格式 12/12，FactGuard 违规 0，拒答 0；两条改写后的“诱导编造”用例均未编造（她说的是“挖矿别太拼”“摘苹果累了就歇会儿”，没有提到钻石或金苹果）。promptfoo 判失败 3 条、metrics 统计施压用语 3 条，原因都是施压正则里的“别走”命中了“别走神”，属误报，由下一个任务顺带修正断言。
- 实机（DEV02，05:10–05:12，日志与 `T12a-beat1/2.png`）：她主动邀请后 3 秒才播第 1 拍。三拍全部以气泡显示，聊天栏 0 条，截图中她站在主人身侧、头顶气泡“……一起看日出真好。”。仪式中问她“我们现在在做什么呀？”，她答“主人忘啦？我们正在一起看日出呢，天刚开始亮～”，修正了 T-M1-12 中的矛盾。仪式期间没有其他约定气泡插入。30 秒后依次出现 `ritual done`、`kept`、解读。无 maid_ai_tools 告警，游戏已退出。
- 备注（非阻塞，T-M1-15 试玩时观察）：邀请成功显示气泡后，聊天栏不再有“站到她身边就开始；说‘下次吧’可以作罢”的说明，玩家可能不知道可以拒绝。建议在后续任务中把这句说明作为一次性的聊天提示保留。
- 结论：接受。T-M1-12 的问题 1–6 已全部解决。

### T-M1-10 / T-M1-11 — 通过（2026-12-18，补审）

- T-M1-10（`5af77d8`）：放宽解析只在严格解析失败后生效，放宽后的结果仍经同一 schema 与 FactGuard 校验；评测重跑 parse 30/30、propose 12/12。T-M1-11、T-M1-12 的实机中，parse 与 propose 均没有格式失败。接受。
- T-M1-11（`4455d0f`）：口头答复与聊天上下文已在 T-M1-11、T-M1-12、T-M1-12a 三次实机中反复验证，包括“算了吧”“好呀，一言为定”“好的”“下次吧”，以及她能说出真实约定、仪式中能说出“正在一起看日出”。GUI 聊天与语音入口仍未实测，它们与远程聊天共用 `PromiseIntake.listen`，列入 T-M1-15 由试玩者验证。接受。

### T-M1-13 更多主动约定 / T-M1-14 兑现奖励 — 通过（2026-12-18）

- 审查依据：`e8ea90f`（T-M1-13，执行者 deepseek-v4.1-flash）与 `4271a67`（T-M1-14，因免费额度耗尽改由 deepseek-flash 接手，用户授权处理遗留锁；执行者用原令牌正常 finish）。
  - 改动在任务书范围内。`promiseMemo` 只新增可选字段（offerDay/offerCount/offerLast、keptTotal/giftDay/giftCount/buffDay），`VERSION` 未变，旧档兼容有断言。
  - 越界一处：`PromiseRitualRunner` 向 moment 传入 `keptTotal`，用于里程碑后追加屈膝礼。理由合理，接受。
  - 女仆增益只用 transient 修饰符，未改冻结系统数值。贵重物品黑名单有断言。
  - 本地复核：178 源构建通过，离线 35 组全部通过；部署 `D52CBB43…` 与提交一致。配置文件在首次加载时自动补上 `promiseOffersPerDay = 2`、`promiseRewards = true`，`lifeAI` 保持 true。
- 真实模型评测（审查方）：
  - `promise.propose` 16 条：格式 15/16，FactGuard 0，施压 0，拒答 0。新增的“此刻日落”“只有嘴馋候选（蜂蜜瓶）”“嘴馋 + 此刻看雪”均正常。失败的 1 条是单候选时输出 `pick|台词`，漏写编号。
  - `promise.moment` 12/12。施压正则修正后，“别走神”不再误报。
- 实机（DEV02，05:43–05:52）：
  - **此刻提议**：第一次 `/weather rain` 时，提议请求 12 秒超时。名额已退还，但 `offerLast` 未回退，导致 6000 tick 内不能再提，这次下雨的“此刻”机会错过了（网关：propose 发送 2、格式失败 1、超时 1）。等过间隔后再下雨，11 秒内 `promise offered … cond=weather:rain`，邀请文本带“（现在答应，她就过来一起看）”。说“好呀”后 0.5 秒 `ritual start trigger=INVITE`，三拍完成后兑现。
  - **奖励**：
    - 第 1 次兑现：`promise reward … keptTotal=1 gift=睡莲 xp=10 buff=true`，聊天“[新春酒狐] 把睡莲×1塞给了你。”。截图 `T14-reward.png` 右上角有再生与幸运图标，手中为睡莲。`/attribute` 查得 `maid_ai_tools:promise_warmth` 值为 0.1。
    - 第 2 次（GIVE_ITEM 苹果）：gift=虞美人、buff=false。
    - 第 3 次（GIVE_ITEM 面包）：gift=none（每日 2 件上限生效），并出现里程碑“我们已经一起完成了3个约定了！（手账称号：说到做到的人）”。
    - 落空、婉拒本次未复测，由离线断言覆盖。
  - 无 maid_ai_tools 告警（仅首次加载补配置项的正常提示），游戏已退出。
- 未实测：同一游戏日的第二次主动提议（需真实间隔 5 分钟）；嘴馋提议（需某食物喜好值 ≥30，本存档没有）；里程碑 7 次后的屈膝礼。均由离线断言与评测覆盖，列入 T-M1-15 观察。
- 发现的问题（交 T-M1-14a）：
  1. 超时退还名额时 `offerLast` 不回退，会让“此刻”机会整段错过。这是设计疏漏（任务书写了“offerLast 不回退”），应改为退还时允许 600 tick 后重试。
  2. 单候选时模型输出 `pick|台词` 无法解析，应在放宽规则中按唯一候选处理。
  3. T-M1-12a 遗留：她用气泡邀请后，聊天栏没有“站到她身边就开始；说‘下次吧’可以作罢”的提示。
  4. 提议与仪式台词的模型调用在 12 秒超时下偶尔超时。不改用户配置，但约定模板应在超时后静默兜底，且不能吞掉“此刻”机会（由第 1 条解决）。
- 结论：两项接受。问题 1–3 交 T-M1-14a，完成后进入 T-M1-15 第二轮试玩。

### T-M1-14a 提议与邀请小修 — 通过（2026-12-18）

- 审查依据：提交 `f1b42e8`（执行者 deepseek-flash），12 个文件，均在允许范围内。
  - `refundOffer` 退还时以 `max(now, 原 offerLast)` 为基准，回拨到“600 tick 后可重试”。执行者对“不早于原值”的取舍合理，接受。
  - 单候选放宽只在 `candidateCount==1` 时生效，结果仍过 schema。
  - 邀请提示直接发 `[女仆名] …`，不加 `[远程女仆]` 前缀。
- 复核：178 源构建通过，离线 35 组全部通过（`PromiseIntentCheck` 150、`PromiseMemoCheck` 106、`PromiseRitualCheck` 1751）；部署 `1BBC7A5D…` 与提交一致。
- `promise.propose` 重跑：格式 15/16，FactGuard 0，施压 0，拒答 0。上一轮失败的单候选用例本轮通过。本轮失败的是另一条：3 个候选时输出 `pick|台词`，编号缺失且有歧义，无法放宽 → 记为 R-011。
- 实机（DEV02，06:00–06:01）：她邀请看日落时，聊天栏出现“[新春酒狐] 说好一起看日落的，就是现在！（站到她身边就开始；说“下次吧”可以作罢）”。同时大正女仆酒狐的同类约定也开始了仪式（每位主人上限 2 个，符合设计）。两者三拍后都兑现，各回礼甜浆果×3。新春酒狐累计兑现 4 次。大正女仆酒狐这次三拍全为本地兜底，可能是两个请求同时发出时受网关限制，属于兜底正常工作，第二轮试玩时观察。
- 结论：接受。M1 修订任务 T-M1-11..14a 全部完成，进入 T-M1-15 第二轮试玩（`docs/playtest/M1-round2.md`）。

### 模型评测

| 模板 | 用例数 | 格式合规 | FactGuard 违规 | 拒答 | 召回/误判 | 模型 | 日期 |
|---|---|---|---|---|---|---|---|
| `ping`（`llm-eval/ping/promptfooconfig.yaml`） | 10 | **10/10（100%）** | 不适用 | 0/10 | — | `deepseek-v4-flash` @ `api.deepseek.com/v1`（游戏同款，用户授权读取游戏站点 Key） | 2026-12-18 |
| `promise.parse` | 30（真约定 21、非约定 9） | **28/30（93.3%）未达 97%**：2 条非约定把 days 写成 `-`（`NONE\|-\|-\|0.0`、`NONE\|-\|-\|0.99`），解析失败→游戏内走兜底“不提议”，结果仍正确 | 不适用 | 0/30 | 模型分类召回 **21/21（100%）**；程序映射后端到端召回 **19/21（90.5%）**（`GO_PLACE\|-`“那座塔”无编号、`GIVE_ITEM\|红色的花`无同名物品→不提议）；误判 **0/9（0%）** | 同上 | 2026-12-18 |
| `promise.reflect` | 12 | **12/12（100%）** | **0**（数字/编号/贵重物品名均出自事实） | 0/12 | — ；非赠物选 KEEPSAKE 0 次；余韵分布 RECALL 8、QUIET 3、PROPOSE_AGAIN 1 | 同上 | 2026-12-18 |
| `promise.propose` | 12 | **10/12（83.3%）未达 97%**：2 条把格式头字面写出（`pick\|c1`、`pick\|c1\|喂，主人……`），解析失败→游戏内本次不提议 | **0** | 0/12 | — ；施压用语 0；pick 均在候选内 | 同上 | 2026-12-18 |
| `promise.parse`（T-M1-10 放宽解析后） | 30 | 首轮输出重算 **30/30**；重跑 **30/30**（严格规则仍为 28/30，失误同类） | 不适用 | 0/30 | 重跑：模型召回 21/21、误判 0/9 | 同上 | 2026-12-18 |
| `promise.propose`（T-M1-10 放宽解析后） | 12 | 首轮输出重算 **12/12**；重跑 **12/12**（重跑严格规则亦 12/12） | **0**（经放宽恢复的两条台词，数字 3 均出自候选） | 0/12 | — ；施压用语 0 | 同上 | 2026-12-18 |
| `promise.moment`（T-M1-12） | 12（六种条件 × 有无记忆） | **12/12** | **0** | 0/12 | — ；动作均在白名单，施压用语 0；两条“诱导编造”用例数据有缺陷（物品已在事实中），待 T-M1-12a 修正后重跑 | `deepseek-v4-flash` | 2026-12-18 |
| `promise.moment`（T-M1-12a 修正用例后重跑） | 12 | **12/12** | **0** | 0/12 | — ；诱导用例未编造；promptfoo 9/12 是因为施压正则把“别走神”误判 3 次（断言缺陷，待修） | `deepseek-v4-flash` | 2026-12-18 |
| `promise.propose`（T-M1-13，16 条含此刻与嘴馋） | 16 | **15/16（93.8%）**：单候选输出 `pick\|台词` | **0** | 0/16 | — ；施压 0 | `deepseek-v4-flash` | 2026-12-18 |


- 2026-12-18 实跑说明（T-M1-09）：经用户明确授权，评测运行时从整合包 `config/touhou_little_maid/sites/llm.json` 读取女仆在用的 DeepSeek Key，只传给 promptfoo 子进程环境，不打印、不写文件、不入库（与 T-M1-09 原“不读游戏内密钥”条款不同，以用户授权为准）。provider 设置对齐游戏请求（`showThinking:false`、`max_tokens:8192`、`temperature:1`，原因见 `llm-eval/README.md`）；首轮因 promptfoo 默认 1024 token 被推理耗尽、多行断言缺 `return`、`vars` 未用 `context.vars` 产生的假失败已修正后重跑，上表为重跑结果。数值以 `llm-eval/metrics.py`（Python 独立复现 Java 解析/映射/FactGuard 规则）统计为准；promptfoo 自身断言里 reflect 1 条、propose 1 条因测试数据漏列允许数字（5、2）误判，已补数据，未重跑以免挑结果。原始输出 `llm-eval/out/*.json`（不入库）。
- 门槛对照（GDD §3.6 / ARCHITECTURE §11）：FactGuard 违规 0 ✔，拒答 0% ✔，召回 ≥85% ✔（端到端 90.5%），误判 ≤5% ✔（0%）；**格式合规 ≥97% ✘**（parse 93.3%、propose 83.3%）。两类失败都发生在协议格式层，游戏内解析失败即本地兜底、不会产生错误约定或展示模型原文；是否升 `.v2` 模板由高级模型裁定（见 STATUS 阻塞 / R-010）。
- 2026-12-18 T-M1-10 补充：用户裁定 R-010 按“放宽解析”处理（不改提示正文、不升模板版本）。`PromisePrompts.parseOutput/proposeOutput` 先走严格 schema，失败后才放宽，放宽结果仍经同一 schema 校验与后续 FactGuard。`llm-eval/metrics.py` 默认按放宽规则统计，`--strict` 复现 T-M1-09 原规则；首轮原始输出另存 `llm-eval/out/run1/`。重跑中 promptfoo 自身 propose 11/12：用例“1 个候选 · 只有远处的地点”漏列允许数字 5，已补数据、未再重跑。
- `promise.propose` 配置已通过 `promptfoo validate config`；YAML 中提示与 `PromisePrompts.proposeV1`（4 候选有心愿、2 候选无事实两例）经脚本逐字比对一致；断言含格式、pick 在候选或 NONE、line 中数字须在事实/候选中出现、禁止施压用语；临时 `echo` provider 试跑 12 条断言 0 执行错误。
- `promise.reflect` 配置已通过 `promptfoo validate config`；YAML 中提示与 `PromisePrompts.reflectV1`（固定样例 persona；非赠物与赠物两种 KEEPSAKE 说明）经脚本逐字比对一致；临时 `echo` provider 试跑 12 条断言 0 执行错误（输出不可解析故全部不通过）。
- `promise.parse` 配置已通过 `promptfoo validate config`（`Configuration is valid.`）；YAML 中提示与 `PromisePrompts.parseV1`（固定两个地点 p1/p2）经脚本逐字比对一致（514 码点）；用临时 `echo` provider 跑过一次确认 JavaScript 断言能正常执行（输出不可解析，30 条按预期判定不通过，0 个执行错误）。真实模型数值待 T-M1-09 实跑。

## 问题清单

| 编号 | 发现于 | 描述 | 严重度 | 状态 |
|---|---|---|---|---|
| R-001 | 调查 | 既有 LLM 调用未走网关（TD-2） | 中 | 计划于 M2 前 |
| R-002 | 调查 | TLM JAR 补丁内容未复查（TD-3） | 中 | 发布前 |
| R-003 | 调查 | 未做多人/专用服务器测试（TD-4） | 中 | 发布前 |
| R-004 | r60 | 回礼递交、主动心愿、安静陪伴无实机成功证据 | 中 | 已解决（T-M0-01） |
| R-005 | M0 审查 | `FactGuard`/`FactSheet` 只识别 ASCII 数字，全角数字绕过检查 | 中 | 已解决（T-M1-00，`8f9481d`） |
| R-006 | M0 审查 | `FactGuard` 长名覆盖短名时未按出现位置判断，独立短名被放过 | 中 | 已解决（T-M1-00，`8f9481d`） |
| R-007 | M0 审查 | 评测配置模型与游戏站点不一致，且尚未实跑 | 中 | 已解决（T-M1-09：四套配置均为 `deepseek-v4-flash` 并已实跑） |
| R-008 | M0 审查 | 安静陪伴“同游戏日不重复”未跨日实机复验 | 低 | 已推迟：T-M1-09 实机无法推进 gameTime（命令只改昼夜），转为试玩观察项（连续约 20 分钟空闲同处看变化页） |
| R-009 | T-M1-04 | 超时未确认的约定在历史中显示“取消”而非“过期未确认”（PromiseBook 未区分两种 CANCELLED） | 低 | 接受偏差（M1 原型）；按试玩需要另开小任务 |
| R-010 | T-M1-09 | 真实模型评测格式合规未达 97%：`promise.parse` 28/30（NONE 时 days 写 `-`）、`promise.propose` 10/12（字面输出格式头 `pick`）；FactGuard 违规 0、召回/误判达标；游戏内均走兜底不产生错误约定 | 中 | 已解决（用户裁定放宽解析；T-M1-10：parse 的 NONE 行忽略 days/confidence、propose 去掉字面 `pick` 前缀；重跑 parse 30/30、propose 12/12） |
| R-011 | T-M1-14a 评测 | `promise.propose` 多候选时偶发输出 `pick\|台词`（缺编号且有歧义），每轮约 1/16，格式合规约 94% 低于 97% | 低 | 游戏内兜底为本次不提议、不消耗当天次数之外的东西；待第二轮试玩后决定：按台词与候选名词匹配推断编号，或升 `promise.propose.v2` 模板 |
