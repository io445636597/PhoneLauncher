package com.he.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.he.launcher.data.DailyForecast
import com.he.launcher.data.WeatherSnapshot
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 主屏时钟顶栏高度，桌面图标从这里开始排。 */
val HeaderHeight = 148.dp

private val ClockShadow = Shadow(
    color = Color.Black.copy(alpha = 0.32f),
    offset = Offset.Zero,
    blurRadius = 20f,
)
private val SoftShadow = Shadow(
    color = Color.Black.copy(alpha = 0.26f),
    offset = Offset.Zero,
    blurRadius = 8f,
)

private val Secondary = Color.White.copy(alpha = 0.68f)
private val Tertiary = Color.White.copy(alpha = 0.52f)

private val SmallTextShadow = TextStyle(shadow = SoftShadow)
private val TnumShadow = TextStyle(
    fontFeatureSettings = "tnum",
    shadow = SoftShadow,
)

/**
 * 主屏顶栏：日期 + 超大时间，Apple 锁屏式排版。
 * 天气已移到 -1 屏（[DashboardWeatherCard]）。
 * 状态只在整分变化时刷新。
 */
@Composable
fun TopClock(modifier: Modifier = Modifier) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            // 对齐到下一个整分：秒数变化不触发任何重组
            delay(60_000L - now % 60_000L)
        }
    }

    val dateText = remember(now) {
        SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(Date(now))
    }
    val timeText = remember(now) {
        SimpleDateFormat("HH:mm", Locale.US).format(Date(now))
    }

    Column(modifier) {
        Text(
            dateText,
            color = Color.White.copy(alpha = 0.88f),
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.2.sp,
            lineHeight = 20.sp,
            maxLines = 1,
            style = TextStyle(shadow = SoftShadow),
        )
        Spacer(Modifier.height(1.dp))
        BigTime(timeText, Modifier.fillMaxWidth())
    }
}

/**
 * 超大时间：按真实文字宽度自动缩放，不同字号/字体缩放下都不裁切。
 */
@Composable
private fun BigTime(text: String, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        // 右侧留 4dp 余量，避免负字距在末位产生的亚像素溢出
        val availablePx = constraints.maxWidth - with(density) { 4.dp.toPx() }
        val fontSize = remember(text, constraints.maxWidth) {
            val probeSize = 100f
            val probe = measurer.measure(
                text = AnnotatedString(text),
                style = TextStyle(
                    fontSize = probeSize.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (-probeSize * 0.026f).sp,
                    fontFeatureSettings = "tnum",
                ),
                softWrap = false,
                maxLines = 1,
            )
            val fitted = probeSize * (availablePx / probe.size.width.coerceAtLeast(1))
            fitted.coerceIn(48f, 108f)
        }
        Text(
            text,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(
                fontSize = fontSize.sp,
                fontWeight = FontWeight.Light,
                color = Color.White,
                letterSpacing = (-fontSize * 0.026f).sp,
                lineHeight = (fontSize * 0.94f).sp,
                fontFeatureSettings = "tnum",
                shadow = ClockShadow,
            ),
        )
    }
}

// ---- -1 屏天气卡 ----

/**
 * -1 屏天气卡。外壳统一走 [DashboardGlassPanel] 的透明玻璃档，
 * 与快捷条、系统小组件保持同一块玻璃；背后是已经整体模糊的壁纸。
 * 窄版纵向排版，适合半屏宽的小部件。
 */
@Composable
fun DashboardWeatherCard(weather: WeatherSnapshot?, modifier: Modifier = Modifier) {
    DashboardGlassPanel(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.TopStart,
    ) {
        if (weather == null) {
            Column(Modifier.fillMaxWidth()) {
                Text("天气", color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp)
                Spacer(Modifier.height(3.dp))
                Text("获取中…", color = Tertiary, fontSize = 9.5.sp)
            }
            return@DashboardGlassPanel
        }

        Column(Modifier.fillMaxWidth()) {
            // 当前天气：图标 + 天气词 / 地点，右侧当前温度
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(weatherIconRes(weather.icon, weather.text)),
                    contentDescription = null,
                    tint = weatherIconTint(weather.icon, weather.text),
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(7.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        weather.text.ifBlank { "—" },
                        color = Color.White.copy(alpha = 0.94f),
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = SmallTextShadow,
                    )
                    Text(
                        weather.place,
                        color = Color.White.copy(alpha = 0.58f),
                        fontSize = 9.sp,
                        lineHeight = 11.sp,
                        maxLines = 1,
                        style = SmallTextShadow,
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    "${weather.temp}°",
                    color = Color.White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (-0.5).sp,
                    lineHeight = 32.sp,
                    maxLines = 1,
                    style = TnumShadow,
                )
            }

            Spacer(Modifier.height(3.dp))
            Text(
                precipitationLine(weather),
                color = if (isPrecipitating(weather)) {
                    Color.White.copy(alpha = 0.74f)
                } else {
                    Tertiary
                },
                fontSize = 9.sp,
                lineHeight = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = SmallTextShadow,
            )
            Text(
                "最高 ${weather.tempMax}° · 最低 ${weather.tempMin}°",
                color = Color.White.copy(alpha = 0.66f),
                fontSize = 9.sp,
                lineHeight = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TnumShadow,
            )

            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(0.6.dp)
                    .background(Color.White.copy(alpha = 0.16f))
            )
            Spacer(Modifier.height(6.dp))

            // 未来三天：紧凑三行
            Column(Modifier.fillMaxWidth()) {
                weather.daily.take(3).forEachIndexed { index, day ->
                    if (index > 0) Spacer(Modifier.height(3.dp))
                    CompactForecastRow(day, index)
                }
                if (weather.daily.isEmpty()) {
                    Text(
                        "暂无预报",
                        color = Tertiary,
                        fontSize = 9.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactForecastRow(day: DailyForecast, index: Int) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            dayLabel(day.date, index),
            color = Secondary,
            fontSize = 9.5.sp,
            lineHeight = 12.sp,
            maxLines = 1,
            modifier = Modifier.width(22.dp),
        )
        Spacer(Modifier.width(2.dp))
        Icon(
            painter = painterResource(weatherIconRes(day.iconDay, day.textDay)),
            contentDescription = null,
            tint = weatherIconTint(day.iconDay, day.textDay),
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.weight(1f))
        Text(
            "${day.tempMax}°",
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 10.sp,
            lineHeight = 12.sp,
            style = TnumShadow,
        )
        Text(
            " / ",
            color = Color.White.copy(alpha = 0.35f),
            fontSize = 9.sp,
            lineHeight = 12.sp,
        )
        Text(
            "${day.tempMin}°",
            color = Color.White.copy(alpha = 0.60f),
            fontSize = 10.sp,
            lineHeight = 12.sp,
            style = TnumShadow,
        )
    }
}

// ---- 天气语义 ----

private fun isPrecipitating(weather: WeatherSnapshot): Boolean {
    val code = weather.icon.toIntOrNull() ?: -1
    return weather.text.contains("雨") || weather.text.contains("雪") ||
        code in 300..399 || code in 400..499
}

/** 当前雨雪状态；无降水时也明确写出来，而不是留空。 */
private fun precipitationLine(weather: WeatherSnapshot): String {
    val code = weather.icon.toIntOrNull() ?: -1
    val snow = weather.text.contains("雪") || code in 400..499
    val rain = weather.text.contains("雨") || code in 300..399
    val amount = weather.precip.toFloatOrNull() ?: 0f
    val amountText = if (amount > 0f) {
        val value = if (amount >= 10f) {
            String.format(Locale.US, "%.0f", amount)
        } else {
            String.format(Locale.US, "%.1f", amount)
        }
        " $value mm"
    } else {
        ""
    }
    return when {
        snow && rain -> "雨夹雪$amountText"
        snow -> "有雪$amountText"
        rain -> "有雨$amountText"
        else -> "当前无降水"
    }
}

private val ApiDateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
private val DayNames = listOf("今天", "明天", "后天")

/** 把接口日期换算成「今天 / 明天 / 后天」，缓存过期时退回 M/d。 */
private fun dayLabel(raw: String, index: Int): String {
    val parsed = runCatching { ApiDateFmt.parse(raw) }.getOrNull()
        ?: return DayNames.getOrElse(index) { raw }
    val target = Calendar.getInstance().apply { time = parsed }
    val today = Calendar.getInstance()
    val diff = target.get(Calendar.DAY_OF_YEAR) - today.get(Calendar.DAY_OF_YEAR) +
        (target.get(Calendar.YEAR) - today.get(Calendar.YEAR)) * 366
    return DayNames.getOrNull(diff)
        ?: SimpleDateFormat("M/d", Locale.getDefault()).format(parsed)
}

private fun weatherIconRes(icon: String, text: String): Int {
    val code = icon.toIntOrNull()
    return when {
        code == 100 || code == 150 -> R.drawable.ic_weather_sunny
        code != null && code in 101..103 -> R.drawable.ic_weather_partly
        code == 104 -> R.drawable.ic_weather_cloudy
        code != null && code in 300..399 -> R.drawable.ic_weather_rain
        code != null && code in 400..499 -> R.drawable.ic_weather_snow
        code != null && code in 500..515 -> R.drawable.ic_weather_fog
        text.contains("雪") -> R.drawable.ic_weather_snow
        text.contains("雨") -> R.drawable.ic_weather_rain
        text.contains("晴") -> R.drawable.ic_weather_sunny
        else -> R.drawable.ic_weather_cloudy
    }
}

private fun weatherIconTint(icon: String, text: String): Color {
    val code = icon.toIntOrNull()
    return when {
        code == 100 || code == 150 -> Color(0xFFFFC64D)
        code != null && code in 101..103 -> Color(0xFFF2F7FF)
        code != null && code in 300..399 -> Color(0xFF9FD0F5)
        code != null && code in 400..499 -> Color(0xFFD6ECFF)
        code != null && code in 500..515 -> Color(0xFFDCE6F0)
        text.contains("雪") -> Color(0xFFD6ECFF)
        text.contains("雨") -> Color(0xFF9FD0F5)
        text.contains("晴") -> Color(0xFFFFC64D)
        else -> Color(0xFFE8EFF8)
    }
}
