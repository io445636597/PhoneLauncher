package com.he.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.he.launcher.data.DesktopGrid
import com.he.launcher.data.HomeItem
import kotlin.math.abs
import kotlin.math.roundToInt

private val ItemLabelColor = Color(0xFFE6EDF5)
private val HintColor = Color(0xFF66727E)
private val DangerColor = Color(0xFFFF8A80)

/** 壁纸不再压暗 / 模糊后，靠柔和投影保证白字在亮壁纸上的可读性。 */
private val TextShadow = Shadow(
    color = Color.Black.copy(alpha = 0.45f),
    offset = Offset.Zero,
    blurRadius = 12f,
)
private val LabelStyle = TextStyle(shadow = TextShadow)

@Composable
fun DesktopPage(
    controller: LauncherController,
    cellW: Int,
    cellH: Int,
    topInsetPx: Int,
    onOpenFolder: (String) -> Unit,
) {
    val page = controller.homePage
    val dragState = remember { DragState() }
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val cellWdp = with(density) { cellW.toDp() }
    val cellHdp = with(density) { cellH.toDp() }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(with(density) { topInsetPx.toDp() })
                .padding(horizontal = 20.dp, vertical = 4.dp),
        ) {
            TopClock(Modifier.fillMaxSize())
        }

        page.forEachIndexed { slot, item ->
            if (item != null) {
                DesktopCell(
                    controller = controller,
                    item = item,
                    slot = slot,
                    cellW = cellW,
                    cellH = cellH,
                    topInsetPx = topInsetPx,
                    dragState = dragState,
                    haptics = haptics,
                    onClick = {
                        when (item) {
                            is HomeItem.Shortcut -> controller.launchApp(item.app)
                            is HomeItem.Folder -> onOpenFolder(item.id)
                        }
                    },
                )
            }
        }

        // 目标格高亮：位置与透明度在布局/绘制阶段读取，拖拽过程不触发重组
        Box(
            Modifier
                .offset {
                    val slot = dragState.targetSlot
                    if (slot < 0) IntOffset.Zero
                    else IntOffset(
                        (slot % DesktopGrid.COLS) * cellW,
                        (slot / DesktopGrid.COLS) * cellH + topInsetPx,
                    )
                }
                .size(cellWdp, cellHdp)
                .graphicsLayer {
                    val slot = dragState.targetSlot
                    alpha = if (slot >= 0 && slot != dragState.fromSlot) 0.9f else 0f
                }
                .padding(6.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0x1FFFFFFF))
        )

        val draggedItem = dragState.item
        if (draggedItem != null) {
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (dragState.fromSlot % DesktopGrid.COLS) * cellW +
                                dragState.offsetX.roundToInt(),
                            (dragState.fromSlot / DesktopGrid.COLS) * cellH +
                                dragState.offsetY.roundToInt() + topInsetPx,
                        )
                    }
                    .size(cellWdp, cellHdp)
                    .graphicsLayer {
                        scaleX = 1.08f
                        scaleY = 1.08f
                        alpha = 0.95f
                    }
                    .padding(4.dp)
            ) {
                DesktopItemVisual(controller, draggedItem)
            }
        }
    }
}

@Composable
private fun DesktopCell(
    controller: LauncherController,
    item: HomeItem,
    slot: Int,
    cellW: Int,
    cellH: Int,
    topInsetPx: Int,
    dragState: DragState,
    haptics: HapticFeedback,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    val menuThreshold = with(density) { 10.dp.toPx() }
    // 长按开始时禁用点击检测，避免点击处理器消费 UP 把拖拽取消
    var longPressed by remember { mutableStateOf(false) }
    // 长按后不移动直接松手 => 弹出菜单；移动则照常拖拽
    var menuOpen by remember { mutableStateOf(false) }

    Box(
        Modifier
            .offset {
                IntOffset(
                    (slot % DesktopGrid.COLS) * cellW,
                    (slot / DesktopGrid.COLS) * cellH + topInsetPx,
                )
            }
            .size(with(density) { cellW.toDp() }, with(density) { cellH.toDp() })
            .graphicsLayer {
                alpha = if (dragState.fromSlot == slot) 0f else 1f
            }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .pointerInput(item.key) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            longPressed = true
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            dragState.start(slot, item)
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            dragState.dragBy(amount.x, amount.y, cellW, cellH)
                        },
                        onDragEnd = {
                            val moved = dragState.movedDistance
                            val target = dragState.targetSlot
                            dragState.end()
                            if (moved < menuThreshold) {
                                menuOpen = true
                            } else if (target >= 0) {
                                controller.dropItem(slot, target)
                            }
                            longPressed = false
                        },
                        onDragCancel = {
                            dragState.end()
                            longPressed = false
                        },
                    )
                }
                .pointerInput(item.key, longPressed) {
                    if (!longPressed) {
                        detectTapGestures(onTap = { onClick() })
                    }
                }
                .padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            DesktopItemVisual(controller, item)
        }

        if (menuOpen) {
            DropdownMenu(expanded = true, onDismissRequest = { menuOpen = false }) {
                when (item) {
                    is HomeItem.Shortcut -> {
                        DropdownMenuItem(
                            text = { Text("应用信息", fontSize = 14.sp) },
                            onClick = {
                                menuOpen = false
                                controller.openAppInfo(item.app)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("从桌面移除", color = DangerColor, fontSize = 14.sp) },
                            onClick = {
                                menuOpen = false
                                controller.removeAt(slot)
                            },
                        )
                    }

                    is HomeItem.Folder -> DropdownMenuItem(
                        text = { Text("删除文件夹", color = DangerColor, fontSize = 14.sp) },
                        onClick = {
                            menuOpen = false
                            controller.removeAt(slot)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopItemVisual(controller: LauncherController, item: HomeItem) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        when (item) {
            is HomeItem.Shortcut -> AppIconView(controller, item.app, 52.dp)
            is HomeItem.Folder -> FolderIcon(controller, item, 52.dp)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = when (item) {
                is HomeItem.Shortcut -> item.app.label
                is HomeItem.Folder -> item.name
            },
            color = ItemLabelColor,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = LabelStyle,
        )
    }
}

@Composable
private fun FolderIcon(controller: LauncherController, folder: HomeItem.Folder, size: Dp) {
    val inner = size * 0.38f
    val gap = size * 0.04f
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(Color(0x22FFFFFF))
            .padding(size * 0.08f),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                FolderChild(controller, folder.children.getOrNull(0), inner)
                FolderChild(controller, folder.children.getOrNull(1), inner)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                FolderChild(controller, folder.children.getOrNull(2), inner)
                FolderChild(controller, folder.children.getOrNull(3), inner)
            }
        }
    }
}

@Composable
private fun FolderChild(controller: LauncherController, app: com.he.launcher.data.AppEntry?, size: Dp) {
    if (app == null) {
        Box(Modifier.size(size))
    } else {
        AppIconView(controller, app, size)
    }
}

@Composable
fun FolderDialog(
    controller: LauncherController,
    folder: HomeItem.Folder,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val scrimInteraction = remember { MutableInteractionSource() }
    val cardInteraction = remember { MutableInteractionSource() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xB3000000))
            .clickable(
                interactionSource = scrimInteraction,
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 360.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF1B2430))
                .clickable(
                    interactionSource = cardInteraction,
                    indication = null,
                    onClick = {},
                )
                .padding(20.dp),
        ) {
            Text(
                folder.name,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(16.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.heightIn(max = 420.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items = folder.children, key = { it.key }) { app ->
                    var menuOpen by remember(app.key) { mutableStateOf(false) }
                    Box(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .pointerInput(app.key) {
                                    detectTapGestures(
                                        onTap = { if (controller.launchApp(app)) onDismiss() },
                                        onLongPress = { menuOpen = true },
                                    )
                                }
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AppIconView(controller, app, 52.dp)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                app.label,
                                color = ItemLabelColor,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                style = LabelStyle,
                            )
                        }

                        if (menuOpen) {
                            DropdownMenu(expanded = true, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("应用信息", fontSize = 14.sp) },
                                    onClick = {
                                        menuOpen = false
                                        controller.openAppInfo(app)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("移出文件夹", color = DangerColor, fontSize = 14.sp) },
                                    onClick = {
                                        menuOpen = false
                                        controller.removeFromFolder(folder.id, app.key)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 主屏拖拽状态。位移/目标格只在布局与绘制阶段读取，手指移动不会触发页面重组。
 */
private class DragState {
    var fromSlot by mutableStateOf(-1)
    var item by mutableStateOf<HomeItem?>(null)
    var offsetX by mutableFloatStateOf(0f)
    var offsetY by mutableFloatStateOf(0f)
    var targetSlot by mutableStateOf(-1)

    /** 累计手指位移，用于区分「长按不动」和「长按拖拽」。 */
    var movedDistance by mutableFloatStateOf(0f)
        private set

    fun start(slot: Int, item: HomeItem) {
        fromSlot = slot
        this.item = item
        offsetX = 0f
        offsetY = 0f
        targetSlot = slot
        movedDistance = 0f
    }

    fun dragBy(dx: Float, dy: Float, cellW: Int, cellH: Int) {
        movedDistance += abs(dx) + abs(dy)
        offsetX += dx
        offsetY += dy
        val col = ((fromSlot % DesktopGrid.COLS) * cellW + cellW / 2f + offsetX) / cellW
        val row = ((fromSlot / DesktopGrid.COLS) * cellH + cellH / 2f + offsetY) / cellH
        val c = col.toInt().coerceIn(0, DesktopGrid.COLS - 1)
        val r = row.toInt().coerceIn(0, DesktopGrid.ROWS - 1)
        targetSlot = r * DesktopGrid.COLS + c
    }

    fun end() {
        fromSlot = -1
        item = null
        offsetX = 0f
        offsetY = 0f
        targetSlot = -1
        movedDistance = 0f
    }
}
