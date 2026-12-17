# T-M1-09 M1 评测实跑、实机全流程脚本与试玩门槛

| 项 | 内容 |
|---|---|
| 里程碑 | M1 |
| 前置依赖 | T-M1-03..08 全部审查通过 |
| 预计规模 | 0 行 Java（发现缺陷时另开修复任务，除非是任务内明确允许的评测配置修正）；新增 1–2 个文档 |
| 允许修改的文件 | 新增 `docs/playtest/M1-script.md`、`docs/playtest/M1-results.md`；修改 `llm-eval/**`（只改 provider/断言，不改提示正文）、`docs/REVIEW.md` |

## 目标
用与游戏相同的模型跑完三套评测，按脚本在实机走通一轮完整闭环，并准备好给用户/试玩者的试玩说明，取得 GDD §3.6 门槛的证据。

## 必读文档
- `docs/GDD.md` §3.6
- `docs/ROADMAP.md` M1
- `llm-eval/README.md`；`docs/REVIEW.md` R-007、R-008

## 必须满足的行为
评测（需要用户在终端会话中提供评测 Key 环境变量；**不得从游戏配置读取密钥**；没有 Key 时停下并在 STATUS 阻塞中请用户提供）：
1. 三套配置的 provider 改为与游戏站点相同的模型（当前为 DeepSeek `deepseek-v4-flash`，以用户确认为准）；提示正文不改。
2. 运行 `promise.parse`（30 条）、`promise.reflect`（≥10）、`promise.propose`（≥10），以及 `ping`；把每套的格式合规率、FactGuard 违规数、拒答率写入 `docs/REVIEW.md` M1 模型评测表；`promise.parse` 另算真约定召回率与误判率。
3. 门槛：格式合规 ≥97%、FactGuard 违规 0、拒答 ≤5%、召回 ≥85%、误判 ≤5%。未达标 → 在 STATUS 阻塞中写明失败用例，交高级模型决定是否升模板版本（`.v2`），不得自行改提示正文。

实机全流程（DEV02/MAIDTEST，一次连续会话）：
4. 编写 `docs/playtest/M1-script.md`：前置条件、每一步的输入与期望（含日志行模板）、每步截图名。至少覆盖：说出约定→确认→真实兑现（DO_TOGETHER）→她的解读气泡→再次遇到同条件时 RECALL；GIVE_ITEM 兑现与信物；落空→提及→续约；她主动提议→婉拒；手账近况页。
5. 按脚本执行一次并记录到 `docs/playtest/M1-results.md`：每步通过/不通过、证据、是否出现任何编造事实（逐条对照 FactSheet），并顺带复验 R-008（安静陪伴跨日不重复）。

试玩：
6. `M1-results.md` 末尾附“给试玩者的说明”（不剧透机制细节，只说“可以像对朋友一样随口约她做点事”）和问卷：是否注意到“她记得”、是否主动再约、哪里出戏、打扰程度（1–5）。
7. 执行 Agent 不得代替试玩者填写；试玩结论由用户填写后，高级模型在 REVIEW 中判定 M1 门槛。

## 明确禁止
1. 伪造评测或试玩结论；把未运行写成通过。
2. 修改 Java 代码或提示正文（发现问题记录并升级）。

## 验收标准
1. REVIEW M1 模型评测表四行均有真实数值（或因缺 Key 的阻塞记录）。
2. `M1-script.md`、`M1-results.md` 存在，实机步骤有证据路径。
3. 提交 `T-M1-09: M1 eval run, live script and playtest kit`。

## 完成后文档更新
- `docs/STATUS.md`（任务移到待审查；“M1 试玩门槛：等待用户试玩”写入阻塞或备注）、`docs/HANDOFF.md`、`docs/REVIEW.md`。
