# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-17
- 会话：执行 Agent（T-M1-03 文本、意图预筛与解析模板）

## 本次完成（T-M1-03）
1. `promise/PromiseText`：`describe` 按四类生成展示文本（weather rain/snow/clear、time dawn/dusk/night、地点/物品用传入标签、WAIT_RETURN“等主人回来”）；`withDays` 追加“（N天内）”；`placeLabel` 8 方位（atan2：dx 正=东、dz 正=南，边界 ±22.5°/67.5°/112.5°/157.5°）+ 距离四舍五入到 10 格（非零不足 10 按 10）+ 去过次数 + 上次天数，无坐标；`keptLine`/`lapseLine`/`recallLine` 本地台词。
2. `promise/PromiseIntent`：`likely`（`---` 开头或清理后长度 <2 判否；含 17 个关键词之一为真；清理会截断到 96 码点）；`sanitize`（去控制字符/`§`/`https?://` 链接，循环去开头 `---`/`--`/`/`，去首尾空白，截断 96 码点）；`interpret(Map, places, itemIdByName)`：NONE/未知类别/置信度 <0.7/days 非 1–7 → empty；DO_TOGETHER 只接受 rain/snow/clear→weather 与 dawn/dusk/night→time；GO_PLACE 须在 places 映射中；GIVE_ITEM 经 `itemIdByName` 映射；WAIT_RETURN 须 cond 为 `-`；最后经 `PromiseCondition.parse` + `fits`；days 四舍五入后须仍在 1–7。
3. `promise/PromisePrompts`：`PARSE_V1`（category 枚举、cond text 12、days number 1–7、confidence number 0–1）与 `parseV1(utterance, placeLines)`（逐字使用任务模板；无地点写“（无）”；原话先 sanitize；超过 1800 码点从末尾丢弃地点行，仍超出则截断）。
4. 测试 `PromiseIntentCheck`：**91 断言**（describe/withDays/placeLabel 8 方位与边界/本地台词、likely、sanitize、parseV1 与独立书写的任务模板逐字相等、空地点、“（无）”、1800 上限、interpret 四类 + 各种畸形输入、Schema 范围；1000 likely + 1000 interpret 共 4.7ms）。
5. 评测：`llm-eval/promise.parse/promptfooconfig.yaml`（提示与 Java 输出经脚本逐字比对一致，514 码点；30 条用例：DO_TOGETHER 6、GO_PLACE 5、GIVE_ITEM 5、WAIT_RETURN 5、NONE 9；provider 改为与游戏一致的 `deepseek-v4-flash`；断言含 Schema 校验与期望类别判定，读 `vars.expect`）；`llm-eval/README.md` 对应关系表加行；`docs/REVIEW.md` M1 模型评测表加 `promise.parse` 行（未评测：无评测 Key）。
6. 验证命令：`promptfoo validate config` → `Configuration is valid.`；临时 `echo` provider 跑过一次（30 条断言正常执行、0 执行错误、因输出不可解析全部不通过，符合预期）。

## 验证
- `build.ps1`：160 源通过；全量 `check-offline.ps1`：**29 组全部通过**（新增 PromiseIntentCheck）。
- 未部署（纯逻辑）；游戏未启动。

## 未完成 / 注意
- 待高级模型审查：T-M1-00、T-M1-02、T-M1-03。
- T-M1-04 依赖 T-M1-02、T-M1-03，需两者审查通过后解锁；其开始后每个任务需占用游戏实机测试（DEV02/MAIDTEST）。
- 实跑评测仍需用户在终端提供 Key（T-M1-09）。

## 下一步（建议）
- 高级模型审查 T-M1-02、T-M1-03（并结案 T-M1-00 / R-005、R-006）；通过后解锁 T-M1-04。

## 世界状态
未启动游戏，世界无变化（玩家约 -635.9,70,-1668，第 71 天；`lifeAI=true`；部署 `EB3D50FB…` 未变）。
