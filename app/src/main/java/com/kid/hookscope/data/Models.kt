package com.kid.hookscope.data

import androidx.compose.runtime.Immutable

object PseudoApps {
    const val SYSTEM = "system"
    const val ANDROID = "android"

    fun isPseudo(pkg: String): Boolean = pkg == SYSTEM || pkg == ANDROID

    fun displayName(pkg: String): String = when (pkg) {
        SYSTEM -> "系统框架 (system)"
        ANDROID -> "系统框架 (android)"
        else -> pkg
    }
}

@Immutable
data class ScopeRow(
    val modulePkg: String,
    val appPkg: String,
    val userId: Int,
)

@Immutable
data class ModuleInfo(
    val pkg: String,
    val label: String,
    val versionName: String?,
    /** 模块自身的 versionCode（部分特殊渠道如 NoActive Pro 的 versionName 仅为 "Pro"，真实序号在这里） */
    val versionCode: Long = 0L,
    val installed: Boolean,
    val enabledUsers: Set<Int>,
    val disabledUsers: Set<Int>,
    val requestBlocked: Boolean,
    val scopes: List<ScopeRow>,
    val declaredScope: List<String>?,
    val staticScope: Boolean,
    /** 模块描述：新版取 android:description，旧版取 xposeddescription */
    val description: String? = null,
    /** 配置库 modules.apk_path 记录的 APK 路径（残留模块也保留） */
    val apkPath: String? = null,
    /** 记录的 APK 文件当前是否仍存在；null 表示没有记录路径 */
    val apkExists: Boolean? = null,
) {
    val isEnabled: Boolean get() = enabledUsers.isNotEmpty()
    /** 界面展示用的本地版本：versionName 无数字（如 "Pro"）时附带 versionCode，便于理解版本新旧 */
    val versionDisplay: String
        get() = when {
            versionName.isNullOrBlank() -> "未知"
            versionName.none { it.isDigit() } && versionCode > 0L -> "$versionName ($versionCode)"
            else -> versionName
        }
    val hasGlobalScope: Boolean get() = scopes.any { PseudoApps.isPseudo(it.appPkg) }
    val actualPkgs: List<String> get() = scopes.map { it.appPkg }.distinct()

    /**
     * null = 模块没有声明 scope.list；true/false = 该包是否在声明范围内。
     * system 与 android 视为同一个"系统框架"概念。
     */
    fun declares(pkg: String): Boolean? {
        val declared = declaredScope ?: return null
        return if (PseudoApps.isPseudo(pkg)) declared.any { PseudoApps.isPseudo(it) } else pkg in declared
    }
}

@Immutable
data class HookRef(
    val modulePkg: String,
    val logCount: Int,
    val moduleHasGlobalScope: Boolean,
)

@Immutable
data class AppEntry(
    val pkg: String,
    val label: String,
    val isPseudo: Boolean,
    val installed: Boolean,
    val refs: List<HookRef>,
)

@Immutable
data class LogModuleHit(
    val modulePkg: String,
    val tag: String,
    val count: Int,
    val lastTime: String,
    val lastMessage: String,
)

@Immutable
data class LogProcess(
    val process: String,
    val appPkg: String?,
    val hits: List<LogModuleHit>,
) {
    val totalCount: Int get() = hits.sumOf { it.count }
}

enum class WarningLevel { WARN, INFO }

/** 声明顺序即诊断页的分组显示顺序：先风险类，再信息类 */
enum class WarningCategory(val title: String, val description: String) {
    GLOBAL_SCOPE("系统框架作用域", "模块勾选了 system / android，运行在系统框架进程，可通过系统服务影响几乎所有应用"),
    OVER_DECLARED("超出声明作用域", "实际勾选范围超出了模块 APK 中 scope.list 的声明"),
    EMPTY_SCOPE("已启用但作用域为空", "模块已启用但没有勾选任何应用，不会被注入"),
    LOG_OUTSIDE("日志出现在作用域外", "模块在未勾选它的进程里输出了日志，可能是历史日志或经系统框架间接生效"),
    UNDER_DECLARED("声明了但未勾选", "scope.list 里有声明，但配置库没有勾选"),
    MISSING_APP("作用域包含未安装应用", "勾选了未安装的包，属于失效条目"),
    RESIDUAL_MODULE("残留模块记录", "配置库里有记录，但应用已卸载或对当前用户不可见"),
    SCOPE_BLOCKED("已屏蔽作用域申请", "用户屏蔽了该模块发起的作用域申请"),
}

@Immutable
data class WarningItem(
    val level: WarningLevel,
    val category: WarningCategory,
    val title: String,
    val detail: String,
    val modulePkg: String? = null,
    val appPkg: String? = null,
)

@Immutable
data class FrameworkInfo(
    val version: String,
    val versionCode: String,
    val schemaVersion: Int,
    val schemaKind: String,
    val logFile: String?,
    val loadedAt: Long,
)

@Immutable
data class Snapshot(
    val framework: FrameworkInfo,
    val modules: List<ModuleInfo>,
    val apps: List<AppEntry>,
    val logProcesses: List<LogProcess>,
    val warnings: List<WarningItem>,
    val logLineCount: Int,
    val logMatchedLines: Int,
    val labelOf: Map<String, String>,
    /** 模块包名 → APK 路径，用于在 PackageManager 看不到模块时兜底加载图标 */
    val apkPathOf: Map<String, String>,
) {
    val enabledModuleCount: Int get() = modules.count { it.isEnabled }
    val hookedAppCount: Int get() = apps.count { !it.isPseudo && it.installed && it.refs.isNotEmpty() }
    val globalModuleCount: Int get() = modules.count { it.isEnabled && it.hasGlobalScope }
}
