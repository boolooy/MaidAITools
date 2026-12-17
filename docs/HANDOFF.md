# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：高级模型（审查 T-M1-07，确认 T-M1-08 可领取）

## 本次完成
1. 独立审查 T-M1-07：实现 `40e99a4` + 修复 `3f002c1` + 证据文档 `a8fd359`；文件范围、主包未改、依赖边界核对通过；`PromiseCandidates.build`/`dailyOffset`、`PromiseProposer`（200 tick、条件、名额占用、FactGuard、兜底、日志/气泡/聊天）、`PromiseCommands` 婉拒分支（MAID 冷却+账本、无数值加分）逐项核对；`PromiseCandidateCheck` 58 断言、`PromiseIntentCheck` 125 断言，30 组离线全过；评测配置 validate 与逐字比对通过、未实跑。
2. 实机证据核对（`T-M1-07-session.log.txt`、`T-M1-07-a-offer.png`、`T-M1-07-b-decline-changes.png`）：thread=15 主动提议（GO_PLACE，真实模型输出过 Schema+FactGuard）、`---约定-` 婉拒与变化页“婉拒 · 主人很坦白地拒绝了（不扣关系）”、历史 `#15 … 婉拒`、同日 150 秒（daytime 18931→22641）无新提议；`---AI统计` `promise.propose 发送2 成功1 超时1`（成功即 thread=15；超时 1 次按兜底未提议；首次试跑暴露的“候选数字 3 被 FactGuard 拒绝”已由 `3f002c1` 修复并复验）。无 `com.miao` 异常，游戏已退出。
3. `docs/REVIEW.md`：M1 审查新增 T-M1-07 通过（含 4 条非阻塞备注：超时也占当天名额、`---约定+` 答应路径未实机、同日不再提实机为全类别名额效果、评测未实跑）。`docs/STATUS.md`：T-M1-07 移入已完成，T-M1-08 列为可领取，T-M1-09 等待。

## 当前状态
- 已完成：M0 全部 + T-M1-00..07；待开始：**T-M1-08（手账近况页“约定”区块 + 帮助/补全收尾）**；等待：T-M1-09（评测实跑与试玩，需用户终端提供 Key 并亲自试玩）。
- 部署：SHA256 `924D8B7F236577217E629BF08F964B4394291147B0A9CA13BE07B56BE8EBF82D`（含 T-M1-07 修复）；备份 `...20261217-163614.bak`（`B665DEC2…`）、`...20261217-151800.bak`（`C4289E49…`）。游戏已退出，晴天，配置未改。
- 测试世界：新春酒狐约定历史 #1–#14（见前）+ #15（她主动提议的 GO_PLACE，已婉拒），active 空，`next=16`；`promiseMemo` 当天已提议、GO_PLACE 冷却；游戏内第 73 天、夜间（daytime 约 22641 之后自然流逝）；玩家约 `-632.6, 70, -1666`。源码最新提交为本次审查提交（revision 90）。

## T-M1-08 执行提示（手账区块、帮助与补全）
- 允许文件：新增 `promise/PromiseHandbook.java`（纯逻辑，只依赖 NBT 与 promise 包）+ `src/test/java/com/miao/maidtools/PromiseHandbookCheck.java`（≥12 断言）；修改 `GrowthHandbook.java`（`build` 近况页末尾按顺序 `addBlock`，约 3 行）、`MaidHelp.java`、`client/MaidCompletions.java`（如发现遗漏）；`PromiseBridge` 若需包装可加只读辅助（任务允许条件性修改）。
- 契约：`PromiseHandbook.blocks(CompoundTag book, long now) → List<String[]>`，每项 `{title, body, tone}`（tone ∈ good/note/bad，与 `GrowthHandbook.addBlock` 一致）；区块：①“进行中的约定”（每条 `#N 描述（剩N天｜待确认｜进度xx%）`，DO_TOGETHER 进度=progress/600 百分比，WAIT_RETURN 显示“等主人回来（已出发/等主人出发）”；无则不显示）；②“约定信物”（KEEPSAKE 回响的物品名与兑现日期“第N天”；无则不显示）；③“最近的约定”（历史最近 5 条 `描述 · 兑现/落空/婉拒/取消/过期未确认`，兑现条目附余韵 `· 想起/想再约/信物/满足`）；全部文本来自 `PromiseText` 与程序枚举，不含坐标/UUID/模型原文；每块 ≤12 行；旧档无 `promises`/`promiseMemo` 不报错；`v>1` 显示“约定数据来自更新的版本，只读”一行。
- 看 `GrowthHandbook.build` 近况页现有写法（`addBlock(blocks, title, body, tone)` 与 `addTab(tabs,"近况",blocks)`），在 `addTab(tabs, "近况", blocks)` 之前把 `PromiseHandbook.blocks(book, now)` 逐项加入；注意 `book` 变量在该方法中的作用域（可能是 `LifeJournal.root(m,false)` 或 null，需判空）。
- 实机注意：进世界先 `---新春酒狐 过来` 保证 4 格内；可先造一条进行中的约定（`--新春酒狐 下次下雨陪你看雨`→`---约定+`）让“进行中的约定”区块有内容；`---手账 新春酒狐` 打开手账 → 数字键 `6` 切到“近况”页 → F2 截图 → Esc。近况页可能有多块，必要时滚动鼠标滚轮再看；截图存 `%LOCALAPPDATA%\Temp\opencode\T-M1-08-*.png`。`/--help` 约定说明已在 T-M1-04 加过，检查是否需补“续约/主动提议/落空/手账约定区块”字样；Tab 补全核对 `---约定`、`---约定+`、`---约定-`、`---约定 取消`、`---约定 历史` 已有（T-M1-04 加过），T-M1-08 只需核对或补 `/maidtools promise lapse`。
- 辅助脚本在 `%LOCALAPPDATA%\Temp\opencode\`：`launch_mc.ps1`（启动并进档，若 PCL 点击无效再点一次）、`mcchat.ps1`（默认发聊天/`---` 指令；`-Slash` 发 `/` 命令，读 `chat_text.txt` 与 `mc_hwnd.txt`）。截图前确认前台不是别的游戏（`GetForegroundWindow`）。

## 下一步（建议）
执行 Agent 领取 T-M1-08，完成后移入待审查；高级模型审查后 M1 只剩 T-M1-09（需用户配合：终端里提供评测 Key + 亲自试玩）。
