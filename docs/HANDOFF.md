# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-18
- 会话：执行 Agent（T-M1-14a 提议与邀请小修）
- 基线与前置：`f561eb5`（`review: accept T-M1-13/14; plan T-M1-14a offer polish`）。T-M1-13 `e8ea90f`、T-M1-14 `4271a67` 均已审查通过并记录于 `docs/REVIEW.md`；本轮按 `docs/tasks/T-M1-14a-offer-polish.md` 修复审查发现的问题 1–3。

## 本次完成（T-M1-14a）

只修改允许文件：`promise/PromiseMemo.java`、`promise/PromiseProposer.java`、`promise/PromisePrompts.java`、`PromiseRitualRunner.java`（仅邀请提示分支）、`promise/PromiseText.java`、`PromiseMemoCheck.java`、`PromiseIntentCheck.java`、`PromiseRitualCheck.java`、`llm-eval/promise.propose/promptfooconfig.yaml`（仅断言逻辑）、`llm-eval/metrics.py`、`docs/STATUS.md`、`docs/HANDOFF.md`。未改提示正文、`LlmSchema`、`PromiseBook`、存档格式、冻结系统。

1. **超时退还后 600 tick 可重试（`PromiseMemo`、`PromiseProposer`）**：
   - `refundOffer(CompoundTag book, long day, long now)` 在退还同一天名额时把 `offerLast` 设为 `Math.max(now, 原 offerLast) - 6000 + 600`。正常超时/立即退还后，599 tick 不允许、600 tick 允许重试；以 `max(now, 原 offerLast)` 为基准避免时钟回退把基准提前，异日退还与换日后的名额/6000 间隔行为不变。
   - `PromiseProposer` 的 refund 回调改用 `Math.max(now, m.level().getGameTime())` 作为退还时刻（异常时回退捕获的 `now`），gateway fallback 与 `submit=false` 仍只退还一次。
   - 状态仍存于 `promiseMemo` 既有可选字段，`VERSION` 不变；只读 `v>1` 不写入。
2. **单候选漏写编号放宽（`PromisePrompts`、`PromiseProposer`、评测同步）**：
   - 新增 `proposeOutput(String raw, int candidateCount)`；原单参重载保留并等价 `candidateCount=0`。
   - 严格 `PROPOSE_V1` 与原 T-M1-10 放宽（去 `pick|`、`pick|cN` 拼下一行）都失败后，仅当 `candidateCount == 1`：跳过 `pick|line` 提示行取首个内容行；若为 `pick|<台词>`（恰好 2 段、首段忽略大小写/空白等于 `pick`）取其台词，或为不含 `|` 的纯台词行取其本身，拼成 `c1|<台词>` 再过同一 `PROPOSE_V1` schema（40 码点、禁链接/控制符/额外 `|` 等仍全部校验）。其它 `cN|台词` 等原放宽结果优先，不被单候选逻辑覆盖。
   - `PromiseProposer` 通过 `raw -> PromisePrompts.proposeOutput(raw, offered.size())` 传入实际候选数。
   - `llm-eval/promise.propose/promptfooconfig.yaml` 的 JS 断言与 `llm-eval/metrics.py` 同步该规则，且评测侧仅在 `picks` 候选数为 1（不含 `NONE`）时触发；`metrics.py` 新增 `single_propose_parts`/`propose_schema_ok` 并在 `LENIENT`（非 `--strict`）下应用。
3. **邀请提示回聊天栏（`PromiseText`、`PromiseRitualRunner`）**：
   - `PromiseText.inviteHint()` 返回 `（站到她身边就开始；说“下次吧”可以作罢）`；`PromiseText.inviteChatLine(maidName, cond)` 返回 `[女仆名] <邀请台词>（站到她身边就开始；说“下次吧”可以作罢）`。
   - Runner 收到 `PromiseRitual.Invite` 时仍用 `PromiseBridge.ritualBubble(maid, inviteLine)` 显示气泡，同时无条件向在线主人聊天栏发一次 `PromiseText.inviteChatLine(...)`；静默模式下 `ritualBubble` 返回 false，聊天仍发送；`Invite` 由状态机 `invited` 标志保证只发一次，不随节拍重复。

## 测试与证据

- `build.ps1`：`javac: 178 sources`，成功；`build\maid_ai_tools-1.8.0.jar`。
- `check-offline.ps1` 全量：**35 组全部通过**（退出码 0）。
  - `PromiseMemoCheck`：103 → **106 断言**（+3 净增；覆盖退还后 599 不允许/600 允许、超时 240 tick 后的精确 600 重试、退还后名额仍受每日上限约束、连续退还仍 600 间隔、异日退还不动原 `offerLast`、退还后换日行为不变、null 安全与只读 v>1 不写）。
  - `PromiseIntentCheck`：140 → **150 断言**（+10；覆盖评测原文 `pick|3天内陪我去东北方约120格、去过3次那地方，上次都5天前了。` 在 count=1 解析为 `c1`、count=2/默认拒绝、纯台词行单候选解析、大小写/空白容忍、跳过提示行、超长/多竖线/非法前缀仍拒绝、原放宽优先）。
  - `PromiseRitualCheck`：1746 → **1751 断言**（+5；覆盖 Invite 事件只发一次、不随节拍重复、邀请提示精确文本、`[女仆名] <邀请台词>（…）` 拼装、气泡台词本身不含聊天提示、空名/null 条件安全）。
  - 相关 Check 合计新增 **18 断言**；其余 32 组未改且全部通过。
- 部署：先 `Get-Process java,javaw` 确认无 Java 进程，再 `build.ps1 -Deploy` → `Deployed 1BBC7A5DAB3D1DCF4370A951C4F84A30155D4F3EA9C4CE55EF38F6C16878F9AE to mods/. Start the game to load it.`；旧版备份 `maid_ai_tools-1.8.0.jar.20261218-055646.bak`。
- 评测配置：`promptfoo validate config -c llm-eval/promise.propose/promptfooconfig.yaml` → `Configuration is valid.`（退出码 0；未读密钥、未跑真实模型）。
- echo 自测（临时脚本/provider，仅系统临时目录）：原有 16 用例正例 `17/17`（含“别走神”放行）、反例 `8/8 rejected`；新增 T-M1-14a 场景正例 `4/4`（单候选 `pick|eval原文`、单候选纯台词、提示行后纯台词、大小写/空白 `PICK |`）、反例 `5/5 rejected`（多候选 `pick|台词` 与纯台词、单候选超 40 码点、单候选额外 `|`、压力词）；`metrics.py` 用临时最小输出集验证单候选 `format=2`（单候选 `pick|` 与纯台词通过，多候选/超长/多段拒绝），未写入仓库。
- 未改动其它 `llm-eval` 配置（`promise.parse`/`reflect`/`moment`）与模板正文。

## 设计取舍与已知偏差

1. **“且不早于原值”的实现**：以 `Math.max(now, 原 offerLast)` 作为计算基准再代入 `基准 - 6000 + 600`，避免时钟回退时把基准提前；正常 `now >= 原 offerLast` 时等价于任务书公式 `now - 6000 + 600`，因此退还后严格 599 不允许、600 允许。若直接把结果再夹到不早于原 `offerLast`，则短超时（默认 12 秒 = 240 tick）仍要等满原 6000 tick，会重新吞掉“此刻”机会，与本次修复目标冲突，故未采用。
2. **Proposer 退还时刻**：回调实际到达时取当前 `m.level().getGameTime()`（并用捕获的 `now` 兜底），使“600 tick 后重试”从真正退还时起算；`submit=false` 同 tick 退还时与 `now` 相同。
3. **单候选 fallback 范围**：只改变“严格与原放宽均失败后”的解析，不绕过 schema/数字/FactGuard/候选范围校验；`pick|speech` 中若 speech 自身超过 40 码点仍拒绝。评测 JS 与 `metrics.py` 在 `picks` 候选数为 1 时同步，`--strict` 不应用放宽。
4. **邀请聊天提示**：`PromiseText.inviteHint/inviteChatLine` 集中文案，Runner 直接 `owner.sendSystemMessage` 以保留 `[女仆名]` 前缀（不改用会加 `[远程女仆]` 的 `PromiseBridge.tell`）；`owner` 为 null 时仅无法发聊天，气泡逻辑照旧。
5. **未新增 `PromiseRitualRunner` 计数器**：`PromiseRitual` 的 `invited` 标志已保证 `Invite` 只发出一次，Runner 每个 Invite 事件发一次聊天即可；`PromiseRitualCheck` 断言 600 tick 内无重复 Invite。

## 未实测（交审查方）

按任务书禁止启动游戏/跑真实模型，**本任务未实机实测**，真实评测未跑。请审查方在 DEV02 / MAIDTEST 复验：
- `/weather rain` 后提议请求超时：名额退还且 30 秒（600 tick）后在下雨窗口内能重试（日志 `promise offered … cond=weather:rain`），不再整段等 5 分钟；正常成功提议仍保持 6000 tick 间隔。
- 单候选（如仅有嘴馋或仅有心愿）模型输出 `pick|台词` 或纯台词时能创建约定；多候选仍不误收。
- 触发 INVITE 时同时看到头顶气泡与聊天栏 `[女仆名] 邀请台词（站到她身边就开始；说“下次吧”可以作罢）` 恰一次，后续三拍不重复；安静模式下只有聊天提示。
- `promptfoo validate config` 已通过；真实模型复跑由审查方执行。

## 世界状态

未启动游戏，未切换/新建世界；仅 `build.ps1 -Deploy` 替换 DEV02 `mods` 内 JAR（新版 SHA `1BBC7A5D…`，旧版备份 `maid_ai_tools-1.8.0.jar.20261218-055646.bak`）。DEV02/MAIDTEST 世界与存档未改动。临时脚本/output 仅在系统临时目录，未加入仓库；`llm-eval/__pycache__` 已清理。

## 下一步

1. 审查方按 `docs/tasks/T-M1-14a-offer-polish.md` 验收并实机复验；通过后把 STATUS 的 T-M1-14a 移到“已完成”。
2. 进入 T-M1-15 复测与第二轮试玩。
3. 本任务 Git 提交信息：`T-M1-14a: offer retry after timeout, single-candidate leniency, invite hint`。

## 风险

- 退还后重试时间以 `max(now, 原 offerLast) - 5400` 计算，可能把 `offerLast` 存为负值（相对游戏时间基准）；`offerAllowed` 仍按差值比较，`offerCount`/换日逻辑不受影响，旧档/新档读写一致。
- `metrics.py` 的单候选 fallback 只影响统计，不改游戏内行为；若未来 `promise.propose` 用例的 `picks` 只有一个候选但实际提示里出现 c2 等异常输出，统计按 schema/候选范围区分格式与越界。
- 邀请提示聊天固定发送一次，长台词加提示可能超过单行显示宽度，由客户端聊天栏自动换行；不属于错误。
