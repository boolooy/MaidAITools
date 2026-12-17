# T-M1-04 聊天识别、确认流程与 `---约定` 指令（胶水 + 实机）

| 项 | 内容 |
|---|---|
| 里程碑 | M1 |
| 前置依赖 | T-M1-01、T-M1-02、T-M1-03 |
| 预计规模 | 新增 4 个类约 400 行；6 个已有文件各 1–6 行 |
| 允许修改的文件 | 新增 `PromiseBridge.java`（主包）、`promise/PromiseSense.java`、`promise/PromiseIntake.java`、`promise/PromiseCommands.java`；修改 `RemoteMaidChat.java`、`mixin/GuideChatMixin.java`、`MaidAiToolsMod.java`、`MaidHelp.java`、`client/MaidCompletions.java` |

## 目标
主人对女仆说“下次下雨陪你看雨”，她在聊天栏和气泡里请主人确认；`---约定+` 后约定生效，`---约定` 能看到它。她原本的 AI 回复照常发生，不被拦截。

## 必读文档
- `docs/GDD.md` §3.1、§3.3 第 1–2 条、§7 第 3 条
- `docs/ARCHITECTURE.md` §2、§4.5、§4.6、§5、§7、§9
- `AGENTS.md` §7、§10

## 接口契约
- 完整实现 `ARCHITECTURE.md §4.5` 的 `PromiseBridge`（本任务之后的任务不再修改它，除非任务明确允许）。
- `PromiseSense.snapshot(EntityMaid m, ServerPlayer ownerOrNull) → PromiseWorld`：weather 取女仆位置（下雨且该处降水为雪→snow，下雨→rain，否则 clear）；timeOfDay 用 `PromisePredicates.timeOf(level.getDayTime())`；together/ownerDistance/siteKey 按 §4.4 定义（地点 8 格判定用 `PromiseBridge.sites` 中同维度地点）。
- `PromiseIntake.observe(ServerPlayer owner, EntityMaid maid, String raw)`：只观察，不返回值、不抛异常。
- `PromiseCommands.handle(ServerPlayer p, String body) → String`（body 为去掉 `---` 后的文本，以“约定”开头）。
- `PromiseIntake.reset()`：清空内存状态，在停服时调用。

## 必须满足的行为
识别（PromiseIntake）：
1. 仅当 `maid.isOwnedBy(owner)` 且 `PromiseIntent.likely(raw)` 才继续；否则立即返回。
2. 地点列表：`PromiseBridge.sites` 中与女仆同维度的地点按 visits 降序取前 6 个，编号 p1..p6，标签用 `PromiseText.placeLabel`（相对主人位置）。
3. 经 `LlmGateway.submit(new LlmCall(maid.getUUID(), owner.getUUID(), "promise.parse", P0_INTERACTIVE, PromisePrompts.parseV1(...), MaidConfig.LLM_TIMEOUT_SECONDS.get()×20), PromisePrompts.PARSE_V1::parse, …)` 发送；返回 false（关闭、预算、去重）时什么都不做。
4. 结果回调中：用 `MaidRegistry.liveEntity` 重新找女仆并检查存活、所有者、主人在线；`PromiseIntent.interpret` 为 empty 时什么都不做（只在 DEBUG 日志记录）。
5. 生成待确认：先把该主人其他已加载女仆的 PROPOSED 全部 `resolve(CANCELLED)`；再 `PromiseBook.propose(book, OWNER, …, conditionTrueNow)`，其中 `conditionTrueNow = PromisePredicates.holds(cond, PromiseSense.snapshot(...))`。
6. 成功后：聊天栏发给主人 `[女仆名] 那我们说好了：<PromiseText.withDays(...)>？回复 ---约定+ 确认，---约定- 取消。`；气泡（`PromiseBridge.bubble`）显示 `那我们说好了：<描述>？`，气泡失败不影响聊天行。
7. 日志 INFO：`promise proposed maid=<uuid> thread=<id> category=<c> cond=<type>:<value> days=<n>`。

指令（PromiseCommands，所有玩家可用，只能操作自己的女仆）：
8. `---约定 [女仆名]`：列出该女仆（未指定且只有一位时默认她）的 PROPOSED 与 ACTIVE：`#编号 描述（剩N天｜待确认）`；无则“现在没有约定。”。
9. `---约定+ [女仆名]`：确认该主人唯一的 PROPOSED（未指定名字时在所有已加载自有女仆中找）；成功回复 `约定成立：<描述>。`，并写日志 `promise confirmed …`；超时回复“这条约定已经过了确认时间。”；没有则“没有待确认的约定。”。
10. `---约定- [女仆名]`：拒绝 PROPOSED（`decline`）；回复“好的，这次就不约了。”。
11. `---约定 取消 <编号> [女仆名]`：ACTIVE → CANCELLED，回复“已取消约定 #N。”；不扣任何数值。
12. `---约定 历史 [女仆名]`：最近 5 条历史，状态显示为 兑现/落空/婉拒/取消/过期未确认。

挂钩：
13. `RemoteMaidChat.handleCommand`：在 `AI统计` 判断之后加一行：`body` 为“约定”或以“约定”开头 → `tell(player, PromiseCommands.handle(player, body))`。
14. `RemoteMaidChat.forward`：在原有拦截判断（preference/control/PointOrders/guideReply）**未命中之后**、`manager.chat` 之前调用 `PromiseIntake.observe`（被拦截的指令类消息不观察）。
15. `GuideChatMixin`：原有判断未命中（不 cancel）时调用 `PromiseIntake.observe(owner, maid, packet.message())`。
16. `MaidAiToolsMod.onServerStopping`：`onStop("promise", PromiseIntake::reset)`。
17. `MaidHelp` 新增“约定”说明；`client/MaidCompletions` 补全 `---约定`、`---约定+`、`---约定-`、`---约定 取消`、`---约定 历史`。

## 明确禁止
1. 拦截或修改原聊天（不得 cancel、不得改 message）。
2. 在 promise 包中引用主包包内类（只能经 `PromiseBridge`、`MaidRegistry`、`MaidConfig`）。
3. 非主人创建约定；把模型原文展示给玩家。
4. 修改冻结系统文件与 `LifeDirector`、`MaidCompanions`。

## 边界情况
1. 同一女仆的解析请求在途时又说一句：网关去重返回 false，第二句被忽略（可接受）。
2. 回调时女仆已被收回/卸载：丢弃。
3. 进行中已 6 条：`propose` 返回 empty → 聊天提示“我们已经有好多约定了，先完成几个吧。”
4. 女仆名含空格或多位女仆名字相似：用 `PromiseBridge.unique`，不唯一时提示用全名。
5. `lifeAI=false`：不发送、不提示（玩家仍能正常聊天）。

## 性能要求
`observe` 在预筛不通过时 ≤0.02 ms；构造提示 ≤2 ms。

## 验收标准
1. 构建与全部离线测试通过（列组数）。
2. 部署（游戏已退出）并记录 SHA256 与 `.bak`。
3. 实机（DEV02/MAIDTEST）证据，均为 `latest.log` 的 `[CHAT]` 行或 INFO 行：
   a. `--新春酒狐 下次下雨陪你看雨`：出现待确认聊天行 + `promise proposed` 日志；同时她原本的 AI 回复照常出现。
   b. `---约定+` → `约定成立：下雨时一起看雨（3天内）。`；`---约定` 列出 `#N`。
   c. 再说 `--新春酒狐 明天带一个苹果给你` → 待确认；`---约定-` → “这次就不约了”；`---约定 历史` 显示“婉拒”。
   d. 说一句非约定话（`--新春酒狐 今天好累`）不产生待确认（日志无 `promise proposed`）。
   e. 待确认后 60 秒以上再 `---约定+` → “已经过了确认时间”。
   f. `---约定 取消 <编号>` 成功。
4. 截图：确认行与 `---约定` 列表（`%LOCALAPPDATA%\Temp\opencode\T-M1-04-*.png`）。
5. 提交 `T-M1-04: promise intake, confirmation and commands`。

## 测试方法
离线：本任务新增类多为胶水，无需新 Check；但 `PromiseBridge` 不得破坏现有 25+ 组测试。实机按验收 3 的顺序执行；模型调用会消耗少量额度（约 5–8 次 P0）。

## 完成后文档更新
- `docs/STATUS.md`、`docs/HANDOFF.md`（含世界变化与部署哈希）。
