# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：执行 Agent（T-M1-08 手账“约定”区块、帮助与补全，含部署与实机）

## 本次完成（T-M1-08）
1. 新增 `promise/PromiseHandbook`（纯逻辑，仅依赖 NBT 与 promise 包）：`blocks(book, now)` 与带标签解析器的重载 `blocks(book, now, labels)`。区块顺序：①“进行中的约定”（tone good）：PROPOSED `#N 描述（剩N天｜待确认）`；DO_TOGETHER `（剩N天｜进度xx%）`（progress/600 百分比，0–100）；WAIT_RETURN `等主人出发（剩N天）` / `等主人回来（已出发｜剩N天）`；其余 `（剩N天）`；②“约定信物”（tone note）：KEEPSAKE 回响，名字与日期取日志中 `time==createdAt`（否则 `detail==标签`）的“约定信物”事件 → `物品名（第N天）`（N=事件 day+1，与手账“世界第N天”同基准），无事件时只显示名字；③“最近的约定”（tone note）：历史最近 5 条（新→旧）`描述 · 兑现/落空/婉拒/取消`，有未过期回响时追加 ` · 想起/想再约/信物`（QUIET 不存储故不显示；过期回响不追加）。旧档（无 `promises`/`promiseMemo`）返回空；`v>1` 首块 `约定 / 约定数据来自更新的版本，只读。/ note` 并仍展示可读内容；每块 ≤12 行（信物≤12，最近=5）；标签为空时 GO_PLACE 用“那个地方”、GIVE_ITEM 用物品 ID；无坐标/UUID/模型原文。
2. `GrowthHandbook.build` 近况页末尾（`addTab(tabs,"近况",blocks)` 之前）循环调用 `addBlock` 加入这些区块；GO_PLACE 标签用 `PromiseBridge.siteLabel(m, player, key)`，GIVE_ITEM 用 `PromiseBridge.itemName(value)`。未新增网络载荷、未改客户端界面类。
3. `MaidHelp` 生活互动分类“约定”一条补全为完整说明（怎么约、确认/婉拒、查看/取消/历史、续约 3 天、落空不扣分并温和提及、每日主动提议、手账近况页区块、`/maidtools promise lapse` 调试）。
4. `client/MaidCompletions`：T-M1-04 已加 `约定/约定+/约定-` 与 `取消/历史/女仆名` 补全，本次核对无需再改。
5. 测试：新增 `PromiseHandbookCheck`（**56 断言**：旧档/空/null、待确认、进度 50%/100%、天数递减与夹 0、WAIT_RETURN 两态、地点与物品标签解析/回退、5 条进行中按编号、信物事件匹配（同刻/按 detail/无事件）、5 条历史上限与状态/余韵后缀、过期回响不追加、区块顺序、仅 memo 的书、v>1 只读、文本无坐标 UUID、1000 次投影均值 0.01 ms ≤0.2 ms）。

## 构建、部署
- `build.ps1`：169 源成功；`check-offline.ps1`：**31 组全部通过**（新增 PromiseHandbookCheck）。
- 部署：安装 SHA256 `18BD5A14E9A13545A8FD764D24B1144E8F6813367DAB4CB6D7A47E3BD45CC5BD`；上一版备份 `mods\maid_ai_tools-1.8.0.jar.20261217-181119.bak`（`924D8B7F…`，含 T-M1-07）。

## 实机证据（DEV02 / MAIDTEST，18:14–18:18，日志摘录 `T-M1-08-session.log.txt`；截图在 `%LOCALAPPDATA%\Temp\opencode\`）
- 近况页：`--新春酒狐 下次下雨陪你看雨`→确认（thread=16）→ `/weather rain` → 约 30 秒兑现（18:15:30 `promise kept … thread=16`；18:15:32 `promise reflected … thread=16 echo=QUIET line=主人，说好一起看雨，我陪你看到了，心满意足啦。`）→ `/weather clear`；再建 `thread=17 一起看日落（1天内）` 确认。`---手账 新春酒狐` → 按 `6` 切到“近况”页 → 点击右侧滚动条到底部 → F2 截图 `T-M1-08-handbook.png`，可见：
  - `进行中的约定`：`#17 一起看日落（剩1天｜进度0%）`
  - `约定信物`：`钻石（第72天）`
  - `最近的约定`：`下雨时一起看雨 · 兑现` / `一起去南方约700格、去过1次、上次在0天前的地方 · 婉拒` / `主人带一份钻石给我 · 兑现 · 信物` / `主人带一份曲奇给我 · 兑现 · 想起` / `主人带一份蛋糕给我 · 兑现 · 想起`
  - 说明：鼠标滚轮与 S/PageDown 的按键注入未能让手账滚动，改用点击滚动条轨道（`HandbookScreen.mouseClicked` 右侧热区）成功定位；`T-M1-08-handbook.png` 是滚动后的画面。
- 帮助：`/--help` 显示分类提示；`/--help 生活互动` 的 `[CHAT]` 行含完整“约定：…”说明（见 session log）。
- Tab 补全：聊天框（原版 T）输入 `---约定` 后按 Tab，弹出补全列表 `约定+`、`约定-`（`T-M1-08-completion.png`，弹窗位于屏幕左下，部分条目被屏幕边缘裁切）。
- 全程无 `com.miao` 异常/ERROR；游戏已退出（WM_CLOSE）。会话中途游戏窗口曾被最小化（原因不明，可能误触或外部操作），恢复后继续；期间她 18:17:26 的一次主动提议（thread=18 下雨）因无人应答超时转为 CANCELLED。

## 偏差 / 未测
- R-009 延续：历史与“最近的约定”中 CANCELLED 一律显示“取消”，未区分“过期未确认”。
- `/maidtools promise lapse` 的斜杠命令 Tab 补全未做：`MaidCompletions` 只接管 `--`/`---` 聊天通道的补全，斜杠命令补全需在 `MaidToolsCommand` 的 Brigadier 参数上加 `.suggests(...)`（不在本任务“允许修改的文件”内）；帮助“管理”分类已有该调试指令说明。
- `v>1` 提示块、约 5 条以上的滚动与换行、WAIT_RETURN 在真实手账中的显示仅离线断言覆盖，未在实机构造（实机展示的是 DO_TOGETHER 进行中 + 信物 + 最近 5 条）。

## 世界状态变化
- 约定：新增 `#16`（下雨，KEPT，余韵 QUIET，日志“约定兑现”并入珍藏）、`#17`（看日落，已由 `---约定 取消 17` 取消）、`#18`（她主动提议的下雨，超时 CANCELLED）；active 为空，`next=19`。本次未单独核对主人关系数值（协议兑现与既有冷却照常生效）。
- 天气：18:14:59 设雨，18:15:33 恢复晴天（当前晴）。时间自然推进到游戏内第 74 天（白天）。物品无变化（她之前收到的钻石等仍在；本次无赠礼）；玩家位置约 `-632.8, 70, -1665.6`。实例 `screenshots\` 新增若干 F2 截图（包括 N 次未滚动/滚动尝试与两张有效证据）。

## 下一步（建议）
高级模型审查 T-M1-08（提交 `T-M1-08: promise handbook section, help and completions`），通过后 M1 仅剩 **T-M1-09**：真实模型评测实跑（需用户在终端会话提供评测 Key，不能读游戏内密钥）+ 实机全流程脚本 + 试玩门槛（需用户与至少 1 名其他试玩者亲自试玩并填写问卷）。
