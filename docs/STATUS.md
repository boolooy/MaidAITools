# STATUS — 当前开发状态（唯一状态来源）

> 只记录状态；规则见 AGENTS.md，计划见 ROADMAP.md。执行 Agent 只能把任务移到“待审查”，由高级模型移到“已完成”。

- 更新：2026-12-18（T-M1-12a 仪式体验修补完成，待审查）
- 当前里程碑：**M1 约定原型**
- 已部署版本：r60.1 + T-M0-05 + T-M1-04..08/10/11/12/12a，SHA256 `4BDF591A7466D64A3CFDC8BE702F2E84F6202492747CAB4E3AE550AC59BB8B12`
- Git 基线：`9149b0d`（r60 源码）；M0 结束于 `d8c0840`

## 待开始（可领取）

（无）

## 等待依赖

| 任务 | 等待 |
|---|---|
| T-M1-13 更多主动约定 | T-M1-12a |
| T-M1-14 兑现奖励 | T-M1-12a（可与 13 并行） |
| T-M1-15 复测与第二轮试玩 | T-M1-11..14 |

## 进行中

（无）

## 待审查

| 任务 | 执行者提交说明 |
|---|---|
| T-M1-12a 仪式体验修补 | 新增 `PromiseBridge.ritualBubble`（有气泡先清空再加 82 tick 气泡；仅节拍与邀请使用；静默或失败才改聊天；未改 `LifeEvents.bubble`）；INVITE/OWNER 第 1 拍延后 60/20 tick（节拍在 hold+60/260/460 或 +20/220/420，600 tick 仍完成）；`PromiseContext.summary` 新增重载，`chat()` 经 `PromiseBridge.ritualActive/ritualProgress` 输出“此刻：我正和主人一起…（已经N%）…”在最前，仪式中不输出 HINT；`PromiseReflect` RECALL/余韵气泡（含 pending 重试）、`PromiseLoop` 落空提及、`PromiseProposer` 提议在仪式中跳过本次；`submitMoment` 记忆只留与条件相关最多 2 条（`PromiseRitual.relevantMemories`）；评测两条诱导编造用例事实不含物品且不允许数字。`PromiseRitualCheck` 1746 断言（+21）、`PromiseReplyCheck` 120 断言（+17）；构建 176 源、离线 34 组通过；validate 通过、12 条提示逐字一致（最大 330 码点）、echo 正例 12/12/反例 8/8；部署 `4BDF591A…`；未实机（任务禁止）。 |
| T-M1-11 约定进入对话 | 新增 `promise/PromiseReply`（短句答应/婉拒分类：≤16 码点、整句命中固定词表、问句与含否定的混合句不判）与 `promise/PromiseContext`（普通聊天上下文中的约定摘要：待确认/进行中/最近 3 条结果，≤260 码点，程序文本）；`PromiseCommands.answer` 按女仆确认/婉拒/续约；`PromiseIntake.listen` 统一接入 GUI 聊天（`GuideChatMixin`）、`--` 远程（`RemoteMaidChat`）、语音（`VoiceOrders.hear`，此前语音不识别约定）；`MemoryContextMixin` 追加约定摘要；提议/提及/主动邀请文本提示可直接说“好呀/算了”；`MaidHelp` 更新。`PromiseReplyCheck` 103 断言；构建 171 源、离线 32 组通过；部署 `2DFD97E7…`。实机（04:06–04:11，远程聊天）：说“算了吧”婉拒 #28、“好呀，一言为定”确认 #29、她主动提议后“好呀”确认 #30、“不了”婉拒 #31（日志 `promise spoken answer`）；问“我们约好了什么？”她答“约好啦：主人明天带苹果给我！还有看夜空已经一起看过啦～”（与历史 #29 进行中、#27 兑现一致）。GUI 聊天与语音入口未实测（自动化无法操作 TLM 聊天界面/麦克风；与远程共用 `listen`）。 |
| T-M1-10 放宽约定输出解析（R-010） | 用户裁定“放宽解析”。`PromisePrompts.parseOutput/proposeOutput`：先严格 schema，失败才放宽——parse 的 NONE 行 days/confidence 写坏时按 `NONE\|-\|3\|c` 读取；propose 去掉字面 `pick\|` 前缀、`pick\|c1`+下一行组合、跳过回显的格式头；放宽结果仍经同一 schema 与 FactGuard。`PromiseIntake`/`PromiseProposer` 改用之；提示正文与模板 id 未改。`PromiseIntentCheck` 140 断言（新增 16 条，含 4 条真实失败原文与反例），构建 169 源、31 组离线通过。评测断言与 `metrics.py` 同步：首轮输出重算 parse 30/30、propose 12/12；重跑 parse 30/30、propose 12/12，FactGuard 0。部署 `9FDEC5BE…`（备份 `…20261218-024037.bak`）；实机 02:47–02:48：`你好呀`/`明天天气怎么样？` 不提议，`傍晚一起看日落吧` → `promise proposed thread=25`，跨日主动提议 `promise offered thread=26`，网关 parse 2/2、propose 格式失败 0 校验失败 0（另有 1 次超时）；无异常。 |
| T-M1-09 评测实跑、实机全流程与试玩包 | `REVIEW.md` M1 审查：通过（`55b9162`；四套评测实跑入表；S1–S10 实机通过、编造 0；试玩说明与问卷待填写；R-008 转试玩观察；R-010 已由 T-M1-10 实现待审查） |

## 已完成

| 任务 | 审查记录 |
|---|---|
| T-M1-12 兑现仪式 | `REVIEW.md` M1 审查：有条件通过（`b762fd8`；离线 34 组；moment 评测 12/12；实机日出 INVITE/OWNER、看雨、看夜空、赠礼庆祝通过；问题 1–6 交 T-M1-12a） |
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
| M1 试玩门槛 | 第一轮（试玩者 1）未达门槛，见 REVIEW “M1 第一轮试玩判定”；修订任务 T-M1-11..14 完成后由 T-M1-15 组织第二轮，仍需至少 1 名其他试玩者 | 用户 + 试玩者 |

## 建议领取顺序

T-M1-13 / T-M1-14 → T-M1-15（等 T-M1-12a 审查）。审查队列：T-M1-10、T-M1-11、T-M1-12a（T-M1-12 已审查并转 T-M1-12a 修补复核）。
T-M1-04 起每个任务都需要占用游戏实机测试（DEV02/MAIDTEST），部署前确认游戏已退出。
