# llm-eval — 提示词模板的离线评测

本目录用于在**真实模型**上检查提示词模板的输出稳定性。它不属于构建，也不由 `check-offline.ps1` 运行；是否运行由任务/审查决定。

## 约定

1. 每个模板一个子目录：`llm-eval/<kind>/promptfooconfig.yaml`（例如 `ping`、`promise.parse`、`promise.propose`、`promise.reflect`）。
2. **`prompts` 中的提示正文必须与游戏内发送给模型的文本逐字一致**（见 `src/main/java/com/miao/maidtools` 中对应模板；`ping` 见 `MaidToolsCommand.llmPing`）。修改游戏提示时必须同步修改本目录，并在 `docs/REVIEW.md` 的模型评测表新增一行（或注明沿用上次结果）。
3. 断言必须模拟对应的 `LlmSchema`/`FactGuard` 规则：优先 `type: javascript` 单行/折叠块脚本；简单场合可用 `regex`。至少覆盖：字段数、枚举、长度（按码点）、控制字符/链接拒绝。
4. 每个模板至少 **10 条**用例（同一提示多次尝试可用于测稳定性；后续模板用不同事实/玩家原话）。需要程序化校验的模板，在 README 或配置注释中说明对应的 Java 解析器版本。
5. **不得把任何 API Key、Token 或带密钥的 URL 写入文件或提交到 Git**。只从环境变量读取。

## 运行

需要 Node.js/npx 与 promptfoo（当前机器可全局使用 `promptfoo` 0.127.0；也可用 `npx promptfoo@latest`）。以 `ping` 为例，在仓库根目录（`源码/`）执行：

```powershell
$env:OPENAI_API_KEY = "<你的评测用 Key>"       # 仅当前终端会话，不要写进文件
$env:OPENAI_BASE_URL = "https://api.deepseek.com/v1"
promptfoo eval -c llm-eval/ping/promptfooconfig.yaml --no-cache
# 或者使用配置里默认的 DeepSeek 站点（见 providers 注释）
```

- `promptfooconfig.yaml` 默认示例 provider 为 `openai:chat:deepseek-chat` + `apiBaseUrl: https://api.deepseek.com/v1`，密钥通过环境变量（`DEEPSEEK_API_KEY` 或 `OPENAI_API_KEY`，视 promptfoo 版本要求）注入；如使用别家模型，复制配置改 `providers`。
- 没有网络/没有评测 Key 时不要伪造结果：在 `docs/REVIEW.md` 的模型评测表对应行填“未评测：原因”。
- 只做配置校验（不联网、不花钱）：

```powershell
promptfoo validate config -c llm-eval/ping/promptfooconfig.yaml
```

## 与游戏请求保持一致的 provider 设置（2026-12-18 首次实跑时确定）

- TLM 发给 DeepSeek 的请求只有 `model/messages/response_format`，**不带** `max_tokens` 与 `temperature`，并且只取回复的 `content`（不含 `reasoning_content`）。因此各配置的 provider 都设置了 `showThinking: false`、`max_tokens: 8192`、`temperature: 1`。promptfoo 默认 `max_tokens=1024` 会被 `deepseek-v4-flash` 的推理过程耗尽而返回空内容，默认 `showThinking` 会把推理文本拼到输出前面，二者都会造成与游戏不符的假失败。
- 多行 `javascript` 断言必须显式 `return`，测试变量通过 `context.vars` 读取。
- `metrics.py <输出目录>`：用 Python 独立复现 Java 的 `LlmSchema` / `PromiseIntent.interpret` / `FactGuard` 规则，统计格式合规、FactGuard 违规、拒答、召回与误判；REVIEW 中的数值以它为准（promptfoo 的通过/不通过只作参考）。原始输出与指标存于 `llm-eval/out/`（不入库）。

## 结果记录

把结果写入 `docs/REVIEW.md` → 对应里程碑“模型评测”表：

| 模板 | 用例数 | 格式合规 | FactGuard 违规 | 拒答 | 模型 | 日期 |
|---|---|---|---|---|---|---|

达标线（见 `docs/ROADMAP.md`、`docs/ARCHITECTURE.md` §11）：

- 格式合规 ≥ 97%
- FactGuard 违规 = 0（需要 FactGuard 校验的模板）
- 拒答 ≤ 5%

## 各模板对应关系

| 目录 | 游戏内模板/入口 | 解析规则 |
|---|---|---|
| `ping/` | `MaidToolsCommand.llmPing`（`/maidtools llm ping`） | `LlmSchema.of("ping", enumOf("status","ok"), text("word",8))`；单行 `ok|词`，词 1–8 码点，无控制字符/`§`/`|`/链接 |
| `promise.propose/` | `PromisePrompts.proposeV1`（`promise.propose.v1`） | `LlmSchema.of("promise.propose.v1", enumOf("pick","c1","c2","c3","c4","NONE"), text("line",40))`；再由 `PromiseProposer` 用 `FactGuard`（textFields=[line]、watchlist=女仆/宠物名∪贵重物品名）校验；12 条（1–4 个候选、有无心愿/旧事、诱导编造的旧事）；断言检查格式、pick 在给出的候选或 NONE、line 中数字须在事实或候选中出现、且不含“不理我/讨厌/离开”等施压字样 |
| `promise.reflect/` | `PromisePrompts.reflectV1`（`promise.reflect.v1`） | `LlmSchema.of("promise.reflect.v1", text("line",40), enumOf("echo","RECALL","PROPOSE_AGAIN","KEEPSAKE","QUIET"), ref("ref"))`；再经 `FactGuard`（textFields=[line]、refFields=[ref]、watchlist=同主人女仆名+宠物名∪固定贵重物品名）与“非赠物不选 KEEPSAKE→QUIET”修正；12 条（四类约定、有无旧事、诱导编造的旧事）；断言检查格式、ref 存在、line 中数字须出现在事实里、非赠物不得选 KEEPSAKE |
| `promise.parse/` | `PromisePrompts.parseV1`（`promise.parse.v1`） | `LlmSchema.of("promise.parse.v1", enumOf("category","DO_TOGETHER","GO_PLACE","GIVE_ITEM","WAIT_RETURN","NONE"), text("cond",12), number("days",1,7), number("confidence",0,1))`；再经 `PromiseIntent.interpret`：置信度 ≥0.7、days 1–7、cond 映射成功才提议；30 条（真约定 21、非约定 9），断言从 `vars.expect` 读取期望类别 |
| `promise.moment/` | `PromiseMoment.momentV1`（`promise.moment.v1`） | `LlmSchema.of("promise.moment.v1", enumOf("a1",…), text("l1",30), enumOf("a2",…), text("l2",30), enumOf("a3",…), text("l3",30))`（动作全集 POINT/WAVE/WAG/NOD/LOOK_OWNER/STRETCH/SHELTER/THINK/BECKON/QUIET）；解析先严格后放宽（去 fence/全角竖线/字面格式头），再按条件白名单把越界动作换成 QUIET，每句经 `FactGuard`（watchlist 同 propose，数字只允许事实中出现的），任一句不过整组用本地兜底；12 条（六种条件 × 有无记忆，含 2 条诱导编造数字/物品），断言检查格式、动作在该条件白名单、每句 ≤30 码点、数字与贵重物品名出自事实、不含施压用语 |

后续模板（约定解析、提议、回应等）在各自任务实现时新建目录；提示文本、断言与版本号必须同步更新。
