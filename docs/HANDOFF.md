# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：执行 Agent（T-M1-06 兑现后的解读与余韵，含部署与实机）

## 本次完成（T-M1-06）
1. `promise/PromisePrompts` 新增 `REFLECT_V1`（`line|echo|ref`：line text≤40、echo ∈ RECALL/PROPOSE_AGAIN/KEEPSAKE/QUIET、ref）与 `reflectV1(maidName, persona, facts, giftPromise)`：首行“你是<名>。角色设定（节选）：<role>”，接 `facts.render()`，逐字使用任务模板（赠物约定在 echo 行插入 `KEEPSAKE（把这件东西当作约定的信物）、`）；超 1800 码点先按超出量截短角色，再硬截断兜底；null 安全。
2. 新增 `promise/PromiseReflect`：
   - `start(ownerOrNull, maid, p, described)`：FactSheet = e1“和主人说好<描述>，现在做到了” + 最多 5 条 `PromiseBridge.recentMemories`（超长时从末尾减记忆直至提示 ≤1800）；`allowName` 女仆名、“主人”、赠物的物品显示名以及整份 watchlist（同主人女仆名+宠物名）；watchlist 另加固定贵重物品名（钻石、下界合金、附魔金苹果、金苹果、绿宝石、鞘翅、不死图腾、信标）。以 `P1_REACTION`、kind `promise.reflect`、超时 `LLM_TIMEOUT_SECONDS×20` 经 `LlmGateway.submit` 发送；`submit` 返回 false（关闭/预算/去重）直接兜底。
   - 回调（服务端线程）：重查主人在线、`MaidRegistry.liveEntity` 重查女仆且存活、属于主人；`FactGuard.check(facts, parsed, [line], [ref], watchlist)` 不通过 → `LlmGateway.reportGuardFailure("promise.reflect")` + 兜底；非赠物选 KEEPSAKE 改为 QUIET；INFO `promise reflected maid=… thread=… echo=… line=…`。
   - 兜底：`PromiseText.keptLine(category)` 为台词；GIVE_ITEM→KEEPSAKE，其他→QUIET；INFO `promise reflect fallback …`。
   - `applyAfterglow`：RECALL/PROPOSE_AGAIN → `PromiseMemo.addEcho`；KEEPSAKE → `addEcho` + `PromiseBridge.journal(m,"约定信物",物品名)`；QUIET → `PromiseBridge.gesture(m, owner, "摇尾巴")`（异常/失败忽略）；无论哪种都写变化账本 `约定 · <描述> · 余韵：想起/想再约/信物/满足`（原因“兑现后的余韵”，tone note）。**不改任何关系/喜恶数值**。
   - `showOrQueue`：先试 `PromiseBridge.bubble`；失败（被占用/静默/不可用）进入待显示队列，最多 8 条、每条最多重试 600 tick（`server.getTickCount()`），过期丢弃；不在聊天栏重复。
   - `tick(server)`（由 `PromiseLoop.tick` 每 20 tick 调用）：先重试待显示气泡，再对每个已加载女仆检查 RECALL——主人同维度在线、有 `promiseMemo` 且有 RECALL 回响、`PromiseBridge.calmNear(maid, owner, 10)`、`world.together()`、某个回响条件当前 `holds` 且 `PromiseMemo.recallReady` 就绪 → 取最早一条，气泡 `PromiseText.recallLine(condition, 描述)` 成功后 `usedRecall` + 变化账本“约定 · 想起” + INFO `promise recalled …`；气泡失败则下次再试。本地文本，不调模型。
   - `reset()` 清空待显示队列。
3. 接线：`PromiseLoop.kept` 中本地气泡改为 `PromiseReflect.start(...)`（日志、关系、账本不变）；`PromiseLoop.tick` 末尾调用 `PromiseReflect.tick(server)`；`PromiseIntake.reset` 加一行 `PromiseReflect.reset()`。未改主包文件。
4. 测试：`PromiseIntentCheck` 91 → **112 断言**（新增 reflectV1 与独立书写的任务模板逐字比对（非赠物/赠物）、KEEPSAKE 开关、null/空白、1800 上限、角色保留、REFLECT_V1 正反例、围栏输出等）。
5. 评测：`llm-eval/promise.reflect/promptfooconfig.yaml`（12 条：四类约定、有无旧事、诱导编造的旧事；`{{facts}}`/`{{keepsake}}` 等变量由 per-test `vars` 提供，defaultTest 固定 persona）；断言模拟 Schema + ref 存在 + line 中数字须在事实里出现 + 非赠物不得选 KEEPSAKE。`promptfoo validate config` 通过；YAML 提示与 Java `reflectV1` 输出（非赠物/赠物各一例）经脚本逐字比对一致；临时 echo provider 试跑 0 执行错误。`llm-eval/README.md` 对应关系表与 `docs/REVIEW.md` M1 模型评测表已加 `promise.reflect` 行（模型实测：未评测，无评测 Key）。

## 构建、部署
- `build.ps1`：166 源成功；`check-offline.ps1`：29 组全部通过。
- 部署：安装 SHA256 `C4289E494F9FDF99027376548DD10F2469570BBC5974773F0F012A1C6CE3764A`；上一版备份 `mods\maid_ai_tools-1.8.0.jar.20261217-150349.bak`（`4CBD29BC…`）。

## 实机证据（DEV02 / MAIDTEST，15:05–15:10，日志摘录 `T-M1-06-session.log.txt`）
- DO_TOGETHER 雨天兑现（thread=9）：`/weather clear` → “下次下雨陪你看雨” → 确认 → `/weather rain` → 30.3 秒 `promise kept … thread=9 … bonded=false`（当日该类已记过关系）→ 1.75 秒后 `promise reflected maid=cc79d3de-… thread=9 echo=RECALL line=主人，我们说好一起看雨，现在真的实现啦，我会记住这一刻～`（模型台词，通过 Schema 与 FactGuard）→ 6.25 秒后 `promise recalled … thread=9 category=DO_TOGETHER`（RECALL 气泡 + 账本“想起”）。
- `---AI统计`（15:06:59 与 15:10:37）网关行：`promise.parse 发送6 成功6 …；promise.reflect 发送6 成功6 格式失败0 校验失败0 超时0 错误0 缓存0 预算拒绝0 去重拒绝0`。
- 气泡截图：`T-M1-06-b-bubble.png` —— 新春酒狐头顶气泡显示模型台词“主人，苹果收到啦，约定实现啦，酒狐好开心！”（thread=10，echo=QUIET）。`T-M1-06-a-bubble.png` 抓拍瞬间她头顶是另一女仆/系统的“又见面啦，猫！”，其台词当时因气泡占用进入重试队列，未单独截到。
- 赠物约定系列（每次 1 次 P1，共 6 次）：thread=10 苹果 → `echo=QUIET`（line 见上）；thread=11 面包 → `echo=RECALL`；thread=12 蛋糕 → `echo=RECALL`；thread=13 曲奇 → `echo=RECALL`；**thread=14 钻石 → `echo=KEEPSAKE`，line=主人带来的钻石，酒狐会好好收着当信物～**。前四次模型未选 KEEPSAKE（任务允许“如实写明实际余韵”），第 5 次赠物（话题为“当作我们的信物”）选中。
- KEEPSAKE 证据：`---回忆 珍藏 新春酒狐` → `[CHAT] [远程女仆] [新春酒狐] 重要度80 · 刚才，主人送的钻石，是我们约定的信物。`；手账“记忆”页截图 `T-M1-06-c-memory.png` 顶部三条：`重要度 97 · 心愿实现`、`重要度 80 · 约定信物 · 主人送的钻石，是我们约定的信物`、`重要度 72 · 约定兑现 · 主人带一份钻石给我`。`T-M1-06-d-changes.png` 为变化页顶部的其他条目（余韵账本在更下方，未滚动截到）。
- 其他观察：thread=11/12/13 的 RECALL 回响在同为雨天的时段内没有触发 `promise recalled`（她刚兑现后气泡/聊天较频繁，`calmNear` 要求无气泡，随后 15:10:33 已 `/weather clear`）；thread=9 的 RECALL 已验证。`/weather clear` 已恢复晴天。全程无 `com.miao` 异常/ERROR，游戏已退出。

## 偏差 / 未测
- KEEPSAKE 需要模型主动选择（或走兜底），前 4 次赠物模型选了 QUIET/RECALL，第 5 次才选中；兜底路径（未发送/超时/校验失败→GIVE_ITEM 得 KEEPSAKE）只有代码与离线 Schema 断言，未在实机触发。
- 气泡“占用重试队列”只在实机间接体现（thread=9 的台词气泡被占后由 RECALL 接替；thread=10 正常显示），600 tick 过期丢弃未单独计时验证。
- 非赠物选 KEEPSAKE→QUIET 的修正分支实机未触发（模型未在非赠物选 KEEPSAKE），仅代码核对。
- **流程偏差**：上一轮 T-M1-05 的部署与实机完成后，`docs/REVIEW.md` M1 小节曾被误加了“待审查”占位；执行 Agent 已在提交前自行移除，未入库。

## 世界状态变化
- 天气：15:06:12 设雨，15:10:33 恢复晴天。
- 物品：玩家分别用命令在快捷栏第 9 格生成 苹果、面包、蛋糕、曲奇、钻石 各 1 并 `---赠礼` 给新春酒狐（她背包各 +1）；她多次触发既有关联回礼（口粮）给玩家；快捷栏第 9 格现已空。
- 约定：thread=9..14 均已兑现（KEPT）；thread=9/11/12/13 带 RECALL 回响（9 已用一次），thread=14 带 KEEPSAKE 回响；`promiseMemo`/珍藏新增“约定信物：钻石”（重要度 80）。active 为空，`next=15`。主人关系/喜恶未因余韵变化（仅 kept 的既有记录与她的回礼/献上等）。
- 玩家位置约 `-633, 70, -1666`（入档位置）；游戏内第 72 天。实例 `screenshots\` 新增 4 张 F2 截图（已复制为 `T-M1-06-*.png`）。

## 下一步（建议）
高级模型审查 T-M1-06（提交 `T-M1-06: promise reflection and afterglow`），通过后 T-M1-07（女仆主动提议，可借 PROPOSE_AGAIN）与 T-M1-08 可做；T-M1-09 仍需用户提供评测 Key。
