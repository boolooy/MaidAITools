# STATUS — 当前开发状态（唯一状态来源）

> 只记录状态；规则见 AGENTS.md，计划见 ROADMAP.md。执行 Agent 只能把任务移到“待审查”，由高级模型移到“已完成”。

- 更新：2026-12-18（T-M1-12 兑现仪式完成并部署，待审查；下一步 T-M1-13 / T-M1-14）
- 当前里程碑：**M1 约定原型**
- 已部署版本：r60.1 + T-M0-05 + T-M1-04..08/10..12，SHA256 `73529C2A9987C63BB899815E9A947199D76B98FF0034913383386C3D348C5B05`
- Git 基线：`9149b0d`（r60 源码）；M0 结束于 `d8c0840`

## 待开始（可领取）

（无）

## 等待依赖

| 任务 | 等待 |
|---|---|
| T-M1-13 更多主动约定 | T-M1-12 |
| T-M1-14 兑现奖励 | T-M1-12（可与 13 并行） |
| T-M1-15 复测与第二轮试玩 | T-M1-11..14 |

## 进行中

（无）

## 待审查

| 任务 | 执行者提交说明 |
|---|---|
| T-M1-12 兑现仪式 | 新增 `promise/PromiseRitual`（纯状态机 APPROACH/HOLD/PAUSED/DONE/ABORTED：APPROACH 400 tick 超时；HOLD 600 tick，拍在 0/200/400，每 20 tick 写进度共 30 次；8 格暂停累计 >1200 放弃；24 格/条件消失/受伤/睡/拴/坐/Busy/主人离线换维度死亡中止；INVITE 1200 tick 超时；10000 步决策 ≤0.05ms）、`promise/PromiseMoment`（`promise.moment.v1` 模板/schema/严格→放宽解析/按条件白名单越界换 QUIET/逐句 FactGuard 任一不过整组本地兜底/6 条件兜底节拍）、`promise/PromiseRitualCall`（≤24 码点、条件词+动作词或单条可开始短句、问句不触发；canStart/startable/firstStartable）与主包 `PromiseRitualRunner`（内存会话、走路/朝向/动作+气泡、邀请与 OWNER 召唤、`LlmGateway` 提交 `promise.moment` P1、晚到第 2/3 拍用模型结果、结束回调 `PromiseLoop.ritualDone`）；另拆 `PromiseCelebrate` 短庆祝（180 tick 本地节拍，GO_PLACE 环顾+POINT / WAIT_RETURN 走近+WAVE/WAG / GIVE_ITEM ACCEPT/NOD，不占气泡不调 LLM）。修改 `PromiseLoop`（DO_TOGETHER 跳过 delta、`scanInvite` 2400 tick 冷却且取编号最小可开始约定、`ritualProgress`/`ritualDone`、kept 触发非 DO_TOGETHER 庆祝）、`PromiseIntake`（口头答复后、observe 前接入 OWNER 召唤与条件不成立本地提示；NO 放弃仪式）、`PromiseProposer`（仪式中不提议）、`PromiseBridge` 转发、`MaidActionManager.ritual` 最小入口（VISIT 优先级、伙伴=主人，既有 visit 不变）、`PromiseText`、`MaidHelp`；`IdleMind.ready`/`LifeEvents.available`+`gesture`/`OwnerCare.available`/`LifeDirector.ambient` 各 1 处 ritual active 判断；`MaidAiToolsMod` 每 tick 调 Runner、服务器停止 reset、离开维度 cancel。测试：`PromiseRitualCheck` 1725 断言、`PromiseMomentCheck` 205 断言；构建 176 源、`check-offline.ps1` 34 组全部通过。评测：`llm-eval/promise.moment/promptfooconfig.yaml` 12 条（6 条件×有无记忆，含 2 条诱导编造数字/物品），provider 与现有四套一致；`promptfoo validate config` 通过；临时脚本逐字比对 12 条渲染提示与 `PromiseMoment.momentV1` 一致（294–330 码点）；临时 echo provider 自测正例 12/12、反例 6/6 拒绝；`metrics.py` 增加 moment 统计；`llm-eval/README.md` 补表行。部署 `73529C2A9987C63BB899815E9A947199D76B98FF0034913383386C3D348C5B05`（备份 `maid_ai_tools-1.8.0.jar.20261218-044754.bak`）。未实机（任务禁止启动/操作游戏，交审查方按实机验收项实测）。取舍/偏差：庆祝不占气泡，`PromiseReflect.start` 仍即时；INVITE 的 Invite 在到达身边时发出并进入 HOLD，`INVITE_TIMEOUT` 真实 Runner 几乎不可达（状态机 Check 构造观测覆盖）；`plan` 参数保留未用（传 null）；`PromiseBridge.tell` 沿用 `[远程女仆] [女仆名] …` 双前缀。 |
| T-M1-11 约定进入对话 | 新增 `promise/PromiseReply`（短句答应/婉拒分类：≤16 码点、整句命中固定词表、问句与含否定的混合句不判）与 `promise/PromiseContext`（普通聊天上下文中的约定摘要：待确认/进行中/最近 3 条结果，≤260 码点，程序文本）；`PromiseCommands.answer` 按女仆确认/婉拒/续约；`PromiseIntake.listen` 统一接入 GUI 聊天（`GuideChatMixin`）、`--` 远程（`RemoteMaidChat`）、语音（`VoiceOrders.hear`，此前语音不识别约定）；`MemoryContextMixin` 追加约定摘要；提议/提及/主动邀请文本提示可直接说“好呀/算了”；`MaidHelp` 更新。`PromiseReplyCheck` 103 断言；构建 171 源、离线 32 组通过；部署 `2DFD97E7…`。实机（04:06–04:11，远程聊天）：说“算了吧”婉拒 #28、“好呀，一言为定”确认 #29、她主动提议后“好呀”确认 #30、“不了”婉拒 #31（日志 `promise spoken answer`）；问“我们约好了什么？”她答“约好啦：主人明天带苹果给我！还有看夜空已经一起看过啦～”（与历史 #29 进行中、#27 兑现一致）。GUI 聊天与语音入口未实测（自动化无法操作 TLM 聊天界面/麦克风；与远程共用 `listen`）。 |
| T-M1-10 放宽约定输出解析（R-010） | 用户裁定“放宽解析”。`PromisePrompts.parseOutput/proposeOutput`：先严格 schema，失败才放宽——parse 的 NONE 行 days/confidence 写坏时按 `NONE\|-\|3\|c` 读取；propose 去掉字面 `pick\|` 前缀、`pick\|c1`+下一行组合、跳过回显的格式头；放宽结果仍经同一 schema 与 FactGuard。`PromiseIntake`/`PromiseProposer` 改用之；提示正文与模板 id 未改。`PromiseIntentCheck` 140 断言（新增 16 条，含 4 条真实失败原文与反例），构建 169 源、31 组离线通过。评测断言与 `metrics.py` 同步：首轮输出重算 parse 30/30、propose 12/12；重跑 parse 30/30、propose 12/12，FactGuard 0。部署 `9FDEC5BE…`（备份 `…20261218-024037.bak`）；实机 02:47–02:48：`你好呀`/`明天天气怎么样？` 不提议，`傍晚一起看日落吧` → `promise proposed thread=25`，跨日主动提议 `promise offered thread=26`，网关 parse 2/2、propose 格式失败 0 校验失败 0（另有 1 次超时）；无异常。 |
| T-M1-09 评测实跑、实机全流程与试玩包 | `REVIEW.md` M1 审查：通过（`55b9162`；四套评测实跑入表；S1–S10 实机通过、编造 0；试玩说明与问卷待填写；R-008 转试玩观察；R-010 已由 T-M1-10 实现待审查） |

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
| M1 试玩门槛 | 第一轮（试玩者 1）未达门槛，见 REVIEW “M1 第一轮试玩判定”；修订任务 T-M1-11..14 完成后由 T-M1-15 组织第二轮，仍需至少 1 名其他试玩者 | 用户 + 试玩者 |

## 建议领取顺序

T-M1-13 / T-M1-14 → T-M1-15（等 T-M1-12 审查）。审查队列：T-M1-10、T-M1-11、T-M1-12。
T-M1-04 起每个任务都需要占用游戏实机测试（DEV02/MAIDTEST），部署前确认游戏已退出。
