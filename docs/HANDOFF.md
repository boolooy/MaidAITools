# HANDOFF — 跨会话交接（每次覆盖写，只写最近一次）

- 时间：2026-12-18
- 会话：发布署名落地 + GitHub 用户名修正（boolooy）

## 本次完成
1. 用户创建了 GitHub 仓库 `https://github.com/boolooy/MaidAITools`（实际用户名 `boolooy`，署名仍用 `b00l00y`）。
   - 全局把仓库链接从 `github.com/b00l00y` 改为 `github.com/boolooy`（README、`About.java`、`neoforge.mods.toml` 的 displayURL/issueTrackerURL、`docs/RELEASE_v1.8.0-m1-beta.md`）。
   - Git 本地配置：`user.name=b00l00y`、`user.email=boolooy@users.noreply.github.com`（历史提交保留旧 `dev@local`，未改写）。
2. 游戏内署名：`---关于`、`/maidtools about` 显示作者/MIT/源码地址/非官方声明；`HandbookScreen` 面板下方显示 `Maid AI Tools · b00l00y`（已实机截图 `%LOCALAPPDATA%\Temp\opencode\about-handbook.png`）；`/--help` 作者行、补全“关于”；`MANIFEST.MF` 写入 `Implementation-Vendor: b00l00y`；JAR 含 `LICENSE`、`NOTICE`。
3. 构建与验证：179 源构建成功；离线 35 组全部通过；DEV02 已部署最新 JAR（SHA256 `825166C509379BE6493C5ECFA256E36ADCFFC91EE1ED845C08968D746153E2DA`）；游戏未运行。
4. 测试包：桌面 `M1约定-测试包-20261218\` 与 zip 同步为新 JAR、LICENSE、NOTICE、更新后的两份说明；zip SHA256 `F7C769D9C4453673E499AFF10D624576FDF8DBE10CAA90033E708D6D37EA9064`；旧备份 `.orig.bak` 保留。`docs/playtest/M1-round2.md`、`docs/STATUS.md`、`docs/RELEASE_v1.8.0-m1-beta.md` 的哈希已同步。
5. Git：提交 `release: point repo links to github.com/boolooy (v1.8.0-m1-beta)`；移动附注标签 `v1.8.0-m1-beta` 到该提交；推送到 `origin`（main 与 tag）。

## 待办 / 用户可选
- 在 GitHub 仓库的 Releases 页面用 `docs/RELEASE_v1.8.0-m1-beta.md` 作为正文发布 `v1.8.0-m1-beta`，上传 `源码\build\maid_ai_tools-1.8.0.jar` 与 `桌面\女仆附属模组\M1约定-测试包-20261218.zip`。
- 未做 GPG 签名 tag；未做软件著作权登记（可选）。

## 下一步（产品）
- M1 第二轮试玩（`docs/playtest/M1-round2.md`），等用户和试玩者填问卷后判定 M1。
