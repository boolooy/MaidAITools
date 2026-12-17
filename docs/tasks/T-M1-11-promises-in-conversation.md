# T-M1-11 约定进入对话（说话答应/婉拒、语音识别、聊天上下文）

| 项 | 内容 |
|---|---|
| 里程碑 | M1（试玩修订，GDD §3.7 第 1 条） |
| 前置依赖 | T-M1-10 |
| 预计规模 | 新增 `promise/PromiseReply`、`promise/PromiseContext` 两个小类；修改 `PromiseIntake`、`PromiseCommands`（暴露按女仆确认/婉拒）、`mixin/GuideChatMixin`、`mixin/MemoryContextMixin`、`RemoteMaidChat`（1 行）、`VoiceOrders`（1 行）、`MaidHelp`；新增 `PromiseReplyCheck` |

## 目标
主人不必记指令：她提出或主人提出的约定待确认时，直接对她说“好呀”“一言为定”“不了”“算了”就能答应/婉拒（GUI 聊天、`--` 远程、语音三种入口相同）；语音说出的约定也会被识别。她的普通 AI 聊天每次都看得到真实的约定记录，能自然谈起“我们说好的……”。

## 必须满足的行为
1. `PromiseReply.classify(text)`（纯逻辑）：去空白与句末标点后，长度 ≤16 个码点才判断；先判婉拒（不要/不用/算了/不了/不约/下次吧/改天/不行/不去/不想/拒绝/没空/别了），再判答应（好/好呀/好的/好啊/好嘞/行/可以/嗯/当然/没问题/答应/一言为定/说好了/说定了/约好了/就这么定/走吧/一起吧/ok/yes 等，允许“那/嗯/好啊，”前缀与语气词后缀）；含“不/别/没”（“没问题”除外）的句子不判为答应；其余返回 NONE。
2. `PromiseIntake.listen(owner, maid, text)`：该女仆恰有 1 条 PROPOSED 约定时，YES → 确认、NO → 婉拒（与 `---约定+/-` 同一逻辑、同一日志行，聊天栏给出同样的系统回执）；无待确认但有可续约的落空提及时，YES → 续约；否则走原 `observe`。无论是否命中，原 AI 聊天照常进行。
3. 三个入口都调用 `listen`：`GuideChatMixin`、`RemoteMaidChat.forward`、`VoiceOrders.hear`（只在交给 AI 聊天之前调用；矿工/指路/编组等指令命中时不调用）。
4. `PromiseContext.chat(maid, message)`：返回注入普通聊天上下文的约定摘要（≤260 码点，程序文本，无坐标/UUID/模型原文）：进行中（描述、剩余天数、进度/状态）、待确认（谁提的、可直接说好或不要）、最近 3 条结果（兑现/落空/婉拒/取消，落空注明“不怪主人”）；没有任何约定时，若原话命中约定预筛，给一句“主人可能在和我约定将来的事，系统会请主人确认”。`MemoryContextMixin` 在 `LifeJournal.context` 之后追加；受 `lifeAI` 开关控制。
5. `MaidHelp` 约定说明补充“直接说好/不要也可以”。

## 明确禁止
1. 改存档字段格式、`LlmSchema`、提示模板。
2. 吞掉或改写主人的原话；取消 TLM 的普通聊天。

## 验收标准
1. `PromiseReplyCheck`：≥40 条答应/婉拒/无关样例（含“好累”“不错”“好不好”“没问题”“别了”“改天吧”等边界）与上下文文本格式断言；离线全部通过。
2. 实机：她提议后说“好呀”成立、说“算了”婉拒；主人提议后用 `--` 远程说“一言为定”成立；之后问她“我们约好了什么？”她能说出正确约定（日志 `[CHAT]`）。语音入口未实测时写明原因。
3. 提交 `T-M1-11: promises in conversation (spoken replies, voice intake, chat context)`。
