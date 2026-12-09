package com.he.launcher

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.he.launcher.data.AppEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs


/**
 * 抽屉标签不做模糊阴影：玻璃板本身有 frost 保证对比度，
 * 每帧对 70+ 个标签做 10px 模糊投影是横滑掉帧的一大来源。
 */
private val DrawerLabelStyle = TextStyle()

private val CategoryTitles = listOf("常用", "不常用", "系统")
private val CategoryEmptyHints = listOf(
    "常用应用会随使用自动出现在这里",
    "没有不常用的应用",
    "没有系统应用",
)

@Composable
fun AppDrawer(
    controller: LauncherController,
    dragState: DrawerDragState,
    cellW: Int,
    cellH: Int,
    onClose: () -> Unit,
    onDragStarted: () -> Unit,
    onDrop: () -> Unit,
    onOpenSettings: () -> Unit,
    dragModifier: Modifier = Modifier,
    prewarmAllPages: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalWallpaperPalette.current

    val drawerPager = rememberPagerState(initialPage = 0) { CategoryTitles.size }

    Box(Modifier.fillMaxSize().then(dragModifier)) {
        // Liquid Glass 抽屉：烟熏玻璃板，顶边圆角 + 1px 亮边 + 内缘镜面高光，
        // 背后壁纸的颜色透出来；轻雾化保证白字在任意壁纸上可读。
        GlassPanel(
            modifier = Modifier.fillMaxSize(),
            cornerRadius = 32.dp,
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
            contentPadding = PaddingValues(0.dp),
            tintTop = 0.14f,
            tintBottom = 0.05f,
            // 有真实模糊时玻璃可以更透；不支持模糊的设备用更重的雾化兜底
            frost = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.26f else 0.55f,
            rimAlpha = 0.35f,
            contentAlignment = Alignment.TopStart,
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
            ) {
                // 顶部抓取区：Nova 式「任意处下滑关闭」，整个抽屉都挂在 dragModifier 上；
                // 这里的把手只保留视觉提示，不再单独挂手势，避免同一状态被两个检测器重复拖动
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 20.dp, bottom = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .size(width = 40.dp, height = 4.dp)
                            .clip(CircleShape)
                            .background(Color(0x33FFFFFF))
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "全部应用",
                            color = palette.foreground,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            if (controller.appsLoading && controller.apps.isEmpty()) {
                                "加载中…"
                            } else {
                                "${controller.apps.size} 个"
                            },
                            color = palette.faint,
                            fontSize = 13.sp,
                        )
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_settings),
                                contentDescription = "设置",
                                tint = palette.icon,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    CategoryTabs(drawerPager, scope)
                    Spacer(Modifier.height(4.dp))
                }
    
                when {
                    controller.apps.isEmpty() && controller.appsLoading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        }
                    }
    
                    controller.apps.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("未找到可启动的应用", color = palette.muted, fontSize = 14.sp)
                        }
                    }
    
                    else -> {
                        HorizontalPager(
                            state = drawerPager,
                            modifier = Modifier.fillMaxSize(),
                            // 展开稳定后三个分类页全部保留，横滑中途不再组合整页
                            beyondViewportPageCount = if (prewarmAllPages) 2 else 1,
                        ) { page ->
                            val groups = controller.drawerGroups
                            val apps = when (page) {
                                0 -> groups.common
                                1 -> groups.rare
                                else -> groups.system
                            }
                            if (apps.isEmpty()) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        CategoryEmptyHints.getOrElse(page) { "" },
                                        color = palette.muted,
                                        fontSize = 13.sp,
                                    )
                                }
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(7),
                                    modifier = Modifier.fillMaxSize(),
                                    userScrollEnabled = false,
                                    contentPadding = PaddingValues(
                                        start = 8.dp, end = 8.dp, top = 8.dp, bottom = 36.dp
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    items(items = apps, key = { it.key }) { entry ->
                                        AppTile(
                                            controller = controller,
                                            entry = entry,
                                            dragState = dragState,
                                            cellW = cellW,
                                            cellH = cellH,
                                            onDragStarted = onDragStarted,
                                            onDrop = onDrop,
                                            onClick = {
                                                val launched = controller.launchApp(entry)
                                                if (launched) onClose() else {
                                                    Toast.makeText(
                                                        context,
                                                        "无法启动 ${entry.label}",
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            },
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
}

@Composable
private fun CategoryTabs(pagerState: PagerState, scope: CoroutineScope) {
    val palette = LocalWallpaperPalette.current
    val pill = RoundedCornerShape(50)
    // Nova 式跟手：高亮程度连续跟随横滑进度，翻页过程中就能看到相邻标签在渐变
    val page = pagerState.currentPage + pagerState.currentPageOffsetFraction
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CategoryTitles.forEachIndexed { index, title ->
            val focus = (1f - abs(page - index)).coerceIn(0f, 1f)
            val selected = focus > 0.5f
            // 玻璃胶囊：选中档用更亮的无色玻璃 + 1px 亮边，不引入额外色相
            Box(
                Modifier
                    .weight(1f)
                    .clip(pill)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                lerp(
                                    Color.White.copy(alpha = 0.07f),
                                    Color.White.copy(alpha = 0.26f),
                                    focus,
                                ),
                                lerp(
                                    Color.White.copy(alpha = 0.04f),
                                    Color.White.copy(alpha = 0.14f),
                                    focus,
                                ),
                            )
                        )
                    )
                    .border(
                        0.8.dp,
                        lerp(
                            Color.White.copy(alpha = 0.10f),
                            Color.White.copy(alpha = 0.45f),
                            focus,
                        ),
                        pill,
                    )
                    .clickable {
                        scope.launch { pagerState.animateScrollToPage(index) }
                    }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    title,
                    color = lerp(palette.muted, palette.foreground, focus),
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    style = DrawerLabelStyle,
                )
            }
        }
    }
}

@Composable
private fun AppTile(
    controller: LauncherController,
    entry: AppEntry,
    dragState: DrawerDragState,
    cellW: Int,
    cellH: Int,
    onDragStarted: () -> Unit,
    onDrop: () -> Unit,
    onClick: () -> Unit,
) {
    // 图标包切换后 key 变化，重新取图标
    var icon by remember(entry.key, controller.iconPackPackage) {
        mutableStateOf(controller.cachedIcon(entry))
    }
    LaunchedEffect(entry.key, controller.iconPackPackage) {
        if (icon == null) icon = controller.loadIcon(entry)
    }
    val haptics = LocalHapticFeedback.current
    val palette = LocalWallpaperPalette.current
    // 只保存坐标引用，长按开始那一刻才做 positionInRoot 换算；
    // 之前每帧对每个格子做换算，滑动时每秒四千多次，是横滑卡顿的根因
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // 长按开始时禁用点击检测，避免 clickable 消费 UP 把拖拽取消
    var longPressed by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords -> coordinates[0] = coords }
            .pointerInput(entry.key, cellW, cellH) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { local ->
                        longPressed = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onDragStarted()
                        val origin = coordinates[0]?.positionInRoot() ?: Offset.Zero
                        dragState.start(
                            app = entry,
                            x = origin.x + local.x,
                            y = origin.y + local.y,
                            cellW = cellW,
                            cellH = cellH,
                        )
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        dragState.move(amount.x, amount.y)
                    },
                    onDragEnd = {
                        onDrop()
                        longPressed = false
                    },
                    onDragCancel = {
                        dragState.end()
                        longPressed = false
                    },
                )
            }
            .pointerInput(entry.key, longPressed) {
                if (!longPressed) {
                    detectTapGestures(onTap = { onClick() })
                }
            }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
            val bitmap: ImageBitmap? = icon
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = entry.label,
                    modifier = Modifier.size(46.dp),
                )
            } else {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x1AFFFFFF))
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = entry.label,
            color = palette.foreground.copy(alpha = 0.92f),
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = DrawerLabelStyle,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 1.dp),
        )
    }
}
