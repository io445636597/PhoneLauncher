package com.he.launcher.data

import com.he.launcher.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 一条天气预警，颜色由和风直接给出，避免自己写死级别配色。 */
data class WeatherAlert(
    val event: String,
    val severity: String,
    val headline: String,
    val description: String,
    val colorRgb: Int,
    val expireAt: String,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("event", event)
        .put("severity", severity)
        .put("headline", headline)
        .put("description", description)
        .put("colorRgb", colorRgb)
        .put("expireAt", expireAt)

    companion object {
        fun fromJson(o: JSONObject?): WeatherAlert? {
            o ?: return null
            return WeatherAlert(
                event = o.optString("event"),
                severity = o.optString("severity"),
                headline = o.optString("headline"),
                description = o.optString("description"),
                colorRgb = o.optInt("colorRgb"),
                expireAt = o.optString("expireAt"),
            )
        }
    }
}

/** 一天的三日预报。 */
data class DailyForecast(
    val date: String,
    val textDay: String,
    val textNight: String,
    val tempMin: Int,
    val tempMax: Int,
    val iconDay: String,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("date", date)
        .put("textDay", textDay)
        .put("textNight", textNight)
        .put("tempMin", tempMin)
        .put("tempMax", tempMax)
        .put("iconDay", iconDay)

    companion object {
        fun fromJson(o: JSONObject?): DailyForecast? {
            o ?: return null
            return DailyForecast(
                date = o.optString("date"),
                textDay = o.optString("textDay"),
                textNight = o.optString("textNight"),
                tempMin = o.optInt("tempMin"),
                tempMax = o.optInt("tempMax"),
                iconDay = o.optString("iconDay"),
            )
        }
    }
}

/** 天气卡的完整快照，可序列化后本地缓存，冷启动先显示旧值。 */
data class WeatherSnapshot(
    val temp: Int,
    val feelsLike: Int,
    val text: String,
    val icon: String,
    val tempMin: Int,
    val tempMax: Int,
    val aqi: Int,
    val aqiCategory: String,
    val place: String,
    /** 当前小时累计降水量（mm），用于判断是否正在下雨/下雪。 */
    val precip: String,
    val daily: List<DailyForecast>,
    val alert: WeatherAlert?,
    val updatedAt: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("temp", temp)
        .put("feelsLike", feelsLike)
        .put("text", text)
        .put("icon", icon)
        .put("tempMin", tempMin)
        .put("tempMax", tempMax)
        .put("aqi", aqi)
        .put("aqiCategory", aqiCategory)
        .put("place", place)
        .put("precip", precip)
        .put("updatedAt", updatedAt)
        .put("daily", JSONArray().apply { daily.forEach { put(it.toJson()) } })
        .put("alert", alert?.toJson() ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject): WeatherSnapshot? = runCatching {
            WeatherSnapshot(
                temp = o.optInt("temp"),
                feelsLike = o.optInt("feelsLike"),
                text = o.optString("text"),
                icon = o.optString("icon"),
                tempMin = o.optInt("tempMin"),
                tempMax = o.optInt("tempMax"),
                aqi = o.optInt("aqi"),
                aqiCategory = o.optString("aqiCategory"),
                place = o.optString("place"),
                precip = o.optString("precip"),
                daily = o.optJSONArray("daily")?.let { arr ->
                    (0 until arr.length()).mapNotNull { DailyForecast.fromJson(arr.optJSONObject(it)) }
                } ?: emptyList(),
                alert = WeatherAlert.fromJson(o.optJSONObject("alert")),
                updatedAt = o.optLong("updatedAt"),
            )
        }.getOrNull()
    }
}

/**
 * 和风天气数据源。
 * 新版 API 的域名是控制台分配的 API Host，认证走 X-QW-Api-Key 请求头。
 */
class WeatherRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun fetch(): WeatherSnapshot? = withContext(Dispatchers.IO) {
        val host = BuildConfig.QWEATHER_HOST
        val key = BuildConfig.QWEATHER_KEY
        if (host.isBlank() || key.isBlank()) return@withContext null

        // 位置从 local.properties 注入（经度,纬度），仓库里只有中性默认值
        val coords = BuildConfig.QWEATHER_LOCATION.split(",").map { it.trim() }
        val lon = coords.getOrNull(0)?.takeIf { it.isNotEmpty() } ?: "116.41"
        val lat = coords.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: "39.92"

        val location = "$lon,$lat"
        val now = runCatching { get(host, "/v7/weather/now?location=$location", key) }
            .getOrNull() ?: return@withContext null
        if (now.optString("code") != "200") return@withContext null
        val nowObj = now.optJSONObject("now") ?: return@withContext null

        val forecast = runCatching { get(host, "/v7/weather/3d?location=$location", key) }.getOrNull()
        val air = runCatching {
            get(host, "/airquality/v1/current/$lat/$lon?lang=zh", key)
        }.getOrNull()
        val warning = runCatching {
            get(host, "/weatheralert/v1/current/$lat/$lon?lang=zh&localTime=true", key)
        }.getOrNull()

        val daily = mutableListOf<DailyForecast>()
        forecast?.optJSONArray("daily")?.let { arr ->
            for (i in 0 until arr.length()) {
                DailyForecast.fromJson(arr.optJSONObject(i))?.let(daily::add)
            }
        }

        val index = air?.optJSONArray("indexes")?.optJSONObject(0)

        WeatherSnapshot(
            temp = nowObj.optString("temp").toIntOrNull() ?: 0,
            feelsLike = nowObj.optString("feelsLike").toIntOrNull() ?: 0,
            text = nowObj.optString("text"),
            icon = nowObj.optString("icon"),
            tempMin = daily.firstOrNull()?.tempMin ?: 0,
            tempMax = daily.firstOrNull()?.tempMax ?: 0,
            aqi = index?.optInt("aqi") ?: 0,
            aqiCategory = index?.optString("category").orEmpty(),
            place = BuildConfig.QWEATHER_PLACE,
            precip = nowObj.optString("precip"),
            daily = daily,
            alert = pickStrongestAlert(warning),
            updatedAt = System.currentTimeMillis(),
        )
    }

    /** 多条预警取级别最高的一条；无预警返回 null。 */
    private fun pickStrongestAlert(body: JSONObject?): WeatherAlert? {
        val alerts = body?.optJSONArray("alerts") ?: return null
        if (alerts.length() == 0) return null
        var best: WeatherAlert? = null
        var bestRank = -1
        for (i in 0 until alerts.length()) {
            val o = alerts.optJSONObject(i) ?: continue
            val severity = o.optString("severity")
            val rank = SEVERITY_RANK[severity] ?: 0
            if (rank <= bestRank) continue
            val color = o.optJSONObject("color")
            val rgb = if (color == null) 0 else {
                (color.optInt("red") shl 16) or (color.optInt("green") shl 8) or color.optInt("blue")
            }
            bestRank = rank
            best = WeatherAlert(
                event = o.optJSONObject("eventType")?.optString("name").orEmpty(),
                severity = severity,
                headline = o.optString("headline"),
                description = o.optString("description"),
                colorRgb = rgb,
                expireAt = o.optString("expireTime"),
            )
        }
        return best
    }

    private fun get(host: String, path: String, key: String): JSONObject {
        val request = Request.Builder()
            .url("https://$host$path")
            .header("X-QW-Api-Key", key)
            .build()
        return client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw WeatherException("HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw WeatherException("空响应")
            JSONObject(body)
        }
    }

    private companion object {
        val SEVERITY_RANK = mapOf(
            "minor" to 1,
            "moderate" to 2,
            "severe" to 3,
            "extreme" to 4,
        )
    }
}

class WeatherException(message: String) : Exception(message)
