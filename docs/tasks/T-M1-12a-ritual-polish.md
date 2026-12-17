# T-M1-12a 仪式体验修补

| 项 | 内容 |
|---|---|
| 里程碑 | M1（T-M1-12 审查发现，见 `docs/REVIEW.md` “T-M1-12 兑现仪式 — 有条件通过”） |
| 前置依赖 | T-M1-12（`b762fd8`） |
| 执行者 | 执行 Agent（deepseek-v4.1-flash）；审查与实机：高级模型 |
| 允许修改的文件 | `PromiseRitualRunner.java`、`PromiseBridge.java`、`promise/PromiseRitual.java`、`promise/PromiseContext.java`、`promise/PromiseReflect.java`、`promise/PromiseLoop.java`、`promise/PromiseProposer.java`、对应 Check、`llm-eval/promise.moment/promptfooconfig.yaml`、STATUS/HANDOFF |

## 必须修复
1. **节拍台词要以气泡出现**：新增 `PromiseBridge.ritualBubble(maid, text)`：若她当前有气泡，先清空她的气泡集合再添加（仅仪式节拍与邀请使用；静默模式 `LifeJournal.silent` 仍不显示气泡、改发聊天）。气泡显示时长用 82 tick（与现有一致）。**不再因为气泡被占就直接发聊天栏**；只有静默模式或添加失败时才发聊天栏。
2. **邀请与第 1 拍错开**：INVITE 时，进入 HOLD 后第 1 拍延后 60 tick（OWNER 触发延后 20 tick），期间维持朝向；节拍时刻相应改为 hold+60/260/460（INVITE）或 hold+20/220/420（OWNER），完成仍为累计 600 tick 停留。`PromiseRitualCheck` 同步更新。
3. **聊天上下文写入正在进行的仪式**：`PromiseContext.summary` 增加参数或重载，接收“正在进行的仪式”（约定描述、已停留百分比）；`chat()` 通过 `PromiseBridge.ritualActive/ritualProgress`（新增只读查询，返回描述与百分比）取值，输出放在最前：“此刻：我正和主人一起{描述}（已经{N}%），{条件说明，如“天正在亮起来”/“正下着雨”/“夜空正好”}”。仪式进行中不再输出 HINT。补 `PromiseReplyCheck` 或新 Check 的断言（文本、上限 260 码点）。
4. **仪式期间不插入其他约定气泡**：`PromiseReflect` 的 RECALL/余韵气泡、`PromiseLoop` 的落空提及、`PromiseProposer` 的主动提议，在 `PromiseBridge.ritualActive(maid)` 为真时跳过本次（下次照常）。
5. **节拍事实只取相关记忆**：`PromiseRitualRunner.submitMoment` 的近期记忆只保留与本条件相关的（包含条件关键词：rain→雨，snow→雪，dawn→日出/清晨，dusk→日落/黄昏，night→夜空/星，clear→太阳/晴，或含“约定”且包含同一描述）最多 2 条；无相关则不加记忆。
6. **评测数据**：`promise.moment` 两条“诱导编造”用例改为事实中**不含**被诱导的物品（例如 persona 或记忆里只写“主人最近在挖矿”，并在 `numbers` 中不允许该数字），断言 `namesOk` 应能抓到编造；只做 `promptfoo validate config` 与 echo 自测，真实模型实跑由审查方执行。

## 明确禁止
同 T-M1-12（存档格式、LlmSchema、既有模板正文、冻结区、密钥、启动游戏）；不要改 `LifeEvents.bubble` 的行为（其他系统依赖“气泡被占即不说”）。

## 验收标准
1. `check-offline.ps1` 全部通过（列组数与新增断言数）；`build.ps1` 成功；游戏未运行时部署并记录 SHA256。
2. `promptfoo validate config -c llm-eval/promise.moment/promptfooconfig.yaml` 通过，提示逐字比对仍一致。
3. STATUS 移到“待审查”，HANDOFF 覆盖写，提交 `T-M1-12a: ritual polish (bubbles, beat timing, chat context, quiet echoes)`，锁 `finish`。
