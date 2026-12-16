# AGENTS.md — 执行 Agent 工作规则（入口文件）

本文件只放**长期有效**的规则。不要在这里写当前进度、设计细节或接口；那些各有唯一的权威文件。

## 1. 新会话启动顺序（只读这三份即可开工）

1. 本文件
2. `docs/STATUS.md` —— 当前里程碑、任务状态、下一步（唯一的状态来源）
3. 你被分配的任务文件 `docs/tasks/T-*.md` —— 其中“必读文档”列出的章节才需要读

不要通读全部文档。不要把聊天记录当作信息来源；所有决定都在文件里。

## 2. 文档权威顺序（冲突时上层优先）

1. `docs/PROJECT_VISION.md` 愿景与设计边界
2. `docs/GDD.md` 游戏机制
3. `docs/adr/ADR-*.md` 已接受的架构决策
4. `docs/ARCHITECTURE.md` 模块、接口契约、数据、线程、性能预算
5. `docs/ROADMAP.md` 里程碑与依赖
6. `docs/tasks/T-*.md` 单个任务
7. `docs/STATUS.md`、`docs/HANDOFF.md`、`docs/REVIEW.md` 只记录状态，不定义规则

同一事实只在一个文件维护，其余文件写引用。发现文档互相矛盾：停止并在 `docs/STATUS.md` 的“阻塞”中记录，交给高级模型。

`docs/archive/INDEX.md` 列出旧文档（`女仆附属模组项目\*.md`）；它们只作历史参考，**不具有权威**。

## 3. 环境（已核实）

| 项 | 值 |
|---|---|
| Minecraft / 加载器 / Java | 1.21.1 / NeoForge 21.1.264 / Java 21 |
| 主模组 | Touhou Little Maid 1.5.3（`touhoulittlemaid-1.5.3-neoforge+mc1.21.1.jar`） |
| 本模组 | `maid_ai_tools`，包 `com.miao.maidtools` |
| 源码根 | `C:\Users\Administrator\Desktop\女仆附属模组\源码`（Git 仓库，分支 `main`） |
| 唯一开发实例 | `F:\pcl2\.minecraft\versions\你好，新蒸程！V1.8 正式版 (AI测试)-DEV02` |
| 测试存档 | `saves\MAIDTEST`（禁止切换到其他世界、禁止新建世界） |
| JDK | `C:\Users\Administrator\AppData\Roaming\.minecraft\runtime\java-runtime-delta\bin` |
| 无 `-DEV02` 后缀的原实例 | 基线，禁止写入 |

## 4. 命令（全部在源码根执行）

```powershell
$s="$home\Desktop\女仆附属模组\源码"
powershell -NoProfile -ExecutionPolicy Bypass -File "$s\build.ps1"                      # 构建
powershell -NoProfile -ExecutionPolicy Bypass -File "$s\check-offline.ps1"              # 全部离线测试
powershell -NoProfile -ExecutionPolicy Bypass -File "$s\check-offline.ps1" -Only 'XxxCheck'  # 单个
powershell -NoProfile -ExecutionPolicy Bypass -File "$s\build.ps1" -Deploy              # 部署（游戏必须完全退出）
```

- 离线测试：`src/test/java/com/miao/maidtools/**/<名字>Check.java`，`public static void main`，失败抛 `AssertionError`，成功最后一行打印摘要。必须先 `build.ps1` 再跑（测试依赖 `build\classes`）。
- 部署脚本会检测游戏是否运行；报 “The game is running” 时**不得绕过**，停下等待。
- 判断游戏是否运行：看实例 `logs\latest.log` 能否独占打开；不要按 java 进程命令行判断。

## 5. Git 规则

- 每个任务在开始前 `git status` 必须干净；完成后**一个任务一个提交**，提交信息：`T-M0-02: <一句话>`。
- 不改写历史（禁止 `rebase -i`、`reset --hard` 已推送内容、`commit --amend` 别人的提交）。
- 不提交 `build/`、JAR、`.bak`。
- 回滚优先 `git revert <提交>`；部署回滚另见 `docs/ARCHITECTURE.md` §10。

## 6. 多窗口锁（与 Git 并存，仍然必须使用）

修改源码、资源、文档、构建、部署或占用测试实例前必须拿锁；只读分析不用。

```powershell
$c="$home\Desktop\女仆附属模组项目\窗口协作\协作.py"
python -X utf8 $c status
python -X utf8 $c changes <你最后实际审阅的序号>
python -X utf8 $c begin "<窗口标识>" "<本次范围>" <最新序号>   # 仅退出码0可写；保存令牌
python -X utf8 $c finish <令牌> "<修改路径或无>" "<改了什么及原因>" "<接口/数据/调用方影响>" "<验证结果、部署哈希或未部署>"
```

- `BUSY`：只读，等待，不抢锁。`STALE`：先 `changes` 补读再重试。
- 等待用户退出游戏、等待长时间实测时不要持锁；先 `finish` 写清已做/未做，之后重新拿锁。
- 不能替其他窗口释放锁；崩溃遗留的锁由用户确认后人工处理。

## 7. 编码规则

- 新功能放**新的小类**（建议单类 ≤ 300 行）。禁止在 `MiningManager`、`TeamOrder`、`MaidSocial`、`SmeltManager` 等大文件中增加新功能（只允许任务明确要求的缺陷修复）。
- 代码风格与周围一致；注释只写不显然的原因。
- 只做任务范围内的修改。局部实现细节可自行决定；**公共接口、存档格式、线程模型不得自行改变**（见 §9）。
- 每个新数值效果都必须有上限、冷却和离线测试。
- 每个 LLM 调用都必须：经 `llm.LlmGateway` 发出（M0 之后的新代码）、可解析、经 `FactGuard` 校验、有本地兜底。
- 玩家可见功能新增/改名/移除时，同一提交更新 `MaidHelp.java`（`/--help`）与 `client/MaidCompletions.java`。AI 工具在 `MaidExtension.TOOLS` 登记。
- 冻结区：挖掘、采集、烧炼、炼药、协作订单、出行、动作系统**只修缺陷，不扩展**（ADR-0004）。

## 8. 完成一个任务的定义

1. 任务文件中的“验收标准”逐条满足，并附命令输出或实机证据（截图路径、日志行）。
2. `build.ps1` 成功；`check-offline.ps1` 全部通过（列出组数）。
3. 按任务文件“完成后文档更新”修改文档；更新 `docs/STATUS.md`（把任务移到“待审查”，**不要**自己标“完成”）。
4. 覆盖写 `docs/HANDOFF.md`（本次做了什么、没做什么、下一步、风险）。
5. Git 提交；协作锁 `finish`。
6. 未实测的内容明确写“未实测”及原因；禁止伪造结论。

## 9. 必须停止并升级给高级模型的情况

- 需要修改 `docs/ARCHITECTURE.md` 中的公共接口或线程模型。
- 需要改变或新增存档字段格式而任务未定义。
- 设计文档互相冲突，或实现明显偏离 `PROJECT_VISION.md`。
- 同一问题 3 次尝试仍失败；出现无法解释的离线测试回归。
- 出现难以定位的性能问题、崩溃、存档损坏、物品复制/丢失。
- 需要修改 TLM JAR、其他模组、整合包配置或引入新依赖/付费服务。

升级方式：在 `docs/STATUS.md` “阻塞”写明现象、证据、已尝试的方案；`docs/HANDOFF.md` 同步；释放锁后停止。

## 10. 实机测试操作要点

- 只用 DEV02 / MAIDTEST。测试造成的世界变化（物品增减、女仆位置）写进 HANDOFF。
- 桌面自动化：先调用 `SetProcessDPIAware` 再算坐标；文字用剪贴板 + Ctrl+V；原版聊天键 `T`，命令键 `/`（VK `0xBF`，打开后先按一次 Backspace 去掉自动带出的 `/`，若要输入 `---` 指令）。女仆指令（`---…`）走原版聊天，不要发到 TLM 的女仆 AI 聊天框。
- 用 `logs\latest.log` 中的 `[CHAT]` 行作为聊天回执证据。
