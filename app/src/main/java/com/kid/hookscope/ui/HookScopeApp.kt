package com.kid.hookscope.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kid.hookscope.MainViewModel
import com.kid.hookscope.R
import com.kid.hookscope.UiState
import com.kid.hookscope.data.ExportMode
import com.kid.hookscope.data.Snapshot
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val ROUTE_TABS = "tabs"
private const val ROUTE_APP = "app:"
private const val ROUTE_MODULE = "module:"
private const val ROUTE_UPDATES = "updates"

@Composable
fun HookScopeApp(vm: MainViewModel) {
    val state by vm.state.collectAsState()
    val updateState by vm.updateState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val onExportLog: (ExportMode) -> Unit = { mode ->
        scope.launch {
            val file = vm.exportReport(mode)
            if (file != null) shareReport(context, file)
        }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // 页面栈：元素为 "app:<pkg>" 或 "module:<pkg>"；栈空时显示底部标签页。
    // 用栈而不是单层状态，保证「应用 → 模块 → 应用」这类连续跳转返回时逐层回退。
    val backStack = rememberSaveable(
        saver = listSaver(
            save = { it.toList() },
            restore = { it.toMutableStateList() },
        )
    ) { mutableStateListOf<String>() }
    // 顶栏 / 底栏 / 各页搜索筛选条共享的“下滑收起、上滑出现”控制器。
    // 放在 HookScopeApp 里：进详情页时 MainTabs 会离开组合，控制器必须跨路由存活，
    // 否则返回列表后分数值丢失、顶栏状态被重置。
    val scrollCollapse = rememberScrollCollapseController()
    // 按路由保存页面状态：返回列表时保留搜索词、筛选条件和滚动位置
    val stateHolder = rememberSaveableStateHolder()
    // 标签页状态容器：从详情页返回时 MainTabs 会重建，滚动位置 / 搜索词 / 筛选条件
    // 保存在这里才不会丢；不同 tab 也各自独立保存。
    val tabStates = rememberSaveableStateHolder()

    // 数据就绪后在后台预热图标，避免列表滚动时逐个加载造成掉帧
    val readySnap = (state as? UiState.Ready)?.snapshot
    LaunchedEffect(readySnap) {
        val snap = readySnap ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val targets = ArrayList<Pair<String, String?>>()
            snap.modules.forEach { targets.add(it.pkg to snap.apkPathOf[it.pkg]) }
            snap.apps.forEach { app ->
                if (!app.isPseudo && app.installed) targets.add(app.pkg to null)
            }
            IconCache.preload(context, targets)
        }
    }

    when (val s = state) {
        is UiState.Loading -> LoadingScreen()
        is UiState.Error -> ErrorScreen(message = s.message, onRetry = vm::refresh)
        is UiState.Ready -> {
            val snap = s.snapshot
            val route = backStack.lastOrNull() ?: ROUTE_TABS
            // 返回列表：列表位置与顶栏/底栏/搜索条的收起状态都保持不变（控制器跨路由存活）。
            // 不 reset —— 从详情出来后应维持进去之前的收起状态。
            val goBack: () -> Unit = {
                if (backStack.isNotEmpty()) backStack.removeAt(backStack.lastIndex)
            }
            // 切换 tab：回到选中页顶部，并把顶栏/底栏/搜索条恢复展开
            val onTab: (Int) -> Unit = { target ->
                if (target != tab) {
                    tab = target
                    scrollCollapse.reset()
                }
            }
            val openApp: (String) -> Unit = { pkg ->
                val target = ROUTE_APP + pkg
                if (backStack.lastOrNull() != target) backStack.add(target)
            }
            val openModule: (String) -> Unit = { pkg ->
                val target = ROUTE_MODULE + pkg
                if (backStack.lastOrNull() != target) backStack.add(target)
            }
            val openUpdates: () -> Unit = {
                if (backStack.lastOrNull() != ROUTE_UPDATES) backStack.add(ROUTE_UPDATES)
            }

            stateHolder.SaveableStateProvider(route) {
                when {
                    route == ROUTE_UPDATES -> {
                        ModuleUpdatesScreen(
                            snap = snap,
                            updateState = updateState,
                            collapse = scrollCollapse,
                            onBack = goBack,
                            onCheck = { force -> vm.checkModuleUpdates(force) },
                            onInstallAll = vm::installAllUpdates,
                            onInstall = vm::installModuleUpdate,
                            onClearToast = vm::clearUpdateToast,
                        )
                    }

                    route.startsWith(ROUTE_MODULE) -> {
                        val module = snap.modules.firstOrNull { it.pkg == route.removePrefix(ROUTE_MODULE) }
                        if (module != null) {
                            ModuleDetailScreen(snap, module, onBack = goBack, onOpenApp = openApp)
                        } else {
                            LaunchedEffect(route) { goBack() }
                        }
                    }

                    route.startsWith(ROUTE_APP) -> {
                        val app = snap.apps.firstOrNull { it.pkg == route.removePrefix(ROUTE_APP) }
                        if (app != null) {
                            AppDetailScreen(snap, app, onBack = goBack, onOpenModule = openModule)
                        } else {
                            LaunchedEffect(route) { goBack() }
                        }
                    }

                    else -> MainTabs(
                        snap = snap,
                        tab = tab,
                        tabStates = tabStates,
                        scrollCollapse = scrollCollapse,
                        onTab = { target ->
                            // 切换 tab：该页列表回到顶部；重复点当前 tab 不处理
                            if (target != tab) onTab(target)
                        },
                        onOpenApp = openApp,
                        onOpenModule = openModule,
                        onOpenUpdates = openUpdates,
                        updateCount = updateState.results.values.count { it.hasUpdate },
                        onRefresh = vm::refresh,
                        onExportLog = onExportLog,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainTabs(
    snap: Snapshot,
    tab: Int,
    tabStates: SaveableStateHolder,
    scrollCollapse: ScrollCollapseController,
    onTab: (Int) -> Unit,
    onOpenApp: (String) -> Unit,
    onOpenModule: (String) -> Unit,
    onOpenUpdates: () -> Unit,
    updateCount: Int,
    onRefresh: () -> Unit,
    onExportLog: (ExportMode) -> Unit,
) {
    // 非"应用"页时，系统返回先回到"应用"页，而不是直接退回桌面
    BackHandler(enabled = tab != 0) { onTab(0) }
    val hazeState = remember { HazeState() }
    // 上下两张"糊"（软玻璃）都靠 blur + 半透明 tint 做毛玻璃；系统不支持真模糊时退化为不透明 tint
    val topGlass = HazeStyle(
        backgroundColor = Color.Transparent,
        tints = listOf(HazeTint(MaterialTheme.colorScheme.surface.copy(alpha = 0.78f))),
        blurRadius = 24.dp,
        noiseFactor = 0.04f,
        fallbackTint = HazeTint(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)),
    )
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    GlasmioBackdropHost(
        modifier = Modifier.fillMaxSize(),
        sampledContent = {
            Box(Modifier.fillMaxSize()) {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.surface,
                    // 内容区自己处理内边距（haze 需要内容铺到顶栏/底栏下面，所以 Scaffold 不带 padding）
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    topBar = {
                        Column {
                            // 标题栏（HookScope 标志）常驻，不随滚动收起
                            Box(Modifier.fillMaxWidth().statusBarsPadding().hazeChild(state = hazeState, style = topGlass)) {
                                TopAppBar(
                                    title = {
                                        Column {
                                            Text("HookScope", style = MaterialTheme.typography.titleLarge)
                                            Text(
                                                text = "LSPosed 作用域透视 · 只读",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    },
                                    actions = {
                                        // 临时入口：模块与更新（后续可挪到想好的位置）
                                        Box {
                                            IconButton(onClick = onOpenUpdates) {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_update),
                                                    contentDescription = "模块与更新",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            if (updateCount > 0) {
                                                Badge(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .offset(x = (-4).dp, y = 4.dp),
                                                    containerColor = MaterialTheme.colorScheme.error,
                                                ) {
                                                    Text(if (updateCount > 99) "99+" else updateCount.toString())
                                                }
                                            }
                                        }
                                        IconButton(onClick = onRefresh) {
                                            Icon(Icons.Default.Refresh, contentDescription = "刷新")
                                        }
                                    },
                                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                                )
                            }
                            // 只读提示条常驻，不随滚动收起
                            Box(Modifier.fillMaxWidth().hazeChild(state = hazeState, style = topGlass)) {
                                ReadOnlyBanner()
                            }
                        }
                    },
                ) {
                    // haze：把标签页内容标记为可被顶部玻璃采样模糊的源
                    Column(Modifier.fillMaxSize().haze(hazeState)) {
                        // 顶部留出「状态栏 + 顶栏 + 常驻只读提示条」高度
                        TopContentInset {
                            tabStates.SaveableStateProvider(tab) {
                                when (tab) {
                                    0 -> AppsScreen(snap, onOpenApp, scrollCollapse, tab)
                                    1 -> ModulesScreen(snap, onOpenModule, scrollCollapse, tab)
                                    2 -> LogsScreen(snap, onExport = onExportLog, collapse = scrollCollapse, tab = tab)
                                    else -> DiagnosticsScreen(snap, onOpenModule, scrollCollapse, tab)
                                }
                            }
                        }
                    }
                }
            }
        },
        overlayContent = {
            // Glasmio 的玻璃组件需要自己的主题与 backdrop 宿主；只包裹底栏，不影响正文 MaterialTheme。
            GlasmioTheme(
                isDark = isDark,
                colorScheme = MaterialTheme.colorScheme,
                typography = MaterialTheme.typography,
            ) {
                Box(Modifier.fillMaxSize()) {
                    HookBottomBar(
                        tab = tab,
                        warningCount = snap.warnings.size,
                        onTab = onTab,
                        collapse = scrollCollapse,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        },
    )
}

private data class BottomTab(val label: String, val iconRes: Int)

private val BOTTOM_TABS = listOf(
    BottomTab("应用", R.drawable.ic_tab_apps),
    BottomTab("模块", R.drawable.ic_tab_modules),
    BottomTab("日志", R.drawable.ic_tab_logs),
    BottomTab("诊断", R.drawable.ic_tab_diag),
)

/** 悬浮液态玻璃底栏：使用 Glasmio 的 NavigationGlassMaterial 真实玻璃材质；仅图标，选中项为环绕光圈 */
@Composable
private fun HookBottomBar(
    tab: Int,
    warningCount: Int,
    onTab: (Int) -> Unit,
    collapse: ScrollCollapseController? = null,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 10.dp)
            .graphicsLayer {
                if (collapse != null) {
                    // 收起时整条底栏向下滑出屏幕（外加淡出），alpha 用平方曲线更明显
                    val f = collapse.fraction
                    translationY = (1f - f) * size.height
                    alpha = f * f
                }
            },
    ) {
        GlassSurface(
            modifier = Modifier.fillMaxWidth().height(58.dp),
            shape = Capsule(),
            material = NavigationGlassMaterial.RegularMedium,
            contentAlignment = Alignment.Center,
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                val itemWidth = maxWidth / BOTTOM_TABS.size
                val indicatorX by animateDpAsState(
                    targetValue = itemWidth * tab,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                    label = "tabIndicator",
                )
                Box(
                    modifier = Modifier
                        .offset(x = indicatorX)
                        .size(width = itemWidth, height = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    HaloIndicator()
                }
                Row(
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BOTTOM_TABS.forEachIndexed { index, item ->
                        BottomTabItem(
                            label = item.label,
                            iconRes = item.iconRes,
                            selected = tab == index,
                            badge = if (index == 3) warningCount else 0,
                            onClick = { onTab(index) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/** 选中态：内圈淡填充 + 环绕光圈 + 外圈柔光 */
@Composable
private fun HaloIndicator() {
    val ringColor = MaterialTheme.colorScheme.primary
    val fillColor = MaterialTheme.colorScheme.primaryContainer
    Box(
        modifier = Modifier
            .size(44.dp)
            .drawBehind {
                val radius = size.minDimension / 2f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ringColor.copy(alpha = 0.10f),
                            ringColor.copy(alpha = 0.03f),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                )
                drawCircle(color = fillColor.copy(alpha = 0.26f), radius = radius - 4.dp.toPx())
                drawCircle(
                    color = ringColor.copy(alpha = 0.38f),
                    radius = radius - 1.dp.toPx(),
                    style = Stroke(width = 1.2.dp.toPx()),
                )
            },
    )
}

@Composable
private fun BottomTabItem(
    label: String,
    iconRes: Int,
    selected: Boolean,
    badge: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val iconTint by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = 220),
        label = "tabTint",
    )
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                tint = iconTint,
                modifier = Modifier.size(22.dp),
            )
            if (badge > 0) {
                Badge(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-6).dp),
                ) {
                    Text(if (badge > 99) "99+" else badge.toString())
                }
            }
        }
    }
}

@Composable
private fun LoadingScreen() {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CircularProgressIndicator()
            Spacer(Modifier.height(20.dp))
            Text("正在通过 root 读取 LSPosed 数据…", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                text = "首次使用请在 KernelSU / Magisk 的 root 授权弹窗中点击允许。\nroot 仅用于把配置库与日志复制到应用缓存，不会写入任何配置。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ErrorScreen(message: String, onRetry: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(40.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text("读取失败", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = onRetry) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("重试")
            }
        }
    }
}

/** 通过系统分享面板把诊断报告文件交给其他 App / AI 对话 */
private fun shareReport(context: Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "HookScope 诊断报告：${file.name}（详见附件）")
            clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享诊断报告").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Throwable) {
        Toast.makeText(context, "没有可用的分享目标", Toast.LENGTH_SHORT).show()
    }
}
