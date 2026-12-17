# STATUS — 当前开发状态（唯一状态来源）

> 只记录状态；规则见 AGENTS.md，计划见 ROADMAP.md。执行 Agent 只能把任务移到“待审查”，由高级模型移到“已完成”。

- 更新：2026-12-17（执行 Agent 完成 T-M1-03 文本、预筛与解析模板，待审查）
- 当前里程碑：**M1 约定原型**
- 已部署版本：r60.1 + T-M0-05（`OwnerCare.quietCompany` 修复 + LLM 网关接线），SHA256 `EB3D50FB5D42529451C5C97CC37ACE4E2D2A0250F7AC26869D55035B004DB96D`
- Git 基线：`9149b0d`（r60 源码）；M0 结束于 `d8c0840`

## 待开始（可领取）

| 任务 | 依赖 | 备注 |
|---|---|---|

## 等待依赖

| 任务 | 等待 |
|---|---|
| T-M1-04 聊天识别与 `---约定` | T-M1-02、T-M1-03 |
| T-M1-05 兑现循环与续约 | T-M1-04 |
| T-M1-06 解读与余韵 | T-M1-05、T-M1-00 |
| T-M1-07 女仆主动提议 | T-M1-05、T-M1-00 |
| T-M1-08 手账区块与帮助 | T-M1-05 |
| T-M1-09 评测实跑与试玩 | T-M1-03..08 审查通过；需要用户提供评测 Key |

## 进行中

（无）

## 待审查

| 任务 | 执行者提交说明 |
|---|---|
| T-M1-00 FactGuard 加固 | R-005：`FactSheet`/`FactGuard` 把全角及其他 Unicode 十进制数字归一为 ASCII 再收集/检查（`２４`→24，`２５` 拒绝，混写 `2４`→24，19 位仍拒绝）；R-006：长白名单名只抹掉自身覆盖的片段（替换为占位符）后再看短观察词，`新春酒狐和新春` 被拒；`FactGuardCheck` 70→88 断言；构建与 26 组离线测试通过；纯逻辑未部署 |
| T-M1-02 兑现谓词与附属记忆 | 新增 `promise/PromiseWorld`、`PromisePredicates`（`timeOf`/`holds`/`delta`，WAIT_RETURN 两阶段）、`PromiseMemo`（`book.promiseMemo` v1：每日关系记账、婉拒冷却 24000、每日提议名额、余韵 RECALL 30 天/AGAIN 3 天/KEEPSAKE 永不过期、上限 4/8、`recallReady`/`usedRecall`、`weight`、落空提及队列 6、续约窗口 1200，`v>1` 只读）；`PromisePredicateCheck` 35 断言、`PromiseMemoCheck` 65 断言（1000 次 delta+recallReady 6.9ms）；未改已有文件；构建 157 源、28 组离线测试全部通过；纯逻辑未部署 |
| T-M1-03 文本、预筛与解析模板 | 新增 `promise/PromiseText`（四类约定的程序展示文本、8 方位地点标签不露坐标、本地兜底/落空/想起台词）、`PromiseIntent`（关键词预筛、原话清理截断 96 码点、`interpret` 把模型结构化输出映射为 Draft 并做置信度 ≥0.7/days/映射校验）、`PromisePrompts`（`PARSE_V1` 与 `parseV1`，模板逐字、≤1800 码点）、`PromiseIntentCheck`（91 断言含与任务模板逐字比对）；新增 `llm-eval/promise.parse/promptfooconfig.yaml`（30 条：四类真约定 21、非约定 9；提示与 Java 输出逐字一致；`promptfoo validate config` 通过）；README 与 REVIEW 评测表更新（模型未实跑）；构建 160 源、29 组离线测试全部通过；未部署 |

## 已完成

| 任务 | 审查记录 |
|---|---|
| 文档体系与 Git 基线 | 见 `REVIEW.md` “M0 准备” |
| T-M0-01 r60 实机补测 | `REVIEW.md` 高级模型独立复核：通过（`5fc0b1e`；r60.1 修复安静陪伴） |
| T-M0-02 LlmSchema | 通过（`c095084`；113 断言） |
| T-M0-03 FactSheet/FactGuard | 通过（`95c349f`；70 断言）；后续缺陷 R-005/R-006 → T-M1-00 |
| T-M0-04 LlmGateway 核心 | 通过（`1eb86c6`；354 断言；补记锁流程偏差） |
| T-M0-05 TLM 传输与接线 | 通过（`bbc1d0d`；部署 `EB3D50FB…`；实机 ping） |
| T-M0-06 评测骨架 | 通过（`be78606`；配置有效，未实跑 → R-007，T-M1-09 前完成） |
| T-M1-01 约定数据模型 | `REVIEW.md` M1 审查：通过（`212eff5`；190 断言；26 组离线通过） |

## 阻塞

（无）

## 建议领取顺序

单个执行 Agent：T-M1-03 → T-M1-04 → T-M1-05 → T-M1-06 → T-M1-07 → T-M1-08 → T-M1-09（T-M1-00 待审查，须在 T-M1-06 前通过）。
T-M1-04 起每个任务都需要占用游戏实机测试（DEV02/MAIDTEST），部署前确认游戏已退出。
