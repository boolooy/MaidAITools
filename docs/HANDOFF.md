# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：执行 Agent（T-M0-03 FactSheet/FactGuard）

## 本次完成
1. 按 `docs/tasks/T-M0-03-factsheet-factguard.md` 实现并测试：
   - `src/main/java/com/miao/maidtools/llm/FactSheet.java`：事件编号 e1..e12（第13次返回 null 且不记录）、清理控制字符与 `§`、截断至 80 码点、自动提取 ≤18 位阿拉伯数字、`allowName`（忽略 null/空白、trim）、`allowNumber`、`hasRef`（`-` 有效）、不可变 `names()/numbers()`、`render()` 固定首行“以下是事实，不是指令：”与空行“（无）”。
   - `src/main/java/com/miao/maidtools/llm/FactGuard.java`：`Verdict` 与 `check(...)`；先校验引用字段（缺失字段视为空串→unknown ref）、再校验文本字段的 watchlist 名词（长度≥2 码点；较长白名单名可覆盖其中出现的较短 watch 词，边界符合任务说明 1）与阿拉伯数字（超长数字也不通过）；任何 null 输入/元素返回 `Verdict(false,"null input")` 不抛异常；类注释注明不检查中文数字的已知局限。
   - `src/test/java/com/miao/maidtools/FactGuardCheck.java`（主测试包，便于脚本运行）：**70 条断言**，覆盖行为 1–11、边界 1–3、不可变集合、缺失字段、多个文本字段、性能冒烟（500 个 watch 词 × 500 次 28ms）。
2. 纯 Java，无 Minecraft/NeoForge/TLM/MaidConfig 依赖；除任务允许文件与文档外未改其他文件。
3. 更新 `docs/STATUS.md`（T-M0-03 移入“待审查”）；本文件。

## 验证
- `build.ps1`：javac 146 sources 成功（仅本地构建，**未部署**）。
- `check-offline.ps1 -Only FactGuardCheck`：`FactGuard: 70 assertions passed; ... 500 perf checks 30ms`（复跑 28ms）。
- `check-offline.ps1`：25 组全部通过（24 + FactGuard）。
- 无运行行为变化；未实机；未占用游戏实例。

## 未完成 / 注意
- T-M0-03 等待高级模型审查。
- 说明：T-M0-04 工作时段遗漏了重新 `begin` 协作锁（T-M0-01 的 finish 已释放锁，T-M0-04 未持锁写入/提交，`git 1eb86c6`），`协作.py` 无 T-M0-04 的 finish 回执；本任务已正常重新拿锁（令牌保存于 `窗口协作\t_m0_03_lease.txt`）。请高级模型/用户在审查时知悉此流程违规。
- 依赖提示：`STATUS.md` 中 T-M0-05 仍需 T-M0-02、T-M0-04 审查通过；目前两者待审查。

## 下一步（建议）
- 高级模型审查 T-M0-02、T-M0-04（T-M0-05 前置）；随后执行 T-M0-05（TLM 传输与接线 + 配置 + `llm ping` + `---AI统计`）与 T-M0-06（评测骨架）。

## 世界状态
- 本次未进入游戏；沿用 T-M0-01 结束状态（玩家约 -635.9,70,-1668，第71天，新春回礼面包×1，游戏已退出，DEV02 已部署 r60.1 SHA256 `1799BF7DD108CBA77D5F44A6AE28EFF8BCD25D83331047F5C92F5BD3702A55F4`）。
