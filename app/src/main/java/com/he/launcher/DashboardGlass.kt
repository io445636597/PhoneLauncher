package com.he.launcher

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * -1 屏统一的透明玻璃档，按 liquid-glass skill 的规则取值：
 *
 * - 玻璃无色：只有极薄的白→灰染色（0.08 → 0.03），颜色全部来自背后的模糊壁纸；
 * - 一层玻璃：镶边、顶部镜面高光和底部内缘反光由 [GlassPanel] 一次画完；
 * - 子项不画自己的表面：内容区里不再叠图标底、分隔线或第二层圆角。
 *
 * 新增 -1 屏卡片/横条时直接用 [DashboardGlassPanel]，不要各自重传染色参数。
 */
object DashboardGlass {
    val CornerRadius = 30.dp
    const val TintTop = 0.08f
    const val TintBottom = 0.03f
    const val Frost = 0f
    const val RimAlpha = 0.30f
}

@Composable
fun DashboardGlassPanel(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = DashboardGlass.CornerRadius,
    contentPadding: PaddingValues = PaddingValues(8.dp),
    contentAlignment: Alignment = Alignment.Center,
    backdrop: (DrawScope.() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    GlassPanel(
        modifier = modifier,
        cornerRadius = cornerRadius,
        contentPadding = contentPadding,
        tintTop = DashboardGlass.TintTop,
        tintBottom = DashboardGlass.TintBottom,
        frost = DashboardGlass.Frost,
        rimAlpha = DashboardGlass.RimAlpha,
        contentAlignment = contentAlignment,
        backdrop = backdrop,
        content = content,
    )
}
