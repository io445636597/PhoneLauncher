package com.he.launcher

import android.app.AppOpsManager
import android.app.WallpaperManager
import android.app.usage.UsageStatsManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.he.launcher.data.AppCatalog
import com.he.launcher.data.AppEntry
import com.he.launcher.data.AppRepository
import com.he.launcher.data.IconPackInfo
import com.he.launcher.data.DesktopGrid
import com.he.launcher.data.HomeItem
import com.he.launcher.data.LocalStore
import com.he.launcher.data.SyncEngine
import com.he.launcher.data.SyncOutcome
import com.he.launcher.data.WeatherRepository
import com.he.launcher.data.WeatherSnapshot
import com.he.launcher.data.WebDavConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

sealed interface SyncUiState {
    data object Idle : SyncUiState
    data object Syncing : SyncUiState
    data class Done(val success: Boolean, val message: String, val time: Long) : SyncUiState
}

enum class AddToDesktopResult { Success, AlreadyOnDesktop, Full }

/** 抽屉的三个分类。 */
data class DrawerGroups(
    val common: List<AppEntry> = emptyList(),
    val rare: List<AppEntry> = emptyList(),
    val system: List<AppEntry> = emptyList(),
)

/** 添加桌面小组件的三种结果。 */
sealed interface WidgetSetup {
    data object Unavailable : WidgetSetup
    data class Bound(val widgetId: Int) : WidgetSetup
    data class NeedsApproval(val intent: Intent, val widgetId: Int) : WidgetSetup
}

/** UI 与数据层的共享状态；Compose 直接观察其属性变化。 */
class LauncherController(context: Context) {

    val store = LocalStore(context)
    private val appContext = context.applicationContext

    /** -1 屏小组件宿主；hostId 持久化，应用重启后仍能接管已绑定的小组件。 */
    val widgetHost = AppWidgetHost(appContext, store.appWidgetHostId)
    var appWidgetId by mutableStateOf(store.appWidgetId)
        private set

    /** -1 屏快捷条上方的 NextTodo「日程」4×2 小组件。 */
    var agendaWidgetId by mutableStateOf(store.agendaWidgetId)
        private set

    private val engine = SyncEngine(store)
    private val appRepository = AppRepository(appContext)
    private val weatherRepository = WeatherRepository()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var appsJob: Job? = null
    private var iconPreloadJob: Job? = null
    private var weatherJob: Job? = null

    /** 首页顶部天气时钟的数据；先读缓存，再后台刷新。 */
    var weather by mutableStateOf(store.weather())
        private set

    init {
        appRepository.setIconPack(store.iconPack)

        // provider 被卸载/小组件被系统回收后清掉失效 ID（查询失败时不清，避免误删）
        if (appWidgetId > 0) {
            val info = runCatching {
                AppWidgetManager.getInstance(appContext).getAppWidgetInfo(appWidgetId)
            }
            if (info.isSuccess && info.getOrNull() == null) {
                runCatching { widgetHost.deleteAppWidgetId(appWidgetId) }
                appWidgetId = -1
                store.appWidgetId = -1
            }
        }
        if (agendaWidgetId > 0) {
            val info = runCatching {
                AppWidgetManager.getInstance(appContext).getAppWidgetInfo(agendaWidgetId)
            }
            if (info.isSuccess && info.getOrNull() == null) {
                runCatching { widgetHost.deleteAppWidgetId(agendaWidgetId) }
                agendaWidgetId = -1
                store.agendaWidgetId = -1
            }
        }
    }

    var webdav by mutableStateOf(store.webdav)
        private set
    var autoSyncEnabled by mutableStateOf(store.autoSyncEnabled)
        private set
    var syncIntervalMinutes by mutableStateOf(store.syncIntervalMinutes)
        private set
    var lastSyncAt by mutableStateOf(store.lastSyncAt)
        private set
    var syncState by mutableStateOf<SyncUiState>(SyncUiState.Idle)
        private set

    var apps by mutableStateOf<List<AppEntry>>(emptyList())
        private set
    var appsLoading by mutableStateOf(false)
        private set

    /** 抽屉三分类与图标包状态。 */
    var drawerGroups by mutableStateOf(DrawerGroups())
        private set

    var iconPackPackage by mutableStateOf(store.iconPack)
        private set
    var iconPacks by mutableStateOf<List<IconPackInfo>>(emptyList())
        private set
    var usageAccessGranted by mutableStateOf(hasUsageAccess())
        private set
    private var systemKeys: Set<String> = emptySet()

    /** 主屏：固定 20 个槽位，null 表示空位。 */
    var homePage by mutableStateOf(store.savedHomePage() ?: DesktopGrid.emptyPage())
        private set

    /** 主页键事件计数；[homeEventVisible] 表示按键时启动器是否已在前台。 */
    var homeEvent by mutableIntStateOf(0)
        private set
    var homeEventVisible by mutableStateOf(false)
        private set

    /** 启动器失去前台时要求丢弃搜索状态。 */
    var dismissSearch by mutableIntStateOf(0)
        private set

    fun requestHome(visible: Boolean) {
        homeEventVisible = visible
        homeEvent++
    }

    fun requestSearchDismiss() {
        dismissSearch++
    }

    // ---- 设置 / 同步 ----

    fun updateWebdav(config: WebDavConfig) {
        webdav = config
        store.webdav = config
    }

    fun setAutoSync(enabled: Boolean) {
        autoSyncEnabled = enabled
        store.autoSyncEnabled = enabled
        store.markDataChanged()
    }

    fun setIntervalMinutes(minutes: Int) {
        syncIntervalMinutes = minutes
        store.syncIntervalMinutes = minutes
        store.markDataChanged()
    }

    suspend fun testConnection(): Result<Unit> = engine.testConnection(webdav)

    suspend fun syncNow() {
        if (syncState == SyncUiState.Syncing) return
        syncState = SyncUiState.Syncing
        when (val outcome = engine.sync()) {
            is SyncOutcome.Success -> {
                syncState = SyncUiState.Done(true, outcome.message, System.currentTimeMillis())
                lastSyncAt = store.lastSyncAt
                if (outcome.downloaded) {
                    // 云端数据覆盖了本机，刷新界面状态
                    autoSyncEnabled = store.autoSyncEnabled
                    syncIntervalMinutes = store.syncIntervalMinutes
                    homePage = store.savedHomePage() ?: DesktopGrid.emptyPage()
                }
            }
            is SyncOutcome.Failure -> {
                syncState = SyncUiState.Done(false, outcome.message, System.currentTimeMillis())
            }
        }
    }

    // ---- 壁纸（静态预模糊）----

    /** 壁纸三档位图：原图 + 两级预模糊。滑动时只做透明度混合，不再每帧跑系统模糊。 */
    data class WallpaperLayers(
        val sharp: ImageBitmap,
        val medium: ImageBitmap,
        val heavy: ImageBitmap,
        /** 壁纸平均感知明度（0=纯黑，1=纯白），决定前景用白字还是黑字。 */
        val averageBrightness: Float,
        /** 壁纸整体平均色，右侧边栏按它取色。 */
        val averageColor: Color,
    )

    var wallpaperLayers by mutableStateOf<WallpaperLayers?>(null)
        private set

    /** 壁纸偏暗 → 白字；偏亮 → 黑字。 */
    var wallpaperIsDark by mutableStateOf(true)
        private set
    private var wallpaperId = -1
    private var wallpaperJob: Job? = null

    /** 读取当前系统壁纸并生成预模糊层；同一张壁纸只处理一次。 */
    fun refreshWallpaper(force: Boolean = false) {
        if (wallpaperJob?.isActive == true) return
        val wm = WallpaperManager.getInstance(appContext)
        val id = runCatching { wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM) }
            .getOrDefault(-1)
        if (!force && wallpaperLayers != null && id == wallpaperId) return
        wallpaperJob = scope.launch {
            val layers = withContext(Dispatchers.IO) {
                runCatching { buildWallpaperLayers(wm) }.getOrNull()
            }
            if (layers != null) {
                wallpaperLayers = layers
                wallpaperIsDark = layers.averageBrightness < 0.5f
                wallpaperId = id
            }
        }
    }

    private fun buildWallpaperLayers(wm: WallpaperManager): WallpaperLayers? {
        // Android 13+ 需要 READ_MEDIA_IMAGES；没有权限会抛 SecurityException
        val drawable = wm.getDrawable(WallpaperManager.FLAG_SYSTEM) ?: return null
        val sharp = drawable.toBitmap()
        val sw = (sharp.width / 3).coerceAtLeast(1)
        val sh = (sharp.height / 3).coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(sharp, sw, sh, true)
        val sample = sampleAverage(sharp)
        return WallpaperLayers(
            sharp = sharp.asImageBitmap(),
            medium = blurBitmap(small, 6).asImageBitmap(),
            heavy = blurBitmap(small, 20).asImageBitmap(),
            averageBrightness = sample.brightness,
            averageColor = sample.color,
        )
    }

    private data class WallpaperSample(val brightness: Float, val color: Color)

    /** 缩小到 16×16 后取平均，避免逐像素扫整张原图。 */
    private fun sampleAverage(src: Bitmap): WallpaperSample {
        val scaled = Bitmap.createScaledBitmap(src, 16, 16, true)
        val pixels = IntArray(16 * 16)
        scaled.getPixels(pixels, 0, 16, 0, 0, 16, 16)
        var sum = 0f
        var r = 0
        var g = 0
        var b = 0
        for (p in pixels) {
            val pr = android.graphics.Color.red(p)
            val pg = android.graphics.Color.green(p)
            val pb = android.graphics.Color.blue(p)
            sum += (0.299f * pr + 0.587f * pg + 0.114f * pb) / 255f
            r += pr
            g += pg
            b += pb
        }
        val n = pixels.size
        return WallpaperSample(
            brightness = sum / n,
            color = Color(
                red = r / (n * 255f),
                green = g / (n * 255f),
                blue = b / (n * 255f),
            ),
        )
    }

    /** 三次可分离盒式模糊近似高斯；只在小图上跑一次。 */
    private fun blurBitmap(src: Bitmap, radius: Int): Bitmap {
        val w = src.width
        val h = src.height
        val a = IntArray(w * h)
        val b = IntArray(w * h)
        src.getPixels(a, 0, w, 0, 0, w, h)
        repeat(3) {
            boxBlurHorizontal(a, b, w, h, radius)
            boxBlurVertical(b, a, w, h, radius)
        }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = r * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            var sr = 0
            var sg = 0
            var sb = 0
            for (i in -r..r) {
                val px = src[row + i.coerceIn(0, w - 1)]
                sr += (px shr 16) and 0xFF
                sg += (px shr 8) and 0xFF
                sb += px and 0xFF
            }
            for (x in 0 until w) {
                dst[row + x] = (0xFF shl 24) or
                    ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val add = src[row + (x + r + 1).coerceAtMost(w - 1)]
                val sub = src[row + (x - r).coerceAtLeast(0)]
                sr += ((add shr 16) and 0xFF) - ((sub shr 16) and 0xFF)
                sg += ((add shr 8) and 0xFF) - ((sub shr 8) and 0xFF)
                sb += (add and 0xFF) - (sub and 0xFF)
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = r * 2 + 1
        for (x in 0 until w) {
            var sr = 0
            var sg = 0
            var sb = 0
            for (i in -r..r) {
                val px = src[i.coerceIn(0, h - 1) * w + x]
                sr += (px shr 16) and 0xFF
                sg += (px shr 8) and 0xFF
                sb += px and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = (0xFF shl 24) or
                    ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val add = src[(y + r + 1).coerceAtMost(h - 1) * w + x]
                val sub = src[(y - r).coerceAtLeast(0) * w + x]
                sr += ((add shr 16) and 0xFF) - ((sub shr 16) and 0xFF)
                sg += ((add shr 8) and 0xFF) - ((sub shr 8) and 0xFF)
                sb += (add and 0xFF) - (sub and 0xFF)
            }
        }
    }

    // ---- 应用列表 ----

    /** 重新读取已安装应用；读取在 IO 线程，完成后整体替换列表。 */
    fun refreshApps() {
        // 已有加载在进行时直接复用，避免打开抽屉打断预加载、从头再来
        if (appsJob?.isActive == true) return
        appsLoading = true
        appsJob = scope.launch {
            try {
                val catalog = appRepository.loadApps()
                if (catalog.entries != apps) {
                    apps = catalog.entries
                    pruneHomePage(catalog.entries)
                }
                systemKeys = catalog.systemKeys
                val groups = buildGroups(catalog.entries, catalog.systemKeys)
                if (groups != drawerGroups) drawerGroups = groups
                preloadIcons(catalog.entries)
            } finally {
                appsLoading = false
            }
        }
    }

    fun ensureAppsLoaded() {
        if (apps.isEmpty() && !appsLoading) refreshApps()
    }

    /** 后台解码全部图标，滑到任何分类页都已命中缓存。 */
    private fun preloadIcons(entries: List<AppEntry>) {
        if (entries.isEmpty()) return
        if (iconPreloadJob?.isActive == true) return
        iconPreloadJob = scope.launch(Dispatchers.IO) {
            appRepository.preloadIcons(entries)
        }
    }

    fun cachedIcon(entry: AppEntry): ImageBitmap? = appRepository.cachedIcon(entry)

    suspend fun loadIcon(entry: AppEntry): ImageBitmap? = appRepository.loadIcon(entry)

    fun launchApp(entry: AppEntry): Boolean {
        val launched = appRepository.launch(entry).isSuccess
        if (launched) {
            store.recordLaunch(entry.key)
            // 刚启动的应用下次打开抽屉时应进入「常用」
            refreshDrawerGroups()
        }
        return launched
    }

    /** -1 屏快捷条：直达微信/支付宝的具体功能页，失败时给出可读提示。 */
    fun performQuickAction(action: QuickAction) {
        when (val outcome = QuickActions.launch(appContext, action)) {
            QuickActionOutcome.Opened -> Unit
            is QuickActionOutcome.OpenedAppOnly ->
                Toast.makeText(appContext, outcome.hint, Toast.LENGTH_LONG).show()
            is QuickActionOutcome.AppMissing ->
                Toast.makeText(appContext, "未安装${outcome.appName}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 主界面左滑：直接点开 NextTodo 的「快速添加」快捷方式。
     *
     * 桌面快捷方式本质是一条 VIEW Intent，目标是 QuickAddActivity；
     * 入口失效时退回普通启动入口。
     */
    fun openNextTodoQuickAdd() {
        val quickAdd = Intent(Intent.ACTION_VIEW)
            .setComponent(ComponentName(NEXT_TODO_PACKAGE, "$NEXT_TODO_PACKAGE.QuickAddActivity"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { appContext.startActivity(quickAdd) }.isSuccess) return
        val launch = runCatching {
            appContext.packageManager.getLaunchIntentForPackage(NEXT_TODO_PACKAGE)
        }.getOrNull() ?: return
        runCatching { appContext.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** 主界面双击：记账鸭「去记账」快捷方式。 */
    fun openDuckQuickBill() {
        launchShortcut(DUCK_PACKAGE, "shortcuts_bill") {
            Intent(Intent.ACTION_VIEW)
                .setComponent(
                    ComponentName(
                        DUCK_PACKAGE,
                        "$DUCK_PACKAGE.feature.bill.edit.BillEditActivity2",
                    )
                )
                .putExtra("shortcuts", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** 主界面下滑：阅读R「最后阅读」快捷方式。 */
    fun openLegadoLastRead() {
        launchShortcut(LEGADO_PACKAGE, "lastRead") {
            Intent(Intent.ACTION_VIEW)
                .setComponent(
                    ComponentName(
                        LEGADO_PACKAGE,
                        "io.legado.app.ui.book.read.ReadBookActivity",
                    )
                )
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** 侧边栏快捷方式：直接启动已安装应用的桌面入口。 */
    fun openApp(packageName: String) {
        val launch = runCatching {
            appContext.packageManager.getLaunchIntentForPackage(packageName)
        }.getOrNull() ?: return
        runCatching {
            appContext.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /**
     * 侧边栏「淘宝万能组件」：复刻淘宝万能小组件（我的驿站）的点击事件。
     *
     * 小组件点击会用 ACTION_VIEW 打开淘宝内置的菜鸟驿站 H5；目标 TMSActivity
     * 不导出，所以这里只把 URL 交给淘宝包，由它自己路由进容器页，
     * 失败则退回只打开淘宝。
     */
    fun openTaobaoStation() {
        val url = "https://pages-fast.m.taobao.com/wow/z/uniapp/1100731/" +
            "last-mile-fe/m-end-pickup-platform/home" +
            "?x-ssr=true&source=WIDGET&forceThemis=true&skeleton=true&scene=7" +
            "&forbidRefineType=homepage&surge_ssr=true&afcflow=unkown&isNeedHome=0&_afc_link=1"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .setPackage(TAOBAO_PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { appContext.startActivity(intent) }.isSuccess) return
        openApp(TAOBAO_PACKAGE)
    }

    /**
     * 优先用 LauncherApps.startShortcut 真正「点击」目标 App 的快捷方式
     * （能进非导出页面、带全快捷方式 extras）；失败时退回显式 Intent。
     */
    private fun launchShortcut(
        packageName: String,
        shortcutId: String,
        fallback: () -> Intent,
    ) {
        val started = runCatching {
            val launcherApps = appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE)
                as LauncherApps
            val query = LauncherApps.ShortcutQuery().apply {
                setPackage(packageName)
                setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                )
            }
            val shortcut = launcherApps
                .getShortcuts(query, Process.myUserHandle())
                ?.firstOrNull { it.id == shortcutId }
                ?: return@runCatching false
            launcherApps.startShortcut(
                packageName,
                shortcut.id,
                null,
                null,
                Process.myUserHandle(),
            )
            true
        }.getOrDefault(false)
        if (!started) {
            runCatching { appContext.startActivity(fallback()) }
        }
    }

    /** 打开系统「应用信息」页面。 */
    fun openAppInfo(entry: AppEntry) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${entry.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }
    }

    // ---- 抽屉分类 / 图标包 ----

    fun refreshDrawerGroups() {
        val currentApps = apps
        if (currentApps.isEmpty()) return
        val keys = systemKeys
        scope.launch {
            val groups = buildGroups(currentApps, keys)
            if (groups != drawerGroups) drawerGroups = groups
        }
    }

    private suspend fun buildGroups(apps: List<AppEntry>, system: Set<String>): DrawerGroups {
        val homeKeys = homeAppKeys()
        val selfCounts = store.launchCounts()
        val useUsage = usageAccessGranted
        return withContext(Dispatchers.IO) {
            // 使用记录恢复：按 30 天使用时长参与「常用」排序
            val usageScores = if (useUsage) queryUsedScores() else emptyMap()
            val commonCandidates = ArrayList<Pair<AppEntry, Long>>()
            for (app in apps) {
                if (app.key in system) continue
                val usage = usageScores[app.packageName] ?: 0L
                val self = (selfCounts[app.key] ?: 0L) * SELF_LAUNCH_SCORE
                if (app.key in homeKeys || usage > 0L || self > 0L) {
                    val score = if (app.key in homeKeys) Long.MAX_VALUE else usage + self
                    commonCandidates += app to score
                }
            }
            // 抽屉已禁用滚动，常用最多保留一屏放得下的数量
            val commonKeys = if (commonCandidates.size <= MAX_COMMON_APPS) {
                commonCandidates.mapTo(HashSet()) { it.first.key }
            } else {
                commonCandidates.sortedByDescending { it.second }
                    .take(MAX_COMMON_APPS)
                    .mapTo(HashSet()) { it.first.key }
            }
            val common = apps.filter { it.key in commonKeys }
            val rare = apps.filter { it.key !in system && it.key !in commonKeys }
            val systemApps = apps.filter { it.key in system }
            DrawerGroups(common, rare, systemApps)
        }
    }

    private fun homeAppKeys(): Set<String> {
        val keys = HashSet<String>()
        homePage.forEach { item ->
            when (item) {
                null -> Unit
                is HomeItem.Shortcut -> keys += item.app.key
                is HomeItem.Folder -> item.children.forEach { keys += it.key }
            }
        }
        return keys
    }

    /** 最近 30 天各应用的前台使用时长（需要「使用情况访问」权限）。 */
    private fun queryUsedScores(): Map<String, Long> {
        val usm = appContext.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        val end = System.currentTimeMillis()
        val start = end - 30L * 24 * 60 * 60 * 1000
        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)
        }.getOrDefault(emptyList())
        val scores = HashMap<String, Long>()
        for (stat in stats) {
            val used = stat.totalTimeInForeground > 0L || stat.lastTimeUsed > 0L
            if (!used) continue
            scores.merge(stat.packageName, stat.totalTimeInForeground.coerceAtLeast(1L), Long::plus)
        }
        return scores
    }

    fun hasUsageAccess(): Boolean {
        val appOps = appContext.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                appContext.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                appContext.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun refreshUsageAccess() {
        val granted = hasUsageAccess()
        if (granted == usageAccessGranted) return
        usageAccessGranted = granted
        if (granted) refreshDrawerGroups()
    }

    fun openUsageAccessSettings() {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }
    }

    fun refreshIconPacks() {
        iconPacks = runCatching { appRepository.installedIconPacks() }
            .getOrDefault(emptyList())
    }

    fun setIconPack(pkg: String?) {
        val normalized = pkg?.takeIf { it.isNotBlank() }
        iconPackPackage = normalized
        store.iconPack = normalized
        iconPreloadJob?.cancel()
        appRepository.setIconPack(normalized)
        preloadIcons(apps)
    }

    // ---- 天气 ----

    /** 刷新首页天气；已有请求在跑时直接忽略，避免重复打接口。 */
    fun refreshWeather() {
        if (weatherJob?.isActive == true) return
        weatherJob = scope.launch {
            val fresh = runCatching { weatherRepository.fetch() }.getOrNull()
            if (fresh != null) {
                weather = fresh
                store.saveWeather(fresh)
            }
        }
    }

    // ---- 桌面小组件 ----

    /** 网易云音乐 4×2 播放器 provider。 */
    private fun neteaseWidgetProvider(): AppWidgetProviderInfo? {
        val providers = runCatching {
            AppWidgetManager.getInstance(appContext)
                .getInstalledProvidersForPackage(NETEASE_PACKAGE, Process.myUserHandle())
        }.getOrDefault(emptyList())
        return providers.firstOrNull { it.provider.className.endsWith("PlayerWidgetFourTwo") }
            ?: providers.firstOrNull { it.provider.className.contains("42") }
            ?: providers.firstOrNull { it.minWidth >= it.minHeight }
    }

    fun prepareNeteaseWidget(): WidgetSetup =
        prepareWidget(neteaseWidgetProvider(), ::confirmWidget)

    /** NextTodo「日程」4×2 小组件 provider。 */
    private fun nextTodoWidgetProvider(): AppWidgetProviderInfo? {
        val providers = runCatching {
            AppWidgetManager.getInstance(appContext)
                .getInstalledProvidersForPackage(NEXT_TODO_PACKAGE, Process.myUserHandle())
        }.getOrDefault(emptyList())
        return providers.firstOrNull { it.provider.className.endsWith("AgendaWidgetReceiver") }
            ?: providers.firstOrNull { it.provider.className.contains("Agenda") }
    }

    fun prepareAgendaWidget(): WidgetSetup =
        prepareWidget(nextTodoWidgetProvider(), ::confirmAgendaWidget)

    /**
     * 启动时静默绑定日程小组件。启动器已获得小组件授权时一步完成；
     * 系统要求弹授权页时不打扰用户，留到设置里手动添加。
     */
    fun ensureAgendaWidget() {
        if (agendaWidgetId > 0 || store.agendaWidgetDismissed) return
        when (val setup = prepareAgendaWidget()) {
            is WidgetSetup.Bound -> Unit
            is WidgetSetup.NeedsApproval -> cancelWidgetSetup(setup.widgetId)
            WidgetSetup.Unavailable -> Unit
        }
    }

    /**
     * 申请新的小组件 ID 并尝试绑定。
     * 系统要求用户授权时返回 NeedsApproval，由调用方拉起授权页。
     */
    private fun prepareWidget(
        provider: AppWidgetProviderInfo?,
        confirm: (Int) -> Unit,
    ): WidgetSetup {
        if (provider == null) return WidgetSetup.Unavailable
        val id = widgetHost.allocateAppWidgetId()
        val manager = AppWidgetManager.getInstance(appContext)
        val allowed = runCatching {
            manager.bindAppWidgetIdIfAllowed(id, provider.provider)
        }.getOrDefault(false)
        return if (allowed) {
            confirm(id)
            WidgetSetup.Bound(id)
        } else {
            WidgetSetup.NeedsApproval(
                Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider.provider)
                },
                id,
            )
        }
    }

    fun confirmWidget(id: Int) {
        if (id <= 0) return
        appWidgetId = id
        store.appWidgetId = id
    }

    fun cancelWidgetSetup(id: Int) {
        if (id <= 0) return
        runCatching { widgetHost.deleteAppWidgetId(id) }
    }

    fun removeWidget() {
        val id = appWidgetId
        if (id > 0) runCatching { widgetHost.deleteAppWidgetId(id) }
        appWidgetId = -1
        store.appWidgetId = -1
    }

    fun confirmAgendaWidget(id: Int) {
        if (id <= 0) return
        agendaWidgetId = id
        store.agendaWidgetId = id
        store.agendaWidgetDismissed = false
    }

    fun removeAgendaWidget() {
        val id = agendaWidgetId
        if (id > 0) runCatching { widgetHost.deleteAppWidgetId(id) }
        agendaWidgetId = -1
        store.agendaWidgetId = -1
        store.agendaWidgetDismissed = true
    }

    // ---- 主屏布局 ----

    private fun commitPage(page: List<HomeItem?>) {
        homePage = page
        store.saveHomePage(page)
        store.markDataChanged()
    }

    /** 应用被卸载/改名后清理主屏。 */
    private fun pruneHomePage(apps: List<AppEntry>) {
        if (homePage.all { it == null }) return
        val byKey = apps.associateBy { it.key }
        var changed = false
        val pruned = homePage.map { item ->
            when (item) {
                null -> null
                is HomeItem.Shortcut -> {
                    val fresh = byKey[item.app.key]
                    when {
                        fresh == null -> {
                            changed = true
                            null
                        }
                        fresh != item.app -> {
                            changed = true
                            HomeItem.Shortcut(fresh)
                        }
                        else -> item
                    }
                }
                is HomeItem.Folder -> {
                    val children = item.children.mapNotNull { byKey[it.key] }
                    when {
                        children.isEmpty() -> {
                            changed = true
                            null
                        }
                        children != item.children -> {
                            changed = true
                            item.copy(children = children)
                        }
                        else -> item
                    }
                }
            }
        }
        if (changed) commitPage(pruned)
    }

    private fun containsApp(app: AppEntry): Boolean = homePage.any { item ->
        when (item) {
            null -> false
            is HomeItem.Shortcut -> item.app.key == app.key
            is HomeItem.Folder -> item.children.any { it.key == app.key }
        }
    }

    /** 从抽屉添加应用到主屏；目标格被占用时放到第一个空位。 */
    fun addAppToDesktop(app: AppEntry, targetSlot: Int): AddToDesktopResult {
        if (containsApp(app)) return AddToDesktopResult.AlreadyOnDesktop
        val page = homePage.toMutableList()
        val preferred = targetSlot.takeIf { it in page.indices && page[it] == null }
        val slot = preferred ?: page.indexOfFirst { it == null }
        if (slot < 0) return AddToDesktopResult.Full
        page[slot] = HomeItem.Shortcut(app)
        commitPage(page)
        return AddToDesktopResult.Success
    }

    /**
     * 主屏拖拽落点处理：
     * - 空位：移动
     * - 应用 → 应用：合成文件夹
     * - 应用 → 文件夹：加入文件夹
     * - 其它：交换位置
     */
    fun dropItem(fromSlot: Int, toSlot: Int) {
        if (fromSlot == toSlot) return
        val source = homePage.getOrNull(fromSlot) ?: return
        val target = homePage.getOrNull(toSlot)

        val mutable = homePage.toMutableList()
        when {
            target == null -> {
                mutable[fromSlot] = null
                mutable[toSlot] = source
            }
            source is HomeItem.Shortcut && target is HomeItem.Shortcut -> {
                if (target.app.key == source.app.key) return
                mutable[toSlot] = HomeItem.Folder(
                    id = UUID.randomUUID().toString(),
                    name = "文件夹",
                    children = listOf(target.app, source.app),
                )
                mutable[fromSlot] = null
            }
            source is HomeItem.Shortcut && target is HomeItem.Folder -> {
                if (target.children.any { it.key == source.app.key }) return
                mutable[toSlot] = target.copy(children = target.children + source.app)
                mutable[fromSlot] = null
            }
            else -> {
                mutable[toSlot] = source
                mutable[fromSlot] = target
            }
        }
        if (mutable == homePage) return
        commitPage(mutable)
    }

    fun findFolder(id: String): HomeItem.Folder? = homePage
        .asSequence()
        .filterIsInstance<HomeItem.Folder>()
        .firstOrNull { it.id == id }

    /** 清空主屏。 */
    fun resetHomeLayout() {
        commitPage(DesktopGrid.emptyPage())
    }

    /** 从主屏移除单个图标/文件夹。 */
    fun removeAt(slot: Int) {
        if (slot !in homePage.indices || homePage[slot] == null) return
        val page = homePage.toMutableList()
        page[slot] = null
        commitPage(page)
    }

    /** 从文件夹移除应用；文件夹被清空时一并移除。 */
    fun removeFromFolder(folderId: String, appKey: String) {
        var changed = false
        val page = homePage.map { item ->
            if (item is HomeItem.Folder && item.id == folderId) {
                val children = item.children.filterNot { it.key == appKey }
                if (children.size != item.children.size) changed = true
                if (children.isEmpty()) null else item.copy(children = children)
            } else {
                item
            }
        }
        if (changed) commitPage(page)
    }

    fun startAppWatcher() {
        appRepository.register {
            if (apps.isNotEmpty() && !appsLoading) refreshApps()
        }
    }

    fun stopAppWatcher() {
        appRepository.unregister()
    }

    fun dispose() {
        stopAppWatcher()
        scope.cancel()
    }

    companion object {
        const val NETEASE_PACKAGE = "com.netease.cloudmusic"
        const val NEXT_TODO_PACKAGE = "cn.juniexd.nexttodo"
        const val DUCK_PACKAGE = "com.denglin.duck"
        const val LEGADO_PACKAGE = "io.legado.app.refgd"
        const val QQ_PACKAGE = "com.tencent.mobileqq"
        const val WECHAT_PACKAGE = "com.tencent.mm"
        const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"
        const val NULLGRAM_PACKAGE = "top.qwq2333.nullgram"
        const val PINDUODUO_PACKAGE = "com.xunmeng.pinduoduo"
        const val TAOBAO_PACKAGE = "com.taobao.taobao"
        const val MAX_COMMON_APPS = 42
        const val SELF_LAUNCH_SCORE = 60_000L
    }
}
