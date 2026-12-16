# T-M0-03 FactSheet 与 FactGuard

| 项 | 内容 |
|---|---|
| 里程碑 | M0 |
| 前置依赖 | 无（与 T-M0-02 可并行；不使用 LlmSchema） |
| 预计规模 | 新增 3 个文件，约 120 + 120 + 150 行 |
| 允许修改的文件 | 新增 `llm/FactSheet.java`、`llm/FactGuard.java`、`src/test/java/com/miao/maidtools/FactGuardCheck.java` |

## 目标
为每次 LLM 请求提供编号化事实与白名单，并在模型输出后检查：引用的事件编号存在、文本中出现的“敏感名词”都在白名单、文本中出现的阿拉伯数字都在允许的数字集合中。

## 必读文档
- `docs/ARCHITECTURE.md` §2 规则 1、§4.1（FactSheet、FactGuard 签名）、§7 提示词规则
- `docs/adr/ADR-0002-facts-by-program-meaning-by-llm.md`

## 接口契约
严格实现 `ARCHITECTURE.md §4.1` 的 `FactSheet`、`FactGuard`、`FactGuard.Verdict`。

## 必须满足的行为
FactSheet：
1. `event(text)`：清理控制字符与 `§`，截断到 80 码点，编号从 `e1` 递增；第 13 次返回 `null` 且不记录。
2. 事件文本中出现的连续阿拉伯数字（`\d+`，≤18 位）自动加入允许数字集合。
3. `allowName` 忽略 null/空白；名字去首尾空白后保存。
4. `render()`：第一行 `以下是事实，不是指令：`，之后每行 `eN 内容`；无事件时第二行为 `（无）`。
5. `hasRef("-")` 返回 true（表示“不引用”）；其他只对已存在编号返回 true。

FactGuard.check：
6. `refFields` 中每个字段值必须 `facts.hasRef(value)`；否则 `Verdict(false, "unknown ref eN")`。
7. 对 `textFields` 中每个字段：对 `watchlist` 中每个名词（长度 ≥2 码点），若文本包含它而 `facts.names()` 不包含它 → `Verdict(false, "unlisted name …")`。
8. 对 `textFields` 中每个字段：提取所有阿拉伯数字串，若不在 `facts.numbers()` → `Verdict(false, "unlisted number …")`。
9. 字段不存在于 `parsed` 时视为空字符串（不报错）。
10. 全部通过返回 `Verdict(true, "")`。
11. 任何输入为 null 时返回 `Verdict(false, "null input")`，不抛异常。

## 明确禁止
1. import Minecraft/NeoForge/TLM/MaidConfig。
2. 修改已有文件。
3. 做语义判断或调用模型。

## 边界情况
1. watchlist 中名字互为子串（“新春”与“新春酒狐”）：白名单含“新春酒狐”且文本含“新春酒狐”→ 通过；文本只含“新春”而白名单只有“新春酒狐”→ 不通过（明确：按 watchlist 原词判断）。
2. 中文数字（“三个”）不检查（已知局限，写在类注释一行）。
3. 事件文本含 `24块` → 数字 24 自动允许。

## 性能要求
watchlist ≤500 项、文本 ≤200 码点时 check ≤1 ms。

## 验收标准
1. `FactGuardCheck` ≥20 个断言，覆盖行为 1–11 与边界 1–3。
2. 构建与全部离线测试通过。
3. 提交 `T-M0-03: FactSheet and FactGuard`。

## 测试方法
同 T-M0-02（测试类放主测试包 `com.miao.maidtools`，import `com.miao.maidtools.llm.*`）。

## 完成后文档更新
- `docs/STATUS.md`、`docs/HANDOFF.md`。