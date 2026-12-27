package com.kid.hookscope

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kid.hookscope.data.ExportMode
import com.kid.hookscope.data.LsposedReader
import com.kid.hookscope.data.ModuleUpdater
import com.kid.hookscope.data.ReportBuilder
import com.kid.hookscope.data.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

sealed interface UiState {
    data object Loading : UiState
    data class Error(val message: String) : UiState
    data class Ready(val snapshot: Snapshot) : UiState
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val reader = LsposedReader(app)
    private val _state = MutableStateFlow<UiState>(UiState.Loading)
    val state: StateFlow<UiState> = _state

    // ---- 模块更新 ----
    /** 单个模块的安装进度：percent 为下载百分比(0..100)，installing=true 表示下载已完成正在安装 */
    data class InstallTask(val percent: Int = 0, val installing: Boolean = false)

    data class UpdateUiState(
        val checking: Boolean = false,
        val results: Map<String, ModuleUpdater.CheckResult> = emptyMap(),
        val lastCheckAt: Long = 0L,
        val installTasks: Map<String, InstallTask> = emptyMap(),
        val installingAll: Boolean = false,
        val batchDone: Int = 0,
        val batchTotal: Int = 0,
        val toast: String? = null,
        /** 自动检查进度：autoTotal=0 表示仍在同步 LSPosed 索引；autoDone 为已处理模块数 */
        val autoChecking: Boolean = false,
        val autoDone: Int = 0,
        val autoTotal: Int = 0,
        /** 自动检查因 GitHub 限流中止时，记录配额重置时间（秒级时间戳）用于界面提示 */
        val rateLimitResetAt: Long = 0L,
    )
    private val _updateState = MutableStateFlow(UpdateUiState())
    val updateState: StateFlow<UpdateUiState> = _updateState

    private var autoCheckedOnLaunch = false

    init {
        // 启动时直接加载持久化的检查结果，打开「模块与更新」页即可看到上次的结论，无需重新请求
        val app = getApplication<Application>()
        _updateState.value = _updateState.value.copy(
            results = ModuleUpdater.loadResults(app),
            lastCheckAt = ModuleUpdater.lastCheckAt(app),
        )
        refresh()
    }

    fun refresh() {
        _state.value = UiState.Loading
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val snapshot = reader.readAll()
                _state.value = UiState.Ready(snapshot)
                // 每次打开应用自动检查一次（增量：只请求 1 小时外的模块）
                if (!autoCheckedOnLaunch) {
                    autoCheckedOnLaunch = true
                    autoCheckModuleUpdates()
                }
            } catch (t: Throwable) {
                _state.value = UiState.Error(t.message ?: t.javaClass.simpleName)
            }
        }
    }

    /**
     * 每次打开应用自动触发的增量检查：
     * 只请求「超过 1 小时未检查」或「从未成功检查」的模块；1 小时内成功查过的（无论有无更新）直接复用缓存、不请求。
     * 成功结果即时落盘，遇到限流则静默中止并保留已缓存结果。
     */
    private fun autoCheckModuleUpdates() {
        if (_updateState.value.checking || _updateState.value.autoChecking) return
        val snap = (state.value as? UiState.Ready)?.snapshot ?: return
        val modules = snap.modules.filter { it.installed }
        if (modules.isEmpty()) return
        _updateState.update {
            it.copy(autoChecking = true, autoDone = 0, autoTotal = 0, rateLimitResetAt = 0L)
        }
        ModuleUpdater.resetProgress(0)
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            // 以已持久化的结果为底稿，1 小时内的记录（含无更新）全程保留
            val results = HashMap(ModuleUpdater.loadResults(app))
            val rateLimited = AtomicBoolean(false)
            var rateLimitResetSec = 0L
            val total = AtomicInteger(0)
            val done = AtomicInteger(0)
            fun publish(d: Int, t: Int) {
                ModuleUpdater.setProgress(ModuleUpdater.Progress(d, t))
                _updateState.update {
                    it.copy(autoDone = d, autoTotal = t, autoChecking = true)
                }
            }
            try {
                // 仅请求缓存过期（>1 小时）或无缓存的模块
                val stale = modules.filter { !ModuleUpdater.resultFresh(app, it.pkg) }
                val needDiscover = stale.filter {
                    ModuleUpdater.getRepo(app, it.pkg) == null && !ModuleUpdater.autoFailed(app, it.pkg)
                }
                val needCheck = stale.filter { ModuleUpdater.getRepo(app, it.pkg) != null }
                total.set(needDiscover.size + needCheck.size)
                publish(0, total.get())

                for (chunk in needDiscover.chunked(4)) {
                    if (rateLimited.get()) break
                    val jobs = chunk.map { m ->
                        async {
                            try {
                                val found = ModuleUpdater.discoverRepo(app, m.pkg)
                                if (found != null) {
                                    val rel = found.second
                                    val r = ModuleUpdater.CheckResult(
                                        pkg = m.pkg, localVersion = m.versionName, release = rel,
                                        hasUpdate = ModuleUpdater.isNewer(rel.version, m.versionName, m.versionCode, rel.versionCode),
                                        localVersionCode = m.versionCode,
                                    )
                                    ModuleUpdater.saveResult(app, r)
                                    synchronized(results) { results[m.pkg] = r }
                                }
                            } catch (e: ModuleUpdater.RateLimitException) {
                                rateLimited.set(true)
                                rateLimitResetSec = e.resetAtSec
                            }
                        }
                    }
                    jobs.forEach { it.await() }
                    publish(done.addAndGet(chunk.size), total.get())
                }
                if (rateLimited.get()) return@launch

                for (chunk in needCheck.chunked(4)) {
                    if (rateLimited.get()) break
                    val jobs = chunk.map { m ->
                        async {
                            try {
                                val r = ModuleUpdater.check(app, m.pkg, m.versionName, m.versionCode)
                                ModuleUpdater.saveResult(app, r)
                                synchronized(results) { results[m.pkg] = r }
                            } catch (e: ModuleUpdater.RateLimitException) {
                                rateLimited.set(true)
                                rateLimitResetSec = e.resetAtSec
                            }
                        }
                    }
                    jobs.forEach { it.await() }
                    publish(done.addAndGet(chunk.size), total.get())
                }
                _updateState.value = _updateState.value.copy(
                    results = results,
                    lastCheckAt = if (rateLimited.get()) _updateState.value.lastCheckAt else System.currentTimeMillis(),
                )
            } catch (e: ModuleUpdater.RateLimitException) {
                // 限流静默中止，不影响已缓存结果；只记录重置时间供界面提示
                rateLimited.set(true)
                if (rateLimitResetSec == 0L) rateLimitResetSec = e.resetAtSec
            } finally {
                if (rateLimited.get() && rateLimitResetSec == 0L) {
                    rateLimitResetSec = ModuleUpdater.lastResetAtSec
                }
                _updateState.update {
                    it.copy(
                        autoChecking = false,
                        autoDone = done.get(),
                        autoTotal = total.get(),
                        rateLimitResetAt = if (rateLimited.get()) rateLimitResetSec else 0L,
                    )
                }
            }
        }
    }

    /**
     * 手动「检查更新」：全部重新检查（忽略 1 小时 TTL）。
     * 事务性：检查全程不写库；只有全部检查成功才一次性提交数据库，
     * 否则（限流或任一模块失败）完全不写库，界面只展示上次的记录。
     */
    fun checkModuleUpdates(forceRescan: Boolean = false) {
        val snap = (state.value as? UiState.Ready)?.snapshot ?: return
        // 屏蔽卸载残留，只检查实际已安装的模块
        val modules = snap.modules.filter { it.installed }
        if (_updateState.value.checking) return
        val app = getApplication<Application>()
        val lastResults = ModuleUpdater.loadResults(app) // 失败时只展示上次的记录
        _updateState.value = _updateState.value.copy(checking = true, toast = null, rateLimitResetAt = 0L)
        viewModelScope.launch(Dispatchers.IO) {
            // 暂存本轮结果，全部成功前不落盘
            val staged = HashMap<String, ModuleUpdater.CheckResult>()
            val stagedRepos = HashMap<String, String>()
            val rateLimited = AtomicBoolean(false)
            val anyError = AtomicBoolean(false)
            var rateLimitResetSec = 0L

            try {
                // 第一步：自动发现（commit=false 不写库；重新扫描时忽略失败冷却）
                val needDiscover = modules.filter { ModuleUpdater.getRepo(app, it.pkg) == null }
                for (chunk in needDiscover.chunked(4)) {
                    if (rateLimited.get()) break
                    val jobs = chunk.map { m ->
                        async {
                            try {
                                val found = ModuleUpdater.discoverRepo(
                                    app, m.pkg, commit = false, ignoreFailCache = forceRescan,
                                )
                                if (found != null) {
                                    val (repo, rel) = found
                                    val r = ModuleUpdater.CheckResult(
                                        pkg = m.pkg, localVersion = m.versionName, release = rel,
                                        hasUpdate = ModuleUpdater.isNewer(rel.version, m.versionName, m.versionCode, rel.versionCode),
                                        localVersionCode = m.versionCode,
                                    )
                                    synchronized(staged) {
                                        staged[m.pkg] = r
                                        stagedRepos[m.pkg] = repo
                                    }
                                }
                            } catch (e: ModuleUpdater.RateLimitException) {
                                rateLimited.set(true)
                                if (rateLimitResetSec == 0L) rateLimitResetSec = e.resetAtSec
                            }
                        }
                    }
                    jobs.forEach { it.await() }
                }
                if (rateLimited.get()) throw ModuleUpdater.RateLimitException(rateLimitResetSec)

                // 第二步：全部已绑定模块重新检查最新版本（不写库）
                val bound = modules.filter { ModuleUpdater.getRepo(app, it.pkg) != null }
                for (chunk in bound.chunked(4)) {
                    if (rateLimited.get()) break
                    val jobs = chunk.map { m ->
                        async {
                            try {
                                val r = ModuleUpdater.check(app, m.pkg, m.versionName, m.versionCode)
                                if (r.error != null) anyError.set(true)
                                synchronized(staged) { staged[m.pkg] = r }
                            } catch (e: ModuleUpdater.RateLimitException) {
                                rateLimited.set(true)
                                if (rateLimitResetSec == 0L) rateLimitResetSec = e.resetAtSec
                            }
                        }
                    }
                    jobs.forEach { it.await() }
                }
                if (rateLimited.get()) throw ModuleUpdater.RateLimitException(rateLimitResetSec)

                // 只有全部检查成功才一次性提交数据库
                if (anyError.get()) {
                    _updateState.value = _updateState.value.copy(
                        checking = false,
                        results = lastResults,
                        lastCheckAt = ModuleUpdater.lastCheckAt(app),
                        toast = "检查未全部成功，已保留上次记录，请稍后再试",
                    )
                    return@launch
                }
                ModuleUpdater.commitResults(app, staged, stagedRepos)
                val now = System.currentTimeMillis()
                val updates = staged.values.count { it.hasUpdate }
                val discovered = bound.count { ModuleUpdater.repoSource(app, it.pkg) == "lsp" } + stagedRepos.size
                _updateState.value = _updateState.value.copy(
                    checking = false,
                    results = staged,
                    lastCheckAt = now,
                    toast = "检查完成：识别 $discovered 个源，$updates 个可更新",
                )
            } catch (e: ModuleUpdater.RateLimitException) {
                // 限流属临时故障：不写库，只展示上次的记录；带上配额重置时间供界面提示
                val resetSec = e.resetAtSec.takeIf { it > 0L } ?: ModuleUpdater.lastResetAtSec
                _updateState.value = _updateState.value.copy(
                    checking = false,
                    results = lastResults,
                    lastCheckAt = ModuleUpdater.lastCheckAt(app),
                    rateLimitResetAt = resetSec,
                    toast = if (resetSec > 0L) {
                        val t = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(resetSec * 1000))
                        "GitHub 请求受限，约 $t 恢复，已保留上次记录"
                    } else {
                        "GitHub 请求暂时受限，已保留上次记录，请稍后再试"
                    },
                )
            }
        }
    }

    /** 手动绑定/解绑某模块的 GitHub 仓库，并立即重新检查该模块 */
    fun bindModuleRepo(pkg: String, repo: String?) {
        val app = getApplication<Application>()
        ModuleUpdater.setRepo(app, pkg, repo)
        val snap = (state.value as? UiState.Ready)?.snapshot ?: return
        val module = snap.modules.firstOrNull { it.pkg == pkg } ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val result = try {
                ModuleUpdater.check(app, pkg, module.versionName)
            } catch (e: ModuleUpdater.RateLimitException) {
                val resetSec = e.resetAtSec.takeIf { it > 0L } ?: ModuleUpdater.lastResetAtSec
                _updateState.value = _updateState.value.copy(
                    toast = if (resetSec > 0L) {
                        val t = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(resetSec * 1000))
                        "GitHub API 限流，约 $t 恢复"
                    } else {
                        "GitHub API 限流，稍后再试"
                    },
                )
                return@launch
            }
            val next = HashMap(_updateState.value.results)
            next[pkg] = result
            _updateState.value = _updateState.value.copy(
                results = next,
                toast = if (repo == null) "已解除绑定" else if (result.error != null) "检查失败：${result.error}" else "已绑定并更新检查",
            )
        }
    }

    /** 下载进度回调统一映射到 InstallTask：null 表示下载 100% 后进入安装阶段 */
    private fun installTaskOf(pct: Int?): InstallTask =
        if (pct == null) InstallTask(100, installing = true) else InstallTask(pct, installing = false)

    /** 单个更新：下载新版 APK 并 root 静默安装，进度显示在对应按钮上 */
    fun installModuleUpdate(pkg: String, apkUrl: String) {
        if (_updateState.value.installTasks.containsKey(pkg) || _updateState.value.installingAll) return
        _updateState.update {
            it.copy(installTasks = it.installTasks + (pkg to InstallTask(0)), toast = null)
        }
        viewModelScope.launch(Dispatchers.IO) {
            val res = ModuleUpdater.downloadAndInstall(getApplication(), pkg, apkUrl) { pct ->
                val task = installTaskOf(pct)
                _updateState.update { st -> st.copy(installTasks = st.installTasks + (pkg to task)) }
            }
            val msg = if (res.isSuccess) "安装成功，可重启设备让模块生效" else "安装失败：${res.exceptionOrNull()?.message ?: "未知错误"}"
            _updateState.update {
                it.copy(installTasks = it.installTasks - pkg, toast = msg)
            }
            if (res.isSuccess) {
                onSinglePkgInstalled(pkg)
            }
        }
    }

    /** 全部更新：多线程同时下载并安装所有可更新且带 APK 的模块；每装好一个立即从可更新列表消失 */
    fun installAllUpdates() {
        val cur = _updateState.value
        if (cur.installingAll || cur.installTasks.isNotEmpty()) return
        val targets = cur.results.values.filter { it.hasUpdate && !it.release?.apkUrl.isNullOrBlank() }
        if (targets.isEmpty()) return
        // 预先给所有目标置 0% 任务，按钮立即进入进度态
        _updateState.update {
            it.copy(
                installingAll = true, batchDone = 0, batchTotal = targets.size, toast = null,
                installTasks = targets.associate { r -> r.pkg to InstallTask(0) },
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val succeeded = Collections.synchronizedSet(HashSet<String>())
            val jobs = targets.map { r ->
                async {
                    val url = r.release?.apkUrl ?: return@async
                    val res = ModuleUpdater.downloadAndInstall(app, r.pkg, url) { pct ->
                        val task = installTaskOf(pct)
                        _updateState.update { st -> st.copy(installTasks = st.installTasks + (r.pkg to task)) }
                    }
                    if (res.isSuccess) {
                        succeeded.add(r.pkg)
                        // 装完一个立即清除可更新标记，无需等其他模块
                        onSinglePkgInstalled(r.pkg)
                    }
                    _updateState.update { st ->
                        st.copy(
                            installTasks = st.installTasks - r.pkg,
                            batchDone = st.batchDone + 1,
                        )
                    }
                }
            }
            jobs.awaitAll()
            val ok = succeeded.size
            val fail = targets.size - ok
            _updateState.update {
                it.copy(
                    installingAll = false,
                    toast = "全部更新完成：成功 $ok 个" + if (fail > 0) "，失败 $fail 个" else "",
                )
            }
        }
    }

    /**
     * 单个模块安装成功后的即时处理：
     *  1) 立刻把 results 中该模块 hasUpdate 置 false 并落盘 → 「可更新」tab 卡片与计数立即消失/减少；
     *  2) 轻量查询 PackageManager 中刚装好的 versionName/versionCode 回填快照，不做全量重扫、不闪列表。
     */
    private fun onSinglePkgInstalled(pkg: String) {
        val app = getApplication<Application>()
        val approxVersion = _updateState.value.results[pkg]?.release?.version
        ModuleUpdater.markResultInstalled(app, pkg, approxVersion)
        _updateState.update { st ->
            val r = st.results[pkg] ?: return@update st
            st.copy(
                results = st.results + (pkg to r.copy(
                    localVersion = approxVersion ?: r.localVersion,
                    hasUpdate = false,
                    error = null,
                )),
            )
        }
        viewModelScope.launch(Dispatchers.IO) { syncInstalledModules(setOf(pkg)) }
    }

    /**
     * 轻量回填已更新模块的版本号：只查这几个包的 PackageInfo（毫秒级），
     * 不调用全量 reader.readAll()，不经过 Loading 态，避免列表闪烁。
     */
    private fun syncInstalledModules(pkgs: Set<String>) {
        if (pkgs.isEmpty()) return
        try {
            val app = getApplication<Application>()
            val pm = app.packageManager
            val versions = HashMap<String, Pair<String?, Long>>()
            pkgs.forEach { pkg ->
                runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull()?.let { pi ->
                    versions[pkg] = pi.versionName to pi.longVersionCode
                }
            }
            val current = _state.value as? UiState.Ready ?: return
            val merged = current.snapshot.copy(
                modules = current.snapshot.modules.map { m ->
                    val nv = versions[m.pkg]
                    if (nv != null) m.copy(versionName = nv.first ?: m.versionName, versionCode = nv.second) else m
                }
            )
            _state.value = UiState.Ready(merged)
            _updateState.update { st ->
                val next = HashMap(st.results)
                pkgs.forEach { pkg ->
                    val r = next[pkg] ?: return@forEach
                    val nv = versions[pkg]
                    val newVer = nv?.first ?: r.localVersion
                    val newCode = nv?.second ?: r.localVersionCode
                    next[pkg] = r.copy(
                        localVersion = newVer,
                        localVersionCode = newCode,
                        hasUpdate = false,
                        error = null,
                    )
                    ModuleUpdater.markResultInstalled(app, pkg, newVer, newCode)
                }
                st.copy(results = next)
            }
        } catch (_: Throwable) {
            // 同步失败不影响安装结果（可更新标记已在安装成功时立即清除）
        }
    }

    fun clearUpdateToast() {
        _updateState.value = _updateState.value.copy(toast = null)
    }

    /** 按范围生成导出文件（写入应用缓存 exports/），失败或无数据时返回 null */
    suspend fun exportReport(mode: ExportMode = ExportMode.Full): File? = withContext(Dispatchers.IO) {
        val snap = (state.value as? UiState.Ready)?.snapshot ?: return@withContext null
        try {
            val content = ReportBuilder.build(mode, snap, reader.readRawLog())
            val dir = File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val prefix = when (mode) {
                is ExportMode.Full -> "HookScope-full"
                is ExportMode.AllLogs -> "HookScope-logs"
                is ExportMode.Module -> "HookScope-module-" + mode.pkg.substringAfterLast('.').take(24)
            }
            val file = File(dir, "$prefix-$stamp.txt")
            file.writeText(content)
            file
        } catch (_: Throwable) {
            null
        }
    }

}
