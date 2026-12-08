package com.he.launcher

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 抽屉位移状态：offsetPx = 0 完全展开，= heightPx 完全收起。
 *
 * 拖拽即时跟手；松手按「速度优先、位置兜底」归位——速度超过最小 fling 阈值就按方向归位，
 * 否则按位置过半判定（和原生 DrawerLayout / ViewDragHelper 一致）。
 * 归位动画 250ms quintic ease-out，也是 ViewDragHelper 的曲线。
 */
@Stable
class DrawerMotionState(private val scope: CoroutineScope) {

    var heightPx by mutableFloatStateOf(1f)
        private set
    var offsetPx by mutableFloatStateOf(1f)
        private set
    var isAnimating by mutableStateOf(false)
        private set

    private var animJob: Job? = null

    val isOpen: Boolean get() = heightPx > 1f && offsetPx <= 0.5f

    fun updateHeight(h: Float) {
        val first = heightPx <= 1f
        heightPx = h
        if (first) offsetPx = h
        if (offsetPx > h) offsetPx = h
    }

    fun progress(): Float {
        val h = heightPx
        if (h <= 1f) return 0f
        return (1f - offsetPx / h).coerceIn(0f, 1f)
    }

    fun dragBy(delta: Float) {
        val h = heightPx
        if (h <= 1f) return
        cancelAnimation()
        offsetPx = (offsetPx + delta).coerceIn(0f, h)
    }

    fun settle(velocity: Float, flingVelocityPx: Float) {
        val h = heightPx
        if (h <= 1f) return
        val target = when {
            velocity <= -flingVelocityPx -> 0f
            velocity >= flingVelocityPx -> h
            offsetPx >= h * 0.5f -> h
            else -> 0f
        }
        animateTo(target)
    }

    fun animateTo(target: Float) {
        val h = heightPx
        if (h <= 1f) {
            offsetPx = target
            return
        }
        cancelAnimation()
        val start = offsetPx.coerceIn(0f, h)
        val end = target.coerceIn(0f, h)
        if (start == end) {
            offsetPx = end
            return
        }
        lateinit var job: Job
        job = scope.launch {
            isAnimating = true
            var completed = false
            try {
                val startTime = withFrameNanos { it }
                while (true) {
                    val now = withFrameNanos { it }
                    val t = ((now - startTime) / 1_000_000f / SETTLE_MS).coerceIn(0f, 1f)
                    val u = 1f - t
                    val eased = 1f - u * u * u * u * u
                    offsetPx = start + (end - start) * eased
                    if (t >= 1f) {
                        completed = true
                        break
                    }
                }
            } finally {
                // 被拖拽/新动画打断时由 cancelAnimation 收尾，不能回写到旧目标
                if (animJob === job) {
                    if (completed) offsetPx = end
                    isAnimating = false
                    animJob = null
                }
            }
        }
        animJob = job
    }

    private fun cancelAnimation() {
        animJob?.cancel()
        animJob = null
        isAnimating = false
    }

    private companion object {
        const val SETTLE_MS = 250f
    }
}

/**
 * Nova 式方向仲裁的抽屉拖拽。
 *
 * 普通 anchoredDraggable 挂在父级、pager 挂在子级，斜向手势里子级 pager 会先吃掉
 * 横向 slop，导致「上滑多于右滑」也翻页。这里在 Initial pass 里抢先判定一次：
 * 起手位移 |dy| > |dx| 归抽屉并消费事件，否则立刻松手、整个手势完全交给 pager。
 *
 * 判定前按下超过长按时长的不抢——那是图标/应用的长按拖拽。
 */
fun Modifier.drawerDragGesture(
    state: DrawerMotionState,
    enabled: Boolean,
    flingVelocityPx: Float,
): Modifier = pointerInput(state, enabled, flingVelocityPx) {
    if (!enabled) return@pointerInput
    awaitEachGesture {
        val down: PointerInputChange =
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val downTime = down.uptimeMillis
        val tracker = VelocityTracker()
        tracker.addPosition(downTime, down.position)
        var decided = false
        var claimed = false
        var lastY = down.position.y
        val touchSlop = viewConfiguration.touchSlop
        val longPressMs = viewConfiguration.longPressTimeoutMillis

        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change: PointerInputChange =
                event.changes.firstOrNull { it.id == down.id } ?: break
            val dy = change.position.y - lastY
            lastY = change.position.y
            tracker.addPosition(change.uptimeMillis, change.position)

            if (!change.pressed) {
                if (claimed) {
                    state.settle(tracker.calculateVelocity().y, flingVelocityPx)
                }
                break
            }

            if (!decided) {
                val dx = change.position.x - down.position.x
                val dyTotal = change.position.y - down.position.y
                if (hypot(dx, dyTotal) > touchSlop) {
                    decided = true
                    val held = change.uptimeMillis - downTime > longPressMs
                    claimed = !held && abs(dyTotal) > abs(dx)
                    if (!claimed) break // 横向手势：本手势不再介入
                    // 越过 slop 的位移补给抽屉，之后事件逐帧跟手
                    val over = (abs(dyTotal) - touchSlop).coerceAtLeast(0f)
                    if (over > 0f) state.dragBy(if (dyTotal > 0f) over else -over)
                    continue
                }
            }
            if (claimed) {
                change.consume()
                if (dy != 0f) state.dragBy(dy)
            }
        }
    }
}
