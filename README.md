# Maid AI Tools

Touhou Little Maid（车万女仆）的非官方附属模组：为女仆扩展 AI 工具、自动化能力与“约定”玩法。

- **作者**：b00l00y
- **许可证**：[MIT](./LICENSE)（版权声明与许可声明须随副本保留）
- **适用环境**：Minecraft 1.21.1 / NeoForge 21.1.x / Touhou Little Maid 1.5.3
- **依赖与安装**：[docs/DEPENDENCIES.md](docs/DEPENDENCIES.md)

## 版权与署名

原作者为 **b00l00y**。本项目以 MIT 许可证开源，你可以自由使用、修改和分发，但请：

1. 保留 `LICENSE` 与 `NOTICE`（JAR 内也包含这两份文件）；
2. 保留作者署名 `b00l00y` 和项目名 `Maid AI Tools`，不要冒充原作者；
3. 转载、整合包分发或发布分支时，在发布页注明原项目与作者，让玩家知道原作者是谁。

游戏内可通过 `/--help` 查看作者与许可证信息，NeoForge 模组列表的 authors 字段也标注了 `b00l00y`。

## 非官方声明

本项目是非官方附属模组，与 Touhou Little Maid 的作者及维护者、Touhou Project（ZUN / Team Shanghai Alice）、Mojang Studios / Microsoft、NeoForge 均无隶属、合作、赞助或背书关系。本模组不打包 Minecraft、NeoForge 或 Touhou Little Maid 的文件；Touhou Little Maid 仅作为运行时前置依赖。

## 构建与测试

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File .\check-offline.ps1
```

构建脚本从本机整合包读取 classpath，不联网、不使用 Gradle；产物为 `build/maid_ai_tools-<version>.jar`。`build.ps1 -Deploy` 会部署到开发实例，使用前请确认游戏已完全退出。

## 发布与反馈

- 官方发布包请以作者发布的页面为准，并核对页面公布的 JAR SHA256。
- 反馈问题时请附上游戏版本、复现步骤、截图或 `logs/latest.log` 中对应片段。
- **请勿在反馈、截图或日志中上传 API Key、密码或其他个人敏感信息**；日志可能包含聊天内容与服务器地址，请先删除或打码。
- 测试版可能影响存档，请先备份存档再试用。

## 致谢

- [Touhou Little Maid](https://github.com/TartaricAcid/TouhouLittleMaid)（TartaricAcid 及贡献者）提供前置与联动接口。
- Minecraft / NeoForge 及其各自作者。
