# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-18
- 会话：执行 Agent（T-M1-13 更多主动约定）
- 基线与前置：`a771c12`（review: T-M1-12a 仪式体验修补 — 通过；T-M1-13、T-M1-14 交执行者）。上一任务 T-M1-12a 已审通过，本轮按 `docs/tasks/T-M1-13-more-maid-proposals.md` 完成 T-M1-13。

## 本次完成（T-M1-13）

只修改任务书“允许修改的文件”：`PromiseCandidates.java`、`PromiseProposer.java`、`PromiseMemo.java`、`PromiseLoop.java`（仅 `scanInvite`）、`PromiseText.java`、`PromiseBridge.java`、`MaidConfig.java`（仅新增 1 项）、`MaidHelp.java`、`PromiseCandidateCheck.java`、`PromiseMemoCheck.java`、`llm-eval/promise.propose/promptfooconfig.yaml`、`llm-eval/promise.moment/promptfooconfig.yaml`（仅施压正则）、`llm-eval/metrics.py`、`docs/STATUS.md`、`docs/HANDOFF.md`。未改 `PromiseBook`/存档外字段、`LlmSchema`、既有提示正文与模板 id、冻结区、`VERSION`。

1. **每日名额与退还（`PromiseMemo`）**：`promiseMemo` 内新增可选字段 `offerDay`(long)、`offerCount`(int)、`offerLast`(long，仅实际提交时写)；`offerAllowed(book, day, now, perDay)` 检查同日 `offerCount >= perDay`（`perDay<=0` 直接 false）及 `now - offerLast < 6000`（含时钟回退保护）；`markOffer(book, day, now)` 换日清零后 +1 并写 `offerLast`/`hasOfferLast`；`refundOffer(book, day)` 同日且 `>0` 时 -1、`offerLast` 不回退；新增只读查询 `offerCount(book, day)`。旧字段 `proposedDay` 保留原 `markProposed` 行为，不再限额；旧档只有 `proposedDay` 无新字段时读取视为 `offerDay=proposedDay, offerCount=1`。`v>VERSION` 时 `offerAllowed/markOffer` 返回 false、`refundOffer` 不写、`offerCount` 返回 0，tag 不变。
2. **配置与流程（`MaidConfig`、`PromiseProposer`）**：新增 `promiseOffersPerDay`（int，默认 2，范围 0–4，注释“0 表示关闭主动提议”）。`consider` 仍每 200 tick 检查：owner 在线同维度、无仪式、无 PROPOSED、ACTIVE < 6、`ownerHasPending`（同一主人其它加载中女仆无 PROPOSED）、`calmNear`、`offerAllowed`；`dailyOffset` 只限制当天第一次（`offerCount==0` 且无此刻候选），第二次和此刻候选不受 offset；构造候选后 `markOffer` 再 submit；gateway fallback（超时/错误）与 `submit=false` 各通过一次性 `Runnable` 退还该名额，NONE/FactGuard 失败不退；本 200 tick 周期已为该主人提交过则 `submittedOwners` 跳过其余女仆。`reset()` 清空内存天气表与此刻标记表。
3. **此刻候选（`PromiseCandidates`、`PromiseText`、`PromiseProposer`）**：`Input` 新增 `rainStarted`、`snowStarted`、`craved`、`cravedName`（保留原 9 参构造重载默认关闭）；`PromiseCandidates` 提供纯函数 `trackWeather/weatherStarted`（1200 tick 含端点，天气切换重置 `changedAt`，`Proposer` 以 `UUID -> WeatherTrack` 内存表维护，不入存档）。时段 `dayTime % 24000`：黄昏 11500–12500、天将亮 22000–23000。`Candidate` 为 5 字段 record `(category, condition, label, weight, now)`，保留 4 参构造（now=false）；此刻候选：rain → label“现在一起看雨”、snow → label“现在一起看雪”、dusk/dawn → 空 label；同类同条件普通候选被此刻候选替换为 now=true；权重 `max(1, base) * 3`；排序 now 优先、其次权重降序（稳定），最多 4 条；open 同类别同条件与婉拒冷却照常排除；原“晴天时给 rain 非此刻候选”保留。`PromiseText.candidateDescription(c, cond, label, now)`：普通为 `describe +（3天内）`，此刻用 label/describe 加“现在”前缀（已以“现在”开头不重复）并 `（1天内）`，例 `现在一起看雨（1天内）`、`现在一起看日落（1天内）`。
4. **嘴馋候选**：`PromiseBridge.cravedFood(maid)` 遍历 `LifeJournal` 的 `interests`，key `食物:<itemId>` 且 `value>=30`、排除与 `wishItem` 相同的 ID，再用 `PromiseCandidates.pickCraving(foods, wish, isFood)` 按 value 降序取最高（同值按 id 字典序），`isFood` 检查注册表物品存在且 `items.components().has(DataComponents.FOOD)`；无符合返回 empty。候选在心愿之后加入 GIVE_ITEM，`label=物品中文名`（空则回退 id），同类同条件去重（与心愿同物品不重复），权重用心愿类别的 `weights`；描述沿用 `主人带一份X给我（3天内）`。提示正文未改。
5. **此刻约定确认与立即仪式（`PromiseProposer.onParsed`、`PromiseLoop.scanInvite`）**：`now=true` 的提议以 `days=1`、`conditionTrueNow=false` 写入（`activeFrom=now`，避免 1200 tick 防刷等待）；成功创建后用内存表 `NOW_OFFERS` 记录 `maidUUID:threadId`，`PromiseProposer.isNow(maid, threadId)` 查询、`clearNow` 清理。邀请聊天行：普通为原句；此刻在末尾追加“（现在答应，她就过来一起看）”。`PromiseLoop.scanInvite` 对标记为此刻的 ACTIVE 约定跳过 2400 tick 邀请冷却，在确认后的下一次 20 tick 扫描即调用 `ritualStart(... "INVITE")`，成功后清除标记；若确认后首次扫描时条件已不成立（如雨停），清除标记，之后按普通 1 天约定等条件再成立时邀请。
6. **帮助与评测**：`MaidHelp` 约定说明补充“她每天最多主动约你两次；下雨、日出日落前她可能邀请你现在就一起看；她也会约你带她喜欢的食物。”`llm-eval/promise.propose` 新增 4 条用例（此刻看雨+心愿、此刻日落+地点、嘴馋+此刻看雪、只有嘴馋），断言不改，描述与头注释改为 16 条；`promise.propose` 与 `promise.moment` YAML 及 `metrics.py` 施压正则 `别走`→`别走(?!神)`。

## 测试与证据

- `build.ps1`：`javac: 176 sources`，成功；`build\maid_ai_tools-1.8.0.jar`。
- `check-offline.ps1` 全量：**34 组全部通过**（退出码 0）。
  - `PromiseMemoCheck`: **88 assertions passed**（新增名额计数、换日清零、6000 间隔含边界、退还与间隔不回退、旧档 `proposedDay`、只读 v>1、NBT 往返）。
  - `PromiseCandidateCheck`: **110 assertions passed**（新增 `trackWeather/weatherStarted` 1200 窗口、此刻四窗口与全部边界/包裹 dayTime、now 优先与 ×3、普通/此刻描述文本、嘴馋 `pickCraving` 阈值 30/非食物/心愿排除/同值排序与候选去重/冷却/open、`now` 字段；2000 次 build 平均 0.0024 ms <= 0.05 ms）。
  - 其余 32 组未改且通过（含 `PromiseBook` 190、`PromiseHandbook` 56、`PromiseMomentCheck` 205、`PromiseRitualCheck` 1746、`PromiseReplyCheck` 120 等）。
- 部署：先 `Get-Process java,javaw` 确认无游戏进程，再 `build.ps1 -Deploy` → `Deployed 42467B5F4FFF2748BE5FCBC1128D719A1EAD80D531A7E192F62DF23BE50285E2 to mods/. Start the game to load it.`；旧版备份 `maid_ai_tools-1.8.0.jar.20261218-052111.bak`。
- 评测配置：`promptfoo validate config` 对 `promise.propose` 与 `promise.moment` 均 `Configuration is valid.`（退出码 0；未读密钥、未跑真实模型）。
- 提示逐字比对（临时脚本 `verify_propose13.py`，不改仓库）：4 条新增用例经 `PromisePrompts.proposeV1` + `FactSheet.render()` 渲染结果与 YAML 模板渲染逐字一致（4/4 equal=True）。
- echo 自测（临时 provider，不改仓库）：`promise.propose` 正例 `17/17`（16 条用例 + “别走神”放行验证正则修复），反例 `8/8 rejected`（越界数字、施压“别走”、越界 pick、超 40 码点、缺 `|`、`§`、URL、其它用例数字）；`promise.moment` 原 12a 自测回归正例 `12/12`、反例 `8/8 rejected`。

## 设计取舍与已知偏差

1. **`markOffer` 不写 `proposedDay`**：保留 `markProposed` 独立维护旧字段，避免影响既有 `markProposed` 语义与旧测试；旧档读取仍按 `proposedDay` 折算一次名额。
2. **此刻候选的时间窗与普通候选并存**：`dawn` 时刻 22000–23000 的普通候选与此刻候选同类同条件，按 `add` 规则替换为 now=true 的一条而不是重复两条；dusk 窗口内普通“next time”是 night，故同时保留一条非此刻的 night 候选。符合“同类别同条件已有 open 约定排除”和“now 优先”的要求。
3. **条件已消失的此刻约定**：在 `scanInvite` 首次观察到该 ACTIVE 约定且条件不成立时 `clearNow`，回落为普通 1 天约定（不跳过冷却，后续等待条件自然成立）；若条件仍成立但 `ritualStart` 失败则保留标记，下次扫描继续尝试。
4. **`NOW_OFFERS` 无主动过期清理**：`threadId` 单调递增不复用，条目仅在仪式启动或条件消失时移除；会话内极小内存占用，重启后清空（与内存表定位一致）。
5. **天气追踪键用女仆 UUID**：每只女仆只关心自己所在维度/位置天气，跨维度天气变化会触发 `changedAt` 重置；任务书“UUID level”按此实现，未额外按维度分层。
6. **`ownerHasPending` 额外跨女仆检查**：任务边界要求“每位主人同一时刻最多 1 条待确认的女仆提议”，除本轮 `submittedOwners` 外还检查同一主人其它已加载女仆是否已有 PROPOSED，避免异步/跨轮竞态；`calmNear` 等原守卫全部保留。

## 未实测（交审查方）

按任务书明确禁止启动或操作游戏，**本任务未实机实测**，真实模型评测由审查方执行。请审查方在 DEV02 / MAIDTEST 复验：
- 同一游戏日两次主动提议且间隔 ≥6000 tick（默认 2 次；配置 0 关闭、1 等同旧行为但超时退还）。
- `/weather rain` 后 1 分钟内出现“现在一起看雨”提议并带“（现在答应，她就过来一起看）”，答应后 1 秒内日志出现 `ritual start trigger=INVITE`；下雪/黄昏/天将亮同类验证。
- 嘴馋提议至少 1 次（必要时调试把某食物喜好值设到 ≥30）；同物品心愿不重复；多女仆同主人只出现 1 条待确认提议。
- 确认时雨已停：该约定按普通 1 天约定处理，不跳过邀请冷却。
- `llm-eval/promise.propose` 16 条真实模型实跑（由审查方执行）与 `metrics.py` 统计。

## 世界状态

未启动游戏，未切换/新建世界；仅 `build.ps1 -Deploy` 替换 DEV02 `mods` 内 JAR（旧版备份 `maid_ai_tools-1.8.0.jar.20261218-052111.bak`）。DEV02/MAIDTEST 世界与存档未改动。临时脚本与 echo provider 仅在系统临时目录，未加入仓库。

## 下一步

1. 审查方按 `docs/tasks/T-M1-13-more-maid-proposals.md` 验收标准与上述场景复验；通过后把 STATUS 的 T-M1-13 移到“已完成”。
2. 按顺序继续 T-M1-14（本次会话随后执行，将覆盖 HANDOFF 并保留本任务提交与部署摘要）；之后 T-M1-15 第二轮试玩。
3. 本任务 Git 提交信息：`T-M1-13: more maid-initiated promises (two per day, right-now offers, cravings)`。

## 风险

- 6000 tick 间隔按 `offerLast` 全局生效（含跨日）：若前一天深夜最后一次提议紧邻换日，次日第一刻仍要等满 5 分钟；符合 `now - offerLast < 6000` 规则但与旧版“换日即重置”的体感不同。
- `PromiseCandidates.build` 现可能生成 6+ 条候选后按 now/权重截断至 4 条；被截断的类别（低权重普通候选）当天可能看不到，权重提升（PROPOSE_AGAIN 翻倍）可改变入选顺序，属设计内排序结果。
- 此刻标记为内存态：若确认后服务器在下次 20 tick 扫描前重启，标记丢失，该约定会按普通 1 天约定处理（仍可等条件成立邀请，不会损坏存档）。
- 嘴馋候选依赖 `interests` 中已有 `value>=30` 的食物记录；新档初始喜好在该阈值以下的食物不会被提议，需实机用调试提高喜好值验证。
