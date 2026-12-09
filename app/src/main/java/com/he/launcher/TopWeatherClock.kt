package com.he.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.Color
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

/** 主屏图标区顶部留白；时钟已移到 -1 屏。 */
val HeaderHeight = 20.dp

/** 数字等宽样式；阴影跟随壁纸明暗。 */
private fun tnumStyle(palette: WallpaperPalette): TextStyle =
    TextStyle(fontFeatureSettings = "tnum", shadow = palette.labelStyle.shadow)

/**
 * -1 屏时钟卡：和天气卡并排放在顶部左侧。
 * 小字日期 → 自适应宽度的细体时间 → 底部周数，整分刷新。
 */
@Composable
fun DashboardClock(modifier: Modifier = Modifier) {
    val palette = LocalWallpaperPalette.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            // 对齐到下一个整分：秒数变化不触发任何重组
            delay(60_000L - now % 60_000L)
        }
    }

    val timeText = remember(now) {
        SimpleDateFormat("HH:mm", Locale.US).format(Date(now))
    }
    val dateText = remember(now) {
        SimpleDateFormat("M月d日 EEE", Locale.CHINA).format(Date(now))
    }
    val weekText = remember(now) {
        val week = Calendar.getInstance().apply { timeInMillis = now }
            .get(Calendar.WEEK_OF_YEAR)
        "第 $week 周"
    }

    DashboardGlassPanel(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.TopStart,
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(
                dateText,
                color = palette.foreground.copy(alpha = 0.66f),
                fontSize = 12.sp,
                letterSpacing = 0.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = palette.labelStyle,
            )
            Spacer(Modifier.height(6.dp))
            FittedTime(timeText)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(0.6.dp)
                    .background(palette.foreground.copy(alpha = 0.14f))
            )
            Spacer(Modifier.height(8.dp))
            Text(
                weekText,
                color = palette.foreground.copy(alpha = 0.46f),
                fontSize = 10.sp,
                letterSpacing = 1.2.sp,
                maxLines = 1,
                style = palette.labelStyle,
            )
        }
    }
}

/** 时间数字按卡片实际宽度自动缩放，窄屏也不裁切。 */
@Composable
private fun FittedTime(text: String) {
    val palette = LocalWallpaperPalette.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 右侧留 2dp 余量，避免负字距在末位产生的亚像素溢出
        val availablePx = constraints.maxWidth - with(density) { 2.dp.toPx() }
        val fontSize = remember(text, constraints.maxWidth) {
            val probe = measurer.measure(
                text = AnnotatedString(text),
                style = TextStyle(
                    fontSize = 100.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (-2.6).sp,
                    fontFeatureSettings = "tnum",
                ),
                softWrap = false,
                maxLines = 1,
            )
            val fitted = 100f * (availablePx / probe.size.width.coerceAtLeast(1))
            fitted.coerceIn(30f, 46f)
        }
        Text(
            text,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(
                fontSize = fontSize.sp,
                fontWeight = FontWeight.Light,
                color = palette.foreground,
                letterSpacing = (-fontSize * 0.026f).sp,
                lineHeight = fontSize.sp,
                fontFeatureSettings = "tnum",
                shadow = palette.clockShadow,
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
    val palette = LocalWallpaperPalette.current
    DashboardGlassPanel(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.TopStart,
    ) {
        if (weather == null) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "天气",
                    color = palette.foreground.copy(alpha = 0.85f),
                    fontSize = 14.sp,
                    style = palette.labelStyle,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "获取中…",
                    color = palette.foreground.copy(alpha = 0.52f),
                    fontSize = 9.5.sp,
                    style = palette.labelStyle,
                )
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
                    tint = weatherIconTint(weather.icon, weather.text, palette),
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(7.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        weather.text.ifBlank { "—" },
                        color = palette.foreground.copy(alpha = 0.94f),
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = palette.labelStyle,
                    )
                    Text(
                        weather.place,
                        color = palette.foreground.copy(alpha = 0.58f),
                        fontSize = 9.sp,
                        lineHeight = 11.sp,
                        maxLines = 1,
                        style = palette.labelStyle,
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    "${weather.temp}°",
                    color = palette.foreground,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (-0.5).sp,
                    lineHeight = 32.sp,
                    maxLines = 1,
                    style = tnumStyle(palette),
                )
            }

            Spacer(Modifier.height(3.dp))
            Text(
                precipitationLine(weather),
                color = palette.foreground.copy(
                    alpha = if (isPrecipitating(weather)) 0.74f else 0.52f,
                ),
                fontSize = 9.sp,
                lineHeight = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = palette.labelStyle,
            )
            Text(
                "最高 ${weather.tempMax}° · 最低 ${weather.tempMin}°",
                color = palette.foreground.copy(alpha = 0.66f),
                fontSize = 9.sp,
                lineHeight = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = tnumStyle(palette),
            )

            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(0.6.dp)
                    .background(palette.foreground.copy(alpha = 0.16f))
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
                        color = palette.foreground.copy(alpha = 0.52f),
                        fontSize = 9.sp,
                        style = palette.labelStyle,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactForecastRow(day: DailyForecast, index: Int) {
    val palette = LocalWallpaperPalette.current
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            dayLabel(day.date, index),
            color = palette.foreground.copy(alpha = 0.68f),
            fontSize = 9.5.sp,
            lineHeight = 12.sp,
            maxLines = 1,
            style = palette.labelStyle,
            modifier = Modifier.width(22.dp),
        )
        Spacer(Modifier.width(2.dp))
        Icon(
            painter = painterResource(weatherIconRes(day.iconDay, day.textDay)),
            contentDescription = null,
            tint = weatherIconTint(day.iconDay, day.textDay, palette),
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.weight(1f))
        Text(
            "${day.tempMax}°",
            color = palette.foreground.copy(alpha = 0.92f),
            fontSize = 10.sp,
            lineHeight = 12.sp,
            style = tnumStyle(palette),
        )
        Text(
            " / ",
            color = palette.foreground.copy(alpha = 0.35f),
            fontSize = 9.sp,
            lineHeight = 12.sp,
        )
        Text(
            "${day.tempMin}°",
            color = palette.foreground.copy(alpha = 0.60f),
            fontSize = 10.sp,
            lineHeight = 12.sp,
            style = tnumStyle(palette),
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

private fun weatherIconTint(
    icon: String,
    text: String,
    palette: WallpaperPalette,
): Color {
    val code = icon.toIntOrNull()
    // 亮壁纸换一组更深的语义色，避免白/浅蓝图标糊在背景里
    val darkWallpaper = palette.foreground == Color.White
    val sunny = if (darkWallpaper) Color(0xFFFFC64D) else Color(0xFFE09A00)
    val partly = if (darkWallpaper) Color(0xFFF2F7FF) else Color(0xFF4C5864)
    val rain = if (darkWallpaper) Color(0xFF9FD0F5) else Color(0xFF2D6E9E)
    val snow = if (darkWallpaper) Color(0xFFD6ECFF) else Color(0xFF4A7A9E)
    val overcast = if (darkWallpaper) Color(0xFFDCE6F0) else Color(0xFF55606A)
    return when {
        code == 100 || code == 150 -> sunny
        code != null && code in 101..103 -> partly
        code != null && code in 300..399 -> rain
        code != null && code in 400..499 -> snow
        code != null && code in 500..515 -> overcast
        text.contains("雪") -> snow
        text.contains("雨") -> rain
        text.contains("晴") -> sunny
        else -> palette.foreground
    }
}
