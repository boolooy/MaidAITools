# ADR-0006 保留无 Gradle 的 javac 构建

- 状态：已接受（2026-12-16，记录既有做法）

## 背景
`build.ps1` 直接以整合包内的 MC（srg 映射客户端 JAR）、TLM 与依赖库为 classpath 编译，已稳定使用数十个版本；`check-offline.ps1` 复用 `build\javac.args`。

## 决策
继续使用；不引入 Gradle/ModDevGradle。离线测试必须在 `build.ps1` 之后运行。

## 备选与否决理由
- 迁移到 ModDevGradle：利于发布与 GameTest，但需要下载与映射配置、可能与整合包内修改过的 TLM 不一致；当前收益不足 —— 推迟到发布准备阶段重新评估（与 TD-3、TD-4 一起）。

## 后果
- 无法使用 NeoForge GameTest；实机验证依赖调试命令与桌面操作（TD-5）。