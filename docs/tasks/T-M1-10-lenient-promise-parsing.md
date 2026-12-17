# T-M1-10 放宽约定输出解析（R-010）

| 项 | 内容 |
|---|---|
| 里程碑 | M1 |
| 前置依赖 | T-M1-09（评测结果与 R-010） |
| 预计规模 | 修改 3 个 Java 源文件约 60 行，测试约 20 条断言；评测断言与 metrics 同步 |
| 允许修改的文件 | `promise/PromisePrompts.java`、`promise/PromiseIntake.java`、`promise/PromiseProposer.java`、`src/test/.../PromiseIntentCheck.java`、`llm-eval/promise.parse/**`、`llm-eval/promise.propose/**`、`llm-eval/metrics.py`、`llm-eval/README.md`、`docs/REVIEW.md`、`docs/STATUS.md`、`docs/HANDOFF.md`、本文件 |

## 目标
用户裁定（2026-12-18）：R-010 按“放宽解析”处理，不改提示正文、不升模板版本。真实模型的两类格式失误在游戏内被正确接住：
- `promise.parse`：category 为 `NONE` 时，days/confidence 写成 `-` 或越界不再导致整行作废（NONE 本身就不生成约定）。
- `promise.propose`：模型把格式头 `pick` 字面写在开头（`pick|c1|台词`，或首行 `pick|c1`、台词在下一行）时，去掉 `pick` 前缀后照常解析。

## 必须满足的行为
1. 新增 `PromisePrompts.parseOutput(String raw)`、`PromisePrompts.proposeOutput(String raw)`，返回 `Optional<Map<String,String>>`；先走严格 `PARSE_V1/PROPOSE_V1.parse`，失败才走放宽规则；放宽后的结果仍须通过同一 schema 校验。
2. parse 放宽：取首个含 `|` 的行（全角竖线视同半角，跳过与格式头 `category|cond|days|confidence` 相同的行），4 段且首段为 `NONE` 时，按 `NONE|-|3|c` 重建（c 为原 confidence，非法时取 0）。非 NONE 的行不放宽。
3. propose 放宽：跳过与格式头 `pick|line` 相同的行；首个含 `|` 的行若以 `pick|`（大小写不敏感，允许空白）开头则去掉该前缀；去掉后只剩候选编号且下一非空行不含 `|` 时，以 `编号|下一行` 组合。
4. `PromiseIntake`、`PromiseProposer` 改用这两个方法；FactGuard、候选越界检查等后续流程不变。
5. 评测断言与 `metrics.py` 同步新规则；对 T-M1-09 的原始输出重算指标，并重跑 parse/propose 两套。

## 明确禁止
1. 改提示正文或模板 id；改 `LlmSchema`（通用协议保持严格）。
2. 放宽非 NONE 的 parse 行或 line 字段的长度/字符校验。

## 验收标准
1. `PromiseIntentCheck` 新增断言覆盖评测中的 4 条失败原文与反例（非 NONE 不放宽、`pick|c9` 仍拒绝、超长台词仍拒绝），`check-offline.ps1` 全部通过。
2. REVIEW M1 模型评测表追加放宽解析后的数值；R-010 状态更新。
3. 构建、部署（游戏未运行时），记录 SHA256；实机至少一次约定识别与一次主动提议正常。
4. 提交 `T-M1-10: lenient parsing for promise outputs (R-010)`。
