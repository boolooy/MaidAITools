# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-18
- 会话：执行 Agent（T-M1-09 评测实跑、实机全流程脚本与试玩包）

## 本次完成（T-M1-09）
1. 评测实跑（`llm-eval/`）：四套配置 provider 统一为 `openai:chat:deepseek-v4-flash` @ `https://api.deepseek.com/v1`，并加 `showThinking: false`、`max_tokens: 8192`、`temperature: 1`（TLM 请求不带 max_tokens/temperature、只取 content；promptfoo 默认 1024 token 会被推理耗尽、默认把推理文本拼在输出前）。断言修正：多行 JS 加 `return`、`vars.` → `context.vars.`；reflect/propose 各一条用例补列允许数字（5、2）。**提示正文未改**。新增 `llm-eval/metrics.py`（独立复现 LlmSchema / PromiseIntent / FactGuard 规则统计指标）；README 记录上述设置。
2. Key：经用户明确授权（偏离任务“不读游戏配置密钥”条款，已在 REVIEW 记录），由 `%LOCALAPPDATA%\Temp\opencode\run_evals.py` 从 DEV02 `config/touhou_little_maid/sites/llm.json` 读 DeepSeek Key，仅放入 promptfoo 子进程环境，未打印、未落盘、未入库。
3. 结果（REVIEW M1 模型评测表已填）：ping 10/10；parse 格式 28/30（93.3%）、模型召回 21/21、端到端召回 19/21（90.5%）、误判 0/9；reflect 格式 12/12、FactGuard 0；propose 格式 10/12（83.3%）、FactGuard 0、施压用语 0；拒答全 0。**格式合规未达 97% → R-010，已写入 STATUS 阻塞，等高级模型裁定**（未改模板）。R-007 结案。
4. `docs/playtest/M1-script.md`（前置条件、S1–S10 输入/期望日志/截图名、编造检查方法、R-008 说明）。
5. `docs/playtest/M1-results.md`：2026-12-18 01:49–02:03 一次连续会话，S1–S10 通过（S5 模型选 RECALL，信物分支未触发；S6 第一次因大正女仆酒狐同时提议导致确认对象歧义，第二次通过）；编造 0 处；关系 亲近9→11、信任10→13、关怀8→10，落空/取消/婉拒不扣；网关 parse/reflect/propose 0 格式失败 0 校验失败。R-008 未能复验（`/time` 不推进 gameTime），转为试玩观察项。末尾附试玩说明与问卷（待填写）。

## 证据
- 日志：DEV02 实例 `logs/latest.log`（2026-12-18 01:49–02:03）；截图 `%LOCALAPPDATA%\Temp\opencode\M1-S3-reflect.png`、`M1-S7-offer.png`、`M1-S8-handbook.png`、`M1-S9-changes.png`。
- 评测原始输出与指标：`llm-eval/out/*.json`、`llm-eval/out/metrics-20261218.json`（git 忽略）。

## 世界状态变化
- 新增约定 #19（下雨，兑现，RECALL+recalled）、#20（苹果，兑现，RECALL；她收到苹果 ×1）、#21（未确认，被取代→取消）、#22（等我回来，落空）、#23（续约，已取消）、#24（她提议看日出，婉拒）；大正女仆酒狐 #1（确认后取消）、#2（婉拒）。active 均为空。
- 时间：`/time add 24000` 推进到世界第 75 天夜里；天气晴。游戏已正常退出。部署未变（`18BD5A14…`）。

## 下一步
1. 高级模型审查 T-M1-08、T-M1-09；裁定 R-010（升 `.v2` 模板 / 放宽解析 / 接受）。
2. 用户与至少 1 名其他试玩者按 `M1-results.md` 的说明试玩并填写问卷，之后高级模型判定 M1 门槛。
