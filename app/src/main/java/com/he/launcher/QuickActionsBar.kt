package com.he.launcher

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 玻璃条内部只用白色单色图标与白色标签，颜色全部来自背后的模糊壁纸。 */
private val BarIconTint = Color.White.copy(alpha = 0.94f)
private val BarLabelColor = Color.White.copy(alpha = 0.86f)
private val BarTextShadow = TextStyle(
    shadow = Shadow(
        color = Color.Black.copy(alpha = 0.32f),
        offset = Offset.Zero,
        blurRadius = 8f,
    )
)

private data class QuickActionSpec(
    val action: QuickAction,
    val label: String,
    val iconRes: Int,
)

private val QuickActionSpecs = listOf(
    QuickActionSpec(QuickAction.AlipayRideCode, "支付宝乘车码", R.drawable.ic_quick_bus),
    QuickActionSpec(QuickAction.WeChatPayCode, "微信付款码", R.drawable.ic_quick_barcode),
    QuickActionSpec(QuickAction.WeChatScan, "微信扫一扫", R.drawable.ic_quick_scan),
    QuickActionSpec(QuickAction.AlipayScan, "支付宝扫一扫", R.drawable.ic_quick_alipay),
)

/**
 * -1 屏底部的快捷条。
 *
 * 按 Liquid Glass 规则：玻璃本身无色，只留极薄的白→灰染色、1px 亮边与顶部镜面高光，
 * 颜色全部来自背后的模糊壁纸；面板内部不叠任何图标底、分隔线等第二层表面，
 * 四个入口靠等宽留白和图标/字重区分。图标统一剥成白色单色。
 */
@Composable
fun DashboardQuickActions(
    controller: LauncherController,
    modifier: Modifier = Modifier,
) {
    DashboardGlassPanel(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QuickActionSpecs.forEach { spec ->
                QuickActionItem(
                    spec = spec,
                    onClick = { controller.performQuickAction(spec.action) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun QuickActionItem(
    spec: QuickActionSpec,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(spec.iconRes),
            contentDescription = null,
            tint = BarIconTint,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = spec.label,
            color = BarLabelColor,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = BarTextShadow,
        )
    }
}
