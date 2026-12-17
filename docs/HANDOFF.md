# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-18
- 会话：执行 Agent（T-M1-12 兑现仪式）
- 基线：`ba00d98`（plan: detailed design for T-M1-12 promise rituals）；上一任务 T-M1-11 已提交、待审查

## 背景
任务书 `docs/tasks/T-M1-12-promise-rituals.md`：DO_TOGETHER 不再靠被动“同处 30 秒”，改为完整仪式：她邀请或主人开口 → 走到主人身边 → 停留 600 tick 期间 3 拍动作与台词（LLM 从条件白名单挑选，FactGuard 校验，兜底本地节拍）→ 正常兑现（`PromiseLoop.kept` 与解读）；非 DO_TOGETHER 兑现追加短庆祝。未修改存档格式（会话只在内存）、未改 `LlmSchema` 与既有模板正文、未扩展冻结区。

## 本次完成（T-M1-12）

### 新类
1. `promise/PromiseRitual`（纯状态机，不碰实体）：`APPROACH/HOLD/PAUSED/DONE/ABORTED`，事件 `Invite/HoldStart/Beat/Progress/Pause/Resume/Done/Abort`；APPROACH 400 tick 超时；INVITE 1200 tick 超时；HOLD 600 tick，拍在 0（HoldStart 同 tick 第 1 拍）、200、400，每 20 tick 发出 `Progress`（30 次写进度），600 发最后进度后 `Done`；主人 >8 格或条件消失进入 PAUSED（不重置累计，暂停期间不累计 hold、不计拍），暂停累计 >1200 tick 放弃；>24 格、maid 不可动、主人离线/换维度/死亡、条件在 APPROACH 消失、承诺消失、dismiss 均 Abort 并带 reason；10000 步计时 ≤0.05ms/step。
2. `promise/PromiseMoment`：`promise.moment.v1` 模板（角色设定 ≤600 码点、整提示 ≤1800）；schema `a1..a3` ENUM 全集（POINT/WAVE/WAG/NOD/LOOK_OWNER/STRETCH/SHELTER/THINK/BECKON/QUIET）、`l1..l3` TEXT ≤30；解析先严格后放宽（去 fence/全角竖线/字面格式头/跳过回显格式行/续行拼接）；按条件白名单把越界动作替换为 QUIET（不整行作废）；逐句 FactGuard（watchlist 与 `PromiseProposer` 同：主人已加载女仆名 + `book.pets` 名 + `PRECIOUS`；数字只允许事实中出现），任一句不过整组本地兜底；6 条件 × 3 拍本地兜底齐全，台词无数字/专名；公开 `guard(Map, facts, watchlist)` 供 Runner 晚到回调使用。
3. `promise/PromiseRitualCall`：纯逻辑判定主人原话（去空白 ≤24 码点；含问号或“吗”不触发；含“看/赏/等”（clear 还允许“晒”）+ 条件词；或短句“来吧/开始吧/就现在/现在就看/走吧/去看吧…”且该女仆恰有 1 条可开始 DO_TOGETHER）；`canStart`（ACTIVE DO_TOGETHER、`now>=activeFrom`、未过 deadline、条件此刻成立）、`startable`/`firstStartable`（按 threadId 升序）与 `activeTogether`。
4. `PromiseRitualRunner`（主包）：内存会话表（按女仆 UUID），`active/reset/cancel/tick/start/dismiss/celebrate/free`；每 tick 只处理有会话的女仆；`LlmGateway.submit` 提交 `promise.moment`（`LlmCall` 名 `promise.moment`、优先级 `P1_REACTION`、超时同其他约定模板）：事实 e1 为“和主人说好……现在正一起看”，e2 起天气/时段/地点标签（`PromiseBridge.siteLabel`）与最近 2 条记忆；晚到时第 1 拍已用兜底，第 2/3 拍改模型结果；模型输出经 `PromiseMoment.guard` + `FactGuard`，不过则记录 guard 失败并整组兜底。走路按 `LifeVisits` 写法（`WaterRoute.landPath` → `moveTo` + `WalkTarget` 记忆，近处 `getMoveControl().setWantedPosition`），只释放自己设置的 path/memory（对象身份比较）。朝向：dawn 东（+12,3,0）、dusk 西（-12,3,0），雨/雪/夜空/晴天 = 主人前方 6 格、上方 6 格；`getLookControl().setLookAt` + `Mth.approachDegrees` 渐转身体；`LOOK_OWNER` = 转向主人 40 tick + TILT；`QUIET` 不做动作；`POINT` 经 `MaidActionManager.ritual` 播 POINT 并维持目标朝向。拍动作失败仍说话；气泡失败退回聊天栏 `[女仆名] 台词`。`Done`：先记录 `promise ritual done`、移除会话与清理，再回调 `PromiseLoop.ritualDone(owner, maid, threadId)`（补足进度到 600 → resolve KEPT → 现有 `kept`）。Abort：写 `promise ritual abort ... reason=` 与变化账本 note（`PromiseText.ritualAbortNote()` = “这次没看成，下次再说”），不改约定状态。`free(maid, owner)` = 存活/同维度且 `MaidEnvironment.canGesture` 且未睡/未坐/未拴/不在 `LifeVisits`；`start` 还校验 offer ACTIVE DO_TOGETHER、`activeFrom`/deadline、条件成立、每人最多 2 会话/每女仆 1 会话、非 `PromiseCelebrate`。`EntityLeaveLevelEvent` 取消该实体会话；服务器停止 `reset()` 清会话与庆祝。
5. `PromiseCelebrate`（主包，为满足“小类”建议拆出的第 5 个新类）：非 DO_TOGETHER 兑现后的 180 tick（150–250 内）本地短庆祝，不调用 LLM、不占气泡。GO_PLACE：左右环顾各 40 tick 后 `POINT` 指向地点中心（`book.sites` 同维度按 `time` key 查坐标，缺省指向当前朝向 6 格）；WAIT_RETURN：走到主人身边（或 age≥140）→ `WAVE`，age≥60 → `WAG`；GIVE_ITEM：首 tick `ACCEPT`，age≥50 → `NOD`；仅经 `MaidActionManager.ritual` 播动作；主人离线/换维度/死亡、她睡/拴/坐/Busy/受伤/被移除则结束；结束时释放自己设置路径/记忆并 `endVisit`。日志 `promise celebrate maid=… thread=… category=…`。

### 修改
- `promise/PromiseLoop`：第 2 步对 DO_TOGETHER 跳过 `PromisePredicates.delta`（谓词与 `delta` 本身未改）；每 20 tick `scanInvite`（主人在线同维度 24 格内、`ritualFree`、ACTIVE DO_TOGETHER 且 `activeFrom<=now<=deadline`、条件成立；多条按编号取最小一条再判该条 2400 tick 冷却，内存表 `INVITED_AT`，`reset` 清理）；`ritualProgress(maid, threadId, ticks, now)` 每 20 tick `addProgress`；`ritualDone(ownerOrNull, maid, threadId)` 补足至阈值、resolve KEPT 并调 `kept`；`kept` 在非 DO_TOGETHER 且 owner 非空时调 `PromiseBridge.celebrate(...)`，随后仍 `PromiseReflect.start(...)`（顺序采用“庆祝不占气泡”）。
- `promise/PromiseIntake`：`listen` 在口头答复之后、`observe` 之前：命中 `PromiseRitualCall` 且有可开始 ACTIVE DO_TOGETHER → `ritualStart(trigger="OWNER")`（原 AI 聊天/observe 照常）；命中但条件此刻不成立 → 本地气泡 `PromiseText.notYetLine(condition)`（失败走聊天栏），不启动；口头答复 NO 且仪式进行中 → `ritualDismiss(maid, "declined")`（不扣分、不改约定状态）。
- `promise/PromiseProposer`：`consider` 在仪式进行中直接 return（不提议）。
- `PromiseBridge`：新增 `ritualStart/ritualActive/ritualFree/ritualDismiss/celebrate` 转发；`ritualStart` 的 `plan` 当前保留未用（调用方传 null）。
- `MaidActionManager`：新增最小入口 `ritual(m, p, motion, face)`（VISIT 优先级、伙伴=主人，条件要求 `canGesture`）；`start` 增加 partner 重载与 ritual 标记；既有 `visit`/其他行为不变。
- `promise/PromiseText`：新增 `inviteLine`、`notYetLine`、`ritualAbortNote`（兜底节拍表放在 `PromiseMoment`）。
- `MaidHelp`：约定说明补“到时候她会来叫你，你也可以说‘我们来看日出吧’；站在她身边一起看完才算兑现。”
- 大文件单行判定（各 1 处）：`IdleMind.ready`、`LifeEvents.available`、`LifeEvents.gesture`、`OwnerCare.available` 加 `!PromiseRitualRunner.active(m)`；`LifeDirector.ambient` 条件里加 `!PromiseRitualRunner.active(m)`。
- `MaidAiToolsMod`：每 tick 在 promise loop 后调 `PromiseRitualRunner.tick(server)`（共用 promiseWarnTick 200 tick 节流）；`onStop("promise ritual", PromiseRitualRunner::reset)`；`EntityLeaveLevelEvent` 同时取消 `PromiseRitualRunner`。
- `llm-eval/promise.moment/promptfooconfig.yaml`（新）：12 条（6 条件 × 有无记忆，含 2 条诱导编造未到手钻石/未提到附魔金苹果）；prompts 与 `PromiseMoment.momentV1` 逐字一致；provider 与现有四套逐字一致（`deepseek-v4-flash`、`showThinking:false`、`max_tokens:8192`、`temperature:1`、密钥只读 `DEEPSEEK_API_KEY`）；断言检查格式 `a1|l1|a2|l2|a3|l3`、动作∈该条件白名单、每句 1–30 码点无控制字符/链接、数字⊆facts、贵重物品名若出现须在 facts、无施压用语。
- `llm-eval/metrics.py`：新增 `promise.moment` 统计段（n/format/refusals/guard_violations/pressure/items）。`llm-eval/README.md`：模板对应表补 `promise.moment/` 行。

## 测试与证据
- `PromiseRitualCheck OK: 1725 assertions`：正常完成/拍时刻 200/400/600/30 次进度写入、INVITE 流程与 1200 超时、暂停/恢复与暂停超时（1201）、条件消失（APPROACH abort / HOLD pause）、APPROACH 400 超时、全部中止原因、dismiss/forceAbort/logReason、10000 步性能 ≤0.05ms/step、距离/时限常量。
- `PromiseMomentCheck OK: 205 assertions`：提示逐字/≤1800 码点/persona 600 上限、6 条件白名单与越界替换、严格/放宽解析、6 条件兜底（无数字、≤30 码点、白名单内）、FactGuard 任意一句不过整组兜底、新 PromiseText、`PromiseRitualCall` ≥30 条正反例、`canStart/startable/firstStartable`。
- `build.ps1`：`javac: 176 sources`，成功；`build\maid_ai_tools-1.8.0.jar`（1050.1 KB）。
- `check-offline.ps1`：不带 `-Only` 全量运行，**34 组全部通过**（原有 32 组 + PromiseMomentCheck + PromiseRitualCheck；失败会抛出测试类名，本次无抛出）。
- 部署：游戏未运行，`build.ps1 -Deploy` 输出 `Deployed 73529C2A9987C63BB899815E9A947199D76B98FF0034913383386C3D348C5B05 to mods/. Start the game to load it.`；备份为 `maid_ai_tools-1.8.0.jar.20261218-044754.bak`。
- 评测配置：`promptfoo validate config -c llm-eval/promise.moment/promptfooconfig.yaml` → `Configuration is valid.`（未读取游戏配置密钥、未联网跑真实模型）。
- 提示逐字比对（临时脚本，不改仓库）：解析 YAML `prompts` + vars 渲染 12 条，与用构建产物调用 `PromiseMoment.momentV1` 的输出逐字比较，全部一致；码点数 `#1=304, #2=320, #3=304, #4=318, #5=296, #6=310, #7=295, #8=312, #9=294, #10=307, #11=296, #12=330`（最大 330）；provider 与 `promise.reflect/promptfooconfig.yaml` 完全一致。
- echo 自测（临时 provider，不改仓库）：正例 `echo positive OK: 12/12`；反例（虚构数字、非白名单动作、31 字、编造物品、施压用语、坏格式）`echo negative OK: 6/6 rejected`。真实模型实跑由审查方执行。

## 设计取舍与已知偏差
1. 短庆祝与 `PromiseReflect.start`：选择“庆祝不占气泡”，`kept` 里先触发 `celebrate` 再立即 `PromiseReflect.start`（庆祝由本地动作与朝向完成，不调用 LLM）；不是把解读气泡推迟到 180 tick 后。
2. `MaidActionManager.ritual` 复用 `start(..., Source.VISIT, partner=p)`，但通过 ritual 标记把 eligible 收窄为要求 `MaidEnvironment.canGesture`（不含 `LifeVisits.receiving` 特判）；既有 `visit` 路径不变。
3. INVITE 的 `Invite` 事件在 `atSide` 时发出，同时因距离 ≤6 立即进入 HOLD；因此 `INVITE_TIMEOUT` 只在状态机构造观测中可达（Check 已覆盖），真实 Runner 中不会出现“先邀请再等主人靠近 1200 tick”的分离阶段。这是按“她走到主人身边邀请、主人在 6 格内即开始停留”实现时的自然结果；如需真正的远距离邀请需高级模型裁定后再改状态机事件时机。
4. `PromiseBridge.ritualStart` 的 `plan` 参数保留供后续扩展，当前所有调用传 null、Runner 忽略。
5. `PromiseBridge.tell` 自带 `[远程女仆] ` 前缀；沿用 `PromiseBridge.tell(owner, "[女仆名] …")` 写法，聊天栏显示 `[远程女仆] [女仆名] …`（与 `PromiseProposer`/`PromiseLoop` 既有风格一致）。
6. `PromiseCelebrate` 为新增的第 5 个小类（180 tick），把短庆祝从 Runner 拆出以控制单类规模；任务书“4 个新类”为最小集合，未新增公共存档字段或对外 API。
7. `PromiseRitualRunner` 约 488 行，超过“建议 ≤300 行”（非硬性），因会话/移动/LLM/事件处理集中在一个 Runner；后续若继续膨胀可在审查意见下拆分。
8. `PromiseContext` 未改（任务标注可选）；`MaidCompletions` 无需改（未新增/改名命令）。

## 未实测（交审查方）
按任务书明确禁止执行方启动或操作游戏，**本任务未实机实测**；仅完成构建、离线测试、评测配置校验与部署。请审查方在 DEV02 / MAIDTEST 验证：
- 看日出：主人开口（如“我们来看日出吧”）触发一次；她邀请触发一次；截图显示她在主人身边朝东、3 拍动作与台词、`promise ritual done` 后 `promise kept` 与解读；
- 中途走开暂停（`promise ritual pause`）与走太久放弃（`promise ritual abort ... reason=pause_timeout`）各一次；
- 看雨一次（含三拍与遮雨动作）；
- GO_PLACE 或 WAIT_RETURN 短庆祝一次（`promise celebrate` 日志与动作/环顾）；
- `llm-eval/promise.moment` 真实模型实跑与 `metrics.py` 统计。
未实测原因：任务书 §明确禁止 4 与验收标准 2/4（实机由审查方执行）；自动化也不应操作游戏。

## 世界状态
未启动游戏，未切换/新建世界；仅 `build.ps1 -Deploy` 替换 DEV02 `mods` 内 JAR（旧版备份 `maid_ai_tools-1.8.0.jar.20261218-044754.bak`）。DEV02/MAIDTEST 世界与存档未改动。

## 下一步
1. 审查方按 `docs/tasks/T-M1-12-promise-rituals.md` 验收标准与“实机验收”复核（含真实模型 `promise.moment` 实跑）。
2. 审查通过后由高级模型把 `docs/STATUS.md` 的 T-M1-12 移到“已完成”；T-M1-13 / T-M1-14 解锁。
3. 若审查要求把 INVITE 改为“远距离邀请 + 1200 tick 等待靠近”，或要求推迟解读气泡到短庆祝结束，再改 `PromiseRitual`/`PromiseLoop`/`PromiseRitualRunner` 并补 Check。

## 风险
- 未实机：`MaidEnvironment.canGesture` 在仪式 HOLD 期间（每 tick 3 格内）是否持续为真、`MaidActionManager.ritual` 的 VISIT 优先级与主人动作冲突、`LOOK_OWNER`/POINT 朝向的实际观感、路径/记忆释放是否影响 TLM 任务，均需审查方实测确认。
- `PromiseRitual` 的 HOLD 在主人 3–8 格之间仍累计停留时间（只对 >8 格暂停）；若试玩认为“主人走开但没超过 8 格”也应停止计时，需高级模型确认后调整。
- 临时评测脚本与 echo provider 仅在系统临时目录，未加入仓库；仓库仅新增正式 YAML 与 metrics/README 修改。
