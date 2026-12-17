# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：执行 Agent（T-M1-01 约定数据模型）

## 本次完成（T-M1-01）
1. 新增 `promise/PromiseCategory`（DO_TOGETHER/GO_PLACE/GIVE_ITEM/WAIT_RETURN）、`PromiseState`（PROPOSED/ACTIVE/KEPT/LAPSED/DECLINED/CANCELLED）、`PromiseParty`（OWNER/MAID）。
2. 新增 `promise/PromiseCondition`：`parse` 校验 weather(rain|snow|clear)、time(dawn|dusk|night)、place（地点键 `^\d{1,19}$` 且非负 long）、item（`^[a-z0-9_.-]+:[a-z0-9_/.-]+$`）、return 仅 `-`；`fits` 按契约映射。
3. 新增 `promise/Promise` record，字段与顺序同 ARCHITECTURE §4.3。
4. 新增 `promise/PromiseBook`（272 行）：`active/history/threshold/propose/confirm/decline/addProgress/resolve/expire`。每次操作从 `book.promises` 读取（无效条目逐条跳过）、改动后整块写回 `{v:1, next, active, history}`，不触碰 book 其他键。
   - `propose`：不 fits/只读/已满 6 条 → empty；已有 PROPOSED 转 CANCELLED 入历史（resolvedAt=now）；days 夹 1–7；`activeFrom = now+1200` 仅用于 DO_TOGETHER 且 conditionTrueNow；threadId = `max(next, 历史最大 id+1, 1)` 后自增。
   - `confirm`：`now ≤ createdAt+1200` 才 ACTIVE，超时转 CANCELLED 入历史并返回 false。
   - `decline`：仅 PROPOSED → DECLINED。`addProgress`：仅 ACTIVE 且 `now ≥ activeFrom`、ticks>0，进度封顶在阈值，返回是否达到阈值，不自动结算。`resolve`：ACTIVE→KEPT/LAPSED/CANCELLED，PROPOSED 仅→CANCELLED，其余 false。`expire`：`now > deadline` 的 ACTIVE→LAPSED，`now > createdAt+1200` 的 PROPOSED→CANCELLED，返回本次变更条目；历史超 24 从头部删最旧。
   - `v > 1`：读取照常，所有写操作返回 false/empty 且 NBT 一字不改。时间回退（now 小于记录）不触发过期、不崩溃。长整型加法饱和防溢出。
5. 新增 `src/test/java/com/miao/maidtools/PromiseCheck.java`：**190 断言**，覆盖行为 1–11、边界 1–3 及性能（1000 次混合操作平均 0.033–0.048 ms/次，断言 <0.05 ms）。

## 验证
- `build.ps1`：154 个源编译成功（139 基线 + M0 新增 9 + promise 6）。
- `check-offline.ps1 -Only PromiseCheck`：`PromiseBook: 190 assertions passed; … 1000 ops avg 0.0327 ms`。
- `check-offline.ps1` 全量：**26 组全部通过**（原 25 组 + PromiseCheck）。
- `javap` 核对公共签名与 ARCHITECTURE §4.3/§4.4 一致；`promise` 包仅 import `java.*` 与 `net.minecraft.nbt.*`（grep 无其他 import）。
- 纯逻辑，未部署；游戏未启动。

## 未完成 / 注意
- T-M1-01 待高级模型审查；T-M1-02/T-M1-03 依赖其在 STATUS 中标记“等待 T-M1-01”。T-M1-00 可随时领取（纯逻辑，与 M1-01 无依赖）。
- 测试中发现的既定语义：同一 book 同时只保留 1 条 PROPOSED（后一次 propose 会取消前一次）——符合 GDD“同一主人同时只允许 1 条待确认”。
- `next` 的计算做了保守处理：即使存档里的 next 偏小，也不会复用已有 threadId。

## 下一步（建议）
1. 高级模型审查 T-M1-01（提交 `T-M1-01: promise model and PromiseBook`），通过后在 STATUS 解锁 T-M1-02、T-M1-03。
2. 执行 Agent 可先做 T-M1-00（FactGuard 加固，无依赖）。

## 世界状态
未启动游戏，世界无变化（承接上次：玩家约 -635.9,70,-1668，第 71 天；`lifeAI=true`；部署 `EB3D50FB…` 未变）。
