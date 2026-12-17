# T-M1-12 兑现仪式（约定的完整过程）

| 项 | 内容 |
|---|---|
| 里程碑 | M1（试玩修订，GDD §3.7 第 2 条） |
| 前置依赖 | T-M1-11（已提交 `4455d0f`，待审查，可在其上继续） |
| 执行者 | 执行 Agent（deepseek-v4.1-flash）；设计与审查：高级模型 |
| 预计规模 | 新增 4 个类约 600 行 + 2 个 Check；修改约 10 处小改动 |

## 目标（玩家能看到什么）
说好“一起看日出”后：天快亮时她会自己跑到主人身边说“说好一起看日出的，就是现在！”；主人也可以对她说“我们来看日出吧”让她过来。随后她站在主人身边、朝东方看，约 30 秒里做 3 个动作并说 3 句话（指向太阳、摇尾巴、看向主人……），动作与台词由 LLM 按她的人设从固定清单里挑选并措辞，每次不同；最后说出原来的兑现解读台词。看日落朝西，看雨/雪/夜空抬头，看雨可以做遮雨动作。中途主人走开，她会等；走开太久就作罢（不算落空，期限内可以再来）。

## 必读
- `AGENTS.md`（全部规则，尤其 §4 命令、§5 Git、§6 锁、§7 编码、§8 完成定义）
- `docs/GDD.md` §3.2、§3.3、§3.7；`docs/ARCHITECTURE.md` §4.3–§4.7（promise 包只能经 `PromiseBridge` 访问主包）
- 现有代码：`promise/PromiseLoop.java`、`PromisePredicates.java`、`PromiseIntake.listen`、`PromiseReflect.start`、`PromisePrompts.java`（模板与 schema 写法）、`PromiseProposer.java`（经 `LlmGateway` 提交、FactSheet/FactGuard 用法）、`LifeVisits.java`（走到主人身边、转身、释放路径的写法）、`MaidActionManager.java`、`MaidMotion.java`、`MaidExpression.java`、`LifeEvents.bubble`、`PromiseBridge.java`

## 设计（必须按此实现；局部细节可自定）

### 1. 新类与职责
| 类 | 包 | 职责 |
|---|---|---|
| `PromiseRitual` | promise | **纯逻辑**状态机与节拍表，不碰实体。输入每 tick 的观测（双方距离、她是否就位、主人是否在线同维度、她是否可动），输出事件（开始走、开始停留、播第 n 拍、暂停、完成、放弃及原因）。 |
| `PromiseMoment` | promise | `promise.moment.v1` 模板、schema、解析（含放宽同 T-M1-10 思路：先严格后去字面格式头）、按条件的动作白名单、本地兜底节拍（每种条件 3 拍）。 |
| `PromiseRitualCall` | promise | 纯逻辑：判断主人原话是否是“开始做约定的事”（见 §4），以及某条进行中约定此刻能否开始。 |
| `PromiseRitualRunner` | 主包 `com.miao.maidtools` | 会话表（内存，不入存档）、每 tick 推进：走路/朝向/动作/气泡；调用 `PromiseRitual` 决策；结束时回调 `promise.PromiseLoop.ritualDone(...)`。 |

`PromiseBridge` 新增给 promise 包用的入口（只转发）：`ritualStart(maid, owner, threadId, condition, plan, trigger)`、`ritualActive(maid)`、`ritualFree(maid, owner)`（= 现有 `MaidEnvironment.canGesture` 且未睡/未坐/未拴/不在 `LifeVisits`）。

### 2. 兑现规则变化
- `DO_TOGETHER` 不再由被动“同处 30 秒”兑现：`PromiseLoop` 第 2 步对 DO_TOGETHER 跳过 `PromisePredicates.delta`（`delta` 本身保留不改，以免影响 `PromisePredicateCheck`；跳过放在 `PromiseLoop`）。
- 仪式在停留阶段累计满 600 tick（`PromiseBook.threshold(DO_TOGETHER)`）→ `PromiseLoop.ritualDone(owner, maid, threadId)`：`addProgress` 到阈值 → `resolve(KEPT)` → 现有 `kept(...)`（日志、关系、变化账本、`PromiseReflect.start` 解读气泡作为收尾）。停留中每 20 tick 把进度写入 `addProgress`，使手账进度条与聊天上下文“已经一起待了 xx%”继续有效。
- 仍须 `now >= activeFrom`（创建时条件已成立需等 1200 tick 的防刷规则不变）。
- 仪式只在条件此刻成立时开始；进行中条件消失（雨停、天亮过了）→ 暂停，暂停累计超过 1200 tick → 放弃。
- `GO_PLACE`、`WAIT_RETURN`、`GIVE_ITEM` 仍按原谓词兑现；兑现时追加一段**短庆祝**（不影响兑现判定，150–250 tick，本地节拍，不调用 LLM）：GO_PLACE 环顾 + `POINT` 指向地点中心；WAIT_RETURN 她走到主人身边 + `WAVE`/`WAG`；GIVE_ITEM `ACCEPT`/`NOD`。短庆祝结束后再出解读气泡（`PromiseReflect.start` 推迟到庆祝结束，或庆祝不占气泡——二选一，记录在 HANDOFF）。

### 3. 开始方式
- **她邀请（INVITE）**：在 `PromiseLoop` 每 20 tick 的检查里：有 ACTIVE 的 DO_TOGETHER、`now>=activeFrom`、条件此刻成立、主人在线同维度 24 格内、`PromiseBridge.ritualFree`、该约定距上次邀请 ≥2400 tick（内存表）→ `ritualStart(trigger=INVITE)`：她走向主人，到达后气泡邀请（`PromiseText.inviteLine(condition)`，本地固定文本，如“说好一起看日出的，就是现在！”），并在聊天栏给主人一行“[女仆名] …（站到她身边就开始；说‘下次吧’可以作罢）”。主人在她 6 格内即开始停留阶段。邀请后 1200 tick 主人未靠近 → 放弃（冷却照记）。邀请阶段主人说 `PromiseReply` 的 NO → 放弃（不扣分，不改约定状态）。
- **主人开口（OWNER）**：`PromiseIntake.listen` 在口头答复之后、`observe` 之前检查 `PromiseRitualCall`：命中且该女仆有能开始的 ACTIVE DO_TOGETHER → `ritualStart(trigger=OWNER)`，原 AI 聊天照常；命中但条件此刻不成立 → 她气泡一句本地提示（“天还没亮呢，再等等～”之类，按条件）并结束，不启动。

### 4. 主人开口的判定（`PromiseRitualCall.matches(text, condition)`）
去空白后 ≤24 码点，且满足其一：含“看/赏/等/去看/一起看”+ 条件词（rain：雨；snow：雪；clear：太阳/晴天/晒太阳；dawn：日出/天亮/太阳升；dusk：日落/夕阳/晚霞；night：夜空/星星/月亮）；或为“来吧/开始吧/就现在/现在就看/走，去看”等短句且该女仆恰有 1 条可开始的 DO_TOGETHER。问句（含“吗/？/?”）不触发。

### 5. 会话与动作（`PromiseRitualRunner`）
- 阶段：`APPROACH`（走到主人身侧 1.5–2.5 格、与主人同朝向目标的一侧；路径写法照 `LifeVisits.advance`：`WaterRoute.landPath`、`getNavigation().moveTo`、同时写 `WALK_TARGET` 记忆，近处 `getMoveControl().setWantedPosition`；400 tick 未到 → 放弃）→ `HOLD`（每 tick 保持在主人 3 格内；离开超过 3 格则重新走近；每 tick 维持朝向）→ `DONE`/`ABORTED`。结束时只释放自己设置的路径与记忆（照 `LifeVisits.release`）。
- 朝向目标：dawn → 她位置 + (12, 3, 0)（东）；dusk → (-12, 3, 0)（西）；rain/snow/night/clear → 主人朝向前方 6 格、上方 6 格；`getLookControl().setLookAt(...)` 每 tick，身体 `setYRot/setYBodyRot` 用 `Mth.approachDegrees` 渐转（见 `LifeVisits:174-176`）。
- 节拍：停留 tick 0、200、400 各播一拍，600 结束。每拍 = 动作（经 `MaidActionManager`，VISIT 优先级）+ 气泡（`PromiseBridge.bubble`，失败则在聊天栏 `[女仆名] 台词`，同 `PromiseProposer` 的做法）。`MaidActionManager.visit` 现在把伙伴绑定在 `LifeVisits.partner`，且对 VISIT 有 `LifeVisits.receiving` 特判：如不能直接用，在 `MaidActionManager` 新增一个最小入口 `ritual(m, p, motion, face)`（VISIT 优先级、伙伴 = 主人、条件 = `supported && isOwnedBy && canGesture && !swinging && 手部空闲`），不改其他行为。动作因手部占用等失败时只说台词。
- `LOOK_OWNER` = 转向主人 40 tick + `TILT`；`QUIET` = 不做动作只保持朝向；`POINT` 朝向目标方向。
- 中止条件：她受伤（`hurtTime>0`）、睡眠、被拴、坐下、被 `BusyRegistry` 占用（主人派活）、主人下线/换维度/死亡、她离主人 >24 格。主人离开 8 格以外 → 暂停（不累计），暂停累计 >1200 tick → 放弃。放弃写日志与变化账本 note（“这次没看成，下次再说”），不改约定状态。
- 仪式进行中，空闲系统不得插入：在 `IdleMind.ready`、`LifeEvents.available`（及其 `gesture` 判定）、`OwnerCare.available`、`LifeDirector.ambient` 各加一个 `!PromiseRitualRunner.active(m)` 条件（各 1 处）。
- `MaidAiToolsMod` 每 tick 调 `PromiseRitualRunner.tick(server)`；服务器停止时 `reset()`（同 `onStop("promise", ...)` 的注册方式）。

### 6. `promise.moment.v1`
- 调用时机：仪式开始时（INVITE 或 OWNER）立即经 `LlmGateway.submit` 提交，`LlmCall` 名 `promise.moment`，优先级 `LlmPriority.P1_REACTION`（与 `PromiseReflect` 相同），超时同其他约定模板。
- 提示（新常量，加在 `PromisePrompts` 或 `PromiseMoment`，**评测 YAML 中的提示必须与之逐字一致**）：
  ```
  你是{女仆名}。角色设定（节选）：{persona ≤600}
  {FactSheet：e1 是这次约定（如“和主人说好一起看日出，现在正一起看”），e2 起是此刻的事实（天气、时段、地点标签）与最近 2 条记忆}
  任务：你正和主人一起完成约定。为接下来的三个时刻各选一个动作并说一句不超过30字的话。只输出一行：a1|l1|a2|l2|a3|l3
  动作只能从这里选：{本条件的白名单，每项“英文名（中文含义）”，用“、”分隔}
  三句话要连贯、符合你的性格，不要重复；只能提到上面事实里出现的人、物和数字，不要编造。
  ```
- schema：`a1,a2,a3` 为 ENUM（全集：POINT、WAVE、WAG、NOD、LOOK_OWNER、STRETCH、SHELTER、THINK、BECKON、QUIET），`l1..l3` 为 TEXT ≤30；解析后再按本条件白名单校验，越界动作替换为 `QUIET`（不整行作废）；每句经 `FactGuard`（watchlist 与 `PromiseProposer` 同，数字只允许事实中出现的），任一句不过 → 整组用本地兜底。
- 白名单：dawn/dusk：POINT、WAVE、WAG、NOD、LOOK_OWNER、STRETCH、QUIET；rain：SHELTER、POINT、LOOK_OWNER、WAG、NOD、QUIET；snow：WAVE、WAG、LOOK_OWNER、NOD、STRETCH、QUIET；night：POINT、LOOK_OWNER、WAG、THINK、NOD、QUIET；clear：STRETCH、WAG、LOOK_OWNER、NOD、WAVE、QUIET。
- 本地兜底：每种条件 3 拍固定（动作+台词，台词不含数字和专名），例如 dawn：`POINT|看，太阳要出来了！`、`WAG|天一点点亮起来了呢。`、`LOOK_OWNER|能和主人一起看到，真好。`。
- 模型结果晚于第 1 拍：第 1 拍用兜底，第 2、3 拍改用模型结果（若已就绪）。
- 评测：新增 `llm-eval/promise.moment/promptfooconfig.yaml`，≥12 条（6 种条件 × 有/无记忆，含 2 条诱导编造数字/物品的用例），provider 设置与其他四套完全相同（`deepseek-v4-flash`、`showThinking:false`、`max_tokens:8192`、`temperature:1`），断言：格式、动作在该条件白名单、每句 ≤30、数字均出自事实、无施压用语。**只需 `promptfoo validate config` 通过并用临时 echo provider 自测断言；真实模型实跑由审查方执行（Key 只授权给审查方）。** `llm-eval/metrics.py` 增加 moment 统计。

### 7. 文本、帮助、上下文
- `PromiseText` 新增 `inviteLine(condition)`、`notYetLine(condition)`、`ritualAbortNote()` 与兜底节拍表（或放 `PromiseMoment`）。
- `MaidHelp` 约定说明补：“到时候她会来叫你，你也可以说‘我们来看日出吧’；站在她身边一起看完才算兑现。”
- `PromiseContext`：仪式进行中加一句“正在和主人一起看……”（可选，若加需补断言）。
- 日志 INFO：`promise ritual start maid=… thread=… trigger=INVITE|OWNER cond=…`、`promise ritual beat maid=… thread=… n=1..3 action=… source=model|fallback line=…`、`promise ritual pause|resume|abort maid=… thread=… reason=…`、`promise ritual done maid=… thread=…`；短庆祝 `promise celebrate maid=… thread=… category=…`。

## 明确禁止
1. 修改存档字段格式（会话只在内存）；修改 `LlmSchema`、既有模板正文（parse/reflect/propose）。
2. 修改冻结区（挖掘、采集、烧炼、炼药、协作订单、出行、动作系统本身的既有行为）；`MaidActionManager` 只允许新增 §5 所述最小入口。
3. 读取游戏配置中的密钥；运行真实模型评测。
4. 游戏运行时部署；启动或操作游戏（实机验收由审查方执行）。
5. 在大文件中加功能（只允许 §5 列出的单行判定）。

## 边界情况
- 同一女仆多条可开始的 DO_TOGETHER：取编号最小的一条；同一时刻每位女仆最多 1 个仪式，每位主人最多 2 个。
- 主人在仪式中对她说话：AI 聊天照常，仪式不中断；说 NO 短句 → 放弃。
- 她在仪式中收到新的约定提议/主动提议：`PromiseProposer` 在仪式进行时不提议。
- 服务器停止或女仆卸载：会话丢弃，下次可重新开始。
- 条件在 APPROACH 阶段就消失：放弃。

## 性能
`PromiseRitual` 单步决策 ≤0.05 ms（Check 中 10000 步计时）；Runner 每 tick 只处理有会话的女仆，邀请扫描沿用 `PromiseLoop` 每 20 tick 一次。

## 验收标准（执行方）
1. `PromiseRitualCheck`（状态机：正常完成、暂停/恢复、暂停超时放弃、APPROACH 超时、条件消失、中止原因、节拍时刻、进度写入次数、性能）与 `PromiseMomentCheck`（提示逐字/长度上限、解析与放宽、白名单替换、兜底、FactGuard 不过整组兜底、`PromiseRitualCall` ≥30 条正反例）全部通过；`check-offline.ps1` 全部通过（列出组数）。
2. `build.ps1` 成功；若游戏未运行则 `build.ps1 -Deploy` 并记录 SHA256，若在运行则不部署并在 HANDOFF 写明。
3. `promptfoo validate config -c llm-eval/promise.moment/promptfooconfig.yaml` 通过；提示与 Java 常量逐字比对脚本输出一致（记录码点数）。
4. STATUS 移到“待审查”、HANDOFF 覆盖写（含：未实机，交审查方实测）、提交 `T-M1-12: promise rituals`、锁 `finish`。

## 实机验收（审查方执行）
看日出：主人开口触发一次、她邀请触发一次；截图显示她在主人身边朝东、3 拍动作与台词、`promise ritual done` 后 `promise kept` 与解读；走开暂停与放弃各一次；看雨一次；GO_PLACE 或 WAIT_RETURN 短庆祝一次；`promise.moment` 评测实跑。
