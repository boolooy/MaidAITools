# T-M1-13 更多主动约定（每日 2 次、“此刻”提议、嘴馋提议）

| 项 | 内容 |
|---|---|
| 里程碑 | M1（试玩修订，GDD §3.7 第 3 条；试玩者：“游戏本身没有太多约定的需求，女仆应该创造更多需求，主动约定”） |
| 前置依赖 | T-M1-12a（`7bf2832`，已通过） |
| 执行者 | deepseek-v4.1-flash；设计、审查、实机与真实模型评测：高级模型 |
| 允许修改的文件 | `promise/PromiseCandidates.java`、`promise/PromiseProposer.java`、`promise/PromiseMemo.java`、`promise/PromiseLoop.java`（仅 `scanInvite` 的此刻跳过冷却）、`promise/PromiseText.java`、`PromiseBridge.java`、`MaidConfig.java`（只新增 1 项）、`MaidHelp.java`、`src/test/.../PromiseCandidateCheck.java`、`src/test/.../PromiseMemoCheck.java`、`llm-eval/promise.propose/promptfooconfig.yaml`、`llm-eval/promise.moment/promptfooconfig.yaml`（仅施压正则）、`llm-eval/metrics.py`、`docs/STATUS.md`、`docs/HANDOFF.md` |

## 目标（玩家能看到什么）
- 她每天最多会主动约你两次（默认），两次之间至少隔约 5 分钟（6000 tick）。
- **此刻提议**：刚开始下雨或下雪、黄昏快到了、天快亮了的时候，她会邀请你“现在就一起看”。你一答应，她立刻走到你身边开始兑现仪式（T-M1-12），不用等。
- **嘴馋提议**：她会说想吃某样她喜欢的食物，约你带一份给她（GIVE_ITEM）。

## 必读
`AGENTS.md`；`docs/GDD.md` §3.3 第 6 条、§3.7；本任务书；现有 `PromiseCandidates`、`PromiseProposer`、`PromiseMemo`（`markProposed`/`State`/存读格式）、`PromiseRitualRunner.start`、`PromiseLoop.scanInvite`、`PromiseBridge.wishItem`、`PersonalTaste`/`Interests`（`interests` 存档中 `食物:<物品ID>` 键的 `value`、`label`）。

## 设计

### 1. 每日名额（`PromiseMemo`，存档字段在 `promiseMemo` 内新增，兼容旧档）
- 新字段：`offerDay`（long，游戏日）、`offerCount`（int）、`offerLast`（long，最近一次**真正提交**请求的 gameTime）。
- 新方法：`boolean offerAllowed(book, day, now, perDay)`：同一天且 `offerCount >= perDay` 时返回 false；`now - offerLast < 6000` 时返回 false。
  `boolean markOffer(book, day, now)`：换日时清零后 +1，并记录 `offerLast`。
  `void refundOffer(book, day)`：同一天且 `offerCount>0` 时 -1（`offerLast` 不回退）。
- 旧字段 `proposedDay` 保留读写（向后兼容），但不再用来限额。读到旧档只有 `proposedDay==今天` 时，视为当天 `offerCount=1`。
- 只读档（`v>VERSION`）时一律返回 false 或不写入。**`VERSION` 不变**（新增字段是可选字段）。
- `MaidConfig` 新增 `promiseOffersPerDay`（int，默认 2，范围 0–4，0 表示关闭主动提议），放在现有 lifeAI 相关配置旁，写明注释。

### 2. `PromiseProposer` 流程调整
- 把 `markProposed(day)` 换成 `offerAllowed` → 构造候选 → `markOffer` → submit。
- 名额退还：gateway 回调里的 fallback（超时、错误），以及 `submit` 返回 false（未发送）时，都调用 `refundOffer`。模型选 NONE、FactGuard 失败不退还。
- 每日开口时刻仍用 `dailyOffset` 作为当天第一次的最早时刻。第二次不受 offset 限制，只受 6000 tick 间隔约束。
- 仪式进行中（`PromiseBridge.ritualActive`）、有 PROPOSED 待确认、ACTIVE 已达 6 条时不提议（原规则保留）。

### 3. 此刻候选（`PromiseCandidates`）
- `Input` 新增 `boolean rainStarted`、`boolean snowStarted`（天气变为 rain/snow 后 1200 tick 内为 true）。由 `PromiseProposer` 维护一个内存表 `UUID level → (lastWeather, changedAt)`，每次 `consider` 时更新。实现放在 Proposer 或一个新的小纯函数，**不入存档**。
- 时段窗口按 `dayTime % 24000` 计算：黄昏将至为 11500–12500；天将亮为 22000–23000。
- 产出 `Candidate` 新增字段 `boolean now`（record 加字段；同步修改所有构造处）：
  - 刚下雨：`DO_TOGETHER weather:rain`，label “现在一起看雨”，`now=true`。
  - 刚下雪：`DO_TOGETHER weather:snow`，label “现在一起看雪”，`now=true`。
  - 黄昏将至：`DO_TOGETHER time:dusk`，`now=true`。
  - 天将亮：`DO_TOGETHER time:dawn`，`now=true`。
- 此刻候选权重为普通候选 ×3，排在最前（`now` 优先，其次按权重）。同类别同条件已有 open 约定时照常排除，婉拒冷却照常生效。
- 候选描述（给模型看）：此刻候选用 `PromiseText.withDays(describe, 1)` 再加前缀“现在”，例如 `c1 现在一起看雨（1天内）`。
- 原“当前晴天才给 rain 候选”的规则保留，用于非此刻候选。

### 4. 此刻约定的成立与立即仪式
- 主人答应 `now=true` 的提议后：约定期限为 1 天。`PromiseBook.propose` 的 `conditionTrueNow` 参数传 **false**，避免触发“条件已成立需等 1200 tick”的防刷规则。防刷依据：关系增益仍按每类别每日一次（`markBonded`）；此刻候选只在条件刚出现的窗口生成。
- 怎样知道一条约定是“此刻”约定：`PromiseProposer` 在内存表里记录 `maidUUID:threadId → now`，主人确认时 `PromiseCommands.confirmPending` 无需改动。由 `PromiseLoop.scanInvite` 处理：对内存表中标记为此刻的约定，**跳过 2400 tick 邀请冷却**，并在确认后的下一次扫描（≤20 tick）立即 `ritualStart(trigger=INVITE)`。如需从 `PromiseLoop` 访问 Proposer 的内存表，经 `PromiseProposer.isNow(maid, threadId)` 静态查询，两者同在 promise 包内。
- 如果确认时条件已经消失（例如雨停了），就按普通 1 天约定处理，等下一次条件成立时再邀请。

### 5. 嘴馋候选
- `PromiseBridge.cravedFood(maid)`：返回 `Optional<String>`（物品 ID）。从她的 `interests` 中取 key 以 `食物:` 开头、`value >= 30`、且该物品为食物（`item.components().has(DataComponents.FOOD)`）的项，按 value 降序取第一个，并排除与心愿物品相同的 ID。没有符合的则返回 empty。
- `Input` 新增 `Optional<String> craved, String cravedName`。在心愿候选之后加 GIVE_ITEM 候选，label = 物品中文名；同一物品不与心愿重复；权重同心愿。
- 给模型看的候选描述沿用 `主人带一份X给我（3天内）`；提示正文不变。

### 6. 文本与帮助
- `PromiseProposer` 发出的邀请聊天行：此刻提议在末尾加“（现在答应，她就过来一起看）”。
- `MaidHelp` 约定说明补充：“她每天最多主动约你两次；下雨、日出日落前她可能邀请你现在就一起看；她也会约你带她喜欢的食物。”

### 7. 评测（只做 validate + echo 自测，真实模型由审查方跑）
- `promise.propose` 新增 4 条用例：此刻看雨 + 心愿；此刻日落 + 地点；嘴馋 + 此刻看雪；只有嘴馋候选。候选行格式按 §3/§5。断言不改。
- 修正 T-M1-12a 审查发现的施压正则误报：`llm-eval/promise.propose` 与 `llm-eval/metrics.py` 的施压正则中，“别走”改为“别走(?!神)”。`promise.moment` 的 YAML 断言也同步修改（此文件允许修改，属于断言修正）。

## 明确禁止
1. 修改既有提示正文、模板 id、`LlmSchema`；修改 `PromiseBook` 的存储格式（只允许在 `promiseMemo` 内新增 §1 所列字段）。
2. 改冻结区与大文件；不读密钥；不运行真实模型；不启动游戏。

## 边界情况
- 一天内两次提议都被婉拒：婉拒冷却按类别生效，第二次只会给其他类别。
- 配置为 0：完全不主动提议；为 1：等同于旧行为，但超时会退还名额。
- 此刻窗口与 `dailyOffset` 冲突（例如天将亮早于当天 offset）：此刻候选不受 offset 限制，只受 6000 tick 间隔和名额限制。即每天最早的那次提议，若有此刻候选，也可以提前开口。
- 多只女仆同时满足此刻条件：每位主人同一时刻最多 1 条待确认的女仆提议。实现方式：Proposer 本轮已为该主人提交过就跳过其余女仆，下一个 200 tick 周期再看。

## 验收标准（执行方）
1. `PromiseMemoCheck` 新增断言：名额计数、换日清零、6000 间隔、退还、旧档 `proposedDay` 兼容、只读档。`PromiseCandidateCheck` 新增断言：此刻四种窗口与边界值、`rainStarted` 1200 tick 窗口、此刻候选优先与 ×3、嘴馋候选（与心愿去重、阈值 30、非食物排除——这项用注入的纯函数输入测试）、`now` 字段。全部离线组通过，并列出组数与断言数。
2. `build.ps1` 成功；游戏未运行时部署并记录 SHA256。
3. `promptfoo validate config` 通过；新增用例的提示与 `PromisePrompts.proposeV1` 渲染结果逐字一致。
4. STATUS 移到“待审查”；覆盖写 HANDOFF；提交 `T-M1-13: more maid-initiated promises (two per day, right-now offers, cravings)`；锁 `finish`。

## 实机验收（审查方）
同一游戏日两次主动提议，间隔 ≥6000 tick；`/weather rain` 后 1 分钟内出现“现在一起看雨”提议，答应后 1 秒内 `ritual start trigger=INVITE`；嘴馋提议至少 1 次（必要时用调试方式把某食物的喜好值设到 ≥30）；`promise.propose` 16 条真实模型实跑。
