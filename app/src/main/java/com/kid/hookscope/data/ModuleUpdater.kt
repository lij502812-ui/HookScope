package com.kid.hookscope.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.Collator
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 模块更新检查与安装：
 *  - 通过 GitHub 网页端点（releases/latest 302 + expanded_assets）查询最新版本，不占用 API 匿名配额
 *  - 内置常见映射 + 用户手动绑定（SharedPreferences 持久化）
 *  - 下载最新 APK 到应用缓存，用内置 root 执行 pm install -r --user 0 -i com.android.vending 静默覆盖安装
 *
 * 所有方法都应运行在 IO 线程。
 */
object ModuleUpdater {

    data class ReleaseInfo(
        val repo: String,            // "owner/name"
        val tag: String,             // 最新 release 的 tag_name
        val version: String,         // 规范化后的版本号
        val apkUrl: String?,         // 首个 .apk 资产下载直链
        val notes: String?,          // release body 摘要
        val publishedAt: String?,
        val htmlUrl: String?,        // release 页面
        val versionCode: Long? = null, // 若 tag 形如 "<versionCode>-<ver>" 则取前缀数字（LSP 仓库惯例）
    )

    data class CheckResult(
        val pkg: String,
        val localVersion: String?,
        val release: ReleaseInfo? = null,
        val hasUpdate: Boolean = false,
        val error: String? = null,
        val localVersionCode: Long = 0L,
    )

    /** GitHub 未认证 API 限流（60 次/小时）：属于临时故障，不能当作「无更新源」缓存 */
    class RateLimitException(
        /** 配额重置时间（毫秒时间戳），0 表示未知 */
        val resetAtSec: Long = 0L,
    ) : IllegalStateException("GitHub API 限流，稍后再试")

    /** 最近一次请求被限流时的配额重置时间（秒级时间戳），供界面提示「何时恢复」 */
    @Volatile var lastResetAtSec: Long = 0L
        private set

    /** LSPosed 官方模块仓库组织：仓库名即模块包名，精确匹配、零误匹配 */
    private const val LSP_REPO_ORG = "Xposed-Modules-Repo"

    /** 内置补充映射（LSPosed 官方仓库未收录时的兜底）；用户绑定优先 */
    private val BUILTIN_REPOS: Map<String, String> = mapOf(
        "com.tsng.hidemyapplist" to "Dr-TSNG/HideMyApplist",
        "org.lsposed.hiddenapbypass" to "LSPosed/HiddenApiBypass",
        "com.github.kyuubiran.ezxhelper" to "kyuubiran/EzXHelper",
        "com.sevtinge.hyperceiler" to "Sevtinge/HyperCeiler",
    )

    private const val PREFS_NAME = "module_update_repos"
    private const val KEY_PREFIX = "repo:"           // 用户手动绑定
    private const val KEY_AUTO_PREFIX = "auto_repo:" // 自动发现成功并缓存
    private const val KEY_AUTO_FAIL = "auto_fail:"   // 旧版永久失败标记（已废弃，兼容清理）
    private const val KEY_AUTO_FAIL_AT = "auto_fail_at:" // 自动发现失败时间（短 TTL，避免偶发失败永久屏蔽）
    private const val AUTO_FAIL_TTL = 10 * 60 * 1000L     // 失败缓存仅 10 分钟，过期后自动重试
    private const val KEY_LSP_INDEX = "lsp_repo_index"     // 旧版全量索引缓存（仅作兜底）
    private const val KEY_LSP_MEMBER = "lsp_member:"       // 按包名直探是否在 LSP 官方仓库的布尔结果
    private const val KEY_LSP_INDEX_AT = "lsp_repo_index_at" // 索引同步完成时间
    private const val KEY_LSP_INDEX_PAGE = "lsp_repo_index_page" // 断点续传页码
    private const val KEY_LSP_INDEX_DONE = "lsp_repo_index_done" // 索引是否完整同步
    private const val LSP_INDEX_TTL = 12 * 3600 * 1000L     // 索引 12 小时有效
    private const val KEY_RESULT_PREFIX = "result:"         // 检查成功的结果持久化（避免重复请求）
    private const val KEY_RESULT_AT_PREFIX = "result_at:"   // 每个模块上次成功检查的时间戳
    private const val RESULT_TTL = 60 * 60 * 1000L          // 单个模块 1 小时内不重复请求
    private const val KEY_CHECK_AT = "check_at"             // 上次完整检查时间
    private const val KEY_RESULT_SCHEMA = "result_schema"   // 结果缓存结构/比较规则版本
    private const val RESULT_SCHEMA = 2                     // v2：修复本地版本非数字（如 Pro）误报有更新

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 检查进度：done/total 为需要处理的模块数（索引同步阶段 total=0 表示还在拉索引） */
    data class Progress(val done: Int = 0, val total: Int = 0, val rateLimited: Boolean = false)

    /** 供界面实时读取的自动检查进度（每次打开的一次性自动检查会更新它） */
    @Volatile
    var progress: Progress = Progress()
        private set

    fun setProgress(p: Progress) {
        progress = p
    }

    /** 测试/手动检查前重置进度，避免残留上次的数值 */
    fun resetProgress(total: Int = 0) {
        setProgress(Progress(0, total))
    }

    /** 取某模块绑定的仓库：用户自定义 → 自动发现缓存 → 内置映射；返回 "owner/repo" 或 null */
    fun getRepo(context: Context, pkg: String): String? =
        prefs(context).getString(KEY_PREFIX + pkg, null)?.trim()?.takeIf { it.isNotEmpty() }
            ?: prefs(context).getString(KEY_AUTO_PREFIX + pkg, null)?.trim()?.takeIf { it.isNotEmpty() }
            ?: BUILTIN_REPOS[pkg]

    /** 仓库来源：manual / lsp / builtin / none */
    fun repoSource(context: Context, pkg: String): String {
        val p = prefs(context)
        if (!p.getString(KEY_PREFIX + pkg, null).isNullOrBlank()) return "manual"
        if (!p.getString(KEY_AUTO_PREFIX + pkg, null).isNullOrBlank()) return "lsp"
        if (BUILTIN_REPOS.containsKey(pkg)) return "builtin"
        return "none"
    }

    /** 是否为内置映射（未手动绑定、非自动发现） */
    fun isBuiltin(context: Context, pkg: String): Boolean = repoSource(context, pkg) == "builtin"

    fun setRepo(context: Context, pkg: String, repo: String?) {
        val editor = prefs(context).edit()
        val value = repo?.trim()?.takeIf { it.isNotEmpty() }
        if (value == null) {
            editor.remove(KEY_PREFIX + pkg)
        } else {
            editor.putString(KEY_PREFIX + pkg, value)
            // 手动绑定后清掉自动发现缓存，避免解绑后又冒出旧缓存
            editor.remove(KEY_AUTO_PREFIX + pkg)
            editor.remove(KEY_AUTO_FAIL + pkg)
            editor.remove(KEY_AUTO_FAIL_AT + pkg)
        }
        editor.apply()
    }

    private fun cacheAutoRepo(context: Context, pkg: String, repo: String?) {
        val editor = prefs(context).edit()
        if (repo == null) {
            // 只记失败时间、不永久屏蔽：偶发网络/超时不应让模块永远不推更新
            editor.putLong(KEY_AUTO_FAIL_AT + pkg, System.currentTimeMillis())
            editor.remove(KEY_AUTO_FAIL + pkg)
        } else {
            editor.putString(KEY_AUTO_PREFIX + pkg, repo)
            editor.remove(KEY_AUTO_FAIL + pkg)
            editor.remove(KEY_AUTO_FAIL_AT + pkg)
        }
        editor.apply()
    }

    fun autoFailed(context: Context, pkg: String): Boolean {
        val p = prefs(context)
        val at = p.getLong(KEY_AUTO_FAIL_AT + pkg, 0L)
        // 旧版永久标记一律视为失效，允许重新发现
        if (at > 0L) return System.currentTimeMillis() - at < AUTO_FAIL_TTL
        return false
    }

    /** 清除自动发现缓存，强制下次重新发现（用于「重新扫描」） */
    fun clearAutoCache(context: Context) {
        val editor = prefs(context).edit()
        prefs(context).all.keys.filter {
            it.startsWith(KEY_AUTO_PREFIX) || it.startsWith(KEY_AUTO_FAIL) || it.startsWith(KEY_AUTO_FAIL_AT) ||
                it.startsWith(KEY_RESULT_PREFIX) || it.startsWith(KEY_RESULT_AT_PREFIX)
        }.forEach { editor.remove(it) }
        editor.remove(KEY_CHECK_AT)
        editor.apply()
    }

    // ---- 检查结果持久化：成功查到的 release 直接落盘复用，避免每次打开重复请求 ----

    /** 读取已持久化的检查结果（按 pkg 索引）；比较规则升级时清一次旧结果缓存重算 */
    fun loadResults(context: Context): Map<String, CheckResult> {
        val p = prefs(context)
        if (p.getInt(KEY_RESULT_SCHEMA, 1) < RESULT_SCHEMA) {
            val ed = p.edit().putInt(KEY_RESULT_SCHEMA, RESULT_SCHEMA)
            p.all.keys.filter {
                it.startsWith(KEY_RESULT_PREFIX) || it.startsWith(KEY_RESULT_AT_PREFIX)
            }.forEach { ed.remove(it) }
            ed.apply()
            return emptyMap()
        }
        return p.all.mapNotNull { (k, v) ->
            if (!k.startsWith(KEY_RESULT_PREFIX) || v !is String) return@mapNotNull null
            val pkg = k.removePrefix(KEY_RESULT_PREFIX)
            val rel = decodeResult(v) ?: return@mapNotNull null
            pkg to rel
        }.toMap()
    }

    fun lastCheckAt(context: Context): Long = prefs(context).getLong(KEY_CHECK_AT, 0L)

    fun saveLastCheckAt(context: Context, at: Long) {
        prefs(context).edit().putLong(KEY_CHECK_AT, at).apply()
    }

    /** 只保存成功拿到 release 的结果；失败/无结果不缓存，下次重试 */
    fun saveResult(context: Context, r: CheckResult) {
        if (r.release == null || r.error != null) return
        prefs(context).edit()
            .putString(KEY_RESULT_PREFIX + r.pkg, encodeResult(r))
            .putLong(KEY_RESULT_AT_PREFIX + r.pkg, System.currentTimeMillis())
            .apply()
    }

    /** 该模块 1 小时内是否已成功检查过（无论有无更新，都保留不重查） */
    fun resultFresh(context: Context, pkg: String): Boolean {
        val p = prefs(context)
        if (!p.contains(KEY_RESULT_PREFIX + pkg)) return false
        val at = p.getLong(KEY_RESULT_AT_PREFIX + pkg, 0L)
        return at > 0L && System.currentTimeMillis() - at < RESULT_TTL
    }

    /**
     * 事务性一次性提交整批检查结果（手动全量检查「全部成功」后调用）。
     * 单次 edit().apply() 写入所有结果与时间戳，避免半途写库造成新旧混杂。
     * @param results 本轮成功的结果
     * @param discoveredRepos 本轮新发现的仓库（pkg -> repo）
     */
    fun commitResults(
        context: Context,
        results: Map<String, CheckResult>,
        discoveredRepos: Map<String, String>,
    ) {
        val now = System.currentTimeMillis()
        val editor = prefs(context).edit()
        // 先清掉旧的结果与时间戳，再写入本轮全部成功结果，避免残留过时记录
        prefs(context).all.keys.filter {
            it.startsWith(KEY_RESULT_PREFIX) || it.startsWith(KEY_RESULT_AT_PREFIX)
        }.forEach { editor.remove(it) }
        results.values.forEach { r ->
            if (r.release == null || r.error != null) return@forEach
            editor.putString(KEY_RESULT_PREFIX + r.pkg, encodeResult(r))
            editor.putLong(KEY_RESULT_AT_PREFIX + r.pkg, now)
        }
        discoveredRepos.forEach { (pkg, repo) ->
            editor.putString(KEY_AUTO_PREFIX + pkg, repo)
            editor.remove(KEY_AUTO_FAIL + pkg)
            editor.remove(KEY_AUTO_FAIL_AT + pkg)
        }
        editor.putLong(KEY_CHECK_AT, now)
        editor.apply()
    }

    /** 安装后同步：更新本地版本号并清除"可更新"标记，同时保留 release 信息供详情展示 */
    fun markResultInstalled(context: Context, pkg: String, newVersion: String?, newVersionCode: Long? = null) {
        val p = prefs(context)
        val raw = p.getString(KEY_RESULT_PREFIX + pkg, null) ?: return
        val r = decodeResult(raw) ?: return
        saveResult(
            context,
            r.copy(
                localVersion = newVersion,
                hasUpdate = false,
                localVersionCode = newVersionCode ?: r.localVersionCode,
            ),
        )
    }

    private fun encodeResult(r: CheckResult): String {
        val o = JSONObject()
        o.put("pkg", r.pkg)
        o.put("localVersion", r.localVersion)
        o.put("localVersionCode", r.localVersionCode)
        o.put("hasUpdate", r.hasUpdate)
        r.release?.let { rel ->
            val ro = JSONObject()
            ro.put("repo", rel.repo)
            ro.put("tag", rel.tag)
            ro.put("version", rel.version)
            ro.put("versionCode", rel.versionCode)
            ro.put("apkUrl", rel.apkUrl)
            ro.put("notes", rel.notes)
            ro.put("publishedAt", rel.publishedAt)
            ro.put("htmlUrl", rel.htmlUrl)
            o.put("release", ro)
        }
        return o.toString()
    }

    private fun decodeResult(s: String): CheckResult? = try {
        val o = JSONObject(s)
        val rel = o.optJSONObject("release")?.let { ro ->
            ReleaseInfo(
                repo = ro.optString("repo").orEmpty(),
                tag = ro.optString("tag").orEmpty(),
                version = ro.optString("version").orEmpty(),
                apkUrl = ro.optString("apkUrl").orEmpty().ifBlank { null },
                notes = ro.optString("notes").orEmpty().ifBlank { null },
                publishedAt = ro.optString("publishedAt").orEmpty().ifBlank { null },
                htmlUrl = ro.optString("htmlUrl").orEmpty().ifBlank { null },
                versionCode = if (ro.has("versionCode") && !ro.isNull("versionCode")) ro.optLong("versionCode") else null,
            )
        }
        CheckResult(
            pkg = o.optString("pkg").orEmpty(),
            localVersion = o.optString("localVersion").orEmpty().ifBlank { null },
            release = rel,
            hasUpdate = o.optBoolean("hasUpdate"),
            localVersionCode = o.optLong("localVersionCode", 0L),
        )
    } catch (_: Throwable) {
        null
    }

    fun allCustomRepos(context: Context): Map<String, String> =
        prefs(context).all.filterKeys { it.startsWith(KEY_PREFIX) }
            .mapKeys { it.key.removePrefix(KEY_PREFIX) }
            .mapValues { it.value as? String ?: "" }

    // ---- 自动发现仓库：对接 LSPosed 官方模块仓库 ----
    // Xposed-Modules-Repo 组织下每个仓库名即模块包名，与本机模块包名精确匹配，
    // 零误匹配；这正是 LSPosed Manager / 域见 使用的更新源。索引缓存 12 小时。

    /**
     * 已废弃的全量索引同步：旧实现要分页拉 20 次 api.github.com，是打爆匿名配额的主因。
     * 现在改为按模块包名直接探测网页 release，不再预拉全量索引。保留此方法仅作兼容（不发任何网络请求）。
     */
    fun syncLsposedIndex(context: Context, force: Boolean = false): Set<String> =
        prefs(context).getStringSet(KEY_LSP_INDEX, emptySet()).orEmpty()

    /**
     * 模块是否在 LSPosed 官方仓库收录范围内（供「LSP仓库外」筛选使用）。
     * 优先用按包名实测到的结果 lsp_member:<pkg>，其次看已绑定仓库前缀，最后兼容旧索引缓存。
     */
    fun inLsposedRepo(context: Context, pkg: String): Boolean {
        val p = prefs(context)
        if (p.contains(KEY_LSP_MEMBER + pkg)) return p.getBoolean(KEY_LSP_MEMBER + pkg, false)
        if (getRepo(context, pkg)?.startsWith("$LSP_REPO_ORG/") == true) return true
        return p.getStringSet(KEY_LSP_INDEX, emptySet()).orEmpty().contains(pkg.lowercase())
    }

    /** 直探模式无需预同步全量索引，恒为 true（保留兼容旧调用） */
    fun hasLsposedIndex(context: Context): Boolean = true

    /** LSPosed 官方仓库索引同步进度（已拉页数 / 总页数约 20），用于提示 */
    fun lsposedIndexProgress(context: Context): Pair<Int, Int> {
        val p = prefs(context)
        val names = p.getStringSet(KEY_LSP_INDEX, emptySet()).orEmpty()
        val done = p.getBoolean(KEY_LSP_INDEX_DONE, false)
        val pages = if (done) 20 else p.getInt(KEY_LSP_INDEX_PAGE, 1) - 1
        return pages to names.size
    }

    /**
     * 自动发现某模块的更新仓库：直接探测 `Xposed-Modules-Repo/<包名>` 是否有正式版 release，
     * 不再依赖全量索引；若未收录则退回内置补充映射。
     * 探测成功的这次请求直接带回最新 release，调用方无需再对同一模块重复请求一次。
     */
    fun discoverRepo(
        context: Context,
        pkg: String,
        commit: Boolean = true,
        ignoreFailCache: Boolean = false,
    ): Pair<String, ReleaseInfo>? {
        if (getRepo(context, pkg) != null) return null // 已有仓库的在检查阶段统一处理
        if (!ignoreFailCache && autoFailed(context, pkg)) return null

        val lspRepo = "$LSP_REPO_ORG/$pkg"
        val candidates = LinkedHashSet<String>()
        candidates.add(lspRepo)
        BUILTIN_REPOS[pkg]?.let { candidates.add(it) }

        for (repo in candidates) {
            try {
                val rel = fetchLatest(repo)
                if (commit) {
                    val e = prefs(context).edit().putBoolean(KEY_LSP_MEMBER + pkg, repo == lspRepo)
                    if (repo == lspRepo) {
                        // 明确在 LSP 仓库，清掉可能存在的失败冷却
                        e.remove(KEY_AUTO_FAIL_AT + pkg)
                    }
                    e.apply()
                    cacheAutoRepo(context, pkg, repo)
                }
                return repo to rel
            } catch (e: RateLimitException) {
                throw e
            } catch (nf: NotFoundException) {
                // 明确 404 / 无正式版：只有 LSP 官方候选 404 才能确定「LSP仓库外」
                if (repo == lspRepo) {
                    prefs(context).edit().putBoolean(KEY_LSP_MEMBER + pkg, false).apply()
                }
            } catch (_: Throwable) {
                // 网络异常等不确定因素：不写 lsp_member 判定，换下一个候选
            }
        }
        if (commit) cacheAutoRepo(context, pkg, null)
        return null
    }

    /**
     * 单次 HTTP GET，返回 (状态码, 响应体)。对 UnknownHostException 做有限重试，
     * 规避 Android 应用进程偶发的 DNS 解析失败（shell 能解析但 app 首次解析失败）。
     */
    /** 仓库明确不存在或没有正式版 release（区别于网络超时等临时故障） */
    private class NotFoundException(msg: String) : IllegalStateException(msg)

    private class WebResp(val code: Int, val redirectUrl: String, val body: String)

    private const val WEB_UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    /**
     * 访问 GitHub 网页端点（github.com，非 api.github.com），不消耗匿名 API 每小时 60 次的配额。
     * followRedirects=false 用于读取 releases/latest 的 302 Location（拿到精确 tag）；
     * followRedirects=true 用于拉取 expanded_assets 片段解析 APK 直链。
     */
    private fun webGet(urlStr: String, followRedirects: Boolean): WebResp {
        val followFlag = if (followRedirects) "-L" else ""
        val bodyOut = if (followRedirects) "" else "-o /dev/null"
        val cmd = "curl -s $followFlag $bodyOut -m 20 --connect-timeout 8 -A '$WEB_UA' " +
            "-w '\\n__RES__%{http_code}|%{redirect_url}' '$urlStr'"
        val r = RootShell.exec(cmd, 28)
        val marker = "__RES__"
        val idx = r.output.lastIndexOf(marker)
        if (idx >= 0) {
            val tail = r.output.substring(idx + marker.length).trim()
            val parts = tail.split("|", limit = 2)
            val code = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: -1
            val redirect = parts.getOrNull(1)?.trim().orEmpty()
            val body = if (followRedirects) r.output.substring(0, idx) else ""
            if (code in 100..599) return WebResp(code, redirect, body)
        }
        // 回退：应用进程直连（带 DNS 重试）
        var lastError: Throwable? = null
        repeat(2) { attempt ->
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = followRedirects
                    connectTimeout = 12000
                    readTimeout = 15000
                    setRequestProperty("User-Agent", WEB_UA)
                }
                return conn.use { c ->
                    val code = c.responseCode
                    val loc = c.getHeaderField("Location").orEmpty()
                    val text = if (followRedirects && code in 200..299) {
                        c.inputStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    } else ""
                    WebResp(code, if (loc.startsWith("http")) loc else "", text)
                }
            } catch (t: Throwable) {
                lastError = t
                if (attempt < 1) Thread.sleep(600)
            }
        }
        throw lastError ?: IllegalStateException("请求失败")
    }

    /**
     * 查询 GitHub 最新正式版 release（网页通道，不走 API 配额）：
     *  1) GET releases/latest（不跟随跳转）→ 302 Location 提取精确 tag（与 GitHub latest 一致，自动排除 prerelease）
     *  2) GET releases/expanded_assets/<tag> → 提取首个 .apk 下载直链与发布日期
     */
    fun fetchLatest(repo: String): ReleaseInfo {
        val clean = repo.trim().trim('/')
        require(clean.count { it == '/' } == 1) { "仓库格式应为 owner/name" }
        val first = webGet("https://github.com/$clean/releases/latest", followRedirects = false)
        if (first.code == 404) throw NotFoundException("仓库不存在或没有 release")
        if (first.code == 403 || first.code == 429) throw RateLimitException()
        val loc = first.redirectUrl
        if (first.code !in 300..399 || !loc.contains("/releases/tag/")) {
            throw NotFoundException("该仓库暂无正式版 release")
        }
        val tagRaw = loc.substringAfter("/releases/tag/").substringBefore('?').substringBefore('#')
        if (tagRaw.isBlank()) throw NotFoundException("该仓库暂无正式版 release")
        val tag = java.net.URLDecoder.decode(tagRaw, "UTF-8")
        val htmlUrl = if (loc.startsWith("http")) loc else "https://github.com$loc"

        val assets = webGet(
            "https://github.com/$clean/releases/expanded_assets/$tagRaw",
            followRedirects = true,
        )
        if (assets.code !in 200..299) throw IllegalStateException("获取附件列表失败 HTTP ${assets.code}")

        val apkUrl = Regex("""href="([^"]+)"""")
            .findAll(assets.body)
            .map { it.groupValues[1] }
            .firstOrNull { href ->
                href.substringBefore('?').endsWith(".apk", ignoreCase = true) &&
                    href.contains("/releases/download/")
            }
            ?.let { href -> if (href.startsWith("http")) href else "https://github.com$href" }

        val publishedAt = Regex("""datetime="(\d{4}-\d{2}-\d{2})""")
            .find(assets.body)?.groupValues?.get(1)

        return ReleaseInfo(
            repo = clean,
            tag = tag,
            version = versionOf(tag),
            apkUrl = apkUrl,
            notes = null,
            publishedAt = publishedAt,
            htmlUrl = htmlUrl,
            versionCode = Regex("""^(\d+)-""").find(tag)?.groupValues?.get(1)?.toLongOrNull(),
        )
    }

    /** 对一个模块执行检查，任何异常都收敛进 CheckResult.error，避免中断整批 */
    fun check(
        context: Context,
        pkg: String,
        localVersion: String?,
        localVersionCode: Long = 0L,
    ): CheckResult {
        val repo = getRepo(context, pkg) ?: return CheckResult(pkg, localVersion)
        return try {
            val rel = fetchLatest(repo)
            val hasUpdate = isNewer(rel.version, localVersion, localVersionCode, rel.versionCode)
            CheckResult(
                pkg = pkg, localVersion = localVersion, release = rel,
                hasUpdate = hasUpdate, localVersionCode = localVersionCode,
            )
        } catch (e: RateLimitException) {
            throw e // 限流需要中止整批，不当作单模块错误
        } catch (t: Throwable) {
            CheckResult(pkg, localVersion, error = t.message ?: t.javaClass.simpleName)
        }
    }

    /**
     * 下载并安装 APK。下载到应用缓存后调用 root `pm install -r` 静默安装。
     * @param onProgress 下载进度回调 0..100；null 表示进入安装阶段
     */
    fun downloadAndInstall(
        context: Context,
        pkg: String,
        apkUrl: String,
        onProgress: (Int?) -> Unit,
    ): Result<Unit> {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apk = File(dir, "$pkg.apk")
        // 并行下载时每个模块必须有独立的临时文件，否则会互相覆盖导致装错包
        val tag = pkg.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val tmpPath = "/data/local/tmp/hookscope_update_$tag.apk"
        val codePath = "/data/local/tmp/hookscope_update_$tag.code"
        return try {
            onProgress(0)
            // 同样用 root curl 下载（app 进程 DNS 受限）；先下到 /data/local/tmp 再拷回应用缓存
            RootShell.exec("rm -f '$tmpPath'", 10)

            // 先取 Content-Length，用于下载过程计算真实百分比
            val headCmd = "curl -sIL -m 25 -A 'HookScope/0.3' '$apkUrl' | grep -i '^content-length:' | tail -1"
            val head = RootShell.exec(headCmd, 35)
            val totalBytes = head.output.lineSequence().mapNotNull { line ->
                line.substringAfter(':', "").trim().toLongOrNull()
            }.lastOrNull() ?: -1L

            // 异步启动下载：HTTP 码写入单独文件，主线程轮询目标文件字节数回调真实进度
            RootShell.exec("rm -f '$codePath'", 10)
            val dlCmd = "curl -sL -m 300 -A 'HookScope/0.3' -o '$tmpPath' -w '%{http_code}' '$apkUrl' > '$codePath'"
            var dlFinished = false
            val dlThread = Thread {
                RootShell.exec(dlCmd, 330)
                dlFinished = true
            }.apply { isDaemon = true; start() }

            var lastPct = 0
            while (!dlFinished) {
                val cur = try { File(tmpPath).length() } catch (_: Throwable) { 0L }
                val pct = if (totalBytes > 0) (cur * 100 / totalBytes).toInt().coerceIn(0, 99) else 0
                if (pct != lastPct) {
                    onProgress(pct)
                    lastPct = pct
                }
                Thread.sleep(200)
            }
            dlThread.join(1000)
            val code = RootShell.exec("cat '$codePath'", 10).output.trim().takeLast(3).toIntOrNull() ?: -1
            RootShell.exec("rm -f '$codePath'", 10)
            if (code !in 200..299) throw IllegalStateException("下载失败 HTTP $code")
            onProgress(100)
            RootShell.exec("cp '$tmpPath' '${apk.absolutePath}'", 30)
            if (apk.length() < 1024L) throw IllegalStateException("下载的文件过小，可能不是有效 APK")
            onProgress(null)
            // 设为全局可读，避免 /data/local/tmp 权限导致 pm install 失败
            RootShell.exec("chmod 644 '$tmpPath'", 30)
            // 只装主用户：部分 ROM（如 CLONE 应用分身）的 pm install 不带 --user 会同步装到克隆用户，
            // 显式 --user 0 可避免双装。
            // 安装来源伪装为 Google Play 商店：-i 必须是合法包名，中文字符串会被系统清空为 null；
            // com.android.vending 是 Google Play 包名，应用详情「安装来源」会显示 Google Play 商店。
            // 多档回退：Google Play → 系统安装器包名 → 无指定，确保不同 ROM 都能装成功。
            var res: RootShell.Result? = null
            val installers = listOf("com.android.vending", "com.android.packageinstaller")
            installLoop@ for (ins in installers) {
                for (downgrade in listOf(false, true)) {
                    val flag = if (downgrade) "-r -d" else "-r"
                    val r = RootShell.exec("pm install $flag --user 0 -i '$ins' '$tmpPath'", 180)
                    if (r.exit == 0 && !r.output.contains("Failure", ignoreCase = true)) {
                        res = r
                        break@installLoop
                    }
                }
            }
            if (res == null) {
                // 兜底：不带 -i，但仍只装主用户
                val r = RootShell.exec("pm install -r --user 0 '$tmpPath'", 180)
                res = r
            }
            RootShell.exec("rm -f '$tmpPath'", 15)
            apk.delete()
            if (res.exit == 0 && !res.output.contains("Failure", ignoreCase = true)) {
                Result.success(Unit)
            } else {
                val msg = res.output.lineSequence().firstOrNull { it.contains("Failure", ignoreCase = true) }
                    ?: res.output.trim().take(160).ifBlank { "pm install 返回 ${res.exit}" }
                Result.failure(IllegalStateException(msg))
            }
        } catch (t: Throwable) {
            apk.delete()
            RootShell.exec("rm -f '$tmpPath' '$codePath'", 15)
            Result.failure(t)
        }
    }

    /** 从 tag 或版本串中提取形如 1.2.3 的版本号 */
    private fun versionOf(raw: String): String {
        val m = Regex("""(\d+(?:\.\d+)+)""").find(raw)
        return m?.groupValues?.get(1) ?: raw.trim().trimStart('v', 'V')
    }

    /**
     * 版本比较：remote 是否严格高于 local。
     * - 本地 versionName 含数字（绝大多数模块）：按语义化版本号比较；
     * - 本地 versionName 不含数字（如 NoActive Pro 的 versionName 直接是 "Pro"，序号在 versionCode）：
     *   若远端 tag 形如 "<versionCode>-..." 则按 versionCode 比（如本地 400 对远端 260 不算更新），
     *   无法比 versionCode 时一律视为无更新——绝不把「本地版本非数字」当成「有更新」。
     */
    fun isNewer(
        remote: String?,
        local: String?,
        localVersionCode: Long = 0L,
        remoteVersionCode: Long? = null,
    ): Boolean {
        val r = parseParts(remote) ?: return false
        val l = parseParts(local)
        if (l != null) {
            for (i in 0 until maxOf(r.size, l.size)) {
                val a = r.getOrElse(i) { 0 }
                val b = l.getOrElse(i) { 0 }
                if (a != b) return a > b
            }
            return false
        }
        val rc = remoteVersionCode
        return if (rc != null && localVersionCode > 0L) rc > localVersionCode else false
    }

    private fun parseParts(raw: String?): List<Int>? {
        if (raw.isNullOrBlank()) return null
        val m = Regex("""(\d+(?:\.\d+)+)""").find(raw)
            ?: Regex("""(\d+)""").find(raw)
            ?: return null
        return m.groupValues[1].split('.').map { it.toIntOrNull() ?: 0 }
    }

    /** 中文拼音字典序比较器（用于同优先级模块排序） */
    val pinyinComparator: Comparator<String> = Comparator { a, b ->
        Collator.getInstance(Locale.CHINA).compare(a, b)
    }
}

private inline fun <T : HttpURLConnection, R> T.use(block: (T) -> R): R {
    try {
        return block(this)
    } finally {
        disconnect()
    }
}
