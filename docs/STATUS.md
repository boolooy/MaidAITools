# STATUS — 当前开发状态（唯一状态来源）

> 只记录状态；规则见 AGENTS.md，计划见 ROADMAP.md。执行 Agent 只能把任务移到“待审查”，由高级模型移到“已完成”。

- 更新：2026-12-18（T-M1-10 放宽约定输出解析（R-010）完成并部署，待审查；M1 门槛等待用户试玩）
- 当前里程碑：**M1 约定原型**
- 已部署版本：r60.1 + T-M0-05 + T-M1-04/05/06/07/08/10，SHA256 `9FDEC5BEF0067F3F9EF8F248CF9283B85BAC27D16E093C188F53F6BD67FAF7EC`
- Git 基线：`9149b0d`（r60 源码）；M0 结束于 `d8c0840`

## 待开始（可领取）

| 任务 | 依赖 | 备注 |
|---|---|---|
（无）

## 等待依赖

| 任务 | 等待 |
|---|---|
（无）

## 进行中

（无）

## 待审查

| 任务 | 执行者提交说明 |
|---|---|
| T-M1-10 放宽约定输出解析（R-010） | 用户裁定“放宽解析”。`PromisePrompts.parseOutput/proposeOutput`：先严格 schema，失败才放宽——parse 的 NONE 行 days/confidence 写坏时按 `NONE\|-\|3\|c` 读取；propose 去掉字面 `pick\|` 前缀、`pick\|c1`+下一行组合、跳过回显的格式头；放宽结果仍经同一 schema 与 FactGuard。`PromiseIntake`/`PromiseProposer` 改用之；提示正文与模板 id 未改。`PromiseIntentCheck` 140 断言（新增 16 条，含 4 条真实失败原文与反例），构建 169 源、31 组离线通过。评测断言与 `metrics.py` 同步：首轮输出重算 parse 30/30、propose 12/12；重跑 parse 30/30、propose 12/12，FactGuard 0。部署 `9FDEC5BE…`（备份 `…20261218-024037.bak`）；实机 02:47–02:48：`你好呀`/`明天天气怎么样？` 不提议，`傍晚一起看日落吧` → `promise proposed thread=25`，跨日主动提议 `promise offered thread=26`，网关 parse 2/2、propose 格式失败 0 校验失败 0（另有 1 次超时）；无异常。 |
| T-M1-09 评测实跑、实机全流程与试玩包 | 四套评测用 `deepseek-v4-flash` 实跑（经用户授权从游戏 `llm.json` 读 Key，仅存于子进程环境）：ping 10/10；parse 格式 28/30、模型召回 21/21、端到端召回 19/21、误判 0/9；reflect 格式 12/12、FactGuard 违规 0；propose 格式 10/12、FactGuard 违规 0；拒答全 0。provider 对齐游戏请求（`showThinking:false`、`max_tokens:8192`、`temperature:1`），断言修正 `return`/`context.vars` 与两处漏列允许数字，提示正文未改；`llm-eval/metrics.py` 独立复现 Java 规则统计。`docs/playtest/M1-script.md`（S1–S10）与 `M1-results.md`：2026-12-18 01:49–02:03 实机一次连续会话 S1–S10 全部通过（S5 信物分支未触发、S6 第二次尝试通过），模型输出编造 0 处；R-008 未能复验（命令无法推进 gameTime），转为试玩观察项；附试玩说明与问卷（待试玩者填写）。未改 Java。 |

## 已完成

| 任务 | 审查记录 |
|---|---|
| 文档体系与 Git 基线 | 见 `REVIEW.md` “M0 准备” |
| T-M0-01 r60 实机补测 | `REVIEW.md` 高级模型独立复核：通过（`5fc0b1e`；r60.1 修复安静陪伴） |
| T-M0-02 LlmSchema | 通过（`c095084`；113 断言） |
| T-M0-03 FactSheet/FactGuard | 通过（`95c349f`；70 断言）；后续缺陷 R-005/R-006 已在 T-M1-00 解决 |
| T-M0-04 LlmGateway 核心 | 通过（`1eb86c6`；354 断言；补记锁流程偏差） |
| T-M0-05 TLM 传输与接线 | 通过（`bbc1d0d`；部署 `EB3D50FB…`；实机 ping） |
| T-M0-06 评测骨架 | 通过（`be78606`；配置有效，未实跑 → R-007，T-M1-09 前完成） |
| T-M1-01 约定数据模型 | `REVIEW.md` M1 审查：通过（`212eff5`；190 断言；26 组离线通过） |
| T-M1-00 FactGuard 加固 | `REVIEW.md` M1 审查：通过（`8f9481d`；88 断言；R-005/R-006 结案） |
| T-M1-02 兑现谓词与附属记忆 | `REVIEW.md` M1 审查：通过（`7c9cc41`；35+65 断言；28 组离线通过） |
| T-M1-03 文本、预筛与解析模板 | `REVIEW.md` M1 审查：通过（`43606b8`；91 断言；30 条评测用例，未实跑；29 组离线通过） |
| T-M1-04 聊天识别与约定指令 | `REVIEW.md` M1 审查：通过（`86d0f07`；部署 `B9F2669A…`；实机 a–f 通过；R-009 外观偏差接受） |
| T-M1-05 兑现循环、落空提及与续约 | `REVIEW.md` M1 审查：通过（`7696e53`；部署 `4CBD29BC…`；实机 a–d 通过：雨天/赠礼/等我回来兑现、落空不扣分、提及、续约） |
| T-M1-06 兑现后的解读与余韵 | `REVIEW.md` M1 审查：通过（`78067f9`；部署 `C4289E49…`；112 断言；实机 reflect 6/6 成功、RECALL 与 KEEPSAKE/约定信物验证） |
| T-M1-07 女仆主动提议 | `REVIEW.md` M1 审查：通过（`40e99a4` + 修复 `3f002c1`；部署 `924D8B7F…`；实机主动提议 thread=15、婉拒账本与同日不再提通过） |
| T-M1-08 手账“约定”区块、帮助与补全 | `REVIEW.md` M1 审查：通过（`d2ee8c7`；56 断言；31 组离线通过；实机近况页区块在 T-M1-09 再次确认） |

## 阻塞

| 事项 | 说明 | 需要谁 |
|---|---|---|
| M1 试玩门槛 | `docs/playtest/M1-results.md` 末尾的试玩说明与问卷，需用户与至少 1 名其他试玩者亲自试玩并填写；执行 Agent 不代填 | 用户 + 试玩者 |

## 建议领取顺序

等待高级模型审查 T-M1-09、T-M1-10；等待用户组织试玩并填写 `docs/playtest/M1-results.md` 问卷。
T-M1-04 起每个任务都需要占用游戏实机测试（DEV02/MAIDTEST），部署前确认游戏已退出。
