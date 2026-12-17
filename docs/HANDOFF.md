# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-18
- 会话：执行 Agent（T-M1-12a 仪式体验修补）
- 基线与前置：`229ce0c`（review: T-M1-12 conditionally accepted; plan T-M1-12a ritual polish）；上一任务 T-M1-12 已审并有条件通过（`b762fd8`），本轮按 `docs/tasks/T-M1-12a-ritual-polish.md` 修补 1–6。

## 本次完成（T-M1-12a）

只修改了任务书“允许修改的文件”：`PromiseRitualRunner.java`、`PromiseBridge.java`、`promise/PromiseRitual.java`、`promise/PromiseContext.java`、`promise/PromiseReflect.java`、`promise/PromiseLoop.java`、`promise/PromiseProposer.java`、对应 Check（`PromiseRitualCheck`、`PromiseReplyCheck`）、`llm-eval/promise.moment/promptfooconfig.yaml`、`docs/STATUS.md`、`docs/HANDOFF.md`。未改存档格式、`LlmSchema`、既有模板正文、冻结区、`LifeEvents.bubble`、`build.ps1`。

1. **节拍/邀请气泡（`PromiseBridge.ritualBubble`）**：`ritualBubble(maid, text)` 在非静默、存活/未移除/未睡时，先清空她当前气泡集合（`getChatBubbleManager().getChatBubbleDataCollection()` 的 key 逐个 `removeChatBubble`），再添加 `TextChatBubbleData.create(82, Component.literal(text.strip()), IChatBubbleData.TYPE_2, 0)`（82 tick 与 `LifeEvents.bubble` 一致）；静默模式 `LifeJournal.silent` 返回 false；异常/添加失败返回 false。`PromiseRitualRunner` 的节拍与邀请改用 `ritualBubble`，仅返回 false（静默或失败）时 `PromiseBridge.tell` 到聊天栏；不再因气泡被占改发聊天。未改 `LifeEvents.bubble` 本身（其他系统仍“气泡被占即不说”）。
2. **邀请与第 1 拍错开**：`PromiseRitual` 移除进入 HOLD 时立刻发 `Beat(1)`；新增常量 `INVITE_FIRST_BEAT=60`、`OWNER_FIRST_BEAT=20`、`BEAT_GAP=200` 与 `firstBeatTick()`；第 1/2/3 拍在 hold+60/260/460（INVITE）或 hold+20/220/420（OWNER），完成仍为 hold 累计 600 tick（30 次进度写入不变）。等待期间 Runner 仍处于 HOLD 并维持朝向（`advanceBody` 逻辑未改）。`PromiseRitualCheck` 节拍/暂停恢复断言同步更新并覆盖 INVITE 60/260/460 与 OWNER 20/220/420。
3. **聊天上下文写入仪式**：`PromiseBridge` 新增 `RitualProgress(described, percent)` 记录与 `ritualProgress(maid)`（只读；`PromiseRitualRunner.progress` 用 `machine.holdTicks()*100/HOLD_TICKS`，钳在 0–100）；`PromiseContext.summary` 新增 5 参重载（原 4 参委托 null 保持兼容），`chat()` 经 `ritualActive` + `ritualProgress` 取值。仪式进行时在最前输出 `此刻：我正和主人一起{描述动作}（已经{N}%），{条件说明}。`（描述去掉“一起”/“下雨时一起”等前缀；条件说明：rain“正下着雨”、snow“正下着雪”、dawn“天正在亮起来”、dusk“天正慢慢暗下来”、night“夜空正好”、clear“阳光正好”），之后如有约定再跟原 HEADER 与条目；仪式中即使 `likelyPromise` 也不输出 `HINT`；总长仍 ≤260 码点（超限时保留仪式行/截断条目）。`PromiseReplyCheck` 新增 17 条断言（各条件文本、百分比钳制、最前位置、上限、无 HINT）。
4. **仪式期间不插入其他约定气泡**：`PromiseReflect.recall` 在 `ritualActive` 时直接 return（不标记 usedRecall，下次照常）；`PromiseReflect.showOrQueue` 在仪式中不直接弹而进入 PENDING，`tick` 的 PENDING 重试在 `ritualActive` 时跳过（下次照常）；`PromiseLoop` 落空提及条件加 `!PromiseBridge.ritualActive(maid)`（不标记 mentioned，下次照常）；`PromiseProposer.consider` 原有守卫保留，并在 `onParsed` 回调再次检查 `ritualActive`（模型晚到时不写入约定也不弹气泡）。`PromiseBridge.ritualActive` 判定仍由 Runner 内存会话表驱动。
5. **节拍事实只取相关记忆**：`PromiseRitualRunner.submitMoment` 取 `PromiseBridge.recentMemories(maid, 12)` 后经 `PromiseRitual.relevantMemories(recent, conditionValue, session.described, 2)` 过滤：包含条件关键词（rain→雨，snow→雪，dawn→日出/清晨，dusk→日落/黄昏，night→夜空/星，clear→太阳/晴）或含“约定”且包含同一描述，最多 2 条；无相关则不加记忆。`PromiseRitualCheck` 新增 11 条记忆过滤断言（各条件、上限 2、约定+描述、空/null）。
6. **评测数据**：`llm-eval/promise.moment/promptfooconfig.yaml` 两条诱导编造用例改为事实不含被诱导物品：看日出·有记忆把 e4 改为“主人最近在挖矿”且 `numbers: ""`；看雪·有记忆把 e4 改为“主人最近在摘苹果”且 `numbers: ""`（含“苹果”但不含“金苹果”，`namesOk` 可抓“金苹果/附魔金苹果”）。提示正文与 provider 未改。

## 测试与证据

- `build.ps1`：`javac: 176 sources`，成功；`build\maid_ai_tools-1.8.0.jar` 1053.4 KB。
- `check-offline.ps1` 全量：**34 组全部通过**（退出码 0）。
  - `PromiseRitualCheck OK: 1746 assertions`（原 1725，+21：节拍 20/220/420 与 60/260/460、首拍常量/`firstBeatTick`、记忆过滤断言）。
  - `PromiseReplyCheck`: 120 assertions（原 103，+17：仪式聊天上下文文本/百分比/上限/位置/无 HINT）。
  - `PromiseMomentCheck OK: 205 assertions`（未改 `PromiseMoment`）。
- 部署：先确认 DEV02 `logs\latest.log` 可独占打开（`NOT_RUNNING`），再 `build.ps1 -Deploy` → `Deployed 4BDF591A7466D64A3CFDC8BE702F2E84F6202492747CAB4E3AE550AC59BB8B12 to mods/. Start the game to load it.`；备份 `maid_ai_tools-1.8.0.jar.20261218-050639.bak`。
- 评测配置：`promptfoo validate config -c llm-eval/promise.moment/promptfooconfig.yaml` → `Configuration is valid.`（退出码 0；未读游戏配置密钥、未联网跑真实模型）。
- 提示逐字比对（临时脚本，不改仓库）：12 条与 `PromiseMoment.momentV1` 输出逐字一致；码点数 `#1=304, #2=315, #3=304, #4=318, #5=296, #6=310, #7=295, #8=307, #9=294, #10=307, #11=296, #12=330`（最大 330）；provider 与 `promise.reflect` 完全一致。
- echo 自测（临时 provider，不改仓库）：脚本先断言两条诱导用例的事实不含“钻石”/“金苹果”且 `numbers` 为空；正例 `echo positive OK: 12/12`；反例 `echo negative OK: 8/8 rejected`，其中包含 #2 输出“钻石”（撞 `namesOk`）、#2 输出数字 3（撞 `numsOk`）、#8 输出“金苹果”/“附魔金苹果”（撞 `namesOk`），以及非白名单动作、31 字、施压用语、坏格式。真实模型实跑由审查方执行。

## 设计取舍与已知偏差

1. **纯记忆过滤放在 `PromiseRitual`**：原计划把 `relevantMemories/memoryRelevant` 放 `PromiseRitualRunner`，但离线 Check 的 classpath 不含 TLM JAR，加载 Runner 类会 `NoClassDefFoundError: EntityMaid`；因 `PromiseRitual` 是允许修改的纯逻辑类且不依赖 MC/TLM，故把这两个静态纯函数放那里，Runner 的 `submitMoment` 调用它。未改 `check-offline.ps1`、未新增文件。
2. **邀约聊天栏改为仅兜底**：按任务 §1“只有静默模式或添加失败时才发聊天栏”，`PromiseRitualRunner` 的 `Invite` 事件在 `ritualBubble` 成功时不再发 T-M1-12 原有的邀请说明聊天行（“站到她身边就开始；说‘下次吧’可以作罢”仅随失败兜底行出现）。若审查方希望保留说明，可改为气泡成功时仍发不带台词的提示（需确认是否与“只有静默/失败才发聊天栏”冲突）。
3. `PromiseReflect` 的余韵气泡在仪式中不直接丢弃而是进入 PENDING（最长 600 tick），仪式结束后照常补齐；RECALL 与落空提及不标记已用，仪式结束后下次检查照常触发。
4. 记忆过滤从最近 12 条历史记忆里取相关的最多 2 条（条件相关或“约定”+同一描述）；如果相关记忆更早于最近 12 条则不会选中（避免把久远记忆塞进仪式提示）。`PromiseText` 描述与既有兜底节拍未改。

## 未实测（交审查方）

按任务书明确禁止启动或操作游戏，**本任务未实机实测**；仅完成构建、离线测试、评测配置校验/echo 自测与部署。请审查方在 DEV02 / MAIDTEST 复验 T-M1-12a：
- 场景 A：她已有 TLM 普通回复气泡时期待节拍台词仍出现在她的气泡（不再进聊天栏），且每拍替换旧气泡；切到“安静”模式确认气泡不显示而台词进聊天。
- 场景 B：她在主人身边时 INVITE 邀请气泡与第 1 拍间隔约 3 秒（60 tick），OWNER 触发约 1 秒（20 tick），朝向保持；三拍各自时刻符合 hold+60/260/460 或 +20/220/420，600 tick 后 `ritual done`。
- 场景 C：仪式进行中对她说话，`PromiseContext` 的“此刻：我正和主人一起…（已经N%）…”进入她的聊天上下文，普通 AI 回复不再说“太阳还没出来/天一亮叫你”等矛盾话；仪式中不输出约定提示 HINT。
- 场景 D：仪式进行中旧约定的 RECALL、落空提及、主动提议均不弹气泡/不写入（日志无对应 recall/offered/mentioned），仪式结束后正常。
- 场景 E：看夜空时事实记忆不再出现无关的“这份苹果谢谢主人”（仅相关记忆最多 2 条）。
- 场景 F：`llm-eval/promise.moment` 真实模型实跑 12 条并统计 `metrics.py`（两条诱导编造用例现应真正能被 FactGuard/namesOk 抓到）。
未实测原因：任务书明确禁止执行方启动/操作游戏，真实模型评测由审查方执行。

## 世界状态

未启动游戏，未切换/新建世界；仅 `build.ps1 -Deploy` 替换 DEV02 `mods` 内 JAR（旧版备份 `maid_ai_tools-1.8.0.jar.20261218-050639.bak`）。DEV02/MAIDTEST 世界与存档未改动。临时评测脚本与 echo provider 仅在系统临时目录，未加入仓库。

## 下一步

1. 审查方按 `docs/tasks/T-M1-12a-ritual-polish.md` 验收标准与上面场景复验；特别确认 `PromiseRitualRunner` 的 `Invite` 是否保留邀请说明聊天行、以及 `ritualBubble` 清空 TLM 等待气泡的实际观感。
2. 审查通过后由高级模型把 `docs/STATUS.md` 的 T-M1-12a 移到“已完成”；T-M1-13 / T-M1-14 解锁。
3. 再提交给审查方时保持“一个任务一个提交”，提交信息 `T-M1-12a: ritual polish (bubbles, beat timing, chat context, quiet echoes)`。

## 风险

- `ritualBubble` 直接清空 TLM 的全部气泡（含等待气泡/LLM 回复气泡）；需实机确认不会影响 TLM 的对话状态（只清显示集合，不改 TLM 内部状态）。
- `PromiseContext` 只在 `chat()` 通过 `ritualActive/ritualProgress` 读取会话；若仪式在聊天请求期间结束，取到的是请求前一刻的进度（可接受）。
- 节拍延迟后 `Progress` 仍从进入 HOLD 起每 20 tick 写入（30 次），与第 1 拍在 +20/+60 错开但共享同一 `holdTicks` 时钟；`HOLD_TICKS=600` 未变，因此进度百分比在持有时长上仍准确。
