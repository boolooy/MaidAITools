# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-18
- 会话：执行 Agent（T-M1-11 约定进入对话）

## 背景
第一轮试玩（试玩者 1 = 用户）未达 M1 门槛，GDD §3.7 修订并拆分 T-M1-11..14（提交 `bca5fe1`）。用户选择：兑现奖励四种全采用；仪式开始方式“主人开口或她来邀请”两种都要。

## 本次完成（T-M1-11）
1. `promise/PromiseReply.classify`：短句（≤16 码点，去空白和句末标点）按分句整句匹配固定词表；先判婉拒（算了/不了/下次吧/改天吧/不用了…），再判答应（好呀/行/一言为定/说好了/没问题/嗯…）；问句（?/？/吗）不判；答应句里如还有含“不/别/没”的其他分句也不判。“好累”“好不好”“改天带你去看日落”等都是 NONE。
2. `PromiseCommands.answer(p, maid, yes)`：该女仆恰有 1 条待确认 → 确认/婉拒（复用原逻辑与日志）；无待确认但处于续约窗口 → 续约；否则 empty（不回“没有待确认的约定”）。`confirm/decline` 拆出 `confirmPending/declinePending`，行为不变。
3. `PromiseIntake.listen`：先处理口头答复（日志 `promise spoken answer maid=… kind=YES|NO`，聊天栏同样的系统回执），否则走原 `observe`；三处入口改为调用它：`GuideChatMixin`、`RemoteMaidChat.forward`、`VoiceOrders.hear`（语音以前不识别约定，现在识别；只在交给 AI 聊天前调用）。原 AI 聊天都照常进行。
4. `promise/PromiseContext`：`MemoryContextMixin` 在 `LifeJournal.context` 后追加约定摘要（标题“我和主人的约定（系统的真实记录…不要编造没有的约定）”；待确认（谁提的、可直接说好/不要）、说好了还没做（剩余天数、DO_TOGETHER 进度）、最近 3 条结果（兑现/没赶上·不怪主人/没约成；取消不提），≤260 码点）；无约定但原话像约定时给一句提示。仅服务端线程、受 `lifeAI` 控制。
5. 提示文本：提议、主动邀请、落空提及都改为提示可以直接说“好呀/算了”；`MaidHelp` 同步。
6. 测试：`PromiseReplyCheck` 103 断言。构建 171 源，`check-offline.ps1` 32 组全部通过。部署 SHA256 `2DFD97E7B5C49F1A0152F09FC06F165D8CAD622D22F51D902553A2CA6F3A000B`（中间版 `2DB32DF7…` 只差提示文本；备份 `…20261218-040414.bak` 等）。

## 实机（DEV02 / MAIDTEST，04:06–04:11，`--` 远程聊天）
- `傍晚一起看日落吧` → #28 待确认 → `算了吧` → `promise declined … thread=28` + `promise spoken answer kind=NO`；她回“好吧，那就等主人想看的时候再叫我～”。
- `明天带一个苹果给你` → #29 → `好呀，一言为定` → 确认；她回“一言为定，明天我带着尾巴等你的苹果～”。
- `我们约好了什么？` → “约好啦：主人明天带苹果给我！还有看夜空已经一起看过啦～”（与历史一致：#29 进行中、#27 看夜空兑现）。
- 跨日主动提议 #30 看日出 → `好呀` → 确认。新文本：`那我们说好了：等主人回来（3天内）？直接对她说“好呀/一言为定”或“算了”，也可回复 ---约定+ / ---约定-。`，`不了` → 婉拒 #31。
- 未实测：TLM 聊天界面（GUI）与语音入口（自动化无法操作该界面/麦克风；三入口共用 `listen`）。

## 世界状态
新增 #28（婉拒）、#29 苹果（进行中，1 天）、#30 看日出（进行中，重进时日志有 `promise recalled thread=30`，可能已在离线时段兑现，未核对）、#31（婉拒）；大正女仆酒狐无新约定。时间推进 1 天。游戏已退出。

## 下一步
T-M1-12 兑现仪式（`docs/tasks/T-M1-12-promise-rituals.md`；实现要点已调研：复用 `LifeVisits` 的落点/路径/释放写法，独立会话类，`MaidActionManager.visit` 播动作，`IdleMind/LifeEvents/OwnerCare/LifeDirector` 需加 ritual active 检查）。
