package com.he.launcher.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.util.UUID
import kotlin.random.Random

/** WebDAV 连接配置（仅保存在本机，不写入云端同步文件）。 */
data class WebDavConfig(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val remotePath: String = DEFAULT_REMOTE_PATH,
) {
    fun isConfigured(): Boolean = serverUrl.isNotBlank()

    companion object {
        const val DEFAULT_REMOTE_PATH = "/PhoneLauncher/launcher.json"
    }
}

/** 本地持久化：设置、同步偏好、同步元数据。 */
class LocalStore(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("phone_launcher", Context.MODE_PRIVATE)

    val deviceId: String
        get() = sp.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
            sp.edit().putString(KEY_DEVICE_ID, it).apply()
        }

    var webdav: WebDavConfig
        get() = WebDavConfig(
            serverUrl = sp.getString(KEY_URL, "") ?: "",
            username = sp.getString(KEY_USER, "") ?: "",
            password = sp.getString(KEY_PASS, "") ?: "",
            remotePath = sp.getString(KEY_PATH, WebDavConfig.DEFAULT_REMOTE_PATH)
                ?: WebDavConfig.DEFAULT_REMOTE_PATH,
        )
        set(value) {
            sp.edit()
                .putString(KEY_URL, value.serverUrl)
                .putString(KEY_USER, value.username)
                .putString(KEY_PASS, value.password)
                .putString(KEY_PATH, value.remotePath)
                .apply()
        }

    var autoSyncEnabled: Boolean
        get() = sp.getBoolean(KEY_AUTO_SYNC, false)
        set(value) = sp.edit().putBoolean(KEY_AUTO_SYNC, value).apply()

    var syncIntervalMinutes: Int
        get() = sp.getInt(KEY_INTERVAL, DEFAULT_INTERVAL_MINUTES)
        set(value) = sp.edit().putInt(KEY_INTERVAL, value).apply()

    /** 本地业务数据最后修改时间，用于和云端做「新者胜」比较。 */
    var dataUpdatedAt: Long
        get() = sp.getLong(KEY_DATA_UPDATED_AT, 0L)
        set(value) = sp.edit().putLong(KEY_DATA_UPDATED_AT, value).apply()

    var lastSyncAt: Long
        get() = sp.getLong(KEY_LAST_SYNC, 0L)
        set(value) = sp.edit().putLong(KEY_LAST_SYNC, value).apply()

    fun markDataChanged() {
        dataUpdatedAt = System.currentTimeMillis()
    }

    /** AppWidgetHost 的稳定 ID；首次读取时生成并持久化。 */
    val appWidgetHostId: Int
        get() {
            val existing = sp.getInt(KEY_WIDGET_HOST_ID, 0)
            if (existing != 0) return existing
            val created = Random.nextInt(1, 1_000_000)
            sp.edit().putInt(KEY_WIDGET_HOST_ID, created).apply()
            return created
        }

    /** 已绑定的网易云音乐小组件 ID，-1 表示未添加。 */
    var appWidgetId: Int
        get() = sp.getInt(KEY_APP_WIDGET_ID, -1)
        set(value) = sp.edit().putInt(KEY_APP_WIDGET_ID, value).apply()

    /** 已绑定的 NextTodo「日程」小组件 ID，-1 表示未添加。 */
    var agendaWidgetId: Int
        get() = sp.getInt(KEY_AGENDA_WIDGET_ID, -1)
        set(value) = sp.edit().putInt(KEY_AGENDA_WIDGET_ID, value).apply()

    /** 用户在设置里移除过日程组件后不再自动绑回。 */
    var agendaWidgetDismissed: Boolean
        get() = sp.getBoolean(KEY_AGENDA_WIDGET_DISMISSED, false)
        set(value) = sp.edit().putBoolean(KEY_AGENDA_WIDGET_DISMISSED, value).apply()

    /** 选中的第三方图标包，null 表示系统默认图标。 */
    var iconPack: String?
        get() = sp.getString(KEY_ICON_PACK, null)
        set(value) = sp.edit().putString(KEY_ICON_PACK, value).apply()

    /** 记录一次从本启动器发起的应用启动（组件 key -> 次数）。 */
    fun recordLaunch(key: String) {
        val stats = runCatching {
            JSONObject(sp.getString(KEY_LAUNCH_STATS, "{}") ?: "{}")
        }.getOrElse { JSONObject() }
        stats.put(key, stats.optLong(key) + 1)
        sp.edit().putString(KEY_LAUNCH_STATS, stats.toString()).apply()
    }

    fun launchCounts(): Map<String, Long> {
        val raw = sp.getString(KEY_LAUNCH_STATS, null) ?: return emptyMap()
        return runCatching {
            val o = JSONObject(raw)
            o.keys().asSequence().associateWith { o.optLong(it) }
        }.getOrDefault(emptyMap())
    }

    /** 主屏布局（固定 20 个槽位）。 */
    fun savedHomePage(): List<HomeItem?>? {
        val raw = sp.getString(KEY_HOME_PAGE, null) ?: return null
        return runCatching { HomePageCodec.decode(JSONObject(raw).optJSONArray("slots")) }.getOrNull()
    }

    fun saveHomePage(page: List<HomeItem?>) {
        val doc = JSONObject().put("v", 2).put("slots", HomePageCodec.encode(page))
        sp.edit().putString(KEY_HOME_PAGE, doc.toString()).apply()
    }

    /** 上次成功获取的天气，冷启动/离线时先显示旧值。 */
    fun weather(): WeatherSnapshot? {
        val raw = sp.getString(KEY_WEATHER, null) ?: return null
        return runCatching { WeatherSnapshot.fromJson(JSONObject(raw)) }.getOrNull()
    }

    fun saveWeather(snapshot: WeatherSnapshot) {
        sp.edit().putString(KEY_WEATHER, snapshot.toJson().toString()).apply()
    }

    private companion object {
        const val DEFAULT_INTERVAL_MINUTES = 30

        const val KEY_DEVICE_ID = "device_id"
        const val KEY_URL = "webdav_url"
        const val KEY_USER = "webdav_user"
        const val KEY_PASS = "webdav_pass"
        const val KEY_PATH = "webdav_path"
        const val KEY_AUTO_SYNC = "auto_sync"
        const val KEY_INTERVAL = "sync_interval"
        const val KEY_HOME_PAGE = "home_page"
        const val KEY_WEATHER = "weather_cache"
        const val KEY_DATA_UPDATED_AT = "data_updated_at"
        const val KEY_LAST_SYNC = "last_sync_at"
        const val KEY_WIDGET_HOST_ID = "widget_host_id"
        const val KEY_APP_WIDGET_ID = "app_widget_id"
        const val KEY_AGENDA_WIDGET_ID = "agenda_widget_id"
        const val KEY_AGENDA_WIDGET_DISMISSED = "agenda_widget_dismissed"
        const val KEY_ICON_PACK = "icon_pack"
        const val KEY_LAUNCH_STATS = "launch_stats"
    }
}
