# T-M1-02 兑现谓词与约定附属记忆（纯逻辑）

| 项 | 内容 |
|---|---|
| 里程碑 | M1 |
| 前置依赖 | T-M1-01 |
| 预计规模 | 新增 3 个类约 280 行 + 2 个 Check 约 300 行 |
| 允许修改的文件 | 新增 `promise/PromiseWorld.java`、`promise/PromisePredicates.java`、`promise/PromiseMemo.java`、`src/test/java/com/miao/maidtools/PromisePredicateCheck.java`、`src/test/java/com/miao/maidtools/PromiseMemoCheck.java` |

## 目标
把“条件是否成立、该累加多少进度”和“兑现后的余韵、婉拒冷却、落空提及、续约窗口”做成不依赖实体的纯逻辑，供 T-M1-04/05/06 调用，并为导演层复用。

## 必读文档
- `docs/GDD.md` §3.2–§3.5、§6.4
- `docs/ARCHITECTURE.md` §3.1、§4.3、§4.4
- `docs/adr/ADR-0007-save-versioning.md`

## 接口契约
严格实现 `ARCHITECTURE.md §4.4`。

## 必须满足的行为
PromisePredicates：
1. `timeOf` 按 §4.4 的区间返回；输入先对 24000 取非负模（负数 dayTime 也正确）。
2. `holds`：weather/time 与快照字段相等；place 的值与 `siteKey` 相等且 `siteKey` 非空；item、return 恒 false；null 安全（null → false）。
3. `delta` 按 §4.4 注释逐条实现；`intervalTicks` ≤0 时返回 0。

PromiseMemo（存 `book.promiseMemo`，字段名自定但必须写入 `v:1`）：
4. `markBonded`：同一类别同一 `day` 第二次返回 false；新的一天返回 true。
5. `declined`/`declineCooling`：冷却 24000 tick；到期后 false；不同类别互不影响。
6. `markProposed`：同一 `day` 只返回一次 true。
7. `addEcho`：QUIET 不存；RECALL until=now+720000；PROPOSE_AGAIN until=now+72000；KEEPSAKE until=Long.MAX_VALUE；同一 threadId 重复添加同一 Echo 时覆盖不重复。
8. 上限：KEEPSAKE 超过 4 删最旧 KEEPSAKE；总数超过 8 先删最旧的非 KEEPSAKE。
9. `echoes` 只返回 `until > now` 的条目；`recallReady` 只返回条件与参数完全相同（type、value 均相等）、Echo=RECALL、未过期、且 `lastUsed==0 || now-lastUsed ≥ 24000` 的最早一条；`usedRecall` 更新 `lastUsed`。
10. `weight`：该类别存在有效 PROPOSE_AGAIN → 2，否则 1。
11. 落空提及：`lapsed` 入队（去重，最多 6，超出丢最旧）；`nextMention` 返回队首；`mentioned` 出队并设续约窗口 `{thread, until=now+1200}`；`renewable` 在窗口内返回 thread；`clearRenew` 清除。
12. 读写容错：无 `promiseMemo` 键 → 全部默认值；单条 echo 字段非法 → 跳过该条；`v>1` → 读取可用，所有写操作不改动 NBT（返回 false 或无效果）。

## 明确禁止
1. 依赖实体、服务器、TLM、`MaidConfig`（只允许 `net.minecraft.nbt.*` 与 `promise` 包内类）。
2. 修改 `PromiseBook` 或 book 中除 `promiseMemo` 以外的键。
3. 修改已有文件。

## 边界情况
1. `now` 回退：冷却与窗口判断不崩溃（按数值比较即可），不产生负数 until。
2. DO_TOGETHER 在条件成立但 `together=false` 时 delta=0。
3. WAIT_RETURN：主人离线（`ownerDistance=+∞`）记为离开；`progressTicks==1` 时主人仍在 64 格外 → 0。
4. NBT 往返（`NbtIo` 写出读回）后 echoes、冷却、队列一致。

## 性能要求
所有操作 ≤30 条数据，单次 ≤0.05 ms；Check 中 1000 次 `delta`+`recallReady` 总计 ≤20 ms。

## 验收标准
1. `PromisePredicateCheck` ≥20 断言、`PromiseMemoCheck` ≥30 断言，覆盖行为 1–12 与边界 1–4。
2. 构建与全部离线测试通过；提交 `T-M1-02: promise predicates and memo`。

## 测试方法
同 T-M0-02（测试在包 `com.miao.maidtools`，import `com.miao.maidtools.promise.*`）。`check-offline.ps1 -Only PromisePredicateCheck`、`-Only PromiseMemoCheck`，再全量。

## 完成后文档更新
- `docs/STATUS.md`、`docs/HANDOFF.md`。
