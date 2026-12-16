# STATUS — 当前开发状态（唯一状态来源）

> 只记录状态；规则见 AGENTS.md，计划见 ROADMAP.md。执行 Agent 只能把任务移到“待审查”，由高级模型移到“已完成”。

- 更新：2026-12-17（执行 Agent 完成 T-M0-01 实机补测与缺陷修复；等待高级模型审查）
- 当前里程碑：**M0 基础与最小网关**
- 已部署版本：r60.1（r60 + `OwnerCare.quietCompany` 修复），SHA256 `1799BF7DD108CBA77D5F44A6AE28EFF8BCD25D83331047F5C92F5BD3702A55F4`
- Git 基线：`9149b0d`（r60 源码）

## 待开始（可领取）

| 任务 | 依赖 | 备注 |
|---|---|---|
| T-M1-01 约定数据模型 | — | 纯逻辑，可与 M0 并行 |

## 等待依赖

| 任务 | 等待 |
|---|---|
| T-M0-05 TLM 传输与接线 | T-M0-02、T-M0-04 审查通过 |
| T-M0-06 评测骨架 | T-M0-05 |

## 进行中

（无）

## 待审查

| 任务 | 执行者提交说明 |
|---|---|
| T-M0-02 LlmSchema | 新增 `llm/LlmSchema.java` 与主测试包 `LlmSchemaCheck.java`（113 条断言）；构建与全部 23 组离线测试通过；未部署，无运行行为变化 |
| T-M0-01 r60 实机补测 | 实机完成回礼递交、主动心愿、安静陪伴三项；发现并修复 `OwnerCare.quietCompany` 被普通空闲动作频繁清零的缺陷（r60.1，已部署 SHA256 `1799BF7D…`，23 组离线测试通过）；证据见 `REVIEW.md` 证据附录与 HANDOFF |
| T-M0-04 LlmGateway 核心 | 新增 `llm/LlmPriority`、`LlmCall`、`LlmTransport`、`LlmGateway`、`LlmLedger` 与 `LlmGatewayCheck`（354 条断言，假传输、线程收口、超时竞态、去重、预算、缓存/TTL/淘汰、异常隔离、reset、报告）；构建与 24 组离线测试通过；纯逻辑未部署 |
| T-M0-03 FactSheet/FactGuard | 新增 `llm/FactSheet`、`llm/FactGuard` 与 `FactGuardCheck`（70 条断言：编号/清理/80码点截断/自动数字/12条上限；引用/白名单名词含子串边界/阿拉伯数字/null安全/性能）；构建与 25 组离线测试通过；纯逻辑未部署 |

## 已完成

| 任务 | 审查记录 |
|---|---|
| 文档体系与 Git 基线 | 本次高级模型建立；见 `REVIEW.md` “M0 准备” |

## 阻塞

（无）

## 建议领取顺序

单个执行 Agent：T-M0-02 → T-M0-04 → T-M0-03 → T-M0-05 → T-M0-06 → T-M1-01；T-M0-01 在任意时间插入（需要用户确认可以占用游戏）。