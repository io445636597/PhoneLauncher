package com.he.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.util.LruCache
import android.util.Xml
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.xmlpull.v1.XmlPullParser
import java.text.Collator
import java.util.Locale

/** 可启动应用。字段全部是 String，保证 Compose 视为稳定类型、列表项可跳过重组。 */
data class AppEntry(
    val packageName: String,
    val className: String,
    val label: String,
) {
    val key: String get() = "$packageName/$className"
}

/** 一次应用扫描的结果：可启动应用 + 其中的系统应用。 */
data class AppCatalog(
    val entries: List<AppEntry>,
    val systemKeys: Set<String>,
)

/** 已安装的第三方图标包。 */
data class IconPackInfo(
    val packageName: String,
    val label: String,
)

/**
 * 应用列表与图标。所有查询/解码都在 IO 线程完成，图标用 LruCache 缓存，避免滚动时重复解码。
 */
class AppRepository(private val context: Context) {

    private val launcherApps: LauncherApps? =
        context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps

    private val iconCache = object : LruCache<String, ImageBitmap>(ICON_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            value.width * value.height * 4
    }

    @Volatile
    private var infoByKey: Map<String, LauncherActivityInfo> = emptyMap()

    private var callback: LauncherApps.Callback? = null

    // ---- 图标包 ----

    @Volatile
    private var iconPackPackage: String? = null
    private val packLock = Any()
    private var packResources: Resources? = null
    private var packMapping: Map<String, String>? = null
    private var packByPackage: Map<String, String>? = null

    /** 切换图标包；清空缓存后按新包重新加载。传 null 恢复系统图标。 */
    fun setIconPack(pkg: String?) {
        synchronized(packLock) {
            if (iconPackPackage == pkg) return
            iconPackPackage = pkg
            packResources = null
            packMapping = null
            packByPackage = null
            iconCache.evictAll()
        }
    }

    suspend fun loadApps(): AppCatalog = withContext(Dispatchers.IO) {
        val launcher = launcherApps ?: return@withContext AppCatalog(emptyList(), emptySet())
        val collator = Collator.getInstance(Locale.CHINA)
        val infos = launcher.getActivityList(null, Process.myUserHandle())
            .filter { it.applicationInfo.packageName != context.packageName }

        val entries = infos.map { info ->
            AppEntry(
                packageName = info.applicationInfo.packageName,
                className = info.componentName.className,
                label = info.label?.toString()?.takeIf { it.isNotBlank() }
                    ?: info.applicationInfo.packageName,
            )
        }.distinctBy { it.key }

        val systemKeys = infos.asSequence()
            .filter {
                (it.applicationInfo.flags and
                    (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            }
            .map { "${it.applicationInfo.packageName}/${it.componentName.className}" }
            .toSet()

        infoByKey = infos.associateBy {
            "${it.applicationInfo.packageName}/${it.componentName.className}"
        }
        AppCatalog(
            entries = entries.sortedWith { a, b -> collator.compare(a.label, b.label) },
            systemKeys = systemKeys,
        )
    }

    /** 已缓存的图标；给列表首帧直接使用，避免占位闪烁。 */
    fun cachedIcon(entry: AppEntry): ImageBitmap? =
        iconCache.get(cacheKey(entry.key, iconPackPackage))

    suspend fun loadIcon(entry: AppEntry): ImageBitmap? = withContext(Dispatchers.IO) {
        val pack = iconPackPackage
        val cacheKey = cacheKey(entry.key, pack)
        iconCache.get(cacheKey)?.let { return@withContext it }

        val density = context.resources.displayMetrics.density
        val size = (ICON_DP * density).toInt().coerceAtLeast(1)

        if (pack != null) {
            loadIconFromPack(pack, entry, size)?.let {
                iconCache.put(cacheKey, it)
                return@withContext it
            }
        }

        val launcher = launcherApps ?: return@withContext null
        // 桌面布局可能比应用列表先就绪，缓存未命中时直接按包名查一次
        val info = infoByKey[entry.key] ?: runCatching {
            launcher.getActivityList(entry.packageName, Process.myUserHandle())
                .firstOrNull { it.componentName.className == entry.className }
        }.getOrNull() ?: return@withContext null
        val drawable = runCatching {
            info.getBadgedIcon(context.resources.displayMetrics.densityDpi)
        }.getOrNull() ?: return@withContext null
        val bitmap = drawable.toBitmap(size, size)
        // 图标包没有覆盖的应用：先去掉透明边距放大，再裁成圆形，保持视觉统一
        val display = if (pack != null) circleCrop(normalizeIcon(bitmap, size)) else bitmap
        val image = display.asImageBitmap()
        iconCache.put(cacheKey, image)
        image
    }

    private fun circleCrop(source: Bitmap): Bitmap {
        val size = source.width
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val radius = size / 2f
        canvas.drawCircle(radius, radius, radius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return output
    }

    /** 后台预解码全部图标，避免首次滑到分类页时集中加载造成掉帧。 */
    suspend fun preloadIcons(entries: List<AppEntry>) {
        val pack = iconPackPackage
        for (entry in entries) {
            if (pack != iconPackPackage) return
            if (iconCache.get(cacheKey(entry.key, pack)) != null) continue
            loadIcon(entry)
            yield()
        }
    }

    fun installedIconPacks(): List<IconPackInfo> {
        val pm = context.packageManager
        val found = LinkedHashMap<String, IconPackInfo>()
        for (action in ICON_PACK_ACTIONS) {
            runCatching { pm.queryIntentActivities(Intent(action), 0) }
                .getOrDefault(emptyList())
                .forEach { info ->
                    val pkg = info.activityInfo.packageName
                    if (pkg != context.packageName) {
                        found.putIfAbsent(
                            pkg,
                            IconPackInfo(pkg, info.loadLabel(pm).toString()),
                        )
                    }
                }
        }
        return found.values.sortedBy { it.label.lowercase() }
    }

    /** 解析第三方图标包的 assets/appfilter.xml（ADW / Nova / Apex 通用格式）。 */
    private fun loadIconFromPack(packPkg: String, entry: AppEntry, size: Int): ImageBitmap? {
        if (!ensurePackLoaded(packPkg)) return null
        val res = packResources ?: return null
        val name = packMapping?.get(entry.key)
            ?: packByPackage?.get(entry.packageName)
            ?: return null
        val id = res.getIdentifier(name, "drawable", packPkg).takeIf { it != 0 }
            ?: res.getIdentifier(name, "mipmap", packPkg).takeIf { it != 0 }
            ?: return null
        val drawable = runCatching { ResourcesCompat.getDrawable(res, id, null) }
            .getOrNull() ?: return null
        // 图标包图标常带透明边距；按可见内容裁剪后放大到与圆形系统图标一致的尺寸
        val raw = runCatching { drawable.toBitmap(size * 2, size * 2) }
            .getOrNull() ?: return null
        return normalizeIcon(raw, size).asImageBitmap()
    }

    /** 裁掉透明边距，把可见内容等比放大到 targetSize。 */
    private fun normalizeIcon(source: Bitmap, targetSize: Int): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return source
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        var left = w
        var top = h
        var right = -1
        var bottom = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if ((pixels[row + x] ushr 24) > ALPHA_THRESHOLD) {
                    if (x < left) left = x
                    if (x > right) right = x
                    if (y < top) top = y
                    if (y > bottom) bottom = y
                }
            }
        }
        if (right < left || bottom < top) {
            return Bitmap.createScaledBitmap(source, targetSize, targetSize, true)
        }

        val side = maxOf(right - left + 1, bottom - top + 1)
        val cx = (left + right + 1) / 2
        val cy = (top + bottom + 1) / 2
        val half = (side + 1) / 2
        val x0 = (cx - half).coerceAtLeast(0)
        val y0 = (cy - half).coerceAtLeast(0)
        val x1 = (cx + half).coerceAtMost(w)
        val y1 = (cy + half).coerceAtMost(h)
        val cropped = Bitmap.createBitmap(source, x0, y0, x1 - x0, y1 - y0)
        return Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true)
    }

    private fun ensurePackLoaded(packPkg: String): Boolean = synchronized(packLock) {
        if (packResources != null && packMapping != null) return true
        val res = runCatching {
            context.packageManager.getResourcesForApplication(packPkg)
        }.getOrNull() ?: return false
        val packContext = runCatching {
            context.createPackageContext(packPkg, 0)
        }.getOrNull() ?: return false

        val exact = HashMap<String, String>(4096)
        val byPackage = HashMap<String, String>(1024)
        runCatching {
            packContext.assets.open("appfilter.xml").use { stream ->
                val parser = Xml.newPullParser()
                parser.setInput(stream, null)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.name == "item") {
                        val component = parser.getAttributeValue(null, "component")
                        val drawable = parser.getAttributeValue(null, "drawable")
                        if (!component.isNullOrBlank() && !drawable.isNullOrBlank()) {
                            parseComponent(component)?.let { (pkg, cls) ->
                                exact["$pkg/$cls"] = drawable
                                byPackage.putIfAbsent(pkg, drawable)
                            }
                        }
                    }
                    event = parser.next()
                }
            }
        }

        packResources = res
        packMapping = exact
        packByPackage = byPackage
        true
    }

    /** "ComponentInfo{pkg/cls}" -> pkg to cls。 */
    private fun parseComponent(raw: String): Pair<String, String>? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val inner = raw.substring(start + 1, end)
        val slash = inner.indexOf('/')
        if (slash <= 0) return null
        val pkg = inner.substring(0, slash).trim()
        var cls = inner.substring(slash + 1).trim()
        if (cls.startsWith(".")) cls = pkg + cls
        if (pkg.isBlank() || cls.isBlank()) return null
        return pkg to cls
    }

    private fun cacheKey(entryKey: String, pack: String?): String = "$pack|$entryKey"

    fun launch(entry: AppEntry): Result<Unit> = runCatching {
        val component = ComponentName(entry.packageName, entry.className)
        val launcher = launcherApps
        if (launcher != null) {
            launcher.startMainActivity(component, Process.myUserHandle(), null, null)
        } else {
            context.startActivity(
                Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    this.component = component
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }

    /** 监听安装/卸载/更新，抽屉打开期间保持列表正确。 */
    fun register(onChanged: () -> Unit) {
        if (callback != null) return
        val launcher = launcherApps ?: return
        val cb = object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = onChanged()
            override fun onPackageAdded(packageName: String, user: UserHandle) = onChanged()
            override fun onPackageChanged(packageName: String, user: UserHandle) = onChanged()
            override fun onPackagesAvailable(
                packageNames: Array<out String>,
                user: UserHandle,
                replacing: Boolean,
            ) = onChanged()

            override fun onPackagesUnavailable(
                packageNames: Array<out String>,
                user: UserHandle,
                replacing: Boolean,
            ) = onChanged()
        }
        callback = cb
        launcher.registerCallback(cb, Handler(Looper.getMainLooper()))
    }

    fun unregister() {
        callback?.let { launcherApps?.unregisterCallback(it) }
        callback = null
    }

    private companion object {
        const val ICON_DP = 56
        const val ICON_CACHE_BYTES = 32 * 1024 * 1024
        const val ALPHA_THRESHOLD = 8

        val ICON_PACK_ACTIONS = listOf(
            "org.adw.launcher.THEMES",
            "com.novalauncher.THEME",
            "com.anddoes.launcher.THEME",
        )
    }
}
