# STATUS — 当前开发状态（唯一状态来源）

> 只记录状态；规则见 AGENTS.md，计划见 ROADMAP.md。执行 Agent 只能把任务移到“待审查”，由高级模型移到“已完成”。

- 更新：2026-12-17（执行 Agent 完成 T-M1-06 兑现后的解读与余韵并实机验证，待审查）
- 当前里程碑：**M1 约定原型**
- 已部署版本：r60.1 + T-M0-05 + T-M1-04/05/06，SHA256 `C4289E494F9FDF99027376548DD10F2469570BBC5974773F0F012A1C6CE3764A`
- Git 基线：`9149b0d`（r60 源码）；M0 结束于 `d8c0840`

## 待开始（可领取）

| 任务 | 依赖 | 备注 |
|---|---|---|
| T-M1-07 女仆主动提议 | T-M1-05（已审查通过） | LLM + 胶水 + 实机；建议在 T-M1-06 审查通过后做（PROPOSE_AGAIN 生效） |
| T-M1-08 手账区块与帮助 | T-M1-05（已审查通过） | 胶水 + 实机；建议在 06/07 之后 |

## 等待依赖

| 任务 | 等待 |
|---|---|
| T-M1-09 评测实跑与试玩 | T-M1-03..08 审查通过；需要用户提供评测 Key |

## 进行中

（无）

## 待审查

| 任务 | 执行者提交说明 |
|---|---|
| T-M1-06 兑现后的解读与余韵 | 新增 `promise/PromiseReflect`（P1 `promise.reflect` + `REFLECT_V1` + `FactGuard`（watchlist=女仆/宠物名∪贵重物品名），失败本地兜底：台词 `keptLine`、赠物→KEEPSAKE 其余→QUIET；余韵：RECALL/PROPOSE_AGAIN/KEEPSAKE 写 `PromiseMemo` 回响，QUIET 摇尾巴，变化账本记 余韵：想起/想再约/信物/满足；气泡占用时排队最多 600 tick；`tick` 中 RECALL：同处、条件成立、平静可见时 `recallLine` 气泡并记 想起）与 `PromisePrompts.REFLECT_V1/reflectV1`（逐字模板、≤1800 码点、角色过长时先截角色）；`PromiseLoop.kept` 改调 `PromiseReflect.start`、`PromiseLoop.tick` 调 `PromiseReflect.tick`、`PromiseIntake.reset` 调 `PromiseReflect.reset`；`PromiseIntentCheck` 91→112 断言；新增 `llm-eval/promise.reflect`（12 条，提示与 Java 逐字一致，validate 通过，模型未实跑）；README、REVIEW 评测表更新。构建 166 源、29 组离线通过；已部署 SHA256 `C4289E49…`；实机：雨天约 30 秒兑现 → 1.75 秒后 `promise reflected thread=9 echo=RECALL` → 6 秒后 `promise recalled thread=9`；`---AI统计` 显示 `promise.reflect 发送6 成功6 … 校验失败0`；气泡截图（thread=10 模型台词）；第 5 次 GIVE_ITEM（钻石）模型选 `KEEPSAKE`，记忆/珍藏页出现“重要度 80 · 约定信物 · 主人送的钻石，是我们约定的信物”，`---回忆 珍藏` 同步可见；`/weather clear` 已恢复 |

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

## 阻塞

（无）

## 建议领取顺序

单个执行 Agent：T-M1-06 → T-M1-07 → T-M1-08 → T-M1-09。
T-M1-04 起每个任务都需要占用游戏实机测试（DEV02/MAIDTEST），部署前确认游戏已退出。
