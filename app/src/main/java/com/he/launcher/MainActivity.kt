package com.he.launcher

import android.Manifest
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import com.he.launcher.data.DesktopGrid
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 申请读取壁纸（静态预模糊）的权限请求码。 */
private const val REQ_WALLPAPER = 1001

class MainActivity : ComponentActivity() {

    private lateinit var controller: LauncherController
    // 启动器可见时按主页键会先 onPause 再 onNewIntent。
    // vivo 一次物理按键还会追加多个重复 HOME intent（实测 0 / 221 / 740ms），
    // 但不带新的 onPause。所以用「这次 onPause 是否已被消费」区分真实按键和重复事件，
    // 不再用时间窗口去吞——否则用户在桌面上紧接着按的第二次 Home 会被一起吞掉。
    private var pausedAt = 0L
    private var pauseConsumed = false
    // 从后台被 HOME 拉起时，onNewIntent 早于窗口获得焦点，先记账，
    // 等 onResume 再派发，保证搜索框弹出的同时键盘能拉起来
    private var pendingHomeVisible: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        // 壁纸由 App 自己绘制（静态预模糊），系统壁纸只作为读取失败时的兜底
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        controller = LauncherController(applicationContext)
        val wallpaperPermission =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_IMAGES
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
        if (checkSelfPermission(wallpaperPermission) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(wallpaperPermission), REQ_WALLPAPER)
        }
        setContent {
            LauncherTheme {
                // 壁纸偏暗用白字、偏亮用黑字；设置/搜索/文件夹弹层自带深色底，不跟随
                CompositionLocalProvider(
                    LocalWallpaperPalette provides wallpaperPalette(controller.wallpaperIsDark),
                ) {
                    LauncherRoot(controller)
                }
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_WALLPAPER) controller.refreshWallpaper(force = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            val now = android.os.SystemClock.elapsedRealtime()
            // 真实按键：onPause 刚发生且这次 pause 还没被消费。
            // 同一轮追加的重复 intent 没有新的 onPause，会被判为 false，
            // 只做无害归位，不会再切换界面（也就不会把刚弹出的搜索关掉）。
            val freshPause = !pauseConsumed && now - pausedAt < 500L
            pauseConsumed = true
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                controller.requestHome(visible = freshPause)
            } else {
                // 从后台回来：onNewIntent 早于 onStart/onResume，窗口还没有焦点，
                // 此时弹搜索键盘拉不起来；先记下，等 onResume 再派发
                if (pendingHomeVisible == null) pendingHomeVisible = freshPause
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val visible = pendingHomeVisible ?: return
        pendingHomeVisible = null
        controller.requestHome(visible)
    }

    override fun onPause() {
        pausedAt = android.os.SystemClock.elapsedRealtime()
        // 每次真正离开前台都重新武装一次，供下一次 HOME 按键识别
        pauseConsumed = false
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        controller.startAppWatcher()
        controller.widgetHost.startListening()
        controller.refreshUsageAccess()
        controller.ensureAppsLoaded()
        // 壁纸换了会在 onStart 时自动重新预模糊
        controller.refreshWallpaper()
    }

    override fun onStop() {
        // 真正离开启动器（打开应用、锁屏等）时丢弃搜索状态
        controller.requestSearchDismiss()
        controller.widgetHost.stopListening()
        controller.stopAppWatcher()
        super.onStop()
    }

    override fun onDestroy() {
        controller.dispose()
        super.onDestroy()
    }
}

/**
 * 只有两屏：0 = -1 屏仪表盘，1 = 主屏。
 * 主屏默认空白，从抽屉长按应用拖入后才会出现图标。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LauncherRoot(controller: LauncherController) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var openFolderId by remember { mutableStateOf<String?>(null) }
    // 搜索状态不跨进程/页面保存，离开启动器时也会被主动清掉
    var showSearch by remember { mutableStateOf(false) }
    var searchFocusTick by remember { mutableIntStateOf(0) }
    // 搜索打开时只淡出主屏内容，壁纸本身保持清晰；虚化只发生在搜索玻璃板内部
    val searchFade by animateFloatAsState(
        targetValue = if (showSearch) 1f else 0f,
        animationSpec = tween(220),
        label = "searchFade",
    )

    val drawerDrag = remember { DrawerDragState() }
    val pagerState = rememberPagerState(initialPage = 1) { 2 }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val density = LocalDensity.current

    // 抽屉手势判定沿用 Android 原生抽屉（DrawerLayout / ViewDragHelper）的数值：
    // 速度阈值 = 系统最小 fling 速度（约 50dp/s，轻快一拨就能翻）
    // 位置阈值 = 锚点距离过半
    // 归位动画 = ViewDragHelper 的 quintic ease-out，250ms（系统 MAX_SETTLE_DURATION 上限 600ms）
    val minFlingVelocityPx = remember {
        ViewConfiguration.get(context).scaledMinimumFlingVelocity.toFloat()
    }
    val drawerMotion = remember { DrawerMotionState(scope) }
    // 主页面左滑露出的右侧边栏（位于主页面下层，宽度比例按示例图）
    val sidePanelMotion = remember { SidePanelMotionState(scope) }
    // 抽屉只在被拉起/展开期间参与组合，收起后卸载，避免启动时一次性组合整页应用
    var drawerComposed by remember { mutableStateOf(false) }
    // 展开稳定后在空闲时把三个分类页全部预组合，横滑过程中不再中途组合整页
    var drawerPrewarmPages by remember { mutableStateOf(false) }
    val isDrawerOpen = drawerMotion.isOpen

    fun drawerProgress(): Float = drawerMotion.progress()

    // 只随「是否露出」翻转：BackHandler 的 enabled 不会跟着拖动逐帧重组
    val sidePanelVisible by remember {
        derivedStateOf { sidePanelMotion.progress > 0.01f }
    }
    // 抽屉刚要升起就停止接主屏手势；用 derivedStateOf 避免拖动时逐帧重组
    val drawerCovering by remember { derivedStateOf { drawerProgress() >= 0.01f } }
    // 主屏下滑展开通知栏：只在主页面、无抽屉/搜索/侧边栏覆盖时生效
    val mainGesturesEnabled = pagerState.currentPage == 1 &&
        !drawerCovering &&
        !showSearch &&
        !sidePanelVisible
    // 下滑判定距离，和系统下拉通知栏的起手尺度接近
    val pullDownThresholdPx = remember(density) { with(density) { 64.dp.toPx() } }

    fun closeDrawer() {
        drawerMotion.animateTo(drawerMotion.heightPx)
    }

    fun closeSidePanel() {
        sidePanelMotion.animateTo(0f)
    }

    fun openSearch() {
        closeDrawer()
        sidePanelMotion.snapTo(0f)
        showSearch = true
        searchFocusTick++
    }

    // 主屏下滑：展开系统通知栏。无障碍服务未开启时引导用户去开
    fun openNotificationShade() {
        if (LauncherAccessibilityService.expandNotifications()) return
        if (LauncherAccessibilityService.isEnabled(context)) {
            Toast.makeText(context, "无障碍服务正在连接，请稍后重试", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "请先开启 PhoneLauncher 的无障碍服务", Toast.LENGTH_SHORT).show()
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    // 启动器失去前台：只丢弃搜索，不改当前页面。
    // 放在主页键处理之前，保证「回到桌面」时先落地丢弃，再按 HOME 重新弹出搜索
    LaunchedEffect(controller.dismissSearch) {
        if (controller.dismissSearch > 0) showSearch = false
    }

    // 主页键：真实按键逐层收起弹层，停在主屏后再按一次打开搜索；
    // 从其他应用回到桌面只回主屏，不弹搜索。
    // 只有 HOME intent 会触发这里——返回键 / 最近任务回桌面不会弹搜索
    LaunchedEffect(controller.homeEvent) {
        if (controller.homeEvent == 0) return@LaunchedEffect
        if (!controller.homeEventVisible) {
            // 从别的应用回到桌面，或同一轮按键追加的重复 intent：
            // 只回主屏并收起弹层，不弹搜索；也不强制关搜索，
            // 否则重复 intent 会把刚按 Home 弹出的搜索立刻关掉
            showSettings = false
            openFolderId = null
            closeDrawer()
            sidePanelMotion.snapTo(0f)
            if (pagerState.currentPage != 1) pagerState.scrollToPage(1)
            return@LaunchedEffect
        }
        when {
            openFolderId != null -> openFolderId = null
            isDrawerOpen -> closeDrawer()
            sidePanelVisible -> closeSidePanel()
            showSettings -> showSettings = false
            showSearch -> showSearch = false
            pagerState.currentPage != 1 -> pagerState.animateScrollToPage(1)
            else -> openSearch()
        }
    }

    // 切到 -1 屏、拉抽屉时侧边栏立即收起
    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage != 1) sidePanelMotion.snapTo(0f)
    }

    AutoSyncEffect(controller)
    // 天气属于 -1 屏，但刷新放在根层，翻页时光看不影响定时更新
    LaunchedEffect(Unit) {
        while (true) {
            controller.refreshWeather()
            delay(20 * 60 * 1000L)
        }
    }

    LaunchedEffect(Unit) {
        pagerState.scrollToPage(1)
        // 首次启动静默绑好 NextTodo 日程小组件；未授权时留给设置页手动添加
        controller.ensureAgendaWidget()
    }
    // 抽屉一开始被拖动就挂载，收起完成后卸载
    LaunchedEffect(drawerMotion) {
        snapshotFlow { drawerMotion.offsetPx }.collect { offset ->
            val height = drawerMotion.heightPx
            if (height <= 1f) return@collect
            if (offset < height - 0.5f) {
                if (!drawerComposed) drawerComposed = true
            } else if (!drawerMotion.isAnimating) {
                if (drawerComposed) drawerComposed = false
            }
        }
    }
    // 打开抽屉不再重扫应用列表：包变化由 AppRepository 的监听触发，启动时已完整加载。
    // 之前每次打开都刷新（应用枚举 + 30 天使用统计）会让展开后的第一次左右滑明显掉帧。
    LaunchedEffect(isDrawerOpen) {
        drawerDrag.end()
        // 展开落定（currentValue 更新）时立刻预热剩余分类页，此时用户还没开始横滑
        drawerPrewarmPages = isDrawerOpen
        if (isDrawerOpen) sidePanelMotion.snapTo(0f)
    }

    if (showSettings) {
        SettingsScreen(controller = controller, onBack = { showSettings = false })
        return
    }

    fun finishDrawerDrag() {
        val app = drawerDrag.app ?: return
        // 没有移动 => 长按直接添加；有移动 => 放到松手位置（被占用则落到第一个空位）
        val target = if (drawerDrag.moved) drawerDrag.targetSlot else -1
        when (controller.addAppToDesktop(app, target)) {
            AddToDesktopResult.Success -> {
                closeDrawer()
            }
            AddToDesktopResult.AlreadyOnDesktop -> {
                drawerDrag.end()
                Toast.makeText(context, "${app.label} 已在桌面", Toast.LENGTH_SHORT).show()
            }
            AddToDesktopResult.Full -> {
                drawerDrag.end()
                Toast.makeText(context, "桌面已满", Toast.LENGTH_SHORT).show()
            }
        }
    }

    BackHandler(enabled = pagerState.currentPage != 1) {
        scope.launch { pagerState.animateScrollToPage(1) }
    }
    // 抽屉展开时返回键优先收起抽屉
    BackHandler(enabled = isDrawerOpen) { closeDrawer() }
    // 侧边栏露出时返回键先收侧边栏
    BackHandler(enabled = sidePanelVisible) { closeSidePanel() }

    // 壁纸模糊进度：主屏 0、-1 屏 1、抽屉展开时 1（拖应用回桌面时不模糊）
    fun backdropProgress(): Float {
        val page = pagerState.currentPage + pagerState.currentPageOffsetFraction
        val dash = (1f - page).coerceIn(0f, 1f)
        val eased = dash * dash * (3f - 2f * dash)
        val drawer = if (drawerDrag.app != null) 0f else drawerProgress()
        return maxOf(eased, drawer)
    }

    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        // 侧边栏宽度严格按示例图比例：103 / 464 ≈ 0.222
        val sidePanelWidthPx = constraints.maxWidth * SIDE_PANEL_WIDTH_RATIO
        // 壁纸和主页面内容是同一层，左滑时一起左移，右缘让出侧边栏
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = -sidePanelMotion.progress * sidePanelWidthPx
                }
        ) {
            // 静态壁纸：原图 + 两级预模糊，按进度只做透明度混合，不再每帧跑系统模糊
            WallpaperBackdrop(controller.wallpaperLayers) { backdropProgress() }
        }
        val headerPx = with(density) { HeaderHeight.roundToPx() }
        val statusTopPx = WindowInsets.statusBars.getTop(density)
        val navBottomPx = WindowInsets.navigationBars.getBottom(density)
        val contentH = (constraints.maxHeight - statusTopPx - navBottomPx)
            .coerceAtLeast(DesktopGrid.ROWS)
        val cellW = constraints.maxWidth / DesktopGrid.COLS
        val cellH = ((contentH - headerPx).coerceAtLeast(DesktopGrid.ROWS)) /
            DesktopGrid.ROWS
        LaunchedEffect(sidePanelWidthPx) {
            sidePanelMotion.updateWidth(sidePanelWidthPx)
        }

        // 抽屉尺寸直接用布局尺寸算，不必等抽屉自身完成测量
        LaunchedEffect(constraints.maxHeight, statusTopPx) {
            val h = (constraints.maxHeight - statusTopPx).toFloat()
            if (h > 1f) drawerMotion.updateHeight(h)
        }

        // 侧边栏手势挂在外层：完全展开后页面区上面还有透明点击层，
        // 滑动必须先在这里被接住，否则收不回去
        Box(
            Modifier
                .fillMaxSize()
                .sidePanelDragGesture(
                    state = sidePanelMotion,
                    // 只在主屏、无搜索/抽屉时接横向手势；-1 屏留给 pager
                    enabled = pagerState.currentPage == 1 &&
                        drawerMotion.heightPx > 1f &&
                        !showSearch &&
                        !isDrawerOpen,
                    flingVelocityPx = minFlingVelocityPx,
                )
        ) {
        // 整个页面区域都能上滑拉起抽屉；上滑位移大于横滑位移才算抽屉，其余交给 pager。
        // 抽屉升起时主屏内容按比例淡出，玻璃板只透出模糊壁纸；
        // 从抽屉里拖应用回桌面时恢复显示，方便看清落点
        Box(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .drawerDragGesture(
                    state = drawerMotion,
                    // 上滑拉抽屉只在主界面可用；-1 屏屏蔽
                    enabled = drawerMotion.heightPx > 1f && pagerState.currentPage != 0,
                    flingVelocityPx = minFlingVelocityPx,
                )
                .graphicsLayer {
                    // 搜索打开时主屏内容淡出，玻璃后面只留清晰壁纸
                    alpha = if (drawerDrag.app != null) {
                        1f
                    } else {
                        (1f - drawerProgress()) * (1f - searchFade)
                    }
                }
        ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
        ) { page ->
            if (page == 0) {
                DashboardPage(controller = controller)
            } else {
                // 主屏元素不做位移动画：反向抵消 pager 的平移，只保留渐隐。
                // 稳定停在 -1 屏时整层不再组合 —— 否则透明层仍会盖在上面吃掉点击。
                val homeVisible = pagerState.currentPage != 0 || pagerState.isScrollInProgress
                if (homeVisible) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            // 主屏下滑展开通知栏
                            .pullDownNotificationGesture(
                                enabled = mainGesturesEnabled,
                                thresholdPx = pullDownThresholdPx,
                                onTrigger = { openNotificationShade() },
                            )
                            .graphicsLayer {
                                val page = pagerState.currentPage +
                                    pagerState.currentPageOffsetFraction
                                val away = (1f - page).coerceIn(0f, 1f)
                                // 左滑露出右侧边栏时，主页面跟着手指整体左移
                                translationX = -away * size.width -
                                    sidePanelMotion.progress * sidePanelWidthPx
                                alpha = 1f - away
                            }
                    ) {
                        DesktopPage(
                            controller = controller,
                            cellW = cellW,
                            cellH = cellH,
                            topInsetPx = headerPx,
                            onOpenFolder = { openFolderId = it },
                        )
                    }
                }
            }
        }
        }

        // 右侧边栏盖在壁纸上、主页面内容层之上：颜色取自壁纸整体平均色
        val panelColor = remember(controller.wallpaperLayers?.averageColor) {
            sidePanelColor(controller.wallpaperLayers?.averageColor ?: Color(0xFF384F5B))
        }
        SidePanelReveal(
            state = sidePanelMotion,
            panelWidthPx = sidePanelWidthPx,
            color = panelColor,
            controller = controller,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
        // 完全展开后点主页面区域收起
        SidePanelScrim(state = sidePanelMotion, onClose = { closeSidePanel() })
        }

        if (drawerComposed) {
        val drawerAlpha by animateFloatAsState(
            targetValue = if (drawerDrag.app != null) 0f else 1f,
            animationSpec = tween(140),
            label = "drawerAlpha",
        )
        Box(
            Modifier
                .fillMaxSize()
                // 顶部让出状态栏，底部一直铺到屏幕最下沿（包括导航栏区域）
                .statusBarsPadding()
                .offset {
                    IntOffset(0, drawerMotion.offsetPx.roundToInt())
                }
                .graphicsLayer { alpha = drawerAlpha * (1f - searchFade) }
        ) {
            // Nova 式：抽屉内任意处下滑都能跟手关闭；下滑多于横滑才关，否则交给分类 pager
            val drawerDragModifier = Modifier.drawerDragGesture(
                state = drawerMotion,
                enabled = drawerMotion.heightPx > 1f,
                flingVelocityPx = minFlingVelocityPx,
            )
            AppDrawer(
                controller = controller,
                dragState = drawerDrag,
                cellW = cellW,
                cellH = cellH,
                onClose = { closeDrawer() },
                onDragStarted = { scope.launch { pagerState.scrollToPage(1) } },
                onDrop = { finishDrawerDrag() },
                onOpenSettings = {
                    closeDrawer()
                    showSettings = true
                },
                dragModifier = drawerDragModifier,
                prewarmAllPages = drawerPrewarmPages,
            )
        }
        }

        val folder = openFolderId?.let { controller.findFolder(it) }
        if (folder != null) {
            FolderDialog(
                controller = controller,
                folder = folder,
                onDismiss = { openFolderId = null },
            )
        }

        if (drawerDrag.app != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                DrawerDragOverlay(
                    controller = controller,
                    dragState = drawerDrag,
                    cellW = cellW,
                    cellH = cellH,
                )
            }
        }

        // 搜索页最后组合，保证盖在抽屉、文件夹和拖拽浮层之上。
        // 弹出：从上方落下 + 淡入；收起：反向滑出，和主内容淡出同步
        AnimatedVisibility(
            visible = showSearch,
            enter = fadeIn(tween(160)) + slideInVertically(
                animationSpec = tween(280, easing = FastOutSlowInEasing),
                initialOffsetY = { -it / 3 },
            ),
            exit = fadeOut(tween(140)) + slideOutVertically(
                animationSpec = tween(200, easing = FastOutSlowInEasing),
                targetOffsetY = { -it / 3 },
            ),
        ) {
            AppSearchOverlay(
                controller = controller,
                focusTick = searchFocusTick,
                onClose = { showSearch = false },
                onOpenDrawer = {
                    showSearch = false
                    scope.launch {
                        pagerState.scrollToPage(1)
                        drawerMotion.animateTo(0f)
                    }
                },
            )
        }
        }
    }
}

/** 抽屉拖拽浮层：目标格高亮 + 跟手图标。 */
@Composable
private fun DrawerDragOverlay(
    controller: LauncherController,
    dragState: DrawerDragState,
    cellW: Int,
    cellH: Int,
) {
    val app = dragState.app ?: return
    val density = LocalDensity.current
    val palette = LocalWallpaperPalette.current
    val cellWdp = with(density) { cellW.toDp() }
    val cellHdp = with(density) { cellH.toDp() }
    val ghostW = 96.dp
    val ghostH = 104.dp
    val ghostHalfW = with(density) { ghostW.toPx() } / 2f
    val ghostHalfH = with(density) { ghostH.toPx() } / 2f

    Box(
        Modifier
            .offset {
                val slot = dragState.targetSlot
                if (slot < 0) IntOffset.Zero
                else IntOffset(
                    (slot % DesktopGrid.COLS) * cellW,
                    (slot / DesktopGrid.COLS) * cellH,
                )
            }
            .size(cellWdp, cellHdp)
            .graphicsLayer {
                alpha = if (dragState.targetSlot >= 0) 0.9f else 0f
            }
            .padding(6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0x1FFFFFFF))
    )

    Box(
        Modifier
            .offset {
                IntOffset(
                    (dragState.startX + dragState.offsetX - ghostHalfW).roundToInt(),
                    (dragState.startY + dragState.offsetY - ghostHalfH).roundToInt(),
                )
            }
            .size(ghostW, ghostH)
            .graphicsLayer {
                scaleX = 1.05f
                scaleY = 1.05f
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AppIconView(controller, app, 56.dp)
            Spacer(Modifier.height(6.dp))
            Text(
                app.label,
                color = palette.foreground,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = palette.labelStyle,
            )
        }
    }
}

/**
 * 静态壁纸背景：原图打底，两级预模糊按进度叠透明度。
 * 全部是位图绘制，没有每帧模糊；并且只画当下需要的 1~2 层，
 * 抽屉全开时只画一张重模糊图，避免无意义的全屏混合。
 */
@Composable
private fun WallpaperBackdrop(
    layers: LauncherController.WallpaperLayers?,
    progress: () -> Float,
) {
    if (layers == null) return
    Canvas(Modifier.fillMaxSize()) {
        val p = progress().coerceIn(0f, 1f)
        when {
            p <= 0f -> drawCover(layers.sharp, 1f)
            p >= 1f -> drawCover(layers.heavy, 1f)
            p < 0.5f -> {
                drawCover(layers.sharp, 1f)
                drawCover(layers.medium, p * 2f)
            }

            else -> {
                drawCover(layers.medium, 1f)
                drawCover(layers.heavy, p * 2f - 1f)
            }
        }
    }
}

/** 按 cover 方式铺满画布（等比放大、居中裁剪）。 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCover(
    image: androidx.compose.ui.graphics.ImageBitmap,
    alpha: Float,
) {
    val iw = image.width.toFloat()
    val ih = image.height.toFloat()
    if (iw <= 0f || ih <= 0f) return
    val scale = maxOf(size.width / iw, size.height / ih)
    val dw = (iw * scale).roundToInt()
    val dh = (ih * scale).roundToInt()
    drawImage(
        image = image,
        dstOffset = IntOffset((size.width.toInt() - dw) / 2, (size.height.toInt() - dh) / 2),
        dstSize = IntSize(dw, dh),
        alpha = alpha,
    )
}

/** 应用打开期间按设置间隔自动同步。 */
@Composable
private fun AutoSyncEffect(controller: LauncherController) {
    val enabled = controller.autoSyncEnabled
    val interval = controller.syncIntervalMinutes
    val configured = controller.webdav.isConfigured()

    LaunchedEffect(enabled, interval, configured) {
        if (!enabled || !configured) return@LaunchedEffect
        delay(3_000)
        controller.syncNow()
        while (true) {
            delay(interval.coerceAtLeast(1) * 60_000L)
            controller.syncNow()
        }
    }
}

/** -1 屏：天气卡 + 日程组件 + 快捷条 + 已绑定的系统小组件。 */
@Composable
fun DashboardPage(
    controller: LauncherController,
) {
    Box(
        Modifier
            .fillMaxSize()
            // 不铺底色：-1 屏直接透出窗口背后随滑动加深的模糊壁纸
            .padding(24.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            // 顶部天气卡：保持原来的小组件尺寸，留在右上角
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(150.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.weight(1f))
                DashboardWeatherCard(
                    weather = controller.weather,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
            Spacer(Modifier.height(16.dp))

            // 日程（NextTodo 4×2 系统小组件）：从天气卡下方一直铺到快捷条上方
            if (controller.agendaWidgetId > 0) {
                DashboardGlassPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(8.dp),
                ) {
                    DashboardWidget(
                        controller = controller,
                        appWidgetId = controller.agendaWidgetId,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.height(14.dp))
            } else {
                // 没绑日程组件时保持原来的留白，快捷条仍贴在底部
                Spacer(Modifier.weight(1f))
            }

            // 透明玻璃快捷条：支付宝乘车码 / 微信付款码 / 微信扫一扫 / 支付宝扫一扫
            DashboardQuickActions(
                controller = controller,
                modifier = Modifier.fillMaxWidth(),
            )

            if (controller.appWidgetId > 0) {
                Spacer(Modifier.height(14.dp))
                // -1 屏统一透明玻璃：几乎不染色，只留镶边与镜面高光
                DashboardGlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(8.dp),
                ) {
                    DashboardWidget(
                        controller = controller,
                        appWidgetId = controller.appWidgetId,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp),
                    )
                }
            }
        }
    }
}

/** 把已绑定的系统小组件渲染到 -1 屏底部。 */
@Composable
private fun DashboardWidget(
    controller: LauncherController,
    appWidgetId: Int,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val widthDp = maxWidth.value.toInt()
        val heightDp = maxHeight.value.toInt()
        key(appWidgetId) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val info = AppWidgetManager.getInstance(ctx).getAppWidgetInfo(appWidgetId)
                    val hostView = info?.let {
                        runCatching {
                            controller.widgetHost.createView(ctx, appWidgetId, it)
                        }.getOrNull()
                    }
                    hostView?.apply {
                        updateAppWidgetSize(null, widthDp, heightDp, widthDp, heightDp)
                    } ?: View(ctx)
                },
                update = { view ->
                    (view as? AppWidgetHostView)
                        ?.updateAppWidgetSize(null, widthDp, heightDp, widthDp, heightDp)
                },
            )
        }
    }
}

/**
 * 主界面下滑 → 展开系统通知栏。
 *
 * 只旁听、不消费事件：上滑拉抽屉、横滑翻页 / 侧边栏都保持原样；
 * 手指向下位移超过阈值、松手时触发。竖向位移明显大于横向才算下滑。
 *
 * [enabled] 必须在 composition 里算好：pointer 事件分发（Final pass）中
 * 不能同步读 Compose snapshot 状态，否则会和重组抢快照锁，主线程卡死。
 */
private fun Modifier.pullDownNotificationGesture(
    enabled: Boolean,
    thresholdPx: Float,
    onTrigger: () -> Unit,
): Modifier = pointerInput(enabled, thresholdPx) {
    if (!enabled) return@pointerInput
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
        val touchSlop = viewConfiguration.touchSlop
        var vertical = true
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Final)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            val dxTotal = change.position.x - down.position.x
            val dyTotal = change.position.y - down.position.y
            if (!change.pressed) {
                if (vertical && dyTotal >= thresholdPx) onTrigger()
                break
            }
            if (abs(dxTotal) > abs(dyTotal) + touchSlop) vertical = false
        }
    }
}
