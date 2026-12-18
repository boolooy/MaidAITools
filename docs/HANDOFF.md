# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-18
- 会话：发布署名落地（MIT 保持现状；游戏内署名、Git 署名、测试包与标签）

## 本次完成
1. 新增 `About.java`（项目名、作者 `b00l00y`、MIT、源码地址 `https://github.com/b00l00y/MaidAITools`、`text()`/`tell()` 与手账页脚文本）。
2. 游戏内署名：
   - `---关于`（`RemoteMaidChat`）与 `/maidtools about`（`MaidToolsCommand`，所有玩家）显示作者、MIT、源码地址与非官方声明；
   - `HandbookScreen` 面板下方居中显示 `Maid AI Tools · b00l00y`（屏幕高度足够时；实机截图确认）；
   - `MaidHelp` 的 `/--help` 作者行改用 `About.HELP_LINE`，管理分类补一行 `---关于 / /maidtools about`；`MaidCompletions` 补全 `关于`；
   - `build.ps1` 用 `--manifest` 写入 `Implementation-Title/Version/Vendor: b00l00y`（此前 jar 工具会覆盖自写 manifest，已修正）；`neoforge.mods.toml` 增加 `displayURL` 与 `issueTrackerURL`。
3. `README.md` 重写：MIT 法律义务与“额外请求”分开写；加入 GitHub 仓库与 Issues 地址、官方渠道说明、构建与反馈隐私提醒。新增 `docs/RELEASE_v1.8.0-m1-beta.md` 作为 Release 说明（含哈希、前置、功能、已知情况）。
4. 构建与验证：179 源构建成功；离线 35 组全部通过；部署到 DEV02 并实机确认 `---关于`、`/maidtools about`、手账页脚（`%LOCALAPPDATA%\Temp\opencode\about-handbook.png`）。部署 SHA256 `1CB93E89AC7B7A29FD3E523042C072D511FEC8B324ABDE769365D9B719959CE5`；游戏已退出。
5. 测试包：桌面 `M1约定-测试包-20261218\` 与 `.zip` 同步为最新 JAR + LICENSE + NOTICE + 更新后的两份说明（哈希已更新）；zip SHA256 `8B42312D16846DEF98AEEED1DF614767381587BB7EA790F985F160722ABB928E`；旧 zip 备份 `.orig.bak` 保留。更新 `docs/playtest/M1-round2.md` 哈希。
6. Git：本地配置 `user.name=b00l00y`、`user.email=b00l00y@users.noreply.github.com`；本次提交起使用真实署名；打附注标签 `v1.8.0-m1-beta`（无 GPG，未签名）。

## 未完成 / 需要用户
- 公开仓库尚未创建（用户 GitHub 用户名假定 `b00l00y`，仓库名 `MaidAITools`）。创建后 `git remote add origin … && git push -u origin main && git push origin v1.8.0-m1-beta`，并在 Releases 上传 `build/maid_ai_tools-1.8.0.jar` 与 zip，正文用 `docs/RELEASE_v1.8.0-m1-beta.md`。若用户名或仓库名不同，需要全局替换 README/About/mods.toml 中的 URL 后重新构建、部署、打包。
- 未做 GPG 签名 tag；未做软件著作权登记（可选）。
- 历史提交仍是 `maid-ai-tools-dev <dev@local>`（未改写历史）。
