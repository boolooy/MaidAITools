# T-M1-00 FactGuard 加固（修复 R-005、R-006）

| 项 | 内容 |
|---|---|
| 里程碑 | M1 |
| 前置依赖 | 无（必须在 T-M1-05 之前完成） |
| 预计规模 | 修改 2 个类约 30 行，测试新增约 15 个断言 |
| 允许修改的文件 | `src/main/java/com/miao/maidtools/llm/FactSheet.java`、`src/main/java/com/miao/maidtools/llm/FactGuard.java`、`src/test/java/com/miao/maidtools/FactGuardCheck.java` |

## 目标
模型写出全角数字或“长名+独立短名”时，FactGuard 不再漏检。公共签名不变。

## 必读文档
- `docs/REVIEW.md` 问题清单 R-005、R-006
- `docs/ARCHITECTURE.md` §4.1（FactSheet、FactGuard）

## 接口契约
不改任何公共签名。

## 必须满足的行为
1. 数字识别：`FactSheet` 收集数字与 `FactGuard` 检查数字时，都先把全角数字 `０-９`（U+FF10–U+FF19）换成 ASCII 再匹配；事件 `２４块` 自动允许 24；文本 `２５块` 在只允许 24 时被拒绝，原因 `unlisted number 25`。
2. 其他 Unicode 十进制数字（如阿拉伯-印度数字）同样按 `Character.getNumericValue` 转换后检查；无法转换的跳过。
3. 名字覆盖：检查观察词 `w` 时，先从文本副本中**删除所有出现的、比 `w` 长且包含 `w` 的白名单名**，再判断剩余文本是否含 `w`。例：白名单只有“新春酒狐”，观察词{“新春”,“新春酒狐”}：“新春酒狐说好”通过；“新春酒狐和新春”拒绝 `unlisted name 新春`；“新春说好”拒绝。
4. 原有 70 个断言全部保持通过（若某断言因行为 3 的更严格语义失败，只能在 HANDOFF 中说明并修改该断言的期望，不得放宽行为 3）。

## 明确禁止
1. 改公共签名；引入新依赖；修改其他文件。

## 边界情况
1. 全角与半角混写 `2４` → 24。
2. 白名单两个长名都含观察词（“新春酒狐”“新春小狐”）时分别删除。
3. 超过 18 位的数字串仍拒绝（`unlisted number`）。

## 性能要求
watchlist 500 项、文本 200 码点 check ≤1 ms（沿用现有性能断言）。

## 验收标准
1. `FactGuardCheck` 新增 ≥12 个断言覆盖行为 1–3 与边界 1–3；总断言数打印在摘要行。
2. 构建与全部离线测试通过（列出组数）。
3. 提交 `T-M1-00: FactGuard full-width digits and name coverage`。

## 测试方法
`check-offline.ps1 -Only FactGuardCheck`，然后全量。

## 完成后文档更新
- `docs/STATUS.md`：移到“待审查”；`docs/HANDOFF.md` 覆盖写。
- `docs/REVIEW.md` 问题清单 R-005、R-006 状态改为“待审查（T-M1-00）”。
