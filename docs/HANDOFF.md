# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：高级模型（审查 T-M1-00、T-M1-02、T-M1-03，解锁 T-M1-04）

## 本次完成
1. 独立审查 T-M1-00（`8f9481d`）、T-M1-02（`7c9cc41`）、T-M1-03（`43606b8`）：文件范围、公共签名（`javap`）、依赖边界、行为与测试抽查均符合任务；全量离线测试重跑 **29 组全部通过**。
2. T-M1-03 模板用脚本与任务文件比对逐字一致；YAML 提示与 Java 输出逐字一致；`promptfoo validate config` 通过、echo 试跑断言可执行无错误。
3. `docs/REVIEW.md`：M1 审查新增三条结论；R-005、R-006 结案；R-007 部分处理（`promise.parse` 评测配置模型已改为 `deepseek-v4-flash`，实跑仍待 T-M1-09）。`docs/STATUS.md`：三个任务移入已完成，T-M1-04 进入“待开始”。
4. 上一执行段（T-M1-01 → 03）均按任务拿锁、单提交、finish 回执（revision 76–80），本次审查提交为 revision 81。

## 当前状态
- 已完成：M0 全部 + T-M1-00/01/02/03；待开始：**T-M1-04**；等待：T-M1-05..09。
- 代码：`src/main/java/com/miao/maidtools/promise/` 已有 PromiseBook、PromiseWorld、PromisePredicates、PromiseMemo、PromiseText、PromiseIntent、PromisePrompts；尚无任何主包挂钩（聊天入口、tick、指令均未接入）。
- 离线测试 29 组；部署仍是 `EB3D50FB…`（未部署任何 M1 代码）；游戏未启动；世界无变化。

## T-M1-04 执行提示
- 需新增主包 `PromiseBridge.java` 与 `promise/PromiseSense.java`、`PromiseIntake.java`、`PromiseCommands.java`，并改动 `RemoteMaidChat`、`mixin/GuideChatMixin`、`MaidAiToolsMod`、`MaidHelp`、`client/MaidCompletions`（只加一行/数行挂钩）。
- 注意 `PromiseBridge` 需要调用主包的包内可见静态方法（`LifeJournal.root`、`Interests.bond`、`GrowthChanges.record`、`LifeEvents.bubble`、`MaidActionManager.chosen` 等），它必须在主包 `com.miao.maidtools` 中。
- `Interpret` 需要物品显示名→ID 映射：建议首次调用时遍历 `BuiltInRegistries.ITEM` 建缓存（显示名用 `getDescription().getString()`，未知返回空）。
- 实机测试需部署、启动 DEV02/MAIDTEST、真实模型调用约 5–8 次 P0；测试后写清世界变化与部署哈希，并恢复配置。
- 审查通过后方可推进 T-M1-05。

## 下一步（建议）
执行 Agent 领取 T-M1-04；完成后移入待审查，等高级模型审查并解锁 T-M1-05。
