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

## 环境要求

- Android Studio（建议最新稳定版）
- JDK 17
- Android SDK `compileSdk = 36` / `minSdk = 26`
- Gradle Wrapper 已包含在仓库中，无需单独安装 Gradle

## 快速开始

```bash
git clone https://github.com/1ij502812-ui/HookScope.git
cd HookScope
```

1. 复制配置模板并填写本地路径与签名信息：

```bash
cp gradle.properties.example gradle.properties
```

2. 在 `gradle.properties` 中设置 `sdk.dir`（或先在 Android Studio 中打开项目自动生成 `local.properties`），以及 Release 签名相关字段。
3. 构建 Debug 版本：

```bash
./gradlew assembleDebug
```

> 如仅需编译调试，可暂时移除 `app/build.gradle.kts` 中 `release` 的 `signingConfig`，或按模板补齐签名配置。

## 安全与提交说明

仓库已通过 `.gitignore` 排除以下本地敏感内容，请勿提交：

- `local.properties`（本地 SDK 路径）
- `gradle.properties`（含 Release 签名密码）
- `app/keystore/` 与 `*.jks` / `*.keystore` 等签名文件
- `.gradle/`、`app/build/` 等构建缓存与产物

## License

未指定开源协议。如需开源，可在仓库根目录添加 `LICENSE` 文件。
