package com.kid.hookscope.ui

import android.content.Context
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.withContext

object IconCache {
    private val cache = object : LruCache<String, ImageBitmap>(1024) {}

    fun peek(pkg: String?): ImageBitmap? = pkg?.let { cache.get(it) }

    /**
     * 先走 PackageManager；被隐藏类模块藏起来的包查不到时，退回解析 LSPosed 配置库里记录的 APK 路径。
     */
    @Synchronized
    fun load(context: Context, pkg: String?, apkPath: String? = null): ImageBitmap? {
        if (pkg == null) return null
        cache.get(pkg)?.let { return it }
        val pm = context.packageManager
        val drawable = try {
            pm.getApplicationIcon(pkg)
        } catch (_: Throwable) {
            try {
                if (apkPath != null) {
                    val info = pm.getPackageArchiveInfo(apkPath, 0)?.applicationInfo
                    if (info != null) {
                        info.sourceDir = apkPath
                        info.publicSourceDir = apkPath
                        info.loadIcon(pm)
                    } else {
                        null
                    }
                } else {
                    null
                }
            } catch (_: Throwable) {
                null
            }
        }
        val bitmap = try {
            drawable?.toBitmap(72, 72)?.asImageBitmap()
        } catch (_: Throwable) {
            null
        }
        if (bitmap != null) cache.put(pkg, bitmap)
        return bitmap
    }

    fun preload(context: Context, targets: List<Pair<String, String?>>) {
        for ((pkg, apk) in targets) {
            if (cache.get(pkg) == null) load(context, pkg, apk)
        }
    }
}

@Composable
fun AppIcon(
    pkg: String?,
    label: String,
    size: Dp = 42.dp,
    modifier: Modifier = Modifier,
    apkPath: String? = null,
) {
    val context = LocalContext.current
    var bitmap by remember(pkg, apkPath) { mutableStateOf(IconCache.peek(pkg)) }
    LaunchedEffect(pkg, apkPath) {
        if (bitmap == null && pkg != null) {
            bitmap = withContext(Dispatchers.IO) { IconCache.load(context, pkg, apkPath) }
        }
    }
    val shape = RoundedCornerShape(size * 0.26f)
    Box(modifier = modifier.size(size).clip(shape), contentAlignment = Alignment.Center) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            Box(
                modifier = Modifier.matchParentSize().background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label.take(1).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
fun Pill(
    text: String,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier: Modifier = Modifier,
) {
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(50), modifier = modifier) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp),
    )
}

@Composable
fun ReadOnlyBanner(modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "只读模式 · 仅读取 LSPosed 配置与日志，不会修改任何设置",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
fun EmptyHint(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun ScreenContainer(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize()) { content() }
}

@Composable
fun VerticalGap(height: Dp) {
    Spacer(Modifier.height(height))
}

/**
 * 滚动联动控制器：收起程度跟手指位移「成比例」变化，无动画、无协程、零延迟。
 *
 * 驱动方式：由 [nestedScrollConnection] 直接把手指拖动位移交给 [onScroll]，
 * 不再从列表滚动后的状态反推——那样会因收起改变列表高度、进而改变滚动状态而形成
 * 正反馈（症状：收一半突然全部收起 / 收完立刻弹出）。
 *
 * 进度模型：0 = 展开，1 = 收起；向下拖 TRAVEL_PX 像素收满，向上拖退回，可停在任意中间值。
 */
@Stable
class ScrollCollapseController internal constructor() {
    private val progress = mutableFloatStateOf(0f) // 0 = 展开，1 = 收起

    /** 1 = 完全展开，0 = 完全收起 */
    val fraction: Float get() = 1f - progress.value

    /** 立即展开（无动画） */
    fun reset() {
        progress.value = 0f
    }

    /** 立即收起/展开（无动画） */
    fun snap(collapsed: Boolean) {
        progress.value = if (collapsed) 1f else 0f
    }

    /**
     * 按滚动位移推进收起进度。
     * @param deltaPx 向下滚（内容前移）为正值，向上滚为负值。
     */
    fun onScroll(deltaPx: Float) {
        if (deltaPx == 0f) return
        progress.value = (progress.value + deltaPx / TRAVEL_PX).coerceIn(0f, 1f)
    }
}
/**
 * 持有跨路由/跨 tab 存活的滚动联动控制器。
 */
@Composable
fun rememberScrollCollapseController(): ScrollCollapseController {
    return remember { ScrollCollapseController() }
}

/**
 * 把控制器接到列表的嵌套滚动上：只按「手指拖动的原始位移」推进进度。
 * [onPreScroll] 在列表消费滚动之前拿到 available，不消费任何位移（返回 Offset.Zero），
 * 因此列表照常滚动，同时收起进度严格跟手，且不受布局高度变化影响。
 */
fun ScrollCollapseController.nestedScrollConnection(): NestedScrollConnection =
    object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // 只处理手指拖动；fling 惯性不驱动，避免松手后自己继续收/展
            // UserInput（手指拖动）和 SideEffect（松手后的惯性滚动）都要驱动，
            // 两者都是列表实际滚动的位移，按位移比例推进不会突跳。
            // available.y < 0 = 内容向上前移 → 收起 → 传正值。
            if (source == NestedScrollSource.UserInput || source == NestedScrollSource.SideEffect) {
                onScroll(-available.y)
            }
            return Offset.Zero
        }
    }

// 完整收起所需的滚动距离（px）。值越大收得越慢越柔和；650px 约需滚动一屏的 1/3 才收完。
private const val TRAVEL_PX = 650f

/**
 * 内容区顶部 inset（状态栏 + 顶栏高度）。展开时把内容往下推，搜索框/列表从顶栏下面开始，
 * 不会和顶栏重合；收起时 inset 跟着顶栏上滑同步归零，内容可以一直滑到状态栏下方。
 * 每帧只重新测量这一层（读 Animatable 的 FrameClock 状态），不会触发内容子树重组。
 */
// 只读提示条在顶栏内部、TopAppBar 下方，展开时给内容让出这段高度
private val ReadOnlyBannerHeight = 54.dp

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CollapsibleTopInset(collapse: ScrollCollapseController, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val statusBarPx = WindowInsets.statusBars.getTop(density).toFloat()
    // 状态栏 + 标题栏（HookScope 标志）常驻，不随滚动收起；只有下面的只读提示条随滚动收起
    val fixedPx = statusBarPx + with(density) { TopAppBarDefaults.TopAppBarExpandedHeight.toPx() }
    val bannerPx = with(density) { ReadOnlyBannerHeight.toPx() }
    // 在 measure 阶段读 collapse.fraction（Animatable 的 FrameClock 状态）：
    // 只触发这一层重新测量/摆放，不重组内容子树（否则每一帧都会重组 LazyColumn，卡顿、不跟手）
    Box(
        modifier = Modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val padPx = (fixedPx + bannerPx * collapse.fraction).coerceAtLeast(0f).toInt()
                val placeable = measurable.measure(
                    constraints.copy(
                        minHeight = 0,
                        maxHeight = (constraints.maxHeight - padPx).coerceAtLeast(0),
                    )
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(0, padPx)
                }
            },
    ) { content() }
}

/**
 * 可随列表下滑收起、上滑展开的顶部内容容器（搜索框 / 筛选条等）。
 * 收起时把内容高度压缩到 0（同时淡出），展开时恢复。
 *
 * 布局读取的是 controller.fraction（Animatable 的 FrameClock 状态），
 * 动画帧里只重新布局/重绘，不触发重组。
 */
@Composable
fun CollapsibleHeader(
    collapse: ScrollCollapseController,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0))
                val visibleHeight = (placeable.height * collapse.fraction).toInt()
                layout(placeable.width, visibleHeight) {
                    // 顶部固定、底部裁掉：搜索框在上不会被下方的筛选条盖住，
                    // 收起时整个搜索/筛选区从底部向上压缩消失。
                    placeable.place(0, 0)
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = collapse.fraction },
        ) {
            content()
        }
    }
}
