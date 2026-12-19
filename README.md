# HookScope

HookScope 是一个基于 **Kotlin + Jetpack Compose** 的 Android 应用，用于扫描和分析设备上已安装的 LSPosed / Xposed 模块、Hook 状态与相关日志，并生成可导出的诊断报告。

> 运行环境提示：部分能力依赖 **Root 权限** 以及设备上的 LSPosed 环境。

## 功能概览

- 扫描已安装应用与加载的 Xposed 模块
- 查看模块信息、Hook 状态与诊断数据
- 读取并解析 LSPosed 相关日志
- 生成并导出诊断报告（`ReportBuilder`）
- 通过 Root Shell 执行系统查询（`RootShell`）

## 项目结构

```
HookScope/
├── build.gradle.kts            # 根构建脚本
├── settings.gradle.kts
├── gradle.properties.example   # 本地配置模板（复制为 gradle.properties）
├── gradle/wrapper/             # Gradle Wrapper
└── app/
    ├── build.gradle.kts
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/kid/hookscope/
        │   ├── MainActivity.kt
        │   ├── MainViewModel.kt
        │   ├── data/           # LsposedReader、Models、ReportBuilder、RootShell
        │   └── ui/             # HookScopeApp、Screens、Components、Theme
        └── res/                # 图标、颜色、主题等资源
```

大致适配版本
- Android SDK `compileSdk = 36` / `minSdk = 26`
- 安卓8到安卓17
