# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：高级模型（M0 审查与关闭；M1 任务拆分）

## 本次完成
1. **M0 独立审查**：重新构建并运行全部离线测试（25 组通过）；审查 T-M0-01、T-M0-03、T-M0-06，复核执行 Agent 自审的 T-M0-02/04/05。全部通过，M0 关闭。结论与依据见 `docs/REVIEW.md` “高级模型独立复核与 M0 关闭”。
2. 新登记问题：R-005（全角数字绕过 FactGuard）、R-006（长名覆盖短名过宽）→ T-M1-00；R-007（评测模型与游戏不一致且未实跑）→ T-M1-09；R-008（安静陪伴跨日未复验）→ T-M1-09 顺带。
3. **M1 契约**（`docs/ARCHITECTURE.md`）：§4.3 修订（地点用“地点键”= `sites[i].time`，因 sites 会轮换；新增 `threshold`，WAIT_RETURN 两阶段；`resolve` 允许 PROPOSED→CANCELLED）；新增 §4.4 `PromiseWorld/PromisePredicates/PromiseMemo`、§4.5 主包 `PromiseBridge`（promise 访问主包的唯一入口，因主包多数方法是包内可见）、§4.6 类分工与主包挂钩点、§4.7 三个提示模板的格式与兜底。`GDD.md` §3.2/§3.4 小修。
4. **M1 任务文件**：新增 T-M1-00、T-M1-02..09；修订 T-M1-01（尚未开工）。`docs/ROADMAP.md` M1 表、`docs/STATUS.md` 已同步。

## 关键设计决定（执行 Agent 需知道）
- 聊天识别只“旁听”：`RemoteMaidChat.forward` 与 `GuideChatMixin` 在原有拦截未命中后调用 `PromiseIntake.observe`，**不取消**她原本的 AI 回复。
- 约定的展示文本只由 `PromiseText` 生成；模型只输出结构化字段（parse）或经 FactGuard 校验的一句台词（reflect/propose）。
- 落空/婉拒/取消不扣任何数值；关系变化只在兑现时、每类别每游戏日一次（`PromiseMemo.markBonded`）。
- 手账不新增页，约定区块放在“近况”页；不新增网络载荷。
- 落空测试用 OP 调试指令 `/maidtools promise lapse <名>`（游戏刻无法用 `/time` 快进）。

## 未完成 / 注意
- 代码未改动；部署仍为 `EB3D50FB…`；游戏未运行。
- T-M1-09 需要用户在终端里提供评测 Key（环境变量），且要确认评测用的模型与游戏站点相同（当前看到为 `deepseek-v4-flash`）。
- M1 试玩门槛需要用户（及至少 1 名其他试玩者）亲自试玩，执行 Agent 不能代填。

## 下一步
执行 Agent 按 STATUS 建议顺序领取：T-M1-01 → T-M1-00 → T-M1-02 → T-M1-03 → T-M1-04 …；每个任务完成后移到“待审查”，由高级模型审查。

## 世界状态
本会话未启动游戏，世界无变化（承接上次：玩家约 -635.9,70,-1668，第 71 天）。
