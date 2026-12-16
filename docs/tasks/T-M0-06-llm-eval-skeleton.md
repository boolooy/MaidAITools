# T-M0-06 模型评测骨架

| 项 | 内容 |
|---|---|
| 里程碑 | M0 |
| 前置依赖 | T-M0-05 |
| 预计规模 | 新增 `llm-eval/` 下 3–4 个文件 |
| 允许修改的文件 | 新增 `llm-eval/README.md`、`llm-eval/ping/promptfooconfig.yaml`、`llm-eval/ping/cases.yaml`（或合并在 config 中） |

## 目标
建立以后每个提示模板都复用的离线评测目录结构，用 ping 模板跑通一次，并记录结果格式。

## 必读文档
- `docs/ARCHITECTURE.md` §7、§11 第 2 条

## 必须满足的行为
1. 目录约定：`llm-eval/<kind>/promptfooconfig.yaml`，提示正文与游戏内模板**逐字一致**（README 说明：改模板必须同步改评测）。
2. 断言：输出能被对应 `LlmSchema` 解析（用 promptfoo 的 `regex`/`javascript` 断言模拟同一规则）。
3. README：如何配置模型（环境变量，不写入任何密钥）、如何运行、结果写到哪里（`docs/REVIEW.md` 对应里程碑“模型评测”表）。
4. 至少 10 条 ping 用例（同一提示多次运行即可，用于测格式稳定性）。

## 明确禁止
1. 把 API 密钥写入任何文件或 Git。
2. 修改 Java 代码。

## 验收标准
1. 文件存在并提交 `T-M0-06: llm-eval skeleton with ping`。
2. 若能联网并有用户已配置的模型：运行一次并把格式合规率写入 REVIEW；否则写“未评测：原因”。

## 完成后文档更新
- `docs/STATUS.md`、`docs/HANDOFF.md`、`docs/REVIEW.md`（M0 模型评测表）。