# T-M0-02 LlmSchema 单行协议解析器

| 项 | 内容 |
|---|---|
| 里程碑 | M0 |
| 前置依赖 | 无 |
| 预计规模 | 新增 2 个文件，约 150 + 120 行 |
| 允许修改的文件 | 新增 `src/main/java/com/miao/maidtools/llm/LlmSchema.java`、`src/test/java/com/miao/maidtools/llm/LlmSchemaCheck.java` |

## 目标
提供一个不依赖 Minecraft 的解析器，把模型输出的一行 `a|b|c` 按字段定义严格解析为 Map；任何不合规输入返回 `Optional.empty()`。

## 必读文档
- `docs/ARCHITECTURE.md` §2 规则 1、§4.1（LlmSchema 签名）、§7
- `AGENTS.md` §4（测试写法）

## 接口契约
严格实现 `ARCHITECTURE.md §4.1` 的 `LlmSchema` 与嵌套 `Kind`、`Field` 签名。可以加包内私有辅助方法。

## 必须满足的行为
1. 预处理：去掉首尾空白；去掉 Markdown 代码块围栏（```…```）；全角竖线 `｜` 视为 `|`；在剩余文本中取**第一个包含 `|` 的非空行**；若字段数为 1，则取第一个非空行。
2. 按 `|` 分割，**字段数必须等于定义数**，否则 empty。每段去首尾空白。
3. `ENUM`：值必须在 `allowed` 中（区分大小写，先 trim）。
4. `TEXT`：长度按 **码点数** ≤ `maxLen`；不得为空；不得含控制字符、`§`、`|`；不得包含 `http://` 或 `https://`。
5. `NUMBER`：可被 `Double.parseDouble` 解析，且 `min ≤ x ≤ max`，非 NaN/Infinity。
6. `REF`：匹配 `^e([1-9]|[1-9][0-9])$` 或等于 `-`。
7. 返回的 Map 保持字段定义顺序（`LinkedHashMap`），值为 trim 后的字符串。
8. `formatHint()` 返回字段名用 `|` 连接。
9. `of()` 在字段名重复或为空时抛 `IllegalArgumentException`（编程错误，非模型输入）。
10. `parse(null)` 返回 empty；任何异常都不得从 `parse` 抛出。

## 明确禁止
1. import 任何 `net.minecraft`、`net.neoforged`、`com.github.tartaricacid`、`com.miao.maidtools.MaidConfig`。
2. 修改任何已有文件。
3. 使用正则贪婪地“修复”模型输出（例如截掉多余字段）——多一个字段就是失败。

## 边界情况
1. 输出前后有解释文字：`好的，结果是：\nok|晴` → 取第一个含 `|` 的行，成功。
2. 两行都含 `|`：只解析第一行。
3. 末尾多一个 `|`（`a|b|`）→ 字段数不符 → empty。
4. 表情符号等增补平面字符按 1 个码点计。
5. `NUMBER` 为 `0.70` 合法；`70%` 非法。

## 性能要求
单次解析 ≤0.1 ms（输入 ≤2000 字符时）。

## 验收标准
1. `LlmSchemaCheck` 至少 25 个断言，覆盖“必须满足的行为”1–10 与边界 1–5，最后打印一行摘要。
2. `build.ps1` 成功；`check-offline.ps1` 全部通过（原 22 组 + 新增）。
3. 一个 Git 提交 `T-M0-02: LlmSchema single-line protocol parser`。

## 测试方法
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File "$s\build.ps1"
powershell -NoProfile -ExecutionPolicy Bypass -File "$s\check-offline.ps1" -Only 'LlmSchemaCheck'
powershell -NoProfile -ExecutionPolicy Bypass -File "$s\check-offline.ps1"
```
注意：`check-offline.ps1` 用测试文件的 BaseName 运行 `com.miao.maidtools.<BaseName>`。子包 `llm` 中的测试类全名是 `com.miao.maidtools.llm.LlmSchemaCheck`，运行会找不到类。**请把测试放在 `src/test/java/com/miao/maidtools/LlmSchemaCheck.java`（包 `com.miao.maidtools`）**，通过 `import com.miao.maidtools.llm.*;` 使用被测类（被测类是 public）。

## 完成后文档更新
- `docs/STATUS.md`：移到“待审查”；`docs/HANDOFF.md` 覆盖写。