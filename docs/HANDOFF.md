# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：执行 Agent（T-M1-00 FactGuard 加固）

## 本次完成（T-M1-00，修复 R-005、R-006）
1. `llm/FactSheet.java`：新增包内静态 `asciiDigits(String)`，把全角 `０-９` 及其他 Unicode 十进制数字（`Character.isDigit` + `getNumericValue` 0–9，如阿拉伯-印度数字）归一为 ASCII，无法转换的字符跳过；`collectNumbers` 改为在归一后的文本上匹配 `\d+`（18 位上限不变）。
2. `llm/FactGuard.java`：数字检查改为在 `FactSheet.asciiDigits(text)` 上匹配；名字覆盖改为：观察词不在白名单时，先把文本中所有“比观察词长且包含观察词”的白名单名替换为占位符 `\u0000`，若剩余文本仍含观察词则拒绝 `unlisted name`（占位符避免删除后拼接产生假匹配）。
3. `FactGuardCheck`：70 → **88 断言**，新增 R-005（事件全角 24 自动允许、全角 24 通过、全角 25 拒绝、混写 2４=24、阿拉伯-印度 ٢٥ 拒绝、19 位全角被拒、中文数字仍不查）与 R-006（`新春酒狐和新春`、短名在前、重复长名、双长名、短名被显式允许）用例。原有 70 断言未改动全部保持通过。
4. 公共签名未变（`asciiDigits` 为包内可见）。

## 验证
- `build.ps1`：154 源通过；`check-offline.ps1 -Only FactGuardCheck`：`FactGuard: 88 assertions passed; … 500 perf checks 30ms`；全量 **26 组全部通过**。
- 未部署（纯逻辑）；游戏未启动。

## 未完成 / 注意
- T-M1-00 待高级模型审查；R-005、R-006 在 REVIEW 问题清单中状态为“待审查（T-M1-00）”。
- 上一任务 T-M1-01 已由高级模型审查通过（`fe0c8be`），T-M1-02、T-M1-03 已解锁。

## 下一步（建议）
- 高级模型审查 T-M1-00（提交 `T-M1-00: FactGuard full-width digits and name coverage`）并结案 R-005/R-006。
- 执行 Agent 做 T-M1-02（兑现谓词与附属记忆）或 T-M1-03（文本、预筛与解析模板）。

## 世界状态
未启动游戏，世界无变化（玩家约 -635.9,70,-1668，第 71 天；`lifeAI=true`；部署 `EB3D50FB…` 未变）。
