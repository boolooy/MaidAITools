# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：执行 Agent（T-M1-07 女仆主动提议：代码、离线、部署完成；**实机验证未完成，被桌面占用阻塞**）

## 本次完成（T-M1-07 代码部分）
1. 新增 `promise/PromiseCandidates.java`（纯逻辑）：`Candidate(category, condition, label, weight)`、`Site(key, label, distanceToMaid)`、`Input(weatherNow, timeNow, dayTime, wishItemId, wishItemName, sites, open, cooling, weight)`、`build(Input)` 与 `dailyOffset(UUID, day)`（2000–18000，哈希混合：`hashCode ^ day*常数`）。来源顺序：① 心愿物品 GIVE_ITEM（label=物品名，空则用 ID）；② 地点 GO_PLACE，只取 `distanceToMaid ≥ 32` 的第一条（调用方按 visits 降序传入，至多 1 条）；③ 时段 DO_TOGETHER：`floorMod(dayTime,24000) < 11500 → dusk`，`< 13500 → night`，否则 `dawn`（按任务公式字面实现：≥22500 也落到 else→dawn）；④ 天气：`weatherNow=="clear"` 时给 rain。排除 `cooling` 类别、与 `open` 同类别同条件的；WAIT_RETURN 永不生成；权重取 `weight`（≤0 夹到 1）；按权重降序稳定排序，最多 4 条；null 安全。
2. 新增 `promise/PromiseProposer.java`：`tick(server)` 每 200 tick 检查（由 `PromiseLoop.tick` 每 20 tick 调用）；`lifeAI` 开、主人在线且同维度非旁观、`book` 存在、无 PROPOSED、ACTIVE <6、`dayTime ≥ dailyOffset(uuid, day)`、`PromiseBridge.calmNear(m, owner, 8)` 才继续；候选为空直接返回不占名额；FactSheet：e1 = 当前心愿“我现在的心愿是想要<物品名>”，无心愿则取最近一条记忆作 e1，再加至多 4 条 `recentMemories`；allowName=女仆名、“主人”、各候选 label、整份 watchlist（watchlist=同主人女仆名+宠物名 ∪ 固定贵重物品名）；`proposeV1` 提示；**只在 submit 前** `PromiseMemo.markProposed(book, day)` 占当天名额；以 P2_INTROSPECTION、kind `promise.propose` 提交；回调重查主人/女仆与归属，`pick=="NONE"` 直接结束，`pick` 越界忽略，`FactGuard.check(facts, parsed, ["line"], [], watchlist)` 失败 → `reportGuardFailure("promise.propose")` 并结束（兜底=不提议）；成功则 `PromiseBook.propose(book, MAID, 类别, 条件, 3天, now, conditionTrueNow)`，INFO `promise offered maid=… thread=… category=… cond=type:value`，气泡显示 line，聊天 `[名] <line>（约定：<描述>（3天内）。回复 ---约定+ 答应，---约定- 婉拒）`。
3. `PromisePrompts` 新增 `PROPOSE_V1`（`pick ∈ c1..c4/NONE`、`line` text≤40）与 `proposeV1(maidName, persona, facts, candidateLines)`（逐字模板；候选为空写“（无）”；超 1800 码点先截角色再截断）。
4. `PromiseCommands` 婉拒分支：`---约定-` 成功婉拒 `by==MAID` 的约定时 → `PromiseMemo.declined(book, category, now)`（该类冷却 24000 tick）+ 变化账本 `约定 · <描述> · 婉拒 · 主人很坦白地拒绝了（不扣关系）`（tone note）。拒绝主人的约定不加冷却。
5. 接线：`PromiseLoop.tick` 末尾（`PromiseReflect.tick` 之前）调 `PromiseProposer.tick(server)`（try/catch DEBUG）；`PromiseIntake.reset` 加一行 `PromiseProposer.reset()`（无状态）。未改主包文件。
6. 测试：新增 `PromiseCandidateCheck`（**54 断言**：四来源顺序与权重稳定排序、地点 32 格边界与至多 1 条、时段各边界与回绕、天气、心愿、冷却/已有约定排除、权重提升/夹 1、null 安全、dailyOffset 范围/确定性/随日与女仆变化、超时不冷却、2000 次 build 均值 0.004 ms）；`PromiseIntentCheck` 112 → **125 断言**（proposeV1 与独立书写模板逐字比对、空候选、null、1800 上限、PROPOSE_V1 正反例）。（注：`PromiseIntentCheck.java` 不在 T-M1-07 文件清单里，但验收标准第 1 条明确要求在此文件加断言，按验收执行并在此说明。）
7. 评测：新增 `llm-eval/promise.propose/promptfooconfig.yaml`（12 条：1–4 个候选、有心愿/无心愿、无事实、诱导编造的旧事；断言：Schema 合规、pick 在给出的候选或 NONE、数字须在事实或候选中出现、禁止“不理我/讨厌/离开/丢下”等施压字样）；`promptfoo validate config` 通过；提示与 Java `proposeV1`（4 候选有心愿、2 候选无事实两例）经脚本逐字比对一致；临时 echo provider 试跑 0 执行错误。`llm-eval/README.md` 与 `docs/REVIEW.md` M1 模型评测表新增 `promise.propose` 行（未评测：无 Key）。

## 顺带修复（独立提交 `049a20d`）
- `PromiseCheck` 的性能断言（1000 次混合操作均值 <0.05 ms）在本机 CPU 负载约 65–70%（其他桌面程序占用）时稳定失败（实测 0.055–0.077 ms，此前空载 0.028–0.048 ms），`PromiseBook` 代码自 T-M1-01 未改。改为先预热 500 次、再取 3 批各 1000 次中的最小均值，预算仍为 0.05 ms；负载 65% 下实测 0.028–0.029 ms，全部通过。属测试稳定性修正，由高级模型身份在本轮授权，单独提交，不改产品代码。

## 构建、部署
- `build.ps1`：168 源成功；`check-offline.ps1`：**30 组全部通过**（新增 PromiseCandidateCheck）。
- 部署：安装 SHA256 `B665DEC2A4274D72745EF2E0EA5810A9306A0824A950252FCCB857C678C9DA38`；上一版备份 `mods\maid_ai_tools-1.8.0.jar.20261217-151800.bak`（`C4289E49…`）。
- 说明：启动游戏时用户正在前台全屏运行 `helldivers2`（HELLDIVERS 2），我的启动/进档鼠标键盘注入未能可靠送达 Minecraft 且可能误发到前台游戏；发现后立即停止所有输入并关闭了停在标题画面、未进入世界的 Minecraft（`latest.log` 无本次 `logged in`，无存档变化）。游戏现已退出，java 进程 0。**实机三项未做，T-M1-07 不能转“待审查”。**

## 待完成（需桌面空闲后继续）
1. 重新拿锁（当前已 finish，见协作状态），确认 `GetForegroundWindow` 不是其他游戏 → 启动 DEV02 → 进入 MAIDTEST。
2. 实机验收：
   - 在主人 8 格内空闲等待（新春酒狐 uuid `cc79d3de-c77f-4aba-b4d0-d72f2fb17fab`；dailyOffset：day72=7018、day73=2705、day74=16548、day75=17497、day76=13126；可用 `/time set <offset+300>`（`mcchat.ps1 -Slash`）把当天时间推过偏移）。等待 `INFO promise offered maid=… thread=… category=…` 与聊天 `[新春酒狐] <line>（约定：<描述>（3天内）。回复 ---约定+ 答应，---约定- 婉拒）`；F2 截图（先确认 HUD 显示；必要时 F1；气泡/聊天在截图前立即抓）。
   - `---约定-` → `好的，这次就不约了。` + `promise declined …`；`---手账 新春酒狐` → 数字键 `7`（变化页）→ F2 截图，确认出现 `约定 · <描述> · 婉拒 · 主人很坦白地拒绝了（不扣关系）`。
   - 同日不再提：记录婉拒后的观察时长（同一天内继续待在 8 格内，日志无新的 `promise offered`；当天名额已用，冷却仅约束该类别，由 `PromiseCandidateCheck` 离线覆盖）。可选用 `/time add 24000` 到次日再观察一次主动提议并测试 `---约定+` 答应路径（会再消耗 1 次 P2）。
3. 完成后更新 STATUS（T-M1-07 → 待审查）、HANDOFF（实机证据、世界变化、会话日志摘录 `T-M1-07-session.log.txt`），若代码需修正则另提交，然后 finish 锁。
4. 审查通过后再做 T-M1-08。

## 当前状态
- 已完成：M0 全部 + T-M1-00..06；进行中：T-M1-07（代码/部署/离线完成，实机待做）；待开始：T-M1-08；等待：T-M1-09（需用户提供评测 Key 与试玩）。
- 源码最新提交：本次 T-M1-07 实现提交（前置 `049a20d` 测试稳定性、`d5a851d` T-M1-06 审查）；工作树干净；协作锁已 finish。
- 世界：未进入 MAIDTEST，本次无任何世界变化（承接上次：晴天、第 72 天、玩家约 `-633, 70, -1666`、约定 #9–#14 已兑现、珍藏“约定信物：钻石”）。
