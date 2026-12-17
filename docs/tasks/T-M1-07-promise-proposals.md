# T-M1-07 女仆主动提议约定（候选生成 + LLM 选择 + 实机）

| 项 | 内容 |
|---|---|
| 里程碑 | M1 |
| 前置依赖 | T-M1-05、T-M1-00（建议在 T-M1-06 之后，以便 PROPOSE_AGAIN 生效） |
| 预计规模 | 新增 2 个类约 300 行；Check 约 30 断言；1 个评测配置 |
| 允许修改的文件 | 新增 `promise/PromiseCandidates.java`、`promise/PromiseProposer.java`、`src/test/java/com/miao/maidtools/PromiseCandidateCheck.java`、`llm-eval/promise.propose/promptfooconfig.yaml`；修改 `promise/PromisePrompts.java`、`promise/PromiseLoop.java`（tick 中加一行）、`promise/PromiseCommands.java`（婉拒分支）、`promise/PromiseIntake.java`（reset 加一行）、`llm-eval/README.md` |

## 目标
她每个游戏日最多主动提出一个**一定能实现**的小约定（来自她的心愿、记得的地点、即将到来的时段/天气），主人可以答应或婉拒；婉拒不扣分，只让她一天内不再提同类。

## 必读文档
- `docs/GDD.md` §3.3 第 5–6 条、§3.4（PROPOSE_AGAIN）、§7 第 2 条
- `docs/ARCHITECTURE.md` §4.4、§4.5、§4.7、§7

## 接口契约
```java
public final class PromiseCandidates {
    public record Candidate(PromiseCategory category, PromiseCondition condition, String label, int weight) {}
    public record Input(String weatherNow, String timeNow, long dayTime,
                        java.util.Optional<String> wishItemId, String wishItemName,
                        java.util.List<Site> sites, java.util.List<Promise> open,      // open = PROPOSED+ACTIVE
                        java.util.function.Predicate<PromiseCategory> cooling,
                        java.util.function.ToIntFunction<PromiseCategory> weight) {}
    public record Site(String key, String label, double distanceToMaid) {}
    public static java.util.List<Candidate> build(Input in);   // 0–4 条，按权重降序、同权重按下方顺序
}
// PromisePrompts 新增
public static final LlmSchema PROPOSE_V1; // of("promise.propose.v1", enumOf("pick","c1","c2","c3","c4","NONE"), text("line",40))
public static String proposeV1(String maidName, String persona, FactSheet facts, java.util.List<String> candidateLines);
// PromiseProposer
public static void tick(MinecraftServer server);  // 由 PromiseLoop.tick 每 20 tick 调用，内部每 200 tick 检查一次
public static void reset();
```

模板（promise.propose.v1，逐字）：
```
你是{maidName}。角色设定（节选）：{persona}
{facts.render()}
候选的小约定（都一定能实现）：
{candidateLines，每行“cN 描述（3天内）”}
任务：如果你想向主人提一个小约定，从候选里选一个，并用你的口吻说一句不超过40字的邀请；不想提就选 NONE。只输出一行：pick|line
只能提到上面事实和候选里出现的人、物和数字，不要编造。
```

## 必须满足的行为
候选（纯逻辑）：
1. 顺序与来源：① 心愿物品 → GIVE_ITEM（label 为物品名）；② 地点 → GO_PLACE，只取距她 ≥32 格的，至多 1 个（visits 最多者）；③ 时段 → DO_TOGETHER time：dayTime<11500 时 dusk，<13500 时 night，否则 dawn；④ 天气 → 当前 clear 时 DO_TOGETHER rain。
2. 排除：`cooling.test(category)` 为真的类别；与 `open` 中同类别同条件的；WAIT_RETURN 永不作为候选。
3. 权重 = `weight.applyAsInt(category)`（PROPOSE_AGAIN 时为 2）；返回最多 4 条。

触发（PromiseProposer，每 200 tick 检查一次）：
4. 条件全部满足才考虑：`lifeAI` 开、女仆有主人且主人在线、`PromiseBridge.calmNear(m, owner, 8)`、她没有 PROPOSED、ACTIVE <6、`PromiseMemo.markProposed` 当天尚未用过（**只在真正提交请求前**调用它占用当天名额）。
5. 当天时机：`dayTime % 24000` ≥ 由 `(maidUUID.hashCode() ^ day)` 推导的偏移（2000–18000）后才可提议，避免所有女仆同时开口。
6. 候选为 0 → 本次不提议、不占名额。
7. 以 P2_INTROSPECTION、kind `promise.propose` 提交；FactSheet：e1 为她当前心愿或最近的珍藏（如有），再加至多 4 条 `recentMemories`；allowName：女仆名、“主人”、各候选 label。
8. 结果：pick=NONE → 什么都不做（名额已用）；否则 `FactGuard.check(facts, parsed, ["line"], [], watchlist)` 通过后 `PromiseBook.propose(book, MAID, …, 3天, now, conditionTrueNow)`，气泡显示 line，聊天发主人 `[女仆名] <line>（约定：<描述>（3天内）。回复 ---约定+ 答应，---约定- 婉拒）`。
9. 兜底（未发送/超时/格式/校验失败）：本次不提议。
10. 婉拒（`PromiseCommands` 的 `---约定-` 分支）：若被婉拒的约定 `by == MAID` → `PromiseMemo.declined(book, category, now)` 并记变化账本 `约定 · <描述> · 婉拒 · 主人很坦白地拒绝了（不扣关系）`。

评测：
11. `llm-eval/promise.propose/promptfooconfig.yaml` ≥10 条用例（1–4 个候选、有无心愿、含诱导编造），提示逐字一致；断言：格式合规、pick 在给出的候选编号或 NONE 内、line ≤40、line 中的数字都在事实或候选中。

## 明确禁止
1. 提议不能实现的约定（必须来自候选）；同一女仆一天多于一次。
2. 主人忙碌/战斗/不在 8 格内时提议；用内疚或离开施压的台词（VISION §4；评测中加入一条断言检查“不理我/讨厌/离开”等字样不出现）。
3. 修改主包文件。

## 边界情况
1. 心愿物品与已有 ACTIVE GIVE_ITEM 相同 → 不作为候选。
2. 当前在下雨 → 不出天气候选；`timeNow` 为 night 时只出 dawn。
3. 主人在提议后 1200 tick 内没有回复 → 由 `expire` 转 CANCELLED，不算婉拒、不冷却。

## 性能要求
`build` ≤0.05 ms；每 200 tick 的检查每女仆 ≤0.05 ms（不满足条件时不构造提示）。

## 验收标准
1. `PromiseCandidateCheck` ≥25 断言覆盖行为 1–3、边界 1–2；`PromiseIntentCheck` 增加 `proposeV1` 逐字与解析断言。
2. 构建与全部离线测试通过；`promptfoo validate config` 通过。
3. 实机：在主人 8 格内空闲等待，取得一次主动提议的 `[CHAT]` 行；`---约定-` 婉拒后变化页出现“婉拒（不扣关系）”；同一天不再提同类（在 HANDOFF 说明观察时长）。如等待 2 个游戏日仍未触发，记录日志与条件检查结果后升级。
4. 提交 `T-M1-07: maid-initiated promise proposals`。

## 测试方法
离线 Check + 实机；可用 `/time set` 把当天时间推过偏移点。

## 完成后文档更新
- `docs/STATUS.md`、`docs/HANDOFF.md`；`docs/REVIEW.md` M1 模型评测表新增 `promise.propose` 行。
