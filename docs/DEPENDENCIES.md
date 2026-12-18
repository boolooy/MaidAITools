# Maid AI Tools 依赖与前置说明

适用版本：`maid_ai_tools-1.8.0`（M1 约定原型测试版）。

## 硬性前置（必须安装）

| 前置 | 版本要求 | 来源 | 是否随包提供 |
|---|---|---|---|
| Minecraft | **1.21.1**（模组元数据要求 `[1.21.1,1.22)`） | 正版启动器 / 整合包 | 否 |
| NeoForge | **21.1.0 及以上**（模组元数据要求 `[21.1.0,)`；开发测试环境为 21.1.264） | neoforge.org | 否 |
| Touhou Little Maid（车万女仆） | modId `touhou_little_maid`；开发测试版本为 **1.5.3-neoforge+mc1.21.1** | MC百科 / CurseForge / Modrinth | 否 |

- 安装位置：三者都就绪后，把 `maid_ai_tools-1.8.0.jar` 放进实例 `mods/`（专用服务器则放进服务端 `mods/`）。
- 运行环境：Java 21（Minecraft 1.21.1 + NeoForge 要求；与模组本身无关，但整合包需要）。
- 模组元数据声明的依赖（`META-INF/neoforge.mods.toml`）：
  - `neoforge`：required，`[21.1.0,)`，BOTH
  - `minecraft`：required，`[1.21.1,1.22)`，BOTH
  - `touhou_little_maid`：required，`*`，AFTER，BOTH
- 客户端和服务端都要安装（side = BOTH）：单人游戏装客户端即可；多人联机时客户端和服务端都要放同一个 jar。
- 同目录只能保留**一个**启用的 `maid_ai_tools-*.jar`，替换 jar 前先完全退出游戏。

## 车万女仆自身的依赖（由前置模组决定）

- 车万女仆 1.5.3 的元数据声明：`neoforge >= 21`、`minecraft [1.21.1,1.21.2)` 为必需；`kubejs` 为**可选**依赖，不装也能运行。
- 本模组不额外要求 GeckoLib、Curios、JEI、KubeJS 等模组。开发整合包里出现它们，是整合包其他模组或车万女仆的可选联动所需，不是本模组的前置。
- 若整合包里同时有多个模组依赖某个前置（如 GeckoLib），按整合包作者说明安装即可。

## 运行所需的功能性条件（不是模组依赖）

| 功能 | 需要的条件 | 没有时怎样 |
|---|---|---|
| 女仆 AI 对话、约定识别、仪式台词、主动提议、解读 | 车万女仆的 AI 聊天站点已配置（支持 OpenAI 兼容接口，如 DeepSeek 等）且 `AIConfig` 里 AI 聊天开启 | 本地规则与兜底仍运行；依赖模型的约定识别、仪式台词、主动提议、解读会退回默认或静默 |
| 语音输入（说“好呀 / 算了”、语音派单） | 车万女仆的服务端 STT 已开启并配置好站点 | 用 TLM 女仆聊天框、`--` 聊天或 `---` 指令替代 |
| 语音朗读（TTS） | 车万女仆的 TTS 站点已启用 | 只显示文字 |
| 骨骼动作与表情（挥手、屈膝礼等） | 女仆使用 TLM 原生模型（如大正女仆酒狐、新春酒狐，模型 id `geckolib:winefox` / `winefox_new_year`），且未安装 MoreAnimation | 自动跳过骨骼动作，其余功能不受影响 |
| 本模组配置 | `config/maid_ai_tools-common.toml`，首次启动自动生成，默认 `enabled = true`、`lifeAI = true`、`promiseOffersPerDay = 2`、`promiseRewards = true` | — |

## 软兼容（可选，不安装也可）

| 模组 / 模型 | 关系 | 说明 |
|---|---|---|
| Yes Steve Model（YSM，`ysm`） | 仅运行时检测，无编译与安装依赖 | 女仆使用 YSM 模型时自动跳过本模组的骨骼动作叠加（保留视线与气泡） |
| MoreAnimation（modId `moreanimation`） | 仅运行时检测 | 检测到后自动跳过本模组的骨骼动作，避免与它的动画冲突 |
| KubeJS | 车万女仆的可选依赖 | 与本模组无直接关系 |

## 开发与构建依赖（只对想自己编译的人）

- JDK 21（`javac` 21）。
- 构建脚本 `build.ps1` 从本机整合包读取 classpath：Minecraft 1.21.1 客户端 jar（`libraries/net/minecraft/client/...`）、NeoForge 的库 jar、车万女仆 jar（`*touhoulittlemaid*.jar`）、NeoForge 运行时库。
- 无 Gradle；无需联网下载依赖；构建产物 `build/maid_ai_tools-1.8.0.jar`。
- 离线测试用游戏自带 JDK 运行 `check-offline.ps1`，不依赖游戏进程。

## 未验证 / 已知限制

- 专用服务器与多人联机尚未实机测试（模组按双端结构编写）。
- 仅测试过车万女仆 1.5.3 + NeoForge 21.1.264 + Minecraft 1.21.1；更高版本 TLM 未验证。
