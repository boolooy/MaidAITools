# STATUS — 当前开发状态（唯一状态来源）

> 只记录状态；规则见 AGENTS.md，计划见 ROADMAP.md。执行 Agent 只能把任务移到“待审查”，由高级模型移到“已完成”。

- 更新：2026-12-18（T-M1-13 更多主动约定完成，待审查；T-M1-14 接着执行）
- 当前里程碑：**M1 约定原型**
- 已部署版本：r60.1 + T-M0-05 + T-M1-04..08/10/11/12/12a/13，SHA256 `42467B5F4FFF2748BE5FCBC1128D719A1EAD80D531A7E192F62DF23BE50285E2`
- Git 基线：`9149b0d`（r60 源码）；M0 结束于 `d8c0840`

## 待开始（可领取）

| 任务 | 依赖 | 备注 |
|---|---|---|
| T-M1-14 兑现奖励 | T-M1-12a | 执行者 deepseek-v4.1-flash；T-M1-13 已提交，可开始（两者都改 PromiseMemo） |

## 等待依赖

| 任务 | 等待 |
|---|---|
| T-M1-15 复测与第二轮试玩 | T-M1-11..14 |

## 进行中

（无）

## 待审查

| 任务 | 执行者提交说明 |
|---|---|
| T-M1-13 更多主动约定 | `PromiseMemo` 在 `promiseMemo` 内新增可选字段 `offerDay/offerCount/offerLast`（`VERSION` 不变；旧档 `proposedDay==今天` 视为当天 1 次；只读档不写/返回 false）；`MaidConfig` 新增 `promiseOffersPerDay`（默认 2，范围 0–4，注释注明 0 关闭）；`PromiseProposer` 改为 `offerAllowed → 构造候选 → markOffer → submit`，gateway 回调 fallback 与 `submit=false` 调用 `refundOffer`，NONE/FactGuard 失败不退；第二次不受 `dailyOffset` 只受 6000 tick 间隔；每主人同一轮已提交则跳过其余女仆；`PromiseCandidates` 新增 `now` 字段与此刻候选（刚下雨/刚下雪 1200 tick 窗口、黄昏 11500–12500、天将亮 22000–23000，权重×3、now 优先排序，描述“现在…（1天内）”），原晴天 rain 候选保留；新增嘴馋候选（`PromiseBridge.cravedFood` 从 `interests` 取 `食物:` value≥30 且 `DataComponents.FOOD`、排除心愿，label 中文名，描述“主人带一份X给我（3天内）”）；此刻约定 1 天期限、`conditionTrueNow=false`，`PromiseProposer` 内存表记录 `maidUUID:threadId`，`PromiseLoop.scanInvite` 对此刻约定跳过 2400 tick 冷却并在确认后下次扫描立即 `ritualStart(INVITE)`，确认时条件已消失则清除标记按普通 1 天约定处理；邀请行追加“（现在答应，她就过来一起看）”；`MaidHelp` 补充说明。`PromiseMemoCheck` 88 断言（新增名额计数/换日清零/6000 间隔/退还/旧档/只读）、`PromiseCandidateCheck` 110 断言（新增天气窗口/此刻四窗口与边界/优先与×3/嘴馋纯函数去重与阈值/now 字段），离线 34 组通过。评测 `promise.propose` 新增 4 条至 16 条（此刻看雨+心愿、此刻日落+地点、嘴馋+此刻看雪、只有嘴馋），断言不改；`promise.propose`、`promise.moment` YAML 与 `metrics.py` 施压正则 `别走`→`别走(?!神)`；两种配置 validate 通过、4 条新增提示逐字一致、echo 正例 17/17（16 用例+别走神放行）反例 8/8。部署 `42467B5F…`；未实机（任务由审查方实机验收）。 |

## 已完成

| 任务 | 审查记录 |
|---|---|
| T-M1-12a 仪式体验修补 | `REVIEW.md`：通过（`7bf2832`；三拍均以气泡显示、聊天能说出“正在一起看日出”、仪式期间无其他约定气泡） |
| T-M1-11 约定进入对话 | `REVIEW.md`：通过（`4455d0f`；口头答复与聊天上下文三次实机验证；GUI 与语音入口留待 T-M1-15） |
| T-M1-09 评测实跑、实机全流程与试玩包 | `REVIEW.md` M1 审查：通过（`55b9162`；四套评测实跑入表；S1–S10 实机通过、编造 0；试玩说明与问卷待填写；R-008 转试玩观察；R-010 已由 T-M1-10 实现待审查） |
| T-M1-10 放宽约定输出解析 | `REVIEW.md`：通过（`5af77d8`；评测 parse 30/30、propose 12/12） |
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

T-M1-13 待审查；T-M1-14 → T-M1-15（第二轮试玩）。
T-M1-04 起每个任务都需要占用游戏实机测试（DEV02/MAIDTEST），部署前确认游戏已退出。
