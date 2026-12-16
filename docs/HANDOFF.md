# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：执行 Agent（T-M0-06 评测骨架）——M0 全部任务已进入待审查或已完成

## 本次完成（T-M0-06）
1. 新增 `llm-eval/README.md`：目录约定（`llm-eval/<kind>/promptfooconfig.yaml`）、提示必须与游戏内逐字一致、断言模拟 `LlmSchema`/`FactGuard`、≥10 条用例、禁止写入密钥、运行与只校验命令、结果写入 `docs/REVIEW.md` 模型评测表、达标线（格式合规≥97%、FactGuard 违规0、拒答≤5%）、ping 模板对应关系。
2. 新增 `llm-eval/ping/promptfooconfig.yaml`：提示与 `MaidToolsCommand.llmPing` 完全一致（`只输出一行：ok|一个两字中文词。不要输出其他内容。`）；默认示例 provider `openai:chat:deepseek-chat` + `apiBaseUrl: https://api.deepseek.com/v1` + `apiKeyEnvar: DEEPSEEK_API_KEY`（不写入密钥）；`defaultTest` 中一条 JavaScript 断言模拟 `LlmSchema.of("ping", enumOf("status","ok"), text("word",8))`（去空白/围栏、找第一条含竖线行、全角竖线、精确2字段、status=ok、word 1–8 码点、无控制字符/§/竖线/URL）；10 条 ping 用例。
3. `promptfoo validate config -c llm-eval/ping/promptfooconfig.yaml`（全局 promptfoo 0.127.0）→ `Configuration is valid.`。
4. 模型实测：**未评测**。环境未设置 `DEEPSEEK_API_KEY` / `OPENAI_API_KEY`，且按安全规则不读取游戏内已存密钥；未发起收费调用。已在 `docs/REVIEW.md` 模型评测表如实填写“未评测”及原因。
5. 更新 `docs/STATUS.md`（T-M0-06 移入待审查）、`docs/REVIEW.md`（模型评测行）；无 Java 代码改动，无重新构建。

## M0 当前总览
| 任务 | 状态 | 关键证据/提交 |
|---|---|---|
| T-M0-01 r60 实机补测 | 待审查 | 修复 `OwnerCare.quietCompany`（提交 `5fc0b1e`）；实机回礼/心愿/安静陪伴通过；r60.1 已部署 `1799BF7D…`（后由 T-M0-05 覆盖）；证据见 REVIEW 附录 |
| T-M0-02 LlmSchema | 已完成（审查通过） | 提交 `c095084`；`LlmSchemaCheck` 113 断言 |
| T-M0-03 FactSheet/FactGuard | 待审查 | 提交 `95c349f`；`FactGuardCheck` 70 断言 |
| T-M0-04 LlmGateway 核心 | 已完成（审查通过） | 提交 `1eb86c6`；`LlmGatewayCheck` 354 断言；补记协作锁流程偏差 |
| T-M0-05 TLM 传输与接线 | 已完成（审查通过） | 提交 `bbc1d0d`；部署 `EB3D50FB5D42529451C5C97CC37ACE4E2D2A0250F7AC26869D55035B004DB96D`；实机 ping/AI统计/lifeAI=false 通过 |
| T-M0-06 评测骨架 | 待审查 | 新增 `llm-eval/`（本会话最后提交，未改代码） |

- 当前源码最新提交：本任务提交（`T-M0-06: llm-eval skeleton with ping`）；工作树干净。
- 协作锁：本任务正常拿锁/完成；T-M0-04 时段漏拿锁已在 REVIEW 记录；此后各任务/审查均正常。
- 当前部署：DEV02 `maid_ai_tools-1.8.0.jar` SHA256 `EB3D50FB5D42529451C5C97CC37ACE4E2D2A0250F7AC26869D55035B004DB96D`；r60.1 备份 `...20261217-031848.bak`（`1799BF7D…`），r60 备份 `...20261217-030437.bak`（`9C507A33…`）。游戏已退出；`lifeAI=true` 已恢复；`[llm]` 配置默认 30/20/12。
- 离线测试：最近一次全量 25 组通过（约 148 源）；T-M0-06 未改 Java，无需重跑构建。

## 未完成 / 注意
- 待高级模型/用户审查：T-M0-01、T-M0-03、T-M0-06（审查通过后移入已完成）。
- 模型评测实跑：待提供 `DEEPSEEK_API_KEY` 或改用本地/其他 provider 后执行 `promptfoo eval -c llm-eval/ping/promptfooconfig.yaml --no-cache`，结果写入 REVIEW 表。
- T-M1-01（约定数据模型）仍在待开始，可与 M0 审查并行领取；M1 其余任务（T-M1-02..08）待 M0 审查后由高级模型细化。
- 测试世界状态承接 T-M0-01：玩家约 `-635.9,70,-1668`，第71天；新春背包面包 3→2、玩家多得面包×1；等待期间新春使用了附魔金苹果；游戏已退出。

## 下一步（建议）
1. 高级模型审查 T-M0-01（纯修复+实测）、T-M0-03（纯逻辑）、T-M0-06（配置有效/未评测说明）。
2. 执行 Agent 可在审查同时领取 **T-M1-01 约定数据模型**（纯逻辑，无依赖）。
3. 有评测 Key 时补跑 ping 模型评测；随后进入 M1 约定原型（T-M1-01 起）。
