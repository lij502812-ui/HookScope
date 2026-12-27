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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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
 * 滚动联动控制器：纯跟手，手指拖动多少就收起多少，松手停在当前位置，
 * 不做任何自动展开/收束吸附。进度模型：0 = 展开，1 = 收起。
 *
 * 驱动方式：由 [nestedScrollConnection] 直接把手指拖动位移交给 [onScroll]，
 * 不从列表滚动后的状态反推，避免布局高度变化导致正反馈。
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
     * 按滚动位移推进收起进度，松手后保持不变。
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
fun rememberScrollCollapseController(): ScrollCollapseController = remember { ScrollCollapseController() }

/**
 * 把控制器接到列表的嵌套滚动上：按「列表实际滚动量」推进进度，而不是手指位移。
 * [onPostScroll] 在列表消费滚动之后拿到 consumed，包含手指拖动与松手后的惯性 fling，
 * 所以猛地一滑列表冲多远，收起就同步走多远，不会出现列表滚很下面却还没收完的脱节。
 * 不消费任何位移（返回 Offset.Zero），列表照常滚动；收起进度也不受布局高度变化反推。
 */
fun ScrollCollapseController.nestedScrollConnection(): NestedScrollConnection =
    object : NestedScrollConnection {
        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            // consumed.y < 0 = 列表内容向上前移（向下浏览）→ 收起 → 传正值。
            if (consumed.y != 0f) onScroll(-consumed.y)
            return Offset.Zero
        }
    }

// 完整收起所需的滚动距离（px）。值越大收得越慢越柔和；650px 约需滚动一屏的 1/3 才收完。
private const val TRAVEL_PX = 650f

/**
 * 内容区顶部 inset：状态栏 + 常驻标题栏 + 常驻只读提示条。
 * 只读提示条不再随滚动收起，因此这里始终留出固定高度。
 */
private val ReadOnlyBannerHeight = 54.dp

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TopContentInset(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val statusBarPx = WindowInsets.statusBars.getTop(density).toFloat()
    val fixedPx = statusBarPx + with(density) { TopAppBarDefaults.TopAppBarExpandedHeight.toPx() }
    val bannerPx = with(density) { ReadOnlyBannerHeight.toPx() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val padPx = (fixedPx + bannerPx).coerceAtLeast(0f).toInt()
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
 * 可随列表下滑收起、上滑展开的筛选标签行容器。
 * 收起时 4 个标签整体上移并淡出，同时高度平滑回收让列表顶上来；搜索框不在这里，保持常驻。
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
                    placeable.place(0, 0)
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    // fraction 1→0：整行标签向上平移并淡出（往上淡出），顶部先隐入搜索栏后方
                    val f = collapse.fraction
                    translationY = (f - 1f) * size.height
                    alpha = f * f
                },
        ) {
            content()
        }
    }
}

/**
 * 在列表顶部叠加一层从背景色（浅色主题下近白）到透明的柔和渐变，
 * 让顶部筛选标签行与列表卡片之间的边界过渡更缓和，滚动时内容不会生硬地贴着 tab 出现。
 */
fun Modifier.listTopFade(color: Color, height: Dp = 28.dp): Modifier =
    this.drawWithContent {
        drawContent()
        val h = height.toPx().coerceAtMost(size.height)
        if (h <= 0f) return@drawWithContent
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to color,
                    0.35f to color.copy(alpha = 0.82f),
                    0.70f to color.copy(alpha = 0.30f),
                    1.00f to Color.Transparent,
                ),
                startY = 0f,
                endY = h,
            ),
            size = Size(size.width, h),
        )
    }
