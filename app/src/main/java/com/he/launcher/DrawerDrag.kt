package com.he.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.he.launcher.data.AppEntry
import com.he.launcher.data.DesktopGrid
import kotlin.math.abs

/** 从抽屉把应用拖出时的共享状态（坐标均为根容器坐标）。 */
class DrawerDragState {

    var app by mutableStateOf<AppEntry?>(null)
        private set
    var startX by mutableFloatStateOf(0f)
        private set
    var startY by mutableFloatStateOf(0f)
        private set
    var offsetX by mutableFloatStateOf(0f)
        private set
    var offsetY by mutableFloatStateOf(0f)
        private set
    var targetSlot by mutableStateOf(-1)
        private set
    var moved = false
        private set

    private var cellW = 1
    private var cellH = 1

    fun start(app: AppEntry, x: Float, y: Float, cellW: Int, cellH: Int) {
        this.app = app
        startX = x
        startY = y
        offsetX = 0f
        offsetY = 0f
        this.cellW = cellW.coerceAtLeast(1)
        this.cellH = cellH.coerceAtLeast(1)
        moved = false
        updateTarget()
    }

    fun move(dx: Float, dy: Float) {
        offsetX += dx
        offsetY += dy
        if (!moved && abs(offsetX) + abs(offsetY) > DRAG_START_PX) moved = true
        updateTarget()
    }

    private fun updateTarget() {
        val px = startX + offsetX
        val py = startY + offsetY
        val col = (px / cellW).toInt().coerceIn(0, DesktopGrid.COLS - 1)
        val row = (py / cellH).toInt().coerceIn(0, DesktopGrid.ROWS - 1)
        targetSlot = row * DesktopGrid.COLS + col
    }

    fun end() {
        app = null
        offsetX = 0f
        offsetY = 0f
        targetSlot = -1
        moved = false
    }

    private companion object {
        const val DRAG_START_PX = 24f
    }
}
