# T-M1-06 兑现后的解读与余韵（LLM + 胶水 + 实机）

| 项 | 内容 |
|---|---|
| 里程碑 | M1 |
| 前置依赖 | T-M1-05、T-M1-00 |
| 预计规模 | 新增 1 个类约 220 行；`PromisePrompts` 增 1 个模板；Check 增约 15 断言；1 个评测配置 |
| 允许修改的文件 | 新增 `promise/PromiseReflect.java`、`llm-eval/promise.reflect/promptfooconfig.yaml`；修改 `promise/PromisePrompts.java`、`promise/PromiseLoop.java`、`promise/PromiseIntake.java`（仅 `reset` 中加一行）、`src/test/java/com/miao/maidtools/PromiseIntentCheck.java`、`llm-eval/README.md` |

## 目标
约定兑现后，她用自己的口吻说一句只引用真实事实的话，并选择一种余韵；余韵真的改变她之后的行为：再遇到同样情境会主动想起（RECALL）、更想再约（PROPOSE_AGAIN）、把礼物当信物（KEEPSAKE）或只是心满意足（QUIET）。

## 必读文档
- `docs/GDD.md` §3.3 第 3 条、§3.4
- `docs/ARCHITECTURE.md` §4.1、§4.4、§4.5、§4.7、§7
- `docs/adr/ADR-0002-facts-by-program-meaning-by-llm.md`

## 接口契约
```java
// PromisePrompts 新增
public static final LlmSchema REFLECT_V1; // of("promise.reflect.v1", text("line",40), enumOf("echo","RECALL","PROPOSE_AGAIN","KEEPSAKE","QUIET"), ref("ref"))
public static String reflectV1(String maidName, String persona, FactSheet facts, boolean giftPromise);
// PromiseReflect
public static void start(ServerPlayer ownerOrNull, EntityMaid maid, Promise p, String described);
public static void tick(MinecraftServer server);   // 由 PromiseLoop.tick 每 20 tick 调用：待显示气泡重试、RECALL 检查
public static void reset();
```

模板（promise.reflect.v1，逐字；`{…}` 为替换处；`{KEEPSAKE说明}` 仅赠物约定时为“KEEPSAKE（把这件东西当作约定的信物）、”，否则为空串）：
```
你是{maidName}。角色设定（节选）：{persona}
{facts.render()}
任务：你和主人的约定刚刚实现了（e1）。用你的口吻对主人说一句不超过40字的话，并选择之后的余韵。只输出一行：line|echo|ref
echo 只能是：RECALL（以后遇到同样的情境会想起这次）、PROPOSE_AGAIN（想再和主人约一次）、{KEEPSAKE说明}QUIET（心满意足，不多说）。
ref 填你提到的旧事编号（如 e2），不提旧事填 -。只能提到上面事实里出现的人、物和数字，不要编造。
```

## 必须满足的行为
1. `PromiseLoop.kept` 中原本的本地气泡改为调用 `PromiseReflect.start`；日志、关系、变化账本仍由 `kept` 写（不变）。
2. FactSheet：`e1` = “和主人说好<描述>，现在做到了”；之后最多 5 条 `PromiseBridge.recentMemories`；`allowName`：女仆名、“主人”、赠物约定的物品显示名；persona = `PromiseBridge.persona(m, 600)`；整段提示 ≤1800 字（超出时减少事实条数）。
3. 以 P1_REACTION、kind `promise.reflect` 提交；回调里重新查找女仆。
4. 校验：`FactGuard.check(facts, parsed, ["line"], ["ref"], watchlist)`，watchlist = `PromiseBridge.watchlist` ∪ 固定贵重物品名（钻石、下界合金、附魔金苹果、金苹果、绿宝石、鞘翅、不死图腾、信标）；不通过 → `LlmGateway.reportGuardFailure("promise.reflect")` 并走兜底。
5. 非赠物约定选了 KEEPSAKE → 改为 QUIET。
6. 兜底（未发送/超时/格式错误/校验失败）：台词 `PromiseText.keptLine(category)`；余韵 GIVE_ITEM→KEEPSAKE，其他→QUIET。
7. 显示：气泡显示 line；气泡被占用时保留待显示，最多重试 600 tick，过期丢弃（余韵仍生效）。不在聊天栏重复。
8. 执行余韵：
   - RECALL / PROPOSE_AGAIN → `PromiseMemo.addEcho`。
   - KEEPSAKE → `addEcho` + `PromiseBridge.journal(m, "约定信物", 物品显示名)`。
   - QUIET → `PromiseBridge.gesture(m, owner, "摇尾巴")`（失败忽略）。
   - 写一条变化账本：`约定 · <描述> · 余韵：想起/想再约/信物/满足`。
9. RECALL 提起（`PromiseReflect.tick`）：当 `together` 且某个条件当前 `holds`（weather/time/place）时，若 `PromiseMemo.recallReady` 有值且 `PromiseBridge.calmNear(m, owner, 10)` → 气泡 `PromiseText.recallLine(...)`，成功后 `usedRecall` 并记变化账本“约定 · 想起”。本地文本，不调用模型。
10. 停服清理：在 `PromiseIntake.reset()` 中加一行调用 `PromiseReflect.reset()`（不新增主包修改）。

评测：
11. `llm-eval/promise.reflect/promptfooconfig.yaml`：≥10 条用例（四类约定 + 有/无旧事、含一个诱导编造的旧事文本），提示与 `reflectV1` 逐字一致；断言：格式合规、line ≤40 码点、ref 为 `-` 或存在的编号、line 中阿拉伯数字都在事实里出现、非赠物不选 KEEPSAKE。

## 明确禁止
1. 展示未通过 FactGuard 的文本；在聊天栏输出模型原文。
2. 余韵修改任何关系/喜恶数值（关系变化只在 `kept` 中、每类每日一次）。
3. 修改主包文件。

## 边界情况
1. 兑现时主人离线：照常解读，气泡等待逻辑同 7。
2. 同一刻两条约定兑现：去重（同 maid+kind 在途）导致第二条 submit 返回 false → 第二条直接兜底。
3. RECALL 24000 tick 内同一条最多一次；同时满足多条时只说最早一条。

## 性能要求
构造事实与提示 ≤2 ms；RECALL 检查每女仆 ≤0.05 ms。

## 验收标准
1. `PromiseIntentCheck` 新增 ≥15 断言：`reflectV1` 逐字与长度上限、KEEPSAKE 说明开关、REFLECT_V1 解析正反例。
2. 构建与全部离线测试通过；`promptfoo validate config` 通过。
3. 实机：完成一次 DO_TOGETHER 兑现，日志有 `promise.reflect` 发送/成功（`---AI统计` 网关行）与气泡截图；之后再次满足同条件时出现 RECALL 气泡（若模型选的不是 RECALL，用第二条约定重试，或在 HANDOFF 写明实际余韵与对应行为证据）；一次 GIVE_ITEM 兑现后手账“记忆/珍藏”可见“约定信物”。
4. 提交 `T-M1-06: promise reflection and afterglow`。

## 测试方法
离线 Check + 实机；模型额度约 3–6 次 P1。

## 完成后文档更新
- `docs/STATUS.md`、`docs/HANDOFF.md`；`docs/REVIEW.md` M1 模型评测表新增 `promise.reflect` 行。
