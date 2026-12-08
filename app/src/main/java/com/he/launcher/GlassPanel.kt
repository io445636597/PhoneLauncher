package com.he.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Liquid Glass 玻璃板：只负责「染色 + 镶边」，不改变背后的颜色。
 *
 * 1. 玻璃本身无色 —— 薄薄一层白→灰的染色，颜色全部来自背后的壁纸；
 * 2. 1px 亮边 + 内缘镜面高光构成抛光侧边，顶部最亮、向下淡出；
 * 3. 面板内部不再叠第二个玻璃表面，内容与边缘之间只靠 padding 分隔；
 * 4. 内容（系统小组件 / 天气数据）保留自己的文字与图标，玻璃板只做包裹和镶边。
 *
 * [frost] 是暗色雾化层，用于亮壁纸上的文字对比度（菜单/弹层档位）；
 * 纯透明玻璃板保持 0。
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 30.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
    contentPadding: PaddingValues = PaddingValues(8.dp),
    tintTop: Float = 0.10f,
    tintBottom: Float = 0.04f,
    frost: Float = 0f,
    rimAlpha: Float = 0.32f,
    contentAlignment: Alignment = Alignment.Center,
    /** 只在这块玻璃内部绘制的底图（例如局部虚化的壁纸），画在染色层下面。 */
    backdrop: (DrawScope.() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val tint = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = tintTop),
            Color.White.copy(alpha = tintBottom),
        )
    )
    Box(
        modifier = modifier
            .clip(shape)
            .then(if (backdrop != null) Modifier.drawBehind(backdrop) else Modifier)
            .background(tint)
            .background(Color.Black.copy(alpha = frost))
            .border(0.8.dp, Color.White.copy(alpha = rimAlpha), shape)
            .drawWithContent {
                drawContent()
                val stroke = 1.dp.toPx()
                val radius = cornerRadius.toPx()
                val inset = stroke / 2f
                // 顶部镜面高光：沿圆角亮起，向下逐渐淡出
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.60f),
                            Color.White.copy(alpha = 0f),
                        ),
                        startY = 0f,
                        endY = size.height * 0.45f,
                    ),
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(radius - inset),
                    style = Stroke(width = stroke),
                )
                // 底部内缘的微弱反光，避免下沿死黑
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0f),
                            Color.White.copy(alpha = 0.10f),
                        ),
                        startY = size.height * 0.55f,
                        endY = size.height,
                    ),
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(radius - inset),
                    style = Stroke(width = stroke),
                )
            }
            .padding(contentPadding),
        contentAlignment = contentAlignment,
        content = content,
    )
}
