package com.kid.hookscope.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.util.zip.ZipFile

/**
 * 只读解析器：
 *  1. 用 root 把 /data/adb/lspd 的配置库和最新日志复制到应用私有缓存（源目录零写入）
 *  2. 解析配置库（兼容新版 modules_state schema 与旧版 mid schema）
 *  3. 读取模块 APK 的 META-INF/xposed/scope.list 声明
 *  4. 解析 modules_*.log 得到「进程 → 模块」的运行记录
 */
class LsposedReader(private val context: Context) {

    private val cacheDir = File(context.cacheDir, "lsp").apply { mkdirs() }
    private val dbFile = File(cacheDir, "modules_config.db")
    private val logCopy = File(cacheDir, "modules.log")

    private data class RawDb(
        val userVersion: Int,
        val legacy: Boolean,
        val moduleApkPaths: Map<String, String?>,
        val enabled: Map<String, Set<Int>>,
        val disabled: Map<String, Set<Int>>,
        val blocked: Set<String>,
        val scopes: List<ScopeRow>,
    )

    private data class ApkMeta(
        val declaredScope: List<String>?,
        val staticScope: Boolean,
    )

    private class HitAcc {
        var tag: String = ""
        var count: Int = 0
        var lastTime: String = ""
        var lastMessage: String = ""
    }

    fun readAll(): Snapshot {
        if (!RootShell.isRootAvailable()) {
            throw IllegalStateException("未获得 root 权限。root 仅用于把 LSPosed 的配置库与日志复制到应用缓存，本应用不会写入任何配置。首次使用请在 KernelSU / Magisk 的授权弹窗中点击允许，然后重试。")
        }
        val pull = pullFromDevice()
        if (pull.contains("NOLSPD")) {
            throw IllegalStateException("设备上没有找到 /data/adb/lspd，可能未安装 LSPosed。")
        }
        if (!dbFile.exists() || dbFile.length() == 0L) {
            throw IllegalStateException("读取配置库失败：/data/adb/lspd/config/modules_config.db 不存在或为空。")
        }

        val (version, versionCode, logName) = parsePullHeader(pull)
        val raw = readDatabase()
        val logInfo = parseLogFile()

        val pm = context.packageManager
        val installedInfos: List<ApplicationInfo> = try {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        } catch (t: Throwable) {
            emptyList()
        }
        val installedSet = installedInfos.map { it.packageName }.toHashSet()
        val labels = HashMap<String, String>()
        for (ai in installedInfos) {
            labels[ai.packageName] = runCatching { ai.loadLabel(pm).toString() }.getOrDefault(ai.packageName)
        }
        labels[PseudoApps.SYSTEM] = PseudoApps.displayName(PseudoApps.SYSTEM)
        labels[PseudoApps.ANDROID] = PseudoApps.displayName(PseudoApps.ANDROID)

        // ---- 模块 ----
        // 部分模块（隐藏类）对普通应用不可见：PackageManager 查不到，但 LSPosed 配置库记录了 APK 路径，
        // 直接解析 APK 归档拿 label / version，保证界面显示名字和图标而不是包名。
        val aiMap = installedInfos.associateBy { it.packageName }
        val apkPathOf = HashMap<String, String>()
        val modules: List<ModuleInfo> = raw.moduleApkPaths.map { (pkg, apkPath) ->
            val aiPm = aiMap[pkg] ?: runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
            val readablePath = apkPath?.takeIf { it.isNotBlank() && File(it).canRead() }
                ?: aiPm?.sourceDir?.takeIf { File(it).canRead() }
            val archive = if (readablePath != null) {
                runCatching { pm.getPackageArchiveInfo(readablePath, PackageManager.GET_META_DATA) }.getOrNull()
            } else {
                null
            }
            val ai = aiPm ?: archive?.applicationInfo
            val rawLabel = ai?.let { runCatching { it.loadLabel(pm).toString() }.getOrNull() }
            val label = rawLabel?.takeIf { it.isNotBlank() && it != pkg } ?: pkg
            val piPm = if (aiPm != null) runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() else null
            val ver = archive?.versionName ?: piPm?.versionName
            val verCode = archive?.longVersionCode ?: piPm?.longVersionCode ?: 0L
            val srcDir = readablePath ?: aiPm?.sourceDir
            val meta = if (srcDir != null) readApkMeta(pkg, srcDir) else ApkMeta(null, false)
            val description = readModuleDescription(pkg, aiPm, archive?.applicationInfo, readablePath)
            val recordedApkPath = apkPath?.takeIf { it.isNotBlank() }
            labels[pkg] = label
            if (srcDir != null) apkPathOf[pkg] = srcDir
            ModuleInfo(
                pkg = pkg,
                label = label,
                versionName = ver,
                versionCode = verCode,
                installed = aiPm != null || archive != null,
                enabledUsers = raw.enabled[pkg] ?: emptySet(),
                disabledUsers = raw.disabled[pkg] ?: emptySet(),
                requestBlocked = pkg in raw.blocked,
                scopes = raw.scopes.filter { it.modulePkg == pkg }.sortedWith(compareBy({ it.appPkg }, { it.userId })),
                declaredScope = meta.declaredScope,
                staticScope = meta.staticScope,
                description = description,
                apkPath = recordedApkPath,
                apkExists = recordedApkPath?.let { runCatching { File(it).exists() }.getOrDefault(false) },
            )
        }.sortedWith(
            compareBy<ModuleInfo> {
                when {
                    !it.installed -> 2   // 未安装（残留记录）排最后
                    it.isEnabled -> 0     // 已启用
                    else -> 1             // 已安装但未启用
                }
            }.thenBy { it.label.lowercase() }
        )

        val moduleByPkg = modules.associateBy { it.pkg }

        // ---- 日志 → (module, appPkg) 计数 ----
        val logCounts = HashMap<Pair<String, String>, Int>()
        val logProcesses = ArrayList<LogProcess>()
        for ((process, accs) in logInfo.byProcess) {
            val appPkg = mapProcessToPkg(process, installedSet)
            val hits = accs.map { (modulePkg, acc) ->
                val key = modulePkg to (appPkg ?: process)
                logCounts[key] = (logCounts[key] ?: 0) + acc.count
                LogModuleHit(
                    modulePkg = modulePkg,
                    tag = acc.tag,
                    count = acc.count,
                    lastTime = acc.lastTime,
                    lastMessage = acc.lastMessage,
                )
            }.sortedByDescending { it.count }
            logProcesses.add(LogProcess(process, appPkg, hits))
        }
        logProcesses.sortWith(
            compareBy<LogProcess> { if (it.appPkg == PseudoApps.SYSTEM) 0 else 1 }
                .thenByDescending { it.totalCount }
                .thenBy { it.process }
        )

        // ---- 应用（反向索引） ----
        val scopeByApp = HashMap<String, MutableList<ScopeRow>>()
        for (row in raw.scopes) scopeByApp.getOrPut(row.appPkg) { ArrayList() }.add(row)

        fun logCountFor(modulePkg: String, appPkg: String): Int =
            if (PseudoApps.isPseudo(appPkg)) {
                (logCounts[modulePkg to PseudoApps.SYSTEM] ?: 0) + (logCounts[modulePkg to PseudoApps.ANDROID] ?: 0)
            } else {
                logCounts[modulePkg to appPkg] ?: 0
            }

        fun refsFor(appPkg: String): List<HookRef> {
            val rows = scopeByApp[appPkg] ?: return emptyList()
            val map = LinkedHashMap<String, HookRef>()
            for (row in rows) {
                val m = moduleByPkg[row.modulePkg] ?: continue
                if (row.userId !in m.enabledUsers) continue
                val lc = logCountFor(m.pkg, appPkg)
                val existing = map[m.pkg]
                if (existing == null || existing.logCount < lc) {
                    map[m.pkg] = HookRef(m.pkg, lc, m.hasGlobalScope)
                }
            }
            return map.values.sortedWith(
                compareByDescending<HookRef> { it.logCount }
                    .thenBy { moduleByPkg[it.modulePkg]?.label?.lowercase() ?: it.modulePkg }
            )
        }

        val apps = ArrayList<AppEntry>()
        for (ai in installedInfos) {
            val pkg = ai.packageName
            apps.add(AppEntry(pkg, labels[pkg] ?: pkg, false, true, refsFor(pkg)))
        }
        for (pseudo in listOf(PseudoApps.SYSTEM, PseudoApps.ANDROID)) {
            val rows = scopeByApp[pseudo]
            if (!rows.isNullOrEmpty()) {
                apps.add(AppEntry(pseudo, PseudoApps.displayName(pseudo), true, true, refsFor(pseudo)))
            }
        }
        for ((pkg, rows) in scopeByApp) {
            if (pkg in installedSet || PseudoApps.isPseudo(pkg)) continue
            if (rows.none { moduleByPkg[it.modulePkg]?.isEnabled == true }) continue
            apps.add(AppEntry(pkg, pkg, false, false, refsFor(pkg)))
        }
        apps.sortWith(
            compareBy<AppEntry> { if (it.refs.isEmpty()) 1 else 0 }
                .thenByDescending { it.refs.size }
                .thenBy { it.label.lowercase() }
        )

        // ---- 诊断提示 ----
        val warnings = buildWarnings(modules, moduleByPkg, installedSet, scopeByApp, logCounts, labels)

        val framework = FrameworkInfo(
            version = version,
            versionCode = versionCode,
            schemaVersion = raw.userVersion,
            schemaKind = if (raw.legacy) "旧版 schema（mid 关联，enabled 全局）" else "modules_state（按用户启用）",
            logFile = logName,
            loadedAt = System.currentTimeMillis(),
        )

        return Snapshot(
            framework = framework,
            modules = modules,
            apps = apps,
            logProcesses = logProcesses,
            warnings = warnings,
            logLineCount = logInfo.totalLines,
            logMatchedLines = logInfo.matchedLines,
            labelOf = labels,
            apkPathOf = apkPathOf,
        )
    }

    /** 读取复制到缓存的原始 modules 日志（用于导出报告），超过上限时只保留尾部 */
    fun readRawLog(maxChars: Int = 400_000): String {
        if (!logCopy.exists()) return ""
        val text = try {
            logCopy.readText()
        } catch (_: Throwable) {
            return ""
        }
        return if (text.length <= maxChars) text else text.takeLast(maxChars)
    }

    // ------------------------------------------------------------------ root 拉取

    private fun pullFromDevice(): String {
        val c = cacheDir.absolutePath
        val script = """
            rm -f '$c/modules_config.db' '$c/modules_config.db-wal' '$c/modules_config.db-shm' '$c/modules.log'
            if [ ! -d /data/adb/lspd ]; then echo NOLSPD; exit 0; fi
            cp /data/adb/lspd/config/modules_config.db '$c/modules_config.db' 2>/dev/null || true
            if [ -f /data/adb/lspd/config/modules_config.db-wal ]; then cp /data/adb/lspd/config/modules_config.db-wal '$c/modules_config.db-wal'; fi
            LOG=${'$'}(ls -t /data/adb/lspd/log/modules_*.log 2>/dev/null | head -n 1)
            echo "LOG=${'$'}LOG"
            if [ -n "${'$'}LOG" ]; then cat "${'$'}LOG" > '$c/modules.log'; fi
            chmod 666 '$c'/* 2>/dev/null || true
            echo '===PROP==='
            cat /data/adb/modules/zygisk_lsposed/module.prop 2>/dev/null || true
            echo '===END==='
        """.trimIndent()
        return RootShell.exec(script, 60).output
    }

    private fun parsePullHeader(output: String): Triple<String, String, String?> {
        var version = "未知"
        var versionCode = "—"
        var logName: String? = null
        for (line in output.lineSequence()) {
            val t = line.trim()
            if (t.startsWith("LOG=")) {
                logName = t.removePrefix("LOG=").takeIf { it.isNotBlank() }?.substringAfterLast('/')
            }
        }
        val prop = output.substringAfter("===PROP===", "").substringBefore("===END===")
        for (line in prop.lineSequence()) {
            val kv = line.split("=", limit = 2)
            if (kv.size != 2) continue
            when (kv[0].trim()) {
                "version" -> version = kv[1].trim()
                "versionCode" -> versionCode = kv[1].trim()
            }
        }
        return Triple(version, versionCode, logName)
    }

    // ------------------------------------------------------------------ 配置库

    private fun readDatabase(): RawDb {
        val db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            val userVersion = db.rawQuery("PRAGMA user_version", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            val tables = HashSet<String>()
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                while (c.moveToNext()) c.getString(0)?.let { tables.add(it) }
            }
            val moduleCols = columnsOf(db, "modules")
            val legacy = "mid" in moduleCols

            val apkPaths = LinkedHashMap<String, String?>()
            val enabled = LinkedHashMap<String, MutableSet<Int>>()
            val disabled = LinkedHashMap<String, MutableSet<Int>>()
            val blocked = HashSet<String>()
            val scopes = ArrayList<ScopeRow>()

            if (legacy) {
                val midToPkg = HashMap<Long, String>()
                db.rawQuery("SELECT mid, module_pkg_name, apk_path, enabled FROM modules", null).use { c ->
                    while (c.moveToNext()) {
                        val pkg = c.getString(1) ?: continue
                        midToPkg[c.getLong(0)] = pkg
                        apkPaths[pkg] = if (c.isNull(2)) null else c.getString(2)
                        if (c.getInt(3) == 1) enabled.getOrPut(pkg) { HashSet() }.add(0)
                        else disabled.getOrPut(pkg) { HashSet() }.add(0)
                    }
                }
                db.rawQuery("SELECT mid, app_pkg_name, user_id FROM scope", null).use { c ->
                    while (c.moveToNext()) {
                        val pkg = midToPkg[c.getLong(0)] ?: continue
                        val app = c.getString(1) ?: continue
                        scopes.add(ScopeRow(pkg, app, c.getInt(2)))
                    }
                }
            } else {
                db.rawQuery("SELECT module_pkg_name, apk_path FROM modules", null).use { c ->
                    while (c.moveToNext()) {
                        val pkg = c.getString(0) ?: continue
                        apkPaths[pkg] = if (c.isNull(1)) null else c.getString(1)
                    }
                }
                if ("modules_state" in tables) {
                    db.rawQuery("SELECT module_pkg_name, user_id, enabled, scope_request_blocked FROM modules_state", null).use { c ->
                        while (c.moveToNext()) {
                            val pkg = c.getString(0) ?: continue
                            val uid = c.getInt(1)
                            if (pkg !in apkPaths) apkPaths[pkg] = null
                            if (c.getInt(2) == 1) enabled.getOrPut(pkg) { HashSet() }.add(uid)
                            else disabled.getOrPut(pkg) { HashSet() }.add(uid)
                            if (c.getInt(3) == 1) blocked.add(pkg)
                        }
                    }
                }
                db.rawQuery("SELECT module_pkg_name, app_pkg_name, user_id FROM scope", null).use { c ->
                    while (c.moveToNext()) {
                        val pkg = c.getString(0) ?: continue
                        val app = c.getString(1) ?: continue
                        scopes.add(ScopeRow(pkg, app, c.getInt(2)))
                    }
                }
            }
            return RawDb(userVersion, legacy, apkPaths, enabled, disabled, blocked, scopes)
        } finally {
            db.close()
        }
    }

    private fun columnsOf(db: SQLiteDatabase, table: String): Set<String> {
        val cols = HashSet<String>()
        try {
            db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                val nameIdx = c.getColumnIndex("name")
                while (c.moveToNext()) if (nameIdx >= 0) cols.add(c.getString(nameIdx))
            }
        } catch (_: Throwable) {
        }
        return cols
    }

    /**
     * 读取模块自身的作用说明：
     *  - 新版模块：android:description 资源（loadDescription）
     *  - 旧版模块：AndroidManifest meta-data xposeddescription（字符串或字符串资源）
     * 已安装时走 PackageManager；隐藏/残留模块用 APK 归档兜底。
     */
    private fun readModuleDescription(
        pkg: String,
        aiPm: ApplicationInfo?,
        archiveAi: ApplicationInfo?,
        apkPath: String?,
    ): String? {
        val pm = context.packageManager

        fun resolveMeta(ai: ApplicationInfo): String? {
            val raw = ai.metaData?.get("xposeddescription") ?: return null
            val text = when (raw) {
                is String -> raw
                is Int -> runCatching { pm.getResourcesForApplication(ai).getString(raw) }.getOrNull()
                else -> null
            }
            return text?.trim()?.takeIf { it.isNotEmpty() }
        }

        if (aiPm != null) {
            val withMeta = runCatching { pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA) }.getOrNull() ?: aiPm
            val desc = runCatching { withMeta.loadDescription(pm)?.toString()?.trim() }.getOrNull()
            if (!desc.isNullOrEmpty()) return desc
            resolveMeta(withMeta)?.let { return it }
        }
        if (archiveAi != null && apkPath != null) {
            archiveAi.sourceDir = apkPath
            archiveAi.publicSourceDir = apkPath
            val desc = runCatching { archiveAi.loadDescription(pm)?.toString()?.trim() }.getOrNull()
            if (!desc.isNullOrEmpty()) return desc
            resolveMeta(archiveAi)?.let { return it }
        }
        return null
    }

    // ------------------------------------------------------------------ 模块 APK 声明

    private fun readApkMeta(pkg: String, sourceDir: String?): ApkMeta {
        var dir = sourceDir
        if (dir == null || !File(dir).canRead()) {
            // 兜底：只读复制到缓存再解析（仍然不写设备上的任何配置）
            if (sourceDir != null) {
                val copy = File(cacheDir, "apk_${pkg.hashCode()}.apk")
                if (!copy.exists() || copy.length() == 0L) {
                    RootShell.exec("cat '${sourceDir.replace("'", "")}' > '${copy.absolutePath}' && chmod 666 '${copy.absolutePath}'", 30)
                }
                if (copy.exists() && copy.length() > 0) dir = copy.absolutePath
            }
        }
        if (dir == null) return ApkMeta(null, false)
        return try {
            ZipFile(dir).use { zip ->
                val declared = zip.getEntry("META-INF/xposed/scope.list")?.let { entry ->
                    zip.getInputStream(entry).bufferedReader().use { reader ->
                        reader.readLines()
                            .map { it.trim() }
                            .filter { it.isNotEmpty() && !it.startsWith("#") }
                            .distinct()
                    }
                }
                var staticScope = false
                zip.getEntry("META-INF/xposed/module.prop")?.let { entry ->
                    zip.getInputStream(entry).bufferedReader().use { reader ->
                        reader.readLines().forEach { line ->
                            val kv = line.split("=", limit = 2)
                            if (kv.size == 2 && kv[0].trim() == "staticScope") {
                                staticScope = kv[1].trim().equals("true", ignoreCase = true)
                            }
                        }
                    }
                }
                ApkMeta(declared?.takeIf { it.isNotEmpty() }, staticScope)
            }
        } catch (_: Throwable) {
            ApkMeta(null, false)
        }
    }

    // ------------------------------------------------------------------ 日志

    private data class LogInfo(
        val byProcess: LinkedHashMap<String, LinkedHashMap<String, HitAcc>>,
        val totalLines: Int,
        val matchedLines: Int,
    )

    private val logRegex = Regex(
        """^\[\s*(\S+)\s+(\d+):\s*(\d+):\s*(\d+)\s+[VDIWEF]/\S+\s*\]\s*\(([^)]*)\)\[([^,\]]*),([^,\]]*),([^,\]]*),([^,\]]*),([^,\]]*)\]\s?(.*)$"""
    )

    private fun parseLogFile(): LogInfo {
        val byProcess = LinkedHashMap<String, LinkedHashMap<String, HitAcc>>()
        var total = 0
        var matched = 0
        if (!logCopy.exists()) return LogInfo(byProcess, 0, 0)
        logCopy.bufferedReader().use { reader ->
            reader.forEachLine { line ->
                total++
                val m = logRegex.find(line) ?: return@forEachLine
                matched++
                val time = m.groupValues[1]
                val process = m.groupValues[5].ifBlank { "?" }
                val modulePkg = m.groupValues[6]
                val tag = m.groupValues[7]
                val message = m.groupValues[11]
                if (modulePkg.isBlank()) return@forEachLine
                val acc = byProcess.getOrPut(process) { LinkedHashMap() }
                    .getOrPut(modulePkg) { HitAcc() }
                acc.tag = tag
                acc.count++
                acc.lastTime = time
                acc.lastMessage = message
            }
        }
        return LogInfo(byProcess, total, matched)
    }

    private fun mapProcessToPkg(process: String, installed: Set<String>): String? {
        if (process == PseudoApps.SYSTEM) return PseudoApps.SYSTEM
        if (process in installed) return process
        val base = process.substringBefore(':')
        if (base in installed) return base
        // 进程名可能比包名多一段（如 com.huawei.hwid.core），逐段剥离再匹配
        var candidate = base
        while (candidate.contains('.')) {
            candidate = candidate.substringBeforeLast('.')
            if (candidate in installed) return candidate
        }
        return null
    }

    // ------------------------------------------------------------------ 诊断

    private fun buildWarnings(
        modules: List<ModuleInfo>,
        moduleByPkg: Map<String, ModuleInfo>,
        installed: Set<String>,
        scopeByApp: Map<String, List<ScopeRow>>,
        logCounts: Map<Pair<String, String>, Int>,
        labels: Map<String, String>,
    ): List<WarningItem> {
        val list = ArrayList<WarningItem>()
        for (m in modules) {
            if (m.isEnabled) {
                if (m.scopes.isEmpty()) {
                    list.add(
                        WarningItem(
                            WarningLevel.WARN,
                            WarningCategory.EMPTY_SCOPE,
                            "已启用但作用域为空：${m.label}",
                            "模块已启用，但没有勾选任何应用，不会被注入任何进程。",
                            modulePkg = m.pkg,
                        )
                    )
                }
                if (m.hasGlobalScope) {
                    val pseudo = m.scopes.map { it.appPkg }.filter { PseudoApps.isPseudo(it) }.distinct().joinToString(" / ")
                    list.add(
                        WarningItem(
                            WarningLevel.WARN,
                            WarningCategory.GLOBAL_SCOPE,
                            "系统框架作用域：${m.label}",
                            "勾选了 $pseudo。模块会运行在系统框架进程中，可通过系统服务影响几乎所有应用，影响范围远超单个应用。",
                            modulePkg = m.pkg,
                        )
                    )
                }
                val declared = m.declaredScope
                if (declared != null) {
                    val actual = m.actualPkgs
                    val extra = actual.filter { pkg -> m.declares(pkg) == false }
                    if (extra.isNotEmpty()) {
                        list.add(
                            WarningItem(
                                WarningLevel.WARN,
                                WarningCategory.OVER_DECLARED,
                                "超出声明作用域：${m.label}",
                                "模块在 META-INF/xposed/scope.list 中声明的范围为 ${declared.joinToString(", ") { labels[it] ?: it }}，但配置库中额外勾选了：${extra.joinToString(", ") { labels[it] ?: it }}。",
                                modulePkg = m.pkg,
                            )
                        )
                    }
                    val missing = declared.filter { d ->
                        (PseudoApps.isPseudo(d) || d in installed) && m.declares(d) == false
                    }
                    if (missing.isNotEmpty()) {
                        list.add(
                            WarningItem(
                                WarningLevel.INFO,
                                WarningCategory.UNDER_DECLARED,
                                "声明了但未勾选：${m.label}",
                                "scope.list 声明了 ${missing.joinToString(", ") { labels[it] ?: it }}，但当前配置库没有勾选。",
                                modulePkg = m.pkg,
                            )
                        )
                    }
                }
                val missingScoped = m.actualPkgs.filter { !PseudoApps.isPseudo(it) && it !in installed }
                if (missingScoped.isNotEmpty()) {
                    list.add(
                        WarningItem(
                            WarningLevel.INFO,
                            WarningCategory.MISSING_APP,
                            "作用域包含未安装应用：${m.label}",
                            "勾选了未安装的包：${missingScoped.joinToString(", ") { labels[it] ?: it }}，属于失效条目。",
                            modulePkg = m.pkg,
                        )
                    )
                }
            }
            if (!m.installed) {
                list.add(
                    WarningItem(
                        WarningLevel.INFO,
                        WarningCategory.RESIDUAL_MODULE,
                        "残留模块记录：${m.pkg}",
                        "配置库中存在该模块，但应用已卸载（或对当前用户不可见）。",
                        modulePkg = m.pkg,
                    )
                )
            }
            if (m.requestBlocked) {
                list.add(
                    WarningItem(
                        WarningLevel.INFO,
                        WarningCategory.SCOPE_BLOCKED,
                        "已屏蔽作用域申请：${m.label}",
                        "用户已屏蔽该模块发起的作用域申请（modules_state.scope_request_blocked = 1）。",
                        modulePkg = m.pkg,
                    )
                )
            }
        }

        // 日志里出现、但不在配置作用域内的组合
        for ((key, count) in logCounts) {
            val (modPkg, appPkg) = key
            val m = moduleByPkg[modPkg] ?: continue
            if (!m.isEnabled || appPkg == modPkg) continue
            if (PseudoApps.isPseudo(appPkg)) {
                if (m.hasGlobalScope) continue
            } else {
                if (appPkg in m.actualPkgs) continue
                if (appPkg !in installed) continue
            }
            list.add(
                WarningItem(
                    WarningLevel.INFO,
                    WarningCategory.LOG_OUTSIDE,
                    "日志出现在作用域外：${m.label} → ${labels[appPkg] ?: appPkg}",
                    "该模块在 $appPkg 的进程日志中出现（$count 条），但当前作用域并未勾选它。可能是作用域调整前的历史日志，或经由系统框架间接生效。",
                    modulePkg = m.pkg,
                    appPkg = appPkg,
                )
            )
        }

        return list.sortedWith(compareBy({ it.category.ordinal }, { it.title }))
    }
}
