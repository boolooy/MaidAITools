# T-M1-08 手账“约定”区块、帮助与补全收尾（胶水 + 实机）

| 项 | 内容 |
|---|---|
| 里程碑 | M1 |
| 前置依赖 | T-M1-05（可在 T-M1-06/07 之后做，以便显示余韵与信物） |
| 预计规模 | 新增 1 个类约 120 行；`GrowthHandbook` 约 3 行；帮助/补全若干行 |
| 允许修改的文件 | 新增 `promise/PromiseHandbook.java`；修改 `GrowthHandbook.java`（`build` 中近况页加一行循环调用 `addBlock`）、`MaidHelp.java`、`client/MaidCompletions.java` |

## 目标
玩家打开 `---手账 女仆名` 的“近况”页，能看到进行中的约定、约定信物和最近的约定结果，并能看出“为什么”。帮助与补全覆盖全部约定指令。

## 必读文档
- `docs/GDD.md` §3.1、§3.4
- `docs/ARCHITECTURE.md` §4.3–§4.5、§6

## 接口契约
`PromiseHandbook.blocks(CompoundTag book, long now) → java.util.List<String[]>`，每个元素为 `{title, body, tone}`（tone ∈ good/note/bad，与手账现有区块一致）；`GrowthHandbook.build` 在近况页末尾按顺序加入这些区块（通过已有 `addBlock`）。

## 必须满足的行为
1. 区块“进行中的约定”：每条一行 `#N 描述（剩N天｜待确认｜进度xx%）`；DO_TOGETHER 显示进度百分比（progress/600）；WAIT_RETURN 显示“等主人回来（已出发）”或“等主人出发”；无约定时不显示此区块。
2. 区块“约定信物”：KEEPSAKE 余韵的物品名与兑现日期（“第N天”）；无则不显示。
3. 区块“最近的约定”：历史最近 5 条 `描述 · 兑现/落空/婉拒/取消/过期未确认`；兑现条目若有余韵，附“· 想起/想再约/信物/满足”。
4. 文本全部来自 `PromiseText` 与程序枚举，不含坐标、UUID、模型原文；每块 ≤12 行。
5. 不新增网络载荷，不改客户端界面类；手账大小沿用现有上限检查。
6. `MaidHelp`：一条完整说明（怎么约、确认/婉拒、查看/历史/取消、续约、她会主动提议、落空不扣分）；`client/MaidCompletions`：覆盖 `---约定`、`---约定+`、`---约定-`、`---约定 取消`、`---约定 历史`，以及 `/maidtools promise lapse`（OP）。

## 明确禁止
1. 新增手账页或修改 `client/HandbookScreen`、网络载荷。
2. 在手账中展示模型生成的台词。

## 边界情况
1. 旧档（无 `promises`/`promiseMemo`）打开手账不报错，不显示约定区块。
2. `v>1` 的未来存档：显示“约定数据来自更新的版本，只读”一行。

## 性能要求
`blocks` ≤0.2 ms。

## 验收标准
1. 若 `PromiseHandbook` 为纯逻辑（只依赖 NBT 与 promise 包）→ 新增 `PromiseHandbookCheck` ≥12 断言（区块存在性、行格式、上限、旧档、v>1）。
2. 构建与全部离线测试通过；部署并记录哈希。
3. 实机：近况页截图显示进行中约定与最近结果（`T-M1-08-handbook.png`）；`/--help` 中可见约定说明（截图或 `[CHAT]` 行）；输入 `---约定` 后 Tab 补全可见（截图）。
4. 提交 `T-M1-08: promise handbook section, help and completions`。

## 完成后文档更新
- `docs/STATUS.md`、`docs/HANDOFF.md`。
