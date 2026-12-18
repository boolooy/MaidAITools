# Maid AI Tools

Touhou Little Maid（车万女仆）的非官方附属模组：为女仆扩展 AI 工具、自动化能力与“约定”玩法。

- **作者**：b00l00y
- **许可证**：[MIT](./LICENSE)（法律义务：副本须保留版权声明与许可文本，JAR 内已包含 `LICENSE` 与 `NOTICE`）
- **源码仓库**：https://github.com/boolooy/MaidAITools
- **反馈渠道**：GitHub Issues（https://github.com/boolooy/MaidAITools/issues）或作者发布页
- **官方发布渠道**：仅以 b00l00y 在 GitHub Releases 与作者发布页公布的版本为准；其他地方出现的改包请核对 JAR SHA256
- **适用环境**：Minecraft 1.21.1 / NeoForge 21.1.x / Touhou Little Maid 1.5.3
- **依赖与安装**：[docs/DEPENDENCIES.md](docs/DEPENDENCIES.md)

## 版权与署名

原作者为 **b00l00y**。本项目以 MIT 许可证开源：你可以自由使用、修改、分发，包括再发布和整合进整合包，唯一的法律义务是**保留 `LICENSE` 中的版权声明与许可声明**（`LICENSE`、`NOTICE` 已打进 JAR 根目录）。

在此之外，作者**恳请**（属于社区请求，不是 MIT 的附加条件，也不影响你在 MIT 下享有的权利）：

1. 转载、整合包分发或发布修改版时，保留作者署名 `b00l00y` 和项目名 `Maid AI Tools`，不要冒充原作者；
2. 发布页、README 或游戏内注明原项目与作者，让玩家知道原作者是谁；
3. 发布修改版时请使用不同的名称，并注明“基于 Maid AI Tools（作者 b00l00y）”。

游戏内署名：`/--help` 与 `---关于`、`/maidtools about` 会显示作者、许可证与源码地址；成长手账窗口底部有 `Maid AI Tools · b00l00y`；NeoForge 模组列表的 `authors` 与 JAR `MANIFEST.MF` 的 `Implementation-Vendor` 均为 `b00l00y`。

## 非官方声明

本项目是非官方附属模组，与 Touhou Little Maid 的作者及维护者、Touhou Project（ZUN / Team Shanghai Alice）、Mojang Studios / Microsoft、NeoForge 均无隶属、合作、赞助或背书关系。本模组不打包 Minecraft、NeoForge 或 Touhou Little Maid 的文件；Touhou Little Maid 仅作为运行时前置依赖。

## 构建与测试

需要 JDK 21 与本机整合包（脚本从中读取 Minecraft / NeoForge / Touhou Little Maid 的 classpath，不联网、不使用 Gradle）：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File .\check-offline.ps1
```

产物为 `build/maid_ai_tools-<version>.jar`，构建时会把 `LICENSE`、`NOTICE` 与带作者信息的 `MANIFEST.MF` 打进 JAR。`build.ps1 -Deploy` 会部署到开发实例 `DEV02`，使用前请确认游戏已完全退出。

## 发布与反馈

- 每个版本在 GitHub Releases 发布源码、JAR 和 SHA256；请核对下载文件的哈希。
- 反馈问题时请附上游戏版本、复现步骤、截图或 `logs/latest.log` 中对应片段。
- **请勿在反馈、截图或日志中上传 API Key、密码或其他个人敏感信息**；日志可能包含聊天内容与服务器地址，请先删除或打码。
- 测试版可能影响存档，请先备份存档再试用。

## 致谢

- [Touhou Little Maid](https://github.com/TartaricAcid/TouhouLittleMaid)（TartaricAcid 及贡献者）提供前置与联动接口。
- Minecraft / NeoForge 及其各自作者。
