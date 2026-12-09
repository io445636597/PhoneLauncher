package com.he.launcher

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle

/**
 * 壁纸明暗对应的前景色：暗壁纸用白字，亮壁纸用黑字。
 *
 * 只作用于直接铺在壁纸上的内容（时钟、天气卡、快捷条、桌面图标名、抽屉）；
 * 设置页、搜索页、文件夹弹层自带深色底，继续用各自的固定配色。
 * 系统小组件（日程 / 音乐）是别的 App 的 RemoteViews，启动器改不了它们的字色。
 */
data class WallpaperPalette(
    val foreground: Color,
    val muted: Color,
    val faint: Color,
    val icon: Color,
    val shadowColor: Color,
) {
    /** 白字配黑影，黑字配白影，保证中间调壁纸上也能看清。 */
    val labelStyle: TextStyle
        get() = TextStyle(shadow = Shadow(shadowColor, Offset.Zero, 8f))

    val clockShadow: Shadow
        get() = Shadow(shadowColor, Offset.Zero, 20f)
}

private val OnDarkWallpaper = WallpaperPalette(
    foreground = Color.White,
    muted = Color(0xFF9AA7B4),
    faint = Color(0xFF66727E),
    icon = Color.White.copy(alpha = 0.94f),
    shadowColor = Color.Black.copy(alpha = 0.34f),
)

private val OnLightWallpaper = WallpaperPalette(
    foreground = Color(0xFF101418),
    muted = Color(0xFF454E57),
    faint = Color(0xFF5F6A74),
    icon = Color(0xFF101418).copy(alpha = 0.88f),
    shadowColor = Color.White.copy(alpha = 0.55f),
)

val LocalWallpaperPalette = staticCompositionLocalOf { OnDarkWallpaper }

fun wallpaperPalette(darkWallpaper: Boolean): WallpaperPalette =
    if (darkWallpaper) OnDarkWallpaper else OnLightWallpaper
