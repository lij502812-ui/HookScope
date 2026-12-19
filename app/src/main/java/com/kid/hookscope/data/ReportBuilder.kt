package com.kid.hookscope.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 导出范围 */
sealed interface ExportMode {
    /** 完整诊断报告：提示 + 模块作用域 + 反向索引 + 日志 + 原始日志 */
    data object Full : ExportMode

    /** 仅日志：进程→模块汇总 + 原始 modules 日志 */
    data object AllLogs : ExportMode

    /** 单个模块的日志：模块信息 + 该模块的进程记录 + 原始日志中属于它的行 */
    data class Module(val pkg: String) : ExportMode
}

/**
 * 把一次只读快照整理成纯文本诊断报告（Markdown 结构），方便直接交给其他 AI 或贴进对话里分析。
 */
object ReportBuilder {

    fun build(mode: ExportMode, snap: Snapshot, rawLog: String): String = when (mode) {
        is ExportMode.Full -> buildFull(snap, rawLog)
        is ExportMode.AllLogs -> buildAllLogs(snap, rawLog)
        is ExportMode.Module -> buildModuleLogs(snap, mode.pkg, rawLog)
    }

    // ------------------------------------------------------------------ 完整报告

    private fun buildFull(snap: Snapshot, rawLog: String): String {
        val sb = StringBuilder()
        appendHeader(sb, snap, "HookScope 诊断报告（LSPosed 作用域只读透视）")
        sb.appendLine()

        sb.appendLine("## 一、诊断提示（按类别）")
        if (snap.warnings.isEmpty()) {
            sb.appendLine("（无）")
        } else {
            val grouped = snap.warnings.groupBy { it.category }
            for (cat in WarningCategory.entries) {
                val list = grouped[cat] ?: continue
                sb.appendLine()
                sb.appendLine("### ${cat.title}（${list.size}）")
                for (w in list) {
                    sb.appendLine("- [${if (w.level == WarningLevel.WARN) "警告" else "信息"}] ${w.title}")
                    sb.appendLine("  ${w.detail}")
                }
            }
        }
        sb.appendLine()

        // 只列已启用的 LSPosed 模块；已停用、未安装残留、以及非 LSPosed 的 root 管理器模块都不导出
        val listedModules = snap.modules.filter { it.isEnabled }
        sb.appendLine("## 二、模块与作用域（仅已启用的 LSPosed 模块，共 ${listedModules.size}）")
        for ((i, m) in listedModules.withIndex()) {
            sb.appendLine()
            val ver = m.versionName?.let { " · v$it" } ?: ""
            sb.appendLine("### ${i + 1}. ${m.label}（${m.pkg}）· 已启用$ver")
            if (!m.description.isNullOrBlank()) {
                sb.appendLine("- 模块说明：${m.description}")
            }
            if (!m.installed) {
                sb.appendLine("- 残留记录：系统中找不到该模块应用（APK ${if (m.apkExists == true) "仍存在，可能只是被隐藏" else "已不存在"}）")
            }
            if (m.enabledUsers.isNotEmpty()) {
                sb.appendLine("- 启用用户：${m.enabledUsers.sorted().joinToString(", ")}")
            }
            if (m.requestBlocked) sb.appendLine("- 已屏蔽作用域申请")
            sb.appendLine("- 声明作用域(scope.list)：${m.declaredScope?.joinToString(", ") { nameOf(snap, it) } ?: "未声明"}")
            if (m.scopes.isEmpty()) {
                sb.appendLine("- 实际作用域：无")
            } else {
                sb.appendLine("- 实际作用域（${m.scopes.size} 条）：")
                for (row in m.scopes) {
                    val extra = if (m.declares(row.appPkg) == false) "（超出声明）" else ""
                    val logCount = logCountFor(snap, m.pkg, row.appPkg)
                    val logPart = if (logCount > 0) "，日志 $logCount 条" else ""
                    sb.appendLine("  - ${nameOf(snap, row.appPkg)}（${row.appPkg}）user=${row.userId}$extra$logPart")
                }
            }
        }
        sb.appendLine()

        sb.appendLine("## 三、应用 → 模块 反向索引（仅已启用模块）")
        val hooked = snap.apps.filter { it.refs.isNotEmpty() }
        if (hooked.isEmpty()) {
            sb.appendLine("（无）")
        } else {
            for (app in hooked) {
                sb.appendLine()
                sb.appendLine("### ${app.label}（${app.pkg}）")
                for (ref in app.refs) {
                    val label = snap.labelOf[ref.modulePkg] ?: ref.modulePkg
                    val m = snap.modules.firstOrNull { it.pkg == ref.modulePkg }
                    val flags = buildList {
                        add(if (ref.logCount > 0) "日志 ${ref.logCount} 条" else "日志未见")
                        if (ref.moduleHasGlobalScope && !app.isPseudo) add("模块含系统框架作用域")
                        if (m != null && m.declares(app.pkg) == false) add("超出声明")
                    }.joinToString(" · ")
                    sb.appendLine("- $label（${ref.modulePkg}）：$flags")
                }
            }
        }
        sb.appendLine()

        appendLogSections(sb, snap, rawLog)
        return sb.toString()
    }

    // ------------------------------------------------------------------ 仅全部日志

    private fun buildAllLogs(snap: Snapshot, rawLog: String): String {
        val sb = StringBuilder()
        appendHeader(sb, snap, "HookScope 日志导出（全部）")
        sb.appendLine()
        appendLogSections(sb, snap, rawLog)
        return sb.toString()
    }

    // ------------------------------------------------------------------ 单个模块日志

    private fun buildModuleLogs(snap: Snapshot, modulePkg: String, rawLog: String): String {
        val sb = StringBuilder()
        val m = snap.modules.firstOrNull { it.pkg == modulePkg }
        val label = snap.labelOf[modulePkg] ?: modulePkg
        appendHeader(sb, snap, "HookScope 模块日志导出：$label")
        sb.appendLine()
        sb.appendLine("## 模块信息")
        if (m == null) {
            sb.appendLine("- 模块：$label（$modulePkg）")
            sb.appendLine("- 配置库中未找到该模块记录（可能已卸载，仅日志里残留）")
        } else {
            val state = if (m.isEnabled) "已启用" else "已停用"
            sb.appendLine("- 模块：${m.label}（${m.pkg}）· $state${m.versionName?.let { " · v$it" } ?: ""}")
            if (!m.description.isNullOrBlank()) sb.appendLine("- 模块说明：${m.description}")
            sb.appendLine("- 启用用户：${if (m.enabledUsers.isEmpty()) "无" else m.enabledUsers.sorted().joinToString(", ")}")
            sb.appendLine("- 声明作用域(scope.list)：${m.declaredScope?.joinToString(", ") { nameOf(snap, it) } ?: "未声明"}")
            sb.appendLine("- 实际作用域（${m.scopes.size} 条）：${
                if (m.scopes.isEmpty()) "无"
                else m.scopes.joinToString("；") { "${nameOf(snap, it.appPkg)}（${it.appPkg}）user=${it.userId}" }
            }")
        }
        sb.appendLine()

        sb.appendLine("## 该模块的日志：进程 → 模块")
        var any = false
        for (proc in snap.logProcesses) {
            val hits = proc.hits.filter { it.modulePkg == modulePkg }
            if (hits.isEmpty()) continue
            any = true
            sb.appendLine()
            val title = proc.appPkg?.let { nameOf(snap, it) } ?: proc.process
            sb.appendLine("### $title · 进程 ${proc.process} · 共 ${hits.sumOf { it.count }} 条")
            for (hit in hits) {
                sb.appendLine("- tag=${hit.tag} · ${hit.count} 条 · 最后 ${hit.lastTime}")
                sb.appendLine("  ${hit.lastMessage.replace("\n", " ").take(400)}")
            }
        }
        if (!any) sb.appendLine("（解析后的日志中没有该模块的记录）")
        sb.appendLine()

        sb.appendLine("## 原始日志中属于该模块的行")
        val lines = rawLog.lineSequence().filter { it.contains("[$modulePkg,") }.toList()
        if (lines.isEmpty()) {
            sb.appendLine("（无）")
        } else {
            sb.appendLine("```")
            if (lines.size > 2000) {
                sb.appendLine("（共 ${lines.size} 行，仅保留最后 2000 行）")
                lines.takeLast(2000).forEach { sb.appendLine(it) }
            } else {
                lines.forEach { sb.appendLine(it) }
            }
            sb.appendLine("```")
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ 公共片段

    private fun appendHeader(sb: StringBuilder, snap: Snapshot, title: String) {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val versionText = snap.framework.version +
            if (snap.framework.version.contains(snap.framework.versionCode)) "" else " (${snap.framework.versionCode})"
        sb.appendLine("# $title")
        sb.appendLine()
        sb.appendLine("- 生成时间：$time")
        sb.appendLine("- LSPosed 版本：$versionText")
        sb.appendLine("- 配置库 schema：v${snap.framework.schemaVersion} · ${snap.framework.schemaKind}")
        sb.appendLine("- 日志文件：${snap.framework.logFile ?: "未找到"}")
        sb.appendLine("- 日志解析：${snap.logLineCount} 行，匹配 ${snap.logMatchedLines} 条")
        sb.appendLine("- 统计：已启用模块 ${snap.enabledModuleCount}/${snap.modules.size} · 被 Hook 应用 ${snap.hookedAppCount} · 系统作用域模块 ${snap.globalModuleCount} · 诊断提示 ${snap.warnings.size}")
        sb.appendLine("- 说明：本文件由只读工具生成，仅包含读取到的配置与日志，未修改任何 LSPosed 设置。")
    }

    private fun appendLogSections(sb: StringBuilder, snap: Snapshot, rawLog: String) {
        sb.appendLine("## 日志：进程 → 模块")
        if (snap.logProcesses.isEmpty()) {
            sb.appendLine("（未解析到日志）")
        } else {
            for (proc in snap.logProcesses) {
                sb.appendLine()
                val title = proc.appPkg?.let { nameOf(snap, it) } ?: proc.process
                sb.appendLine("### $title · 进程 ${proc.process} · 共 ${proc.totalCount} 条")
                for (hit in proc.hits) {
                    sb.appendLine("- ${snap.labelOf[hit.modulePkg] ?: hit.modulePkg}（${hit.modulePkg}）· tag=${hit.tag} · ${hit.count} 条 · 最后 ${hit.lastTime}")
                    sb.appendLine("  ${hit.lastMessage.replace("\n", " ").take(400)}")
                }
            }
        }
        sb.appendLine()

        sb.appendLine("## 原始 modules 日志")
        if (rawLog.isBlank()) {
            sb.appendLine("（日志为空或未找到）")
        } else {
            sb.appendLine("```")
            sb.append(rawLog.trimEnd())
            sb.appendLine()
            sb.appendLine("```")
        }
    }

    private fun nameOf(snap: Snapshot, pkg: String): String =
        snap.labelsafe(pkg)

    private fun Snapshot.labelsafe(pkg: String): String =
        labelOf[pkg] ?: if (PseudoApps.isPseudo(pkg)) PseudoApps.displayName(pkg) else pkg

    private fun logCountFor(snap: Snapshot, modulePkg: String, appPkg: String): Int {
        val app = snap.apps.firstOrNull { it.pkg == appPkg } ?: return 0
        return app.refs.firstOrNull { it.modulePkg == modulePkg }?.logCount ?: 0
    }
}
