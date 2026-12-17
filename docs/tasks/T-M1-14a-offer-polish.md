# T-M1-14a 提议与邀请小修

| 项 | 内容 |
|---|---|
| 里程碑 | M1（T-M1-13/14 审查发现，见 `docs/REVIEW.md`） |
| 前置依赖 | T-M1-14（`4271a67`，已通过） |
| 执行者 | deepseek-flash；审查与实机：高级模型 |
| 允许修改的文件 | `promise/PromiseMemo.java`、`promise/PromiseProposer.java`、`promise/PromisePrompts.java`（仅 `proposeOutput` 放宽，加一个可选参数或重载）、`PromiseRitualRunner.java`（仅邀请提示）、`promise/PromiseText.java`、相关 Check（`PromiseMemoCheck`、`PromiseIntentCheck`、`PromiseRitualCheck`）、`llm-eval/promise.propose/promptfooconfig.yaml`（仅断言同步放宽）、`llm-eval/metrics.py`、`docs/STATUS.md`、`docs/HANDOFF.md` |

## 必须修复
1. **超时不吞“此刻”机会**：`PromiseMemo.refundOffer(book, day, now)` 在退还名额时，把 `offerLast` 改为 `now - 6000 + 600`（即 600 tick 后允许重试，且不早于原值）。签名可以改，调用方同步修改。`PromiseMemoCheck` 补断言：退还后 599 tick 不允许、600 tick 允许；换日后的行为不变。
2. **单候选漏写编号**：`PromisePrompts.proposeOutput(raw, int candidateCount)`（保留原单参版本，等价于 count=0）。严格解析和原有放宽都失败后，若 `candidateCount == 1`，且首个含 `|` 的行为 `pick|<台词>`（2 段），或者为一段不含 `|` 的台词，就按 `c1|<台词>` 再过一次 schema。`PromiseProposer` 传入实际候选数。`PromiseIntentCheck` 补断言：评测原文 `pick|3天内陪我去东北方约120格、去过3次那地方，上次都5天前了。` 在 count=1 时解析为 c1，在 count=2 时拒绝；超长台词仍拒绝。评测断言与 `metrics.py` 同步此规则（仅当 `picks` 只有 1 个时）。
3. **邀请提示回到聊天栏**：仪式 INVITE 时，气泡显示邀请台词，同时在聊天栏发一次 `[女仆名] <邀请台词>（站到她身边就开始；说“下次吧”可以作罢）`。只发一次，不随节拍重复。静默模式下只发聊天。

## 明确禁止
同 T-M1-14（不改提示正文、`LlmSchema`、`PromiseBook` 格式、冻结区；不读密钥、不跑真实模型、不启动游戏）。

## 验收标准
离线全部通过（列出组数与新增断言数）；构建、部署（游戏未运行时）并记录 SHA256；`promptfoo validate config` 通过；STATUS 移到“待审查”；覆盖写 HANDOFF；提交 `T-M1-14a: offer retry after timeout, single-candidate leniency, invite hint`；锁 `finish`。
