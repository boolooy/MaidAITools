# M1 实机全流程脚本（约定原型）

> 用途：在 DEV02 / MAIDTEST 一次连续会话里走完“约定”闭环，取得 GDD §3.6 “零编造的完整闭环”证据。执行记录写入 `M1-results.md`。
> 日志行以 `logs/latest.log` 为准；截图用游戏内 F2（存实例 `screenshots\`），复制为 `%LOCALAPPDATA%\Temp\opencode\M1-S*.png`。

## 前置条件

1. 已部署含 T-M1-04..08 的 `maid_ai_tools-1.8.0.jar`（记录 SHA256）；`config/maid_ai_tools-common.toml` 中 `lifeAI = true`。
2. 进入 MAIDTEST，HUD 可见（必要时 F1）；主人与新春酒狐同处干燥平地，`---新春酒狐 过来` 使她在 4 格内。
3. `/weather clear`；`---约定 新春酒狐` 显示“现在没有约定。”（如有，用 `---约定 取消 N` 清理）。
4. 记录 `---习惯 主人关系 新春酒狐` 的起始数值。

## 步骤

| # | 操作 | 期望（日志 / 聊天） | 截图 |
|---|---|---|---|
| S1 | `--新春酒狐 下次下雨陪你看雨` | INFO `promise proposed maid=… thread=N category=DO_TOGETHER cond=weather:rain days=3`；`[CHAT] [远程女仆] [新春酒狐] 那我们说好了：下雨时一起看雨（3天内）？回复 ---约定+ 确认，---约定- 取消。`；她原本的 AI 回复照常 | — |
| S2 | `---约定+` | INFO `promise confirmed … thread=N`；`[CHAT] … 约定成立：下雨时一起看雨（3天内）。` | — |
| S3 | `/weather rain`，两人 10 格内待约 30 秒 | INFO `promise kept … thread=N category=DO_TOGETHER`；随后 `promise reflected … echo=<余韵> line=<台词>`（或 `promise reflect fallback`） | `M1-S3-reflect.png`（气泡） |
| S4 | 继续在雨中同处，不说话 | 若 S3 余韵为 RECALL：INFO `promise recalled … thread=N`（气泡 `PromiseText.recallLine`）；否则记录实际余韵与对应行为 | — |
| S5 | `/weather clear`；手持苹果；`--新春酒狐 明天带一个苹果给你` → `---约定+` → `---赠礼 新春酒狐` | `promise proposed … GIVE_ITEM cond=item:minecraft:apple` → `confirmed` → `[CHAT] 新春酒狐 已收到 苹果 ×1。` + `promise kept … GIVE_ITEM` + `promise reflected …`；若余韵 KEEPSAKE：`---回忆 珍藏 新春酒狐` 可见“约定信物” | — |
| S6 | `--新春酒狐 等我回来` → `---约定+ 新春酒狐`（同场其他女仆可能同时有待确认提议，须带名字） → `/maidtools promise lapse 新春酒狐` → 原地等待 → `---约定+` → `---约定 取消 <续约编号>` | `promise lapsed` 与 `已将 新春酒狐 的 1 条进行中约定处理为落空（不扣关系）。`；`promise mentioned` 与提及聊天行“…想续约的话回复 ---约定+。”；`promise renewed … previous=…` 与 `续约成立：等主人回来（3天内）。`；`已取消约定 #…。` | — |
| S7 | `/time add 24000` 后用 `/time add` 把当天时间推过她的开口时刻（`PromiseCandidates.dailyOffset`），在 8 格内空闲等待 | INFO `promise offered … thread=M` 与 `[CHAT] [新春酒狐] <邀请>（约定：<描述>（3天内）。回复 ---约定+ 答应，---约定- 婉拒）`；随后 `---约定-` → `promise declined …` + “好的，这次就不约了。” | `M1-S7-offer.png` |
| S8 | `---手账 新春酒狐` → `6`（近况）→ 点击右侧滚动条到底 | 近况页出现“进行中的约定 / 约定信物 / 最近的约定”区块，文本与上面步骤一致 | `M1-S8-handbook.png` |
| S9 | `---手账 新春酒狐` → `7`（变化） | 有“约定 · … · 兑现 · 主人说到做到”“主人关系 · …（约定兑现）”“约定 · … · 落空 · 没赶上，不扣关系”“约定 · … · 婉拒 · 主人很坦白地拒绝了（不扣关系）”等条目 | `M1-S9-changes.png` |
| S10 | `---习惯 主人关系 新春酒狐`；`---AI统计` | 关系增加只来自兑现（落空/婉拒/取消不扣）；`---AI统计` 第二行“网关：”显示 `promise.parse`/`promise.reflect`/`promise.propose` 的发送与成功数 | — |

## 编造检查方法

对每条 `promise reflected … line=` 与 `promise offered` 聊天里的邀请：逐个检查其中出现的人名、物品名、地点、数字是否出自本次约定的描述、她的近期记忆或候选描述；出现事实外的名词或数字即记为“编造”。程序侧 FactGuard 已拦截数字/编号/观察名单名词；人工检查补充语义层面的虚构（例如声称发生过并未发生的事）。

## R-008（安静陪伴跨日不重复）

`/time` 只改变昼夜（dayTime），不推进 `gameTime`；安静陪伴的冷却按 `gameTime` 计 24000 tick（约 20 分钟现实时间），无法用命令快进。本脚本只记录会话期间变化页中“安静陪伴”条目的出现次数与时间；完整的跨日复验需要连续约 20 分钟的空闲同处，作为试玩时的观察项。
