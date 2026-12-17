# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：执行 Agent（T-M1-02 兑现谓词与附属记忆）

## 本次完成（T-M1-02）
1. 新增 `promise/PromiseWorld`（record：weather/timeOfDay/together/ownerDistance/siteKey）。
2. 新增 `promise/PromisePredicates`：`timeOf` 对 24000 取非负模（负数正确；[22500,24000)∪[0,1000)=dawn，[1000,11500)=day，[11500,13500)=dusk，[13500,22500)=night）；`holds`（weather/time/place 与快照相等，place 要求 siteKey 非空，item/return 恒 false，null 安全）；`delta`（DO_TOGETHER：holds 且 together → intervalTicks；GO_PLACE：holds → 1；WAIT_RETURN：progress 0 且距离 ≥64 → 1，progress 1 且距离 ≤8 → 1，其余 0；GIVE_ITEM 恒 0；intervalTicks≤0 → 0）。
3. 新增 `promise/PromiseMemo`（`book.promiseMemo = {v:1, bonded, declined, proposedDay, echoes[], mentions(IntArray), renewThread, renewUntil}`）：`markBonded` 每类别每游戏日一次；`declined`/`declineCooling` 24000 tick 冷却；`markProposed` 每日一次；`addEcho`（QUIET 不存；RECALL now+720000、PROPOSE_AGAIN now+72000、KEEPSAKE Long.MAX_VALUE；同 threadId+echo 覆盖并保留原 createdAt；KEEPSAKE 上限 4 删最旧 KEEPSAKE，总数上限 8 先删最旧非 KEEPSAKE）；`echoes` 过滤 `until > now`；`recallReady` 精确匹配条件、最早一条、`lastUsed==0 || now-lastUsed ≥ 24000`；`usedRecall`；`weight`（有效 PROPOSE_AGAIN → 2）；`lapsed`/`nextMention`/`mentioned`（队列 6、去重、出队并开 1200 tick 续约窗口）/`renewable`/`clearRenew`。缺键=默认值；损坏 echo 跳过；`v>1` 只读；所有写操作对 null book 安全；长整型加法饱和。
4. 新增测试：`PromisePredicateCheck`（**35 断言**）、`PromiseMemoCheck`（**65 断言**，含 1000 次 delta+recallReady 6.9ms ≤20ms 与 NbtIo 往返）。未修改任何已有文件。

## 验证
- `build.ps1`：157 源通过；两个新 Check 单独通过；全量 **28 组全部通过**（退出码 0，无异常）。
- `promise` 包新类仅 import `java.*` 与 `net.minecraft.nbt.*`；`javap` 核对 `PromiseWorld` 组件与 `PromisePredicates` 三个静态方法签名同 ARCHITECTURE §4.4；`PromiseMemo` 签名与 §4.4 列表一致。
- 未部署（纯逻辑）；游戏未启动。

## 未完成 / 注意
- 待高级模型审查：T-M1-00（`8f9481d`）、T-M1-02（本任务提交）。
- T-M1-03 已可领取（依赖 T-M1-01 已通过）；T-M1-04 等待 T-M1-02 审查与 T-M1-03。
- REVIEW M1 契约 §4.5/§4.6 仍写 PromiseReflect 使用 `PromiseMemo.recallReady` 等，签名已按 §4.4 实现。

## 下一步（建议）
- 高级模型审查 T-M1-00 与 T-M1-02 并结案 R-005/R-006；执行 Agent 做 T-M1-03。

## 世界状态
未启动游戏，世界无变化（玩家约 -635.9,70,-1668，第 71 天；`lifeAI=true`；部署 `EB3D50FB…` 未变）。
