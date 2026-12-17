# T-M1-01 约定数据模型（纯逻辑）

| 项 | 内容 |
|---|---|
| 里程碑 | M1 |
| 前置依赖 | 无（可与 M0 并行） |
| 预计规模 | 新增 6 个文件，约 300 行代码 + 250 行测试 |
| 允许修改的文件 | 新增 `promise/PromiseCategory.java`、`promise/PromiseState.java`、`promise/PromiseParty.java`、`promise/PromiseCondition.java`、`promise/Promise.java`、`promise/PromiseBook.java`、`src/test/java/com/miao/maidtools/PromiseCheck.java` |

## 目标
实现约定的状态机与存储，使之后的识别、兑现、解读任务只需调用 `PromiseBook`。

> 2026-12-17 高级模型修订（M0 审查后、开工前）：地点条件改为“地点键”；新增 `threshold`；`resolve` 允许 PROPOSED→CANCELLED。以 `ARCHITECTURE.md §4.3` 为准。

## 必读文档
- `docs/GDD.md` §3.2、§3.3、§6.4
- `docs/ARCHITECTURE.md` §3、§3.1、§4.3
- `docs/adr/ADR-0007-save-versioning.md`

## 接口契约
严格实现 `ARCHITECTURE.md §4.3`。

## 必须满足的行为
1. `PromiseCondition.parse`：`weather` ∈ {rain, snow, clear}；`time` ∈ {dawn, dusk, night}；`place` 为地点键（`^\d{1,19}$` 且能解析为非负 long，即 `book.sites[i].time`）；`item` 匹配 `^[a-z0-9_.-]+:[a-z0-9_/.-]+$`；`return` 的值必须为 `-`。其他返回 empty。
2. `fits`：DO_TOGETHER↔weather/time；GO_PLACE↔place；GIVE_ITEM↔item；WAIT_RETURN↔return。
3. `propose`：
   - 条件不 `fits` 类别 → empty。
   - 进行中（PROPOSED+ACTIVE）已达 6 → empty。
   - 已存在 PROPOSED → 旧的转 CANCELLED（进入历史）。
   - `days` 夹到 1–7；`deadline = now + days*24000`。
   - `activeFrom = (category==DO_TOGETHER && conditionTrueNow) ? now+1200 : now`。
   - `threadId` 取 `book.promises.next`（从 1 起），之后自增；同一 book 内永不复用。
   - 状态 PROPOSED，`progressTicks=0`，`resolvedAt=0`。
4. `confirm`：仅 PROPOSED 且 `now ≤ createdAt+1200` → ACTIVE，返回 true；超时的 PROPOSED 转 CANCELLED 并返回 false。
5. `decline`：PROPOSED → DECLINED（进入历史），返回 true；否则 false。
6. `addProgress`：仅 ACTIVE 且 `now ≥ activeFrom` 时累加；返回是否达到 `threshold(category)`（DO_TOGETHER 600，WAIT_RETURN 2，其余 1）。达到阈值不自动结算。
7. `resolve`：ACTIVE → KEPT/LAPSED/CANCELLED；PROPOSED → CANCELLED（用于“同一主人只允许 1 条待确认”时撤掉其他女仆的待确认）；其他组合返回 false。写 `resolvedAt`，移入历史。
8. `expire`：ACTIVE 且 `now > deadline` → LAPSED；PROPOSED 且 `now > createdAt+1200` → CANCELLED；返回这些条目（已更新状态）。
9. 历史上限 24，超出删除最旧；进行中上限 6。
10. 存储格式：`book.promises = {v:1, next, active:[...], history:[...]}`；字段名与 record 组件同名；枚举存 `name()`；条件存 `condType`、`condValue`。
11. 读取：无 `promises` 键 → 空列表；某条字段非法（未知枚举、缺字段）→ 跳过该条，不影响其他；`v > 1` → 读取但所有写操作返回 false/empty（只读保护）。

## 明确禁止
1. 依赖 `EntityMaid`、服务器、TLM 或 `MaidConfig`（只允许 `net.minecraft.nbt.*`）。
2. 修改个人日志的其他键。
3. 修改已有文件。

## 边界情况
1. `now` 回退（读档时间早于记录）：不崩溃；`expire` 不触发。
2. 连续 30 次 propose+resolve：历史保持 24，`next` 单调递增。
3. NBT 往返（写出→`NbtIo.write/read`→读回）结果一致。

## 性能要求
所有操作 O(进行中+历史) ≤30 条；单次 ≤0.05 ms。

## 验收标准
1. `PromiseCheck` ≥35 个断言，覆盖行为 1–11、边界 1–3。
2. 构建与全部离线测试通过；提交 `T-M1-01: promise model and PromiseBook`。

## 测试方法
同 T-M0-02（测试在包 `com.miao.maidtools`，import `com.miao.maidtools.promise.*`）。

## 完成后文档更新
- `docs/STATUS.md`、`docs/HANDOFF.md`。