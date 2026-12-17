# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：执行 Agent（T-M1-04 聊天识别、确认流程与 `---约定` 指令，含部署与实机）

## 本次完成（T-M1-04）
1. 新增主包 `PromiseBridge.java`：实现 ARCHITECTURE §4.5 全部方法（`book/day/journal/bond/change/bubble/ownedLoaded/unique/sites/wishItem/persona/calmNear/watchlist/recentMemories/gesture/itemName/itemIdByName`），另加 `tell(ServerPlayer, String)`（沿用 `[远程女仆] ` 前缀）与 `siteLabel(EntityMaid, ServerPlayer, siteKey)`（把地点键转为相对主人的 `PromiseText.placeLabel`）。`itemIdByName` 首次调用遍历 `BuiltInRegistries.ITEM` 建精确显示名缓存。
2. 新增 `promise/PromiseSense.java`：`snapshot(m, owner)` — 天气（`isRaining` + 生物群系降水：雪→snow、雨→rain、无降水→clear）、时段（`PromisePredicates.timeOf`）、`together`（同维度、双方存活、≤10 格、主人非旁观）、`ownerDistance`（异维度/离线 = +∞）、`siteKey`（同维度已记地点中双方方块位置 8 格内）。
3. 新增 `promise/PromiseIntake.java`：`observe(owner, maid, raw)` 只旁听——非本人女仆、`lifeAI=false`、预筛不通过立即返回；按 visits 降序取前 6 个同维度地点为 p1..p6（标签相对主人、无坐标），以 P0_INTERACTIVE、kind `promise.parse`、超时 `LLM_TIMEOUT_SECONDS×20` 经 `LlmGateway.submit` 发送；回调用 `MaidRegistry.liveEntity` 重查并校验主人/存活/同维度，`PromiseIntent.interpret` 失败只写 DEBUG；满 6 条直接聊天提示“我们已经有好多约定了，先完成几个吧。”；否则先取消该主人其他已加载女仆的 PROPOSED，再 `propose(OWNER, …)`；成功写 INFO `promise proposed maid=… thread=… category=… cond=type:value days=…`、尝试气泡“那我们说好了：…？”、聊天 `[名] 那我们说好了：<withDays>？回复 ---约定+ 确认，---约定- 取消。`。`reset()` 为空（在途请求由网关 reset 丢弃）。
4. 新增 `promise/PromiseCommands.java`：`handle(player, body)` 处理 `约定 [名]`（列表 `#N 描述（剩N天[｜待确认]）`；未指定名字且多位女仆时提示指定）、`约定+ [名]`、`约定- [名]`、`约定 取消 编号 [名]`（ACTIVE→CANCELLED，不扣数值）、`约定 历史 [名]`（最近 5 条）。INFO 日志 `promise confirmed/declined/cancelled/confirm expired`。
5. 挂钩（仅加行，不拦截原聊天）：`RemoteMaidChat.handleCommand` 在 AI统计 后加约定指令分支；`RemoteMaidChat.forward` 原拦截未命中后调用 `PromiseIntake.observe`；`GuideChatMixin` 原判断未命中时不 cancel 并调用 `observe`；`MaidAiToolsMod.onServerStopping` 加 `onStop("promise", PromiseIntake::reset)`；`MaidHelp` 生活互动分类新增“约定”说明；`client/MaidCompletions` COMMON 与选项加入 `约定/约定+/约定-/取消/历史` 与女仆名补全。
6. 未修改 `LifeDirector`、`MaidCompanions`、`HouseholdBudget`、冻结系统与 `PromiseBook/PromiseMemo` 等已完成类。

## 构建、部署
- `build.ps1`：164 个源编译成功（仅 JDK 过时 API 提示，无错误）；`check-offline.ps1`：29 组全部通过（本任务未新增纯逻辑类，无新 Check）。
- 部署 `build.ps1 -Deploy`（部署前游戏已退出）：安装 SHA256 `B9F2669A29B036AA969F69A8148EF3B5C7510AA04636B9E68D96180BCEBD8A25`；上一版备份 `mods\maid_ai_tools-1.8.0.jar.20261217-142148.bak`（SHA256 `EB3D50FB5D42529451C5C97CC37ACE4E2D2A0250F7AC26869D55035B004DB96D`）。

## 实机证据（DEV02 / MAIDTEST，一次会话 14:24–14:32，日志摘录 `%LOCALAPPDATA%\Temp\opencode\T-M1-04-session.log.txt`）
- a. `--新春酒狐 下次下雨陪你看雨` → INFO `promise proposed maid=cc79d3de-… thread=1 category=DO_TOGETHER cond=weather:rain days=3`；`[CHAT] [远程女仆] [新春酒狐] 那我们说好了：下雨时一起看雨（3天内）？回复 ---约定+ 确认，---约定- 取消。`；约 9 秒后她原本的 AI 回复照常出现：`[CHAT] <新春酒狐> 好呀好呀，主人说要陪我看雨…`。
- b. `---约定+` → INFO `promise confirmed … thread=1`；`[CHAT] [远程女仆] 约定成立：下雨时一起看雨（3天内）。`。`---约定`（未带名，2 位已加载女仆）→ `你有2位已加载的女仆，请用 ---约定 女仆名 指定一位。`；`---约定 新春酒狐` → `[新春酒狐] 的约定：` / `#1 下雨时一起看雨（剩3天）`（聊天栏与日志续行）。截图 `T-M1-04-list.png`（含确认行与列表）。
- c. `--新春酒狐 明天带一个苹果给你` → INFO `promise proposed … thread=2 category=GIVE_ITEM cond=item:minecraft:apple days=1` 与待确认行、原 AI 回复；`---约定-` → `好的，这次就不约了。` + INFO `promise declined … thread=2`；`---约定 历史 新春酒狐` → `#2 主人带一份苹果给我 · 婉拒`。截图 `T-M1-04-history.png`。
- d. `--新春酒狐 今天好累` → 无 `promise proposed`，她的普通 AI 回复照常（`主人累了就快躺下歇息呀…`）。
- e. `--新春酒狐 明天一起看日落` → 待确认 `thread=3 cond=time:dusk days=1`；等待约 73 秒后 `---约定+` → INFO `promise confirm expired … thread=3`，`[CHAT] 这条约定已经过了确认时间。`
- f. `---约定 取消 1` → INFO `promise cancelled … thread=1`，`[CHAT] 已取消约定 #1。`；随后 `---约定 新春酒狐` → `现在没有约定。` 截图 `T-M1-04-expire-cancel.png`（历史、取消、空列表）。
- 全程日志无 `com.miao` 异常/ERROR。游戏已退出（WM_CLOSE）。

## 偏差与未测
- **偏差（待高级模型裁定）**：超时未确认的待确认在 `---约定 历史` 中显示为“取消”而非任务要求的“过期未确认”——`PromiseBook` 把两种情形都存为 CANCELLED（resolvedAt 无法可靠区分），而 T-M1-04 不允许改 `PromiseBook`。建议在 T-M1-05 允许的文件里给 `PromiseBook` 加区分（或接受“取消”文案）。
- 未实机验证：气泡（本次截图窗口内未逐帧确认，`PromiseBridge.bubble` 走既有 `LifeEvents.bubble`；当时她头顶显示的是 TLM 表情气泡）、6 条上限提示、`lifeAI=false` 时不发送（网关层在 M0 已验证）、游戏内女仆 AI 聊天框（`GuideChatMixin` 路径，仅编译通过未实机输入）。
- 实机环境注意：该会话游戏一开始处于隐藏 HUD（F1）状态，截图改用游戏内 F2（存 `screenshots\`，已复制到 `%LOCALAPPDATA%\Temp\opencode\T-M1-04-*.png`），发指令前用 F1 恢复 HUD；`CopyFromScreen` 对隐藏 HUD 的画面截不到聊天。

## 世界状态变化
- 新春酒狐（cc79d3de-…）的 `book.promises` 新增：history `#1 下雨时一起看雨 CANCELLED`、`#2 苹果 DECLINED`、`#3 看日落 CANCELLED(超时)`，active 为空，`next=4`；无任何关系/好感/物品变化。
- 增加了约 4 轮与她的 AI 聊天；玩家位置保持约 `-634.6,70,-1666.6`，游戏内时间自然流逝（14:23 入档时至 14:32 约入夜）。配置未改动（`lifeAI=true`，`[llm]` 默认）。新增 3 张游戏内截图在实例 `screenshots\`。

## 下一步（建议）
- 高级模型审查 T-M1-04（提交 `T-M1-04: promise intake, confirmation and commands`），裁定“过期未确认”文案偏差；通过后解锁 T-M1-05。
