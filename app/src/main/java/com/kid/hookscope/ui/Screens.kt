package com.kid.hookscope.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kid.hookscope.MainViewModel
import com.kid.hookscope.data.AppEntry
import com.kid.hookscope.data.ExportMode
import com.kid.hookscope.data.ModuleUpdater
import com.kid.hookscope.data.HookRef
import com.kid.hookscope.data.LogProcess
import com.kid.hookscope.data.ModuleInfo
import com.kid.hookscope.data.PseudoApps
import com.kid.hookscope.data.RootShell
import com.kid.hookscope.data.ScopeRow
import com.kid.hookscope.data.Snapshot
import com.kid.hookscope.data.WarningCategory
import com.kid.hookscope.data.WarningItem
import com.kid.hookscope.data.WarningLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ====================================================================== 共用小件

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyMedium) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        textStyle = MaterialTheme.typography.bodyMedium,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = Color.Transparent,
        ),
    )
}

@Composable
private fun FilterRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTopBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

@Composable
private fun DetailCard(content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) { content() }
}

private fun scopeLabel(snap: Snapshot, pkg: String): String =
    snap.labelOf[pkg] ?: if (PseudoApps.isPseudo(pkg)) PseudoApps.displayName(pkg) else pkg

// ====================================================================== 应用列表

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppsScreen(
    snap: Snapshot,
    onOpenApp: (String) -> Unit,
    collapse: ScrollCollapseController,
    tab: Int,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }

    // 推荐作用域（scope.list）声明包含、但配置库没勾选的应用 → 推荐它的模块名。
    // 口径与诊断「声明了但未勾选」一致：只看已启用、非 staticScope 的模块。
    // 即使该应用已被其他模块 hook 生效，也仍列出推荐它但未勾选的模块。
    val recommendedMissing = remember(snap) {
        val map = HashMap<String, MutableList<String>>()
        for (m in snap.modules) {
            if (!m.isEnabled || m.staticScope) continue
            val declared = m.declaredScope ?: continue
            for (d in declared) {
                if (PseudoApps.isPseudo(d) || d in m.actualPkgs) continue
                map.getOrPut(d) { mutableListOf() }.add(m.label)
            }
        }
        map
    }
    val recommendedPkgs = remember(snap, recommendedMissing) {
        snap.apps.asSequence()
            .filter { it.installed && !it.isPseudo && it.refs.isEmpty() && it.pkg in recommendedMissing }
            .map { it.pkg }
            .toSet()
    }

    val items = remember(snap, query, filter, recommendedPkgs) {
        snap.apps.filter { app ->
            val okFilter = when (filter) {
                0 -> !app.isPseudo && app.installed && app.refs.isNotEmpty()
                1 -> app.installed && !app.isPseudo
                2 -> app.isPseudo && app.refs.isNotEmpty()
                3 -> app.installed && !app.isPseudo && app.pkg in recommendedPkgs
                else -> true
            }
            val q = query.trim()
            okFilter && (q.isEmpty() || app.label.contains(q, true) || app.pkg.contains(q, true))
        }
    }

    val listState = rememberLazyListState()
    Column(Modifier.fillMaxSize().nestedScroll(collapse.nestedScrollConnection())) {
        // 搜索框常驻，只收起筛选标签行
        SearchField(query, { query = it }, "搜索应用名或包名")
        CollapsibleHeader(collapse) {
            FilterRow {
                FilterChip(selected = filter == 0, onClick = { filter = 0 }, label = { Text("已hook (${snap.hookedAppCount})") })
                FilterChip(selected = filter == 3, onClick = { filter = 3 }, label = { Text("未hook (${recommendedPkgs.size})") })
                FilterChip(selected = filter == 2, onClick = { filter = 2 }, label = { Text("系统框架") })
                FilterChip(selected = filter == 1, onClick = { filter = 1 }, label = { Text("全部应用") })
            }
        }
        if (items.isEmpty()) {
            EmptyHint("没有匹配的应用", "换个关键词，或切换筛选条件。")
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize()
                    .listTopFade(MaterialTheme.colorScheme.surface, height = 14.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items, key = { it.pkg }) { app ->
                    AppRow(
                        snap, app,
                        // 推荐模块标签只在「未hook」筛选下显示；其它筛选（含已hook）只显示已生效模块
                        recommendedBy = if (filter == 3) recommendedMissing[app.pkg].orEmpty() else emptyList(),
                        onClick = { onOpenApp(app.pkg) },
                    )
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppRow(snap: Snapshot, app: AppEntry, recommendedBy: List<String> = emptyList(), onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(
                pkg = if (app.installed && !app.isPseudo) app.pkg else null,
                label = app.label,
                size = 44.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (app.refs.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Pill(
                            "${app.refs.size} 个模块",
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    if (!app.installed) {
                        Spacer(Modifier.width(6.dp))
                        Pill("未安装", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
                Text(
                    text = app.pkg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (app.refs.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        app.refs.take(3).forEach { ref ->
                            Pill(snap.labelOf[ref.modulePkg] ?: ref.modulePkg)
                        }
                        if (app.refs.size > 3) Pill("+${app.refs.size - 3}")
                    }
                }
                if (recommendedBy.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        recommendedBy.take(3).forEach { label -> Pill(label) }
                        if (recommendedBy.size > 3) Pill("+${recommendedBy.size - 3}")
                    }
                }
            }
        }
    }
}

// ====================================================================== 应用详情

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppDetailScreen(
    snap: Snapshot,
    app: AppEntry,
    onBack: () -> Unit,
    onOpenModule: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { DetailTopBar(app.label, onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                DetailCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(
                                pkg = if (app.installed && !app.isPseudo) app.pkg else null,
                                label = app.label,
                                size = 56.dp,
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(app.label, style = MaterialTheme.typography.titleLarge)
                                Text(
                                    text = app.pkg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(6.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Pill(
                                        "${app.refs.size} 个模块生效",
                                        MaterialTheme.colorScheme.primaryContainer,
                                        MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    if (app.isPseudo) {
                                        Pill(
                                            "系统框架",
                                            MaterialTheme.colorScheme.tertiaryContainer,
                                            MaterialTheme.colorScheme.onTertiaryContainer,
                                        )
                                    }
                                    if (!app.installed) {
                                        Pill(
                                            "未安装",
                                            MaterialTheme.colorScheme.errorContainer,
                                            MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                    }
                                }
                            }
                        }
                        if (app.isPseudo) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "系统框架作用域：模块运行在 system_server 中，可通过系统服务间接影响几乎所有应用。这里只列出显式勾选了该作用域的模块。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // 已生效模块：仅在非空时显示区块
            if (app.refs.isNotEmpty()) {
                item { SectionHeader("覆盖该应用的模块（${app.refs.size}）") }
                items(app.refs, key = { it.modulePkg }) { ref ->
                    val m = snap.modules.firstOrNull { it.pkg == ref.modulePkg }
                    AppDetailModuleCard(
                        snap = snap,
                        app = app,
                        ref = ref,
                        module = m,
                        onClick = { onOpenModule(ref.modulePkg) },
                    )
                }
            }

            // 声明了推荐作用域包含该应用、但没有实际覆盖它 → 可覆盖
            // 含三类状态：已启用但未勾选 / 未启用 / 未安装
            val coverable = snap.modules.filter { m ->
                m.declares(app.pkg) == true && (app.pkg !in m.actualPkgs || !m.isEnabled)
            }
            if (coverable.isNotEmpty()) {
                item { SectionHeader("可覆盖（${coverable.size}）") }
                items(coverable, key = { "coverable_${it.pkg}" }) { m ->
                    val tag = when {
                        !m.installed -> "未安装"
                        !m.isEnabled -> "未启用"
                        else -> "已启用·未勾选"
                    }
                    CandidateModuleCard(snap, m, tag) { onOpenModule(m.pkg) }
                }
            }

            if (app.refs.isEmpty() && coverable.isEmpty()) {
                item {
                    EmptyHint(
                        "暂无关联的模块",
                        if (app.isPseudo) "没有模块声明或勾选这个系统框架作用域。" else "没有模块声明推荐或勾选这个应用。",
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CandidateModuleCard(snap: Snapshot, m: ModuleInfo, tag: String, onClick: () -> Unit) {
    DetailCard {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(pkg = m.pkg, label = m.label, size = 40.dp, apkPath = snap.apkPathOf[m.pkg])
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = m.label,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = m.pkg + (m.versionName?.let { " · v$it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Pill(tag, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppDetailModuleCard(
    snap: Snapshot,
    app: AppEntry,
    ref: HookRef,
    module: ModuleInfo?,
    onClick: () -> Unit,
) {
    val label = module?.label ?: ref.modulePkg
    DetailCard {
        Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg = ref.modulePkg, label = label, size = 40.dp, apkPath = snap.apkPathOf[ref.modulePkg])
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = ref.modulePkg + (module?.versionName?.let { " · v$it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Pill("已启用", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (ref.logCount > 0) {
                    Pill(
                        "日志已加载 · ${ref.logCount} 条",
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                } else {
                    Pill("日志未见")
                }
                if (ref.moduleHasGlobalScope && !app.isPseudo) {
                    Pill(
                        "另含系统框架作用域",
                        MaterialTheme.colorScheme.tertiaryContainer,
                        MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
                if (module != null && module.declares(app.pkg) == false) {
                    Pill("超出声明作用域", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }
    }
}

// ====================================================================== 模块列表

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModulesScreen(
    snap: Snapshot,
    onOpenModule: (String) -> Unit,
    collapse: ScrollCollapseController,
    tab: Int,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    // 切换分类或搜索词变化后回到列表顶部；但本次进入页面后的第一次 effect
    // 不滚动 —— 从模块详情返回时滚动位置由 tabStates 恢复，不能把它冲掉。
    // 注意这里必须用普通 remember（不能用 rememberSaveable）：返回是新的 composition，
    // 只有普通 remember 才会重新变成 true，从而跳过“返回时”的这次 effect。
    val firstEffect = remember { mutableStateOf(true) }
    LaunchedEffect(filter, query) {
        if (firstEffect.value) {
            firstEffect.value = false
        } else {
            listState.scrollToItem(0)
        }
    }

    val items = remember(snap, query, filter) {
        snap.modules.filter { m ->
            val okFilter = when (filter) {
                0 -> m.isEnabled
                1 -> true
                2 -> !m.isEnabled
                else -> m.isEnabled && m.hasGlobalScope
            }
            val q = query.trim()
            okFilter && (q.isEmpty() || m.label.contains(q, true) || m.pkg.contains(q, true))
        }
    }

    Column(Modifier.fillMaxSize().nestedScroll(collapse.nestedScrollConnection())) {
        // 搜索框常驻，只收起筛选标签行
        SearchField(query, { query = it }, "搜索模块名或包名")
        CollapsibleHeader(collapse) {
            FilterRow {
                FilterChip(selected = filter == 0, onClick = { filter = 0 }, label = { Text("已启用 (${snap.enabledModuleCount})") })
                FilterChip(selected = filter == 1, onClick = { filter = 1 }, label = { Text("全部 (${snap.modules.size})") })
                FilterChip(selected = filter == 2, onClick = { filter = 2 }, label = { Text("已停用") })
                FilterChip(selected = filter == 3, onClick = { filter = 3 }, label = { Text("含系统框架 (${snap.globalModuleCount})") })
            }
        }
        if (items.isEmpty()) {
            EmptyHint("没有匹配的模块", "换个关键词，或切换筛选条件。")
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize()
                    .listTopFade(MaterialTheme.colorScheme.surface, height = 14.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items, key = { it.pkg }) { m ->
                    ModuleRow(snap, m, onClick = { onOpenModule(m.pkg) })
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModuleRow(snap: Snapshot, m: ModuleInfo, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(pkg = m.pkg, label = m.label, size = 44.dp, apkPath = snap.apkPathOf[m.pkg])
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = m.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    if (m.isEnabled) {
                        Pill("已启用", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                    } else {
                        Pill("已停用")
                    }
                    // 作用域含系统框架紧跟在启用状态后面，避免占用下面标签行导致换行
                    if (m.hasGlobalScope) {
                        Spacer(Modifier.width(6.dp))
                        Pill(
                            "含系统框架",
                            MaterialTheme.colorScheme.tertiaryContainer,
                            MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
                Text(
                    text = m.pkg + (m.versionName?.let { " · v$it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!m.description.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = m.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val pkgs = m.actualPkgs
                    if (pkgs.isEmpty()) {
                        Pill("无作用域")
                    } else {
                        pkgs.take(3).forEach { pkg -> Pill(scopeLabel(snap, pkg)) }
                        if (pkgs.size > 3) Pill("+${pkgs.size - 3}")
                    }
                    if (!m.installed) {
                        Pill("未安装", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }
    }
}

// ====================================================================== 模块详情

/**
 * 在 LSPosed 管理器中打开指定模块详情页。
 *
 * LSPosed 的隐藏/寄生管理器不通过 org.lsposed.manager 包名启动，而是由 daemon 注册一个
 * 随机 UUID action 的广播接收器；点击 “LSPosed 已加载” 状态通知时发送该广播，
 * daemon 再按 data=module://<pkg>:<userId> 打开对应模块详情。
 *
 * 所以这里优先从 root 可见的 PendingIntent 记录里提取当前随机的 openManager action，
 * 然后直接发一条带 module:// data 的广播。这样不依赖 LSPosed 管理器是否已在后台运行，
 * 也不会触发 BugreportWarningActivity 的错误报告警告框。
 */
private const val SCOPEVIEW_PKG = "io.github.zhongjitianqianguai.scopeview"

/** 从 dumpsys activity intents 中找出 LSPosed daemon 注册的 openManager 随机 action。 */
private fun findLsposedOpenManagerAction(): String? {
    val lines = RootShell.exec("dumpsys activity intents", 15).output.lineSequence().toList()
    val uuid = Regex("requestIntent=act=([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})")
    for (i in lines.indices) {
        val header = lines[i]
        if (!header.contains("type=broadcastIntent")) continue
        if (!header.contains("uid=0")) continue
        if (!header.contains("packageName=android")) continue
        for (j in i + 1 until kotlin.math.min(i + 6, lines.size)) {
            val line = lines[j]
            if (!line.contains("pkg=android")) continue
            val match = uuid.find(line) ?: continue
            return match.groupValues[1]
        }
    }
    return null
}

private fun openInLsposedManager(context: Context, module: ModuleInfo): RootShell.Result {
    val userId = module.scopes.firstOrNull()?.userId ?: 0
    val data = "module://${module.pkg}:$userId"

    // 首选：LSPosed daemon 的随机 action 广播，稳定且不弹警告框。
    val action = findLsposedOpenManagerAction()
    if (action != null) {
        val cmd = "am broadcast --user 0 -a '$action' -d '$data' -p android"
        var result = RootShell.exec(cmd, 15)
        // 管理器冷启动时第一发可能只把进程拉起来、停在模块列表；稍等后补发一次即可进详情。
        if (result.exit == 0) {
            Thread.sleep(700)
            result = RootShell.exec(cmd, 15)
        }
        if (result.exit == 0 && !result.output.contains("Error", ignoreCase = true)) return result
    }

    // 次选：复用 ScopeView 的 root 入口类（它也是走通知广播路由）。
    val svApk = try {
        context.packageManager.getApplicationInfo(SCOPEVIEW_PKG, 0).sourceDir
    } catch (_: Throwable) {
        null
    }
    if (svApk != null) {
        val cmd = "CLASSPATH='$svApk' /system/bin/app_process /system/bin " +
            "io.github.zhongjitianqianguai.scopeview.ManagerLaunchMain '$data'"
        val r = RootShell.exec(cmd, 15)
        if (r.exit == 0) return r
    }

    // 最后兜底：仍走 LAUNCH_MANAGER，但在框架未拦截时可能弹出错误报告警告框。
    val command = listOf(
        "am start --user $userId",
        "-n com.android.shell/.BugreportWarningActivity",
        "-a android.intent.action.MAIN",
        "-c org.lsposed.manager.LAUNCH_MANAGER",
        "-d '$data'",
    ).joinToString(" ")
    return RootShell.exec(command, 15)
}

/** 模块应用的启动目标：普通 intent，或需要用 root 显式启动的组件名。 */
private data class AppLaunchTarget(
    val intent: Intent? = null,
    val rootComponent: String? = null,
)

/**
 * 找模块应用的可启动入口。
 *
 * 不能只用 getLaunchIntentForPackage：部分 Xposed 模块虽然声明了 MAIN/LAUNCHER，也能显式启动，
 * 但包被标记为 disabled，普通 PackageManager 查询会把它们全部过滤掉，导致按钮误灰。
 * 所以最后再用 root 执行 cmd package resolve-activity 找真实组件。
 */
private val launchTargetCache = HashMap<String, AppLaunchTarget>()

private fun findModuleLaunchTarget(context: Context, pkg: String): AppLaunchTarget? {
    synchronized(launchTargetCache) {
        launchTargetCache[pkg]?.let { return it }
    }
    val target = resolveModuleLaunchTarget(context, pkg)
    if (target != null) {
        synchronized(launchTargetCache) { launchTargetCache[pkg] = target }
    }
    return target
}

private fun resolveModuleLaunchTarget(context: Context, pkg: String): AppLaunchTarget? {
    val pm = context.packageManager
    pm.getLaunchIntentForPackage(pkg)?.let {
        return AppLaunchTarget(intent = it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val info = pm.queryIntentActivities(launcher, PackageManager.MATCH_DISABLED_COMPONENTS)
        .firstOrNull { it.activityInfo.packageName == pkg }
    if (info != null) {
        return AppLaunchTarget(
            intent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(ComponentName(info.activityInfo.packageName, info.activityInfo.name))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    val resolved = RootShell.exec(
        "cmd package resolve-activity --brief -a android.intent.action.MAIN " +
            "-c android.intent.category.LAUNCHER $pkg",
        8,
    ).output.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.startsWith("$pkg/") }
        ?: return null
    return AppLaunchTarget(rootComponent = resolved)
}

/** 用系统 launcher intent 或 root 显式组件打开模块应用；没有可启动界面时返回 false。 */
private fun launchModuleApp(context: Context, target: AppLaunchTarget?): Boolean {
    if (target == null) return false
    if (target.intent != null) {
        return try {
            context.startActivity(target.intent)
            true
        } catch (_: Throwable) {
            false
        }
    }
    val component = target.rootComponent ?: return false
    val result = RootShell.exec("am start --user 0 -n '$component'", 12)
    return result.exit == 0 && !result.output.contains("Error", ignoreCase = true)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ModuleDetailScreen(
    snap: Snapshot,
    module: ModuleInfo,
    onBack: () -> Unit,
    onOpenApp: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showCleanup by rememberSaveable { mutableStateOf(false) }
    val hitsByProcess = remember(snap, module.pkg) {
        snap.logProcesses.mapNotNull { proc ->
            val hits = proc.hits.filter { it.modulePkg == module.pkg }
            if (hits.isEmpty()) null else proc to hits
        }
    }
    // 模块未必有可启动的 Activity（很多 Xposed 模块无界面），预先判断以便禁用按钮。
    // 兼容包被禁用但仍可显式打开界面的模块，不依赖 LSPosed 配置库里可能不准的 installed 标记。
    // 注意：root 解析组件会起 su 进程，必须放到后台，否则会阻塞首帧，导致详情页进入发卡。
    var launchTarget by remember(module.pkg) { mutableStateOf<AppLaunchTarget?>(null) }
    LaunchedEffect(module.pkg) {
        launchTarget = null
        launchTarget = withContext(Dispatchers.IO) {
            findModuleLaunchTarget(context, module.pkg)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { DetailTopBar(module.label, onBack) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                DetailCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(pkg = module.pkg, label = module.label, size = 56.dp, apkPath = snap.apkPathOf[module.pkg])
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(module.label, style = MaterialTheme.typography.titleLarge)
                                Text(
                                    text = module.pkg + (module.versionName?.let { " · v$it" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (!module.description.isNullOrBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = module.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (module.isEnabled) {
                                        Pill("已启用", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                                    } else {
                                        Pill("已停用")
                                    }
                                    Pill("作用域 ${module.scopes.size} 条")
                                    if (module.hasGlobalScope) {
                                        Pill("含系统框架", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                                    }
                                    if (module.requestBlocked) {
                                        Pill("已屏蔽作用域申请", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                                    }
                                    if (!module.installed) {
                                        Pill("未安装", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("启用状态（只读展示）", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = if (module.enabledUsers.isEmpty()) "当前没有用户启用该模块" else "启用用户：" + module.enabledUsers.sorted().joinToString(", "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = module.isEnabled, onCheckedChange = null, enabled = false)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) { openInLsposedManager(context, module) }
                                        val ok = result.exit == 0 && !result.output.contains("Error", ignoreCase = true)
                                        Toast.makeText(
                                            context,
                                            if (ok) "已在 LSPosed 管理器中打开" else "打开失败：${result.output.take(120)}",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("在管理器打开", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    if (!launchModuleApp(context, launchTarget)) {
                                        Toast.makeText(context, "该模块没有可启动的应用", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                enabled = launchTarget != null,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("打开应用", maxLines = 1)
                            }
                        }
                    }
                }
            }

            if (!module.installed) {
                item {
                    DetailCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(
                                text = "残留模块记录",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "配置库中存在该模块，但系统中已找不到对应应用。记录本身不会被注入，可按建议流程确认后清理。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            FilledTonalButton(
                                onClick = { showCleanup = true },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text("查看清理建议", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            val declared = module.declaredScope
            if (declared != null) {
                item { SectionHeader("模块声明的作用域（META-INF/xposed/scope.list）") }
                item {
                    DetailCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            val collator = remember { Collator.getInstance(Locale.SIMPLIFIED_CHINESE) }
                            // 排序：已勾选(0) → 已安装的推荐作用域(1) → 未安装的推荐作用域(2)，同档按名称字母/拼音序
                            val ordered = remember(module) {
                                fun rank(d: String): Int {
                                    val scoped = module.scopes.any { row ->
                                        if (PseudoApps.isPseudo(d)) PseudoApps.isPseudo(row.appPkg) else row.appPkg == d
                                    }
                                    if (scoped) return 0
                                    val installed = snap.apps.firstOrNull { it.pkg == d }?.installed ?: false
                                    return if (installed) 1 else 2
                                }
                                declared.sortedWith { a, b ->
                                    val ra = rank(a)
                                    val rb = rank(b)
                                    if (ra != rb) ra.compareTo(rb)
                                    else collator.compare(snap.labelOf[a] ?: a, snap.labelOf[b] ?: b)
                                }
                            }
                            ordered.forEach { d ->
                                val scoped = module.scopes.any { row ->
                                    if (PseudoApps.isPseudo(d)) PseudoApps.isPseudo(row.appPkg) else row.appPkg == d
                                }
                                val installed = snap.apps.firstOrNull { it.pkg == d }?.installed ?: false
                                val isPseudo = PseudoApps.isPseudo(d)
                                val label = scopeLabel(snap, d)
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AppIcon(pkg = if (installed && !isPseudo) d else null, label = label, size = 30.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (label != d) {
                                            Text(
                                                text = d,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (scoped) {
                                        Pill("已勾选", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                                    } else {
                                        Pill("未勾选")
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "staticScope=${module.staticScope}。声明范围来自模块 APK，仅用于和配置库对比。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item { SectionHeader("实际作用域（配置库）· ${module.scopes.size} 条") }
            if (module.scopes.isEmpty()) {
                item { EmptyHint("没有勾选任何应用", "模块启用后也不会被注入任何进程。") }
            }
            items(module.scopes, key = { it.appPkg + "@" + it.userId }) { row ->
                ScopeAppRow(
                    snap = snap,
                    module = module,
                    row = row,
                    onClick = { onOpenApp(row.appPkg) },
                )
            }

            if (hitsByProcess.isNotEmpty()) {
                item { SectionHeader("日志中的加载记录（${hitsByProcess.size} 个进程）") }
                items(hitsByProcess, key = { it.first.process }) { (proc, hits) ->
                    LogHitCard(snap, proc, hits)
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }

    if (showCleanup) {
        ResidualCleanupSheet(module = module, onDismiss = { showCleanup = false })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScopeAppRow(
    snap: Snapshot,
    module: ModuleInfo,
    row: ScopeRow,
    onClick: () -> Unit,
) {
    val installed = snap.apps.firstOrNull { it.pkg == row.appPkg }?.installed ?: false
    val isPseudo = PseudoApps.isPseudo(row.appPkg)
    val label = scopeLabel(snap, row.appPkg)
    val logCount = snap.apps.firstOrNull { it.pkg == row.appPkg }?.refs
        ?.firstOrNull { it.modulePkg == module.pkg }?.logCount ?: 0
    DetailCard {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(pkg = if (installed && !isPseudo) row.appPkg else null, label = label, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = row.appPkg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (logCount > 0) {
                        Pill(
                            "日志已加载 · $logCount 条",
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    if (module.declares(row.appPkg) == false) {
                        Pill("声明外", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                    }
                    if (!isPseudo && !installed) {
                        Pill("未安装", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                    }
                    if (row.userId != 0) {
                        Pill("用户 ${row.userId}")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogHitCard(snap: Snapshot, proc: LogProcess, hits: List<com.kid.hookscope.data.LogModuleHit>) {
    val title = proc.appPkg?.let { scopeLabel(snap, it) } ?: proc.process
    DetailCard {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = "进程：${proc.process}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Pill("${hits.sumOf { it.count }} 条", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(8.dp))
            hits.forEach { hit ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Pill(snap.labelOf[hit.modulePkg] ?: hit.modulePkg)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = hit.tag,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = hit.lastTime.substringAfter('T').take(12),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ExpandableLogMessage(
                    text = hit.lastMessage,
                    top = 2.dp,
                    bottom = 6.dp,
                    copyText = hit.lastTime.substringAfter('T').take(12) + "  " + hit.lastMessage,
                )
            }
        }
    }
}

// ====================================================================== 日志

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(
    snap: Snapshot,
    onExport: (ExportMode) -> Unit,
    collapse: ScrollCollapseController,
    tab: Int,
) {
    var showSheet by remember { mutableStateOf(false) }
    var showAppSheet by remember { mutableStateOf(false) }
    var showModuleSheet by remember { mutableStateOf(false) }
    // 筛选条件：appFilter 为 appPkg 或进程名（未映射到包名时）；moduleFilter 为模块包名
    var appFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var moduleFilter by rememberSaveable { mutableStateOf<String?>(null) }

    // 出现在日志里的模块 → 条数，按条数从多到少
    val loggedModules = remember(snap) {
        val counts = HashMap<String, Int>()
        for (proc in snap.logProcesses) {
            for (hit in proc.hits) {
                counts[hit.modulePkg] = (counts[hit.modulePkg] ?: 0) + hit.count
            }
        }
        counts.entries.sortedByDescending { it.value }
    }
    // 出现在日志里的应用 / 进程
    val logApps = remember(snap) {
        snap.logProcesses
            .groupBy { it.appPkg ?: it.process }
            .map { (key, procs) ->
                val first = procs.first()
                val label = first.appPkg?.let { scopeLabel(snap, it) } ?: first.process
                val sub = first.appPkg?.takeIf { it != label }
                LogFilterOption(key = key, label = label, sub = sub, count = procs.sumOf { it.totalCount })
            }
            .sortedByDescending { it.count }
    }
    // 刷新后筛选目标可能已不存在，失效则回退到「全部」
    val effectiveApp = appFilter?.takeIf { key -> logApps.any { it.key == key } }
    val effectiveModule = moduleFilter?.takeIf { pkg -> loggedModules.any { it.key == pkg } }
    val filteredProcesses = remember(snap, effectiveApp, effectiveModule) {
        snap.logProcesses.mapNotNull { proc ->
            val key = proc.appPkg ?: proc.process
            if (effectiveApp != null && key != effectiveApp) return@mapNotNull null
            val hits = if (effectiveModule == null) proc.hits else proc.hits.filter { it.modulePkg == effectiveModule }
            if (hits.isEmpty()) null else proc.copy(hits = hits)
        }
    }
    val appLabel = effectiveApp?.let { key -> logApps.firstOrNull { it.key == key }?.label }
    val moduleLabel = effectiveModule?.let { pkg -> snap.labelOf[pkg] ?: pkg }

    val listState = rememberLazyListState()
    Column(Modifier.fillMaxSize().nestedScroll(collapse.nestedScrollConnection())) {
        CollapsibleHeader(collapse) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LogFilterChip(
                    label = appLabel ?: "全部应用",
                    active = effectiveApp != null,
                    onClick = { showAppSheet = true },
                    modifier = Modifier.weight(1f),
                )
                LogFilterChip(
                    label = moduleLabel ?: "全部模块",
                    active = effectiveModule != null,
                    onClick = { showModuleSheet = true },
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(
                    onClick = { showSheet = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("导出", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (snap.logProcesses.isEmpty()) {
            EmptyHint("没有解析到日志", "未找到 /data/adb/lspd/log/modules_*.log，或日志为空。仍可点右上角「导出」导出模块与作用域信息。")
        } else if (filteredProcesses.isEmpty()) {
            EmptyHint("没有匹配的日志", "当前筛选条件下没有日志，换一个应用或模块试试。")
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize()
                    .listTopFade(MaterialTheme.colorScheme.surface, height = 14.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filteredProcesses, key = { it.process }) { proc ->
                    LogProcessCard(snap, proc)
                }
                item {
                    Text(
                        text = "说明：仅统计模块通过 XposedBridge.log 输出的日志；没有输出日志的模块不会出现在这里，因此「日志未见」不等于「没有生效」。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }

    // ---- 应用筛选弹层 ----
    if (showAppSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAppSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                Text("筛选应用", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "只显示所选应用进程输出的日志",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                LogFilterOptionRow(
                    title = "全部应用",
                    subtitle = "不限制应用",
                    count = snap.logProcesses.sumOf { it.totalCount },
                    selected = effectiveApp == null,
                    onClick = { appFilter = null; showAppSheet = false },
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier.heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(logApps, key = { it.key }) { opt ->
                        LogFilterOptionRow(
                            title = opt.label,
                            subtitle = opt.sub,
                            count = opt.count,
                            selected = effectiveApp == opt.key,
                            onClick = { appFilter = opt.key; showAppSheet = false },
                        )
                    }
                }
            }
        }
    }

    // ---- 模块筛选弹层 ----
    if (showModuleSheet) {
        ModalBottomSheet(
            onDismissRequest = { showModuleSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                Text("筛选模块", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "只显示所选模块输出的日志",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                LogFilterOptionRow(
                    title = "全部模块",
                    subtitle = "不限制模块",
                    count = snap.logProcesses.sumOf { it.totalCount },
                    selected = effectiveModule == null,
                    onClick = { moduleFilter = null; showModuleSheet = false },
                )
                Spacer(Modifier.height(8.dp))
                if (loggedModules.isEmpty()) {
                    Text(
                        text = "日志里还没有任何模块的记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(loggedModules, key = { it.key }) { entry ->
                            val pkg = entry.key
                            LogFilterOptionRow(
                                title = snap.labelOf[pkg] ?: pkg,
                                subtitle = pkg,
                                count = entry.value,
                                selected = effectiveModule == pkg,
                                onClick = { moduleFilter = pkg; showModuleSheet = false },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp),
            ) {
                Text("导出日志", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "选择要导出的范围，生成文本文件后通过系统分享发送",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))

                ExportOptionRow(
                    title = "完整诊断报告",
                    subtitle = "诊断提示、模块与作用域、反向索引、全部日志",
                    onClick = { showSheet = false; onExport(ExportMode.Full) },
                )
                Spacer(Modifier.height(8.dp))
                ExportOptionRow(
                    title = "仅全部日志",
                    subtitle = "进程 → 模块汇总 + 原始 modules 日志",
                    onClick = { showSheet = false; onExport(ExportMode.AllLogs) },
                )

                Spacer(Modifier.height(16.dp))
                Text(
                    text = "按模块导出",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(6.dp))
                if (loggedModules.isEmpty()) {
                    Text(
                        text = "日志里还没有任何模块的记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(loggedModules, key = { it.key }) { entry ->
                            val pkg = entry.key
                            val label = snap.labelOf[pkg] ?: pkg
                            DetailCard {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showSheet = false; onExport(ExportMode.Module(pkg)) }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AppIcon(pkg = pkg, label = label, size = 34.dp, apkPath = snap.apkPathOf[pkg])
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = pkg,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Pill(
                                        "${entry.value} 条",
                                        MaterialTheme.colorScheme.secondaryContainer,
                                        MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class LogFilterOption(val key: String, val label: String, val sub: String?, val count: Int)

@Composable
private fun LogFilterChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Surface(
        color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        shape = shape,
        border = BorderStroke(
            width = 1.dp,
            color = if (active) MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier.clip(shape).clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun LogFilterOptionRow(
    title: String,
    subtitle: String?,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    DetailCard {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (selected) {
                Pill("已选", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.width(6.dp))
            }
            Pill(
                "$count 条",
                if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ExportOptionRow(title: String, subtitle: String, onClick: () -> Unit) {
    DetailCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExpandableLogMessage(
    text: String,
    top: Dp = 2.dp,
    bottom: Dp = 6.dp,
    copyText: String = text,
) {
    val context = LocalContext.current
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    var overflowed by remember(text) { mutableStateOf(false) }
    // 超过 2 行时点击文本本身展开，展开后再次点击收起；长按复制日志内容
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (expanded) Int.MAX_VALUE else 2,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { result -> if (!expanded) overflowed = result.hasVisualOverflow },
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = top, bottom = bottom)
            .combinedClickable(
                onClick = { if (overflowed) expanded = !expanded },
                onLongClick = {
                    val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clip.setPrimaryClip(ClipData.newPlainText("HookScope 日志", copyText))
                    Toast.makeText(context, "已复制日志", Toast.LENGTH_SHORT).show()
                },
            ),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogProcessCard(snap: Snapshot, proc: LogProcess) {
    val title = proc.appPkg?.let { scopeLabel(snap, it) } ?: proc.process
    DetailCard {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(
                    pkg = if (proc.appPkg != null && !PseudoApps.isPseudo(proc.appPkg)) proc.appPkg else null,
                    label = title,
                    size = 36.dp,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = "进程：${proc.process}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Pill("${proc.totalCount} 条", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(10.dp))
            proc.hits.forEach { hit ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(pkg = hit.modulePkg, label = snap.labelOf[hit.modulePkg] ?: hit.modulePkg, size = 22.dp, apkPath = snap.apkPathOf[hit.modulePkg])
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = snap.labelOf[hit.modulePkg] ?: hit.modulePkg,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = hit.tag,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(0.8f),
                    )
                    Pill("${hit.count} 条")
                }
                ExpandableLogMessage(hit.lastTime.substringAfter('T').take(12) + "  " + hit.lastMessage, top = 3.dp, bottom = 8.dp)
            }
        }
    }
}

// ====================================================================== 诊断

@Composable
fun DiagnosticsScreen(
    snap: Snapshot,
    onOpenModule: (String) -> Unit,
    collapse: ScrollCollapseController,
    tab: Int,
) {
    val grouped = remember(snap) { snap.warnings.groupBy { it.category } }
    var cleanupPkg by rememberSaveable { mutableStateOf<String?>(null) }
    // 每个分类的收起状态，默认全部收起
    val collapsed = rememberSaveable(
        saver = listSaver(
            save = { it.toList() },
            restore = { it.toMutableStateList() },
        )
    ) { mutableStateListOf<Boolean>().apply { repeat(WarningCategory.entries.size) { add(true) } } }
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().nestedScroll(collapse.nestedScrollConnection()),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("已启用模块", "${snap.enabledModuleCount} / ${snap.modules.size}", Modifier.weight(1f))
                StatCard("被 Hook 应用", "${snap.hookedAppCount}", Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("系统作用域模块", "${snap.globalModuleCount}", Modifier.weight(1f))
                StatCard("诊断提示", "${snap.warnings.size}", Modifier.weight(1f))
            }
        }

        item { SectionHeader("提示（${snap.warnings.size}）") }
        if (snap.warnings.isEmpty()) {
            item { EmptyHint("没有发现可疑配置", "作用域与声明一致，也没有失效条目。") }
        } else {
            for (cat in WarningCategory.entries) {
                val catItems = grouped[cat] ?: continue
                val isCollapsed = collapsed.getOrElse(cat.ordinal) { false }
                item(key = "cat:${cat.name}") {
                    CategoryHeader(
                        cat = cat,
                        count = catItems.size,
                        collapsed = isCollapsed,
                        onToggle = { collapsed[cat.ordinal] = !isCollapsed },
                    )
                }
                if (!isCollapsed) {
                    items(
                        items = catItems,
                        key = { "${cat.name}:${it.title}:${it.modulePkg ?: ""}:${it.appPkg ?: ""}" },
                    ) { w ->
                        WarningCard(
                            w = w,
                            onOpenModule = w.modulePkg?.let { pkg -> { onOpenModule(pkg) } },
                            actionText = if (w.category == WarningCategory.RESIDUAL_MODULE) "清理建议" else null,
                            onAction = if (w.category == WarningCategory.RESIDUAL_MODULE && w.modulePkg != null) {
                                { cleanupPkg = w.modulePkg }
                            } else null,
                        )
                    }
                }
            }
        }

        item { SectionHeader("数据来源") }
        item {
            DetailCard {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    InfoLine(
                        "LSPosed 版本",
                        snap.framework.version + if (snap.framework.version.contains(snap.framework.versionCode)) "" else " (${snap.framework.versionCode})",
                    )
                    InfoLine("配置库 schema", "v${snap.framework.schemaVersion} · ${snap.framework.schemaKind}")
                    InfoLine("配置库路径", "/data/adb/lspd/config/modules_config.db")
                    InfoLine("日志文件", snap.framework.logFile ?: "未找到")
                    InfoLine("日志解析", "${snap.logLineCount} 行，匹配 ${snap.logMatchedLines} 条")
                    InfoLine("读取时间", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(snap.framework.loadedAt)))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "本应用全程只读：root 仅用于把配置库与日志复制到应用缓存后解析，不写入 /data/adb，不修改任何模块或作用域配置。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }

    val cleanupModule = cleanupPkg?.let { pkg -> snap.modules.firstOrNull { it.pkg == pkg } }
    if (cleanupModule != null) {
        ResidualCleanupSheet(module = cleanupModule, onDismiss = { cleanupPkg = null })
    }
}

@Composable
private fun CategoryHeader(
    cat: WarningCategory,
    count: Int,
    collapsed: Boolean,
    onToggle: () -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = shape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onToggle),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = cat.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Pill("$count", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                }
                if (!collapsed) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = cat.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(
                imageVector = if (collapsed) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                contentDescription = if (collapsed) "展开" else "收起",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp).size(20.dp),
            )
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
        modifier = modifier,
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(2.dp))
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun WarningCard(
    w: WarningItem,
    onOpenModule: (() -> Unit)?,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val warn = w.level == WarningLevel.WARN
    val contentColor = if (warn) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurface
    val subColor = if (warn) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    var expanded by rememberSaveable(w.title, w.detail) { mutableStateOf(false) }
    var hasOverflow by remember(w.title, w.detail) { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (warn) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (warn) {
                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.40f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().clickable(enabled = hasOverflow || expanded) { expanded = !expanded },
    ) {
        Row(Modifier.padding(12.dp)) {
            Icon(
                imageVector = if (warn) Icons.Default.Warning else Icons.Default.Info,
                contentDescription = null,
                tint = if (warn) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp).padding(top = 1.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = w.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = contentColor,
                        modifier = Modifier.weight(1f),
                    )
                    if (hasOverflow || expanded) {
                        Icon(
                            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (expanded) "收起" else "展开",
                            tint = subColor,
                            modifier = Modifier.padding(start = 4.dp).size(20.dp),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = w.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = subColor,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { result ->
                        if (!expanded && result.hasVisualOverflow != hasOverflow) hasOverflow = result.hasVisualOverflow
                    },
                )
                if (actionText != null && onAction != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = actionText,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (warn) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable(onClick = onAction)
                            .padding(vertical = 2.dp),
                    )
                }
                if (expanded && onOpenModule != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "查看模块详情 ›",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (warn) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(onClick = onOpenModule),
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(96.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

// ====================================================================== 残留模块清理建议

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResidualCleanupSheet(module: ModuleInfo, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val pkg = module.pkg
    val sqlCmd = "sqlite3 /data/adb/lspd/config/modules_config.db \"PRAGMA foreign_keys=ON; DELETE FROM modules WHERE module_pkg_name='$pkg';\""
    val fullCmd = "cp /data/adb/lspd/config/modules_config.db /data/adb/lspd/config/modules_config.db.bak\n$sqlCmd"
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text("残留模块清理建议", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${module.label} · $pkg",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))

            DetailCard {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("当前情况", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "配置库的 modules 表里还留着这条记录，但系统里已经找不到对应应用。它不会被注入任何进程，一般无害，只是无用记录。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    val path = module.apkPath
                    if (!path.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "记录的 APK 路径：\n$path",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = when (module.apkExists) {
                                true -> "该文件仍然存在：模块可能只是被隐藏/停用（如 HMA、pm hide），并非真正卸载——不要清理，恢复可见后刷新即可。"
                                false -> "该文件已不存在：可以确认是卸载后遗留的记录。"
                                null -> "未能确认 APK 文件状态，请先按步骤 1 核实。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (module.apkExists == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

            DetailCard {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("建议清理流程", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(6.dp))
                    CleanupStep(
                        "1",
                        "先确认不是被隐藏",
                        "若模块只是被隐藏（HMA、pm hide、多用户停用），APK 其实还在。上面显示「文件仍然存在」时请不要清理，恢复可见即可。",
                    )
                    CleanupStep(
                        "2",
                        "方案 A · 重装再卸载（最稳妥，推荐）",
                        "重新安装该模块 APK → 打开 LSPosed 管理器确认模块重新出现 → 停用 → 在系统设置里正常卸载。LSPosed 收到完全移除广播后会自动级联删除这条记录，不需要改数据库。",
                    )
                    CleanupStep(
                        "3",
                        "方案 B · 备份后删库（进阶，需 root + sqlite3）",
                        "确认 APK 已不存在后，在 root 终端依次执行下面的命令：先备份配置库，再删除 modules 表中该模块的记录（会级联清理 modules_state / scope / module_configs）。",
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            DetailCard {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "方案 B 参考命令",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(
                            onClick = {
                                val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clip.setPrimaryClip(ClipData.newPlainText("HookScope 清理命令", fullCmd))
                                Toast.makeText(context, "已复制清理命令", Toast.LENGTH_SHORT).show()
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text("复制命令", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = fullCmd,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .padding(8.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "在 root 终端（su 后）执行；手机若没有 sqlite3，可用 Termux 安装 sqlite 或支持执行 SQL 的数据库工具。修改后建议重启设备让 LSPosed 重新加载配置。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "本应用全程只读，不会自动执行任何清理或修改 LSPosed 配置；以上命令仅供参考，执行前请确认并自行承担风险。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CleanupStep(no: String, title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = no,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(18.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(2.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ====================================================================== 模块与更新

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModuleUpdatesScreen(
    snap: Snapshot,
    updateState: MainViewModel.UpdateUiState,
    collapse: ScrollCollapseController,
    onBack: () -> Unit,
    onCheck: (Boolean) -> Unit,
    onInstallAll: () -> Unit,
    onInstall: (String, String) -> Unit,
    onClearToast: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var detailPkg by rememberSaveable { mutableStateOf<String?>(null) }
    val results = updateState.results

    // 弹出 toast 提示并自动清除
    val toast = updateState.toast
    if (toast != null) {
        LaunchedEffect(toast) {
            Toast.makeText(context, toast, Toast.LENGTH_LONG).show()
            onClearToast()
        }
    }

    // 只保留已安装模块，屏蔽 LSPosed 配置库里的卸载残留（无图标、无法更新）
    val installedModules = remember(snap) { snap.modules.filter { it.installed } }
    val updateCount = remember(installedModules, results) {
        installedModules.count { results[it.pkg]?.hasUpdate == true }
    }
    val outsideCount = remember(installedModules) {
        installedModules.count { !ModuleUpdater.inLsposedRepo(context, it.pkg) }
    }

    val sorted = remember(installedModules, results, filter, query, outsideCount) {
        val q = query.trim()
        installedModules.asSequence()
            .filter { m ->
                val okFilter = when (filter) {
                    0 -> results[m.pkg]?.hasUpdate == true          // 可更新
                    1 -> !ModuleUpdater.inLsposedRepo(context, m.pkg) // LSP仓库外
                    else -> true                                    // 全部
                }
                okFilter && (q.isEmpty() || m.label.contains(q, true) || m.pkg.contains(q, true))
            }
            .toList()
            .sortedWith(
                // 有更新的排名提前；其余按中文拼音字典序
                compareByDescending<ModuleInfo> { results[it.pkg]?.hasUpdate == true }
                    .thenBy(ModuleUpdater.pinyinComparator) { it.label }
            )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { DetailTopBar("模块与更新", onBack) },
    ) { padding ->
    Column(Modifier.padding(padding).fillMaxSize().nestedScroll(collapse.nestedScrollConnection())) {
        SearchField(query, { query = it }, "搜索模块名或包名")
        CollapsibleHeader(collapse) {
            FilterRow {
                FilterChip(selected = filter == 0, onClick = { filter = 0 }, label = { Text("可更新 ($updateCount)") })
                FilterChip(selected = filter == 1, onClick = { filter = 1 }, label = { Text("LSP仓库外 ($outsideCount)") })
                FilterChip(selected = filter == 2, onClick = { filter = 2 }, label = { Text("全部 (${installedModules.size})") })
            }
        }
        // 检查更新 / 全部更新操作条（常驻）
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val busy = updateState.installTasks.isNotEmpty() || updateState.installingAll
            FilledTonalButton(
                onClick = { onCheck(false) },
                enabled = !updateState.checking && !busy,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (updateState.checking) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("检查中…", style = MaterialTheme.typography.labelMedium)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("检查更新", style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(
                onClick = onInstallAll,
                enabled = updateCount > 0 && !updateState.checking && !busy,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (updateState.installingAll) {
                    Text("更新中 ${updateState.batchDone}/${updateState.batchTotal}", style = MaterialTheme.typography.labelMedium)
                } else {
                    Text("全部更新 ($updateCount)", style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = { onCheck(true) }, enabled = !updateState.checking && !busy) {
                Icon(Icons.Default.Refresh, contentDescription = "重新扫描仓库")
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (updateState.lastCheckAt > 0) {
                    val t = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(updateState.lastCheckAt))
                    "上次检查 $t"
                } else {
                    "自动匹配 LSPosed 官方仓库"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        // 自动检查进度条（放在「检查更新」按钮正下方一条）
        // 自动检查很快（1 小时内已缓存的模块不请求），至少保留约 0.7s 让进度条可见，不至于一闪而过
        var showAutoProgress by remember { mutableStateOf(false) }
        // 在进度条消失后才出现的限流提示（否则刚结束的瞬间进度条与红字会同时占位）
        var showRateLimitHint by remember { mutableStateOf(false) }
        LaunchedEffect(updateState.autoChecking) {
            if (updateState.autoChecking) {
                showAutoProgress = true
                showRateLimitHint = false
            } else if (showAutoProgress) {
                kotlinx.coroutines.delay(700)
                showAutoProgress = false
                showRateLimitHint = true
            } else {
                showRateLimitHint = true
            }
        }
        if (updateState.autoChecking || showAutoProgress) {
            AutoCheckProgressRow(
                done = if (updateState.autoChecking) updateState.autoDone else updateState.autoTotal,
                total = updateState.autoTotal,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 2.dp, bottom = 6.dp),
            )
        } else if (showRateLimitHint && updateState.rateLimitResetAt > 0L) {
            val resetText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(updateState.rateLimitResetAt * 1000))
            Text(
                text = "自动检查被 GitHub 限流（未认证 60 次/小时），约 $resetText 恢复后可再检查",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 2.dp, bottom = 6.dp),
            )
        }
        if (sorted.isEmpty()) {
            EmptyHint("没有匹配的模块", "换个关键词，或切换筛选条件。")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize()
                    .listTopFade(MaterialTheme.colorScheme.surface, height = 14.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(sorted, key = { it.pkg }) { m ->
                    ModuleUpdateCard(
                        module = m,
                        result = results[m.pkg],
                        repo = ModuleUpdater.getRepo(context, m.pkg),
                        installTask = updateState.installTasks[m.pkg],
                        onInstall = { url -> onInstall(m.pkg, url) },
                        onDetail = { detailPkg = m.pkg },
                    )
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
    }

    // 点击卡片查看更新详情
    val detailModule = remember(detailPkg, installedModules) { installedModules.firstOrNull { it.pkg == detailPkg } }
    if (detailModule != null) {
        UpdateDetailSheet(
            module = detailModule,
            result = results[detailModule.pkg],
            repo = ModuleUpdater.getRepo(context, detailModule.pkg),
            installTask = updateState.installTasks[detailModule.pkg],
            onDismiss = { detailPkg = null },
            onInstall = { url -> onInstall(detailModule.pkg, url) },
        )
    }
}

@Composable
private fun AutoCheckProgressRow(done: Int, total: Int, modifier: Modifier = Modifier) {
    val hasTotal = total > 0
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (hasTotal) "自动检查中 $done/$total" else "正在同步 LSPosed 仓库索引…",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            if (hasTotal) {
                Text(
                    text = "${(done * 100 / total).coerceIn(0, 100)}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        if (hasTotal) {
            LinearProgressIndicator(
                progress = { done.toFloat() / total.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(MaterialTheme.shapes.small),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(MaterialTheme.shapes.small),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpdateDetailSheet(
    module: ModuleInfo,
    result: ModuleUpdater.CheckResult?,
    repo: String?,
    installTask: MainViewModel.InstallTask?,
    onDismiss: () -> Unit,
    onInstall: (String) -> Unit,
) {
    val context = LocalContext.current
    val rel = result?.release
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg = module.pkg, label = module.label, size = 48.dp, apkPath = module.apkPath)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(module.label, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(module.pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (result?.hasUpdate == true) {
                    Pill(text = "可更新", container = MaterialTheme.colorScheme.primary, content = MaterialTheme.colorScheme.onPrimary)
                }
            }
            Spacer(Modifier.height(16.dp))
            UpdateDetailRow("当前版本", module.versionDisplay)
            if (rel != null) {
                UpdateDetailRow("最新版本", "${rel.version}（${rel.tag}）")
                UpdateDetailRow(
                    "更新源",
                    when {
                        repo != null -> repo
                        ModuleUpdater.inLsposedRepo(context, module.pkg) -> "LSPosed 官方仓库"
                        else -> "LSPosed 仓库外"
                    },
                )
                rel.publishedAt?.let { UpdateDetailRow("发布日期", it) }
            }
            Spacer(Modifier.height(14.dp))
            Text("更新详情", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            val notes = rel?.notes?.takeIf { it.isNotBlank() }
            Text(
                text = notes ?: "作者未提供更新说明。",
                style = MaterialTheme.typography.bodySmall,
                color = if (notes == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(18.dp))
            if (result?.hasUpdate == true) {
                val apkUrl = rel?.apkUrl
                if (apkUrl != null && installTask == null) {
                    FilledTonalButton(
                        onClick = { onInstall(apkUrl); onDismiss() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("更新到 ${rel.version}")
                    }
                } else if (apkUrl == null) {
                    FilledTonalButton(
                        onClick = {},
                        enabled = false,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("无 APK 附件")
                    }
                }
            }
            rel?.htmlUrl?.let { url ->
                if (result?.hasUpdate == true) Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("在浏览器打开 Release 页面")
                }
            }
        }
    }
}

@Composable
private fun UpdateDetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ModuleUpdateCard(
    module: ModuleInfo,
    result: ModuleUpdater.CheckResult?,
    repo: String?,
    installTask: MainViewModel.InstallTask?,
    onInstall: (String) -> Unit,
    onDetail: () -> Unit,
) {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onDetail),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg = module.pkg, label = module.label, size = 42.dp, apkPath = module.apkPath)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(module.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(module.pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (result?.hasUpdate == true) {
                    Pill(text = "可更新", container = MaterialTheme.colorScheme.primary, content = MaterialTheme.colorScheme.onPrimary)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "当前版本：${module.versionDisplay}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("·", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = when {
                        repo != null -> "源：$repo"
                        ModuleUpdater.inLsposedRepo(context, module.pkg) -> "LSPosed 官方仓库"
                        else -> "LSPosed 仓库外"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            // 检查结果显示
            val rel = result?.release
            when {
                result?.error != null -> {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "检查失败：${result.error}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                rel != null -> {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "最新版：${rel.version}（${rel.tag}）" + (rel.publishedAt?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (result.hasUpdate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (result.hasUpdate && !rel.notes.isNullOrBlank()) {
                        Text(
                            text = rel.notes.replace(Regex("\\s+"), " ").take(120),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 「更新」按钮：进度条直接铺在按钮内，下载 100% 后同步切换为「安装中…」
            if (result?.hasUpdate == true) {
                Spacer(Modifier.height(10.dp))
                val apkUrl = rel?.apkUrl
                val task = installTask
                when {
                    task != null -> {
                        val label = if (task.installing) "安装中…" else "下载中 ${task.percent}%"
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (task.installing) {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxSize(),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                    trackColor = Color.Transparent,
                                )
                            } else {
                                LinearProgressIndicator(
                                    progress = { task.percent / 100f },
                                    modifier = Modifier.fillMaxSize(),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                    trackColor = Color.Transparent,
                                )
                            }
                            Text(
                                label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                    apkUrl != null -> {
                        FilledTonalButton(
                            onClick = { onInstall(apkUrl) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("更新", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    else -> {
                        FilledTonalButton(
                            onClick = {},
                            enabled = false,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("无 APK 附件", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}
