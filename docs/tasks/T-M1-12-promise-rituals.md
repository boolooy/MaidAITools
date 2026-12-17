# T-M1-12 兑现仪式（约定的完整过程）

| 项 | 内容 |
|---|---|
| 里程碑 | M1（试玩修订，GDD §3.7 第 2 条） |
| 前置依赖 | T-M1-11 |
| 预计规模 | 新增 `promise/PromiseRitual`（会话与节拍，纯逻辑部分可离线测）、`PromiseRitualRunner`（主包侧移动/朝向/动作，经 `PromiseBridge`）、`promise.moment.v1` 模板与评测；修改 `PromiseLoop`、`PromisePredicates`（DO_TOGETHER 改为仪式完成即兑现）、`PromiseIntake.listen`（开口触发）、`IdleMind/LifeEvents/OwnerCare/LifeDirector` 的空闲判定（加 `ritual active` 检查，各 1 处） |

## 目标
看日出时她会站到主人身边、朝东看、指一指、说几句；看雨时抬头、伸手接雨；到达约定地点时环顾、指向；主人回来时跑来迎接。动作与台词由 LLM 在固定清单中选择并措辞，符合人设、每次不同；失败时用本地台词，过程照常完成。

## 必须满足的行为
1. 开始方式两种：（a）条件成立且主人在 24 格内、她空闲 → 她走到主人身边，气泡邀请“说好一起看日出的，就是现在！”，主人在 1200 tick 内留在 6 格内即开始；（b）主人对她说出与进行中约定匹配的话（“我们来看日出吧/一起看雨吧/来吧，看日落”）→ 她立即过来开始。
2. 仪式会话：走到主人身旁（复用 `LifeVisits` 的落点/路径写法，独立类）；保持在主人 3 格内，朝向目标（日出东、日落西、夜空/雨/雪抬头，地点为地点方向），每 tick 维持朝向；时长 600–900 tick；主人离开 8 格超过 200 tick 则暂停，超 1200 tick 放弃（不算落空，条件仍在期内可再开始）。
3. 节拍：开始时一次 LLM 调用（`promise.moment.v1`，P1，经网关）返回 3 个节拍 `action|line` ×3，action 只能取自类别对应清单（如 POINT/WAVE/WAG/NOD/LOOK_OWNER/STRETCH/SHELTER/QUIET），line ≤30 字、经 FactGuard；节拍按 0/1/3 分段播放（`MaidActionManager.visit` + 气泡）。失败 → 本地 3 拍模板。
4. 仪式完成 → `PromiseLoop.kept`（原兑现、解读、余韵流程不变，解读台词作为收尾）。
5. 仪式进行中她不参与其他空闲行为（`IdleMind/LifeEvents/OwnerCare/LifeDirector` 检查 `ritual active`）；受伤、睡眠、被拴、被下达任务（`BusyRegistry` 占用）立即中止。
6. GO_PLACE：两人到达地点 8 格内即开始短仪式（环顾+指向地点）；WAIT_RETURN：主人回到 16 格内时她跑向主人迎接（短仪式）；GIVE_ITEM：赠礼后接过（ACCEPT）+ 节拍。

## 验收标准
1. 离线：节拍解析/清单校验/本地兜底/会话状态机（开始、暂停、放弃、完成）断言；`promise.moment.v1` 评测 ≥12 条实跑。
2. 实机：看日出（或看日落）一次主人开口触发、一次她邀请触发，截图显示她站在身边朝向正确方向、动作与台词；GO_PLACE 或 WAIT_RETURN 至少一种。
3. 提交 `T-M1-12: promise rituals`。
