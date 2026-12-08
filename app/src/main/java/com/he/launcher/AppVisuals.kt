package com.he.launcher

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Dp
import com.he.launcher.data.AppEntry

/** 统一的应用图标（异步加载 + 缓存），桌面、文件夹、拖拽浮层共用。 */
@Composable
fun AppIconView(controller: LauncherController, app: AppEntry, size: Dp) {
    // 图标包切换时重新加载（缓存 key 已包含图标包）
    var icon by remember(app.key, controller.iconPackPackage) {
        mutableStateOf(controller.cachedIcon(app))
    }
    LaunchedEffect(app.key, controller.iconPackPackage) {
        if (icon == null) icon = controller.loadIcon(app)
    }
    val bitmap: ImageBitmap? = icon
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = app.label,
            modifier = Modifier.size(size),
        )
    } else {
        Box(
            Modifier
                .size(size * 0.86f)
                .clip(RoundedCornerShape(size * 0.26f))
                .background(Color(0x1AFFFFFF))
        )
    }
}
