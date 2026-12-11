package com.he.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.compose.runtime.Composable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 右侧边栏宽度占屏幕宽度的比例。
 *
 * 示例图 464px 宽，主页面右缘在 361px，露出 103px：103 / 464 ≈ 0.222。
 */
const val SIDE_PANEL_WIDTH_RATIO = 0.222f

/**
 * 从壁纸整体平均色取侧边栏底色。
 *
 * 示例图里壁纸平均色约 RGB(76,90,96)，侧栏实心色约 RGB(56,79,91)：
 * 色相相同，饱和度高约 1.8 倍、亮度略低。也就是「比壁纸更纯一点的同色」，
 * 而不是固定深灰。亮壁纸时把亮度压到 0.65 以内，避免白字完全看不清。
 */
fun sidePanelColor(wallpaperAverage: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(wallpaperAverage.toArgb(), hsv)
    hsv[1] = (hsv[1] * 1.7f).coerceIn(0f, 0.75f)
    hsv[2] = (hsv[2] * 0.92f).coerceIn(0.10f, 0.65f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/**
 * 侧边栏位移状态：progress = 0 收起，= 1 完全露出。
 *
 * 拖拽即时跟手；松手「速度优先、位置兜底」，和抽屉保持一致：
 * 速度超过最小 fling 阈值按方向归位，否则按过半判定。
 */
@Stable
class SidePanelMotionState(private val scope: CoroutineScope) {

    var widthPx by mutableFloatStateOf(1f)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var isAnimating by mutableStateOf(false)
        private set

    private var animJob: Job? = null

    val isOpen: Boolean get() = widthPx > 1f && progress >= 0.999f

    fun updateWidth(px: Float) {
        widthPx = px.coerceAtLeast(1f)
    }

    fun dragTo(p: Float) {
        cancelAnimation()
        progress = p.coerceIn(0f, 1f)
    }

    fun settle(velocityX: Float, flingVelocityPx: Float) {
        val target = when {
            velocityX <= -flingVelocityPx -> 1f
            velocityX >= flingVelocityPx -> 0f
            progress >= 0.5f -> 1f
            else -> 0f
        }
        animateTo(target)
    }

    fun animateTo(target: Float) {
        val end = target.coerceIn(0f, 1f)
        val start = progress
        if (start == end) return
        cancelAnimation()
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
                    progress = start + (end - start) * (1f - u * u * u * u * u)
                    if (t >= 1f) {
                        completed = true
                        break
                    }
                }
            } finally {
                if (animJob === job) {
                    if (completed) progress = end
                    isAnimating = false
                    animJob = null
                }
            }
        }
        animJob = job
    }

    /** 立即收起，不做动画（切屏、拉抽屉、进搜索时用）。 */
    fun snapTo(target: Float) {
        cancelAnimation()
        progress = target.coerceIn(0f, 1f)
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
 * 主页面左滑露出右侧边栏 / 右滑收起。
 *
 * 只接管横向手势：收起状态下向右滑留给 pager（回 -1 屏）；
 * 横向左滑（或边栏已露出时的任意横滑）在 Initial pass 抢占并消费，
 * 越过 slop 的位移直接补给 progress，之后逐帧跟手。竖向手势一律不碰，
 * 交给上滑抽屉。
 */
fun Modifier.sidePanelDragGesture(
    state: SidePanelMotionState,
    enabled: Boolean,
    flingVelocityPx: Float,
): Modifier = pointerInput(state, enabled, flingVelocityPx) {
    if (!enabled) return@pointerInput
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        // 从露出的侧边栏上开始的手势直接忽略：侧边栏自身不继承主页面任何手势
        val revealed = state.progress * state.widthPx
        if (down.position.x >= size.width - revealed) return@awaitEachGesture
        val downTime = down.uptimeMillis
        val tracker = VelocityTracker()
        tracker.addPosition(downTime, down.position)
        var decided = false
        var claimed = false
        var startProgress = 0f
        var lastX = down.position.x
        val touchSlop = viewConfiguration.touchSlop
        val longPressMs = viewConfiguration.longPressTimeoutMillis

        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            tracker.addPosition(change.uptimeMillis, change.position)

            if (!change.pressed) {
                if (claimed) {
                    state.settle(tracker.calculateVelocity().x, flingVelocityPx)
                }
                break
            }

            if (!decided) {
                val dxTotal = change.position.x - down.position.x
                val dyTotal = change.position.y - down.position.y
                if (hypot(dxTotal, dyTotal) > touchSlop) {
                    decided = true
                    val held = change.uptimeMillis - downTime > longPressMs
                    val horizontal = abs(dxTotal) > abs(dyTotal)
                    val p = state.progress
                    // 收起时只抢左滑；已经露出一部分就接管两个方向
                    claimed = !held && horizontal && (p > 0f || dxTotal < 0f)
                    if (!claimed) break
                    startProgress = p
                    val over = (abs(dxTotal) - touchSlop).coerceAtLeast(0f)
                    val dir = if (dxTotal < 0f) -1f else 1f
                    state.dragTo(startProgress - dir * over / state.widthPx)
                    lastX = change.position.x
                    continue
                }
            }

            if (claimed) {
                change.consume()
                val dx = change.position.x - lastX
                lastX = change.position.x
                if (dx != 0f) state.dragTo(state.progress - dx / state.widthPx)
            }
        }
    }
}

/**
 * 边栏完全展开后盖在主页面上的一层透明点击区：点主页面收起边栏。
 *
 * 它和 [SidePanelReveal] 一样只在自己的组合函数里读 progress，
 * 不会让根节点跟着拖动逐帧重组。
 */
@Composable
fun SidePanelScrim(
    state: SidePanelMotionState,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.isOpen) return
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .fillMaxHeight()
            .fillMaxWidth(1f - SIDE_PANEL_WIDTH_RATIO)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClose,
            )
    )
}

/**
 * 侧边栏露出的部分：固定在屏幕右侧、随 progress 从右往左揭开。
 *
 * 主页面在本层之上向左平移；本层覆盖的宽度正好是露出宽度，
 * 所以视觉上就是「主页面下面的一层被拉出来」。
 * 左缘画一条渐变阴影 + 1px 高光，模拟主页面的高度差。
 */
@Composable
fun SidePanelReveal(
    state: SidePanelMotionState,
    panelWidthPx: Float,
    color: Color,
    controller: LauncherController,
    modifier: Modifier = Modifier,
) {
    // 只在本组合函数内读 progress：拖动时仅这条侧栏重组，不带着整个启动器根节点重组
    val progress = state.progress
    val density = LocalDensity.current
    val revealPx = panelWidthPx * progress
    if (revealPx < 0.5f) return
    val revealDp = with(density) { revealPx.toDp() }
    val panelDp = with(density) { panelWidthPx.toDp() }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(revealDp)
            .clipToBounds()
    ) {
        // 侧栏本体固定宽度、贴右对齐：左移的主页面只会逐段露出它
        Box(
            Modifier
                .fillMaxHeight()
                .width(panelDp)
                .align(Alignment.CenterEnd)
                .background(color)
        )
        // 极轻的纵向明暗，避免整块纯色显得死板
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.05f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.05f),
                        )
                    )
                )
        )
        // 主页面边缘投射到侧栏上的阴影：越靠近页面越暗
        Box(
            Modifier
                .fillMaxHeight()
                .width(14.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.38f),
                            Color.Black.copy(alpha = 0.14f),
                            Color.Transparent,
                        )
                    )
                )
        )
        // 玻璃边缘的 1px 高光
        Box(
            Modifier
                .fillMaxHeight()
                .width(1.dp)
                .background(Color.White.copy(alpha = 0.10f))
        )

        // 触摸拦截层：在内容之下吃掉空白区域的触摸，避免漏给下面的主页面/pager/抽屉。
        // 内容里的图标按钮在这一层之上，自己的点击照常生效。
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial).changes.forEach {
                                it.consume()
                            }
                        }
                    }
                }
        )

        // 内容：时钟 + 电量/未读消息 + 底部快捷方式。
        // 必须用 requiredWidth：展开过程中外层宽度小于整块面板，
        // 普通 width 会被约束压小，图标会跟着“居中于当前可见宽度”滑动；
        // 固定成整块面板宽后，内容位置不动，只随页面左移被逐渐揭开（和时钟一致）。
        Box(
            Modifier
                .fillMaxHeight()
                .requiredWidth(panelDp)
                .align(Alignment.CenterEnd)
        ) {
            SidePanelContent(controller = controller, panelWidthDp = panelDp)
        }
    }
}

/**
 * 侧栏内容复刻：时钟、电量、未读消息。
 *
 * 示例里这组内容整体顺时针转了 90°——正常横排的
 * 「时钟 | （电量行 / 未读消息）」转完后就是数字横躺、从上往下读的效果。
 * 整组紧贴状态栏电量下方，右侧留白约 12% 面板宽。
 */
@Composable
private fun SidePanelContent(
    controller: LauncherController,
    panelWidthDp: androidx.compose.ui.unit.Dp,
) {
    val context = LocalContext.current

    // 时间：对齐到下一个整分再刷新，秒数变化不触发重组
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L)
        }
    }
    val timeText = remember(now) {
        SimpleDateFormat("HH:mm", Locale.US).format(Date(now))
    }

    // 电量：ACTION_BATTERY_CHANGED 是粘性广播，注册时立刻带回当前值
    var batteryPercent by remember {
        mutableIntStateOf(
            context.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 0
        )
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                if (level >= 0 && scale > 0) {
                    batteryPercent = (level * 100f / scale).roundToInt()
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    // 未读通知数由 LauncherNotificationListener 维护（需开启通知使用权）
    val unread = UnreadNotifications.count

    Column(
        modifier = Modifier
            .fillMaxSize()
            // 整组内容紧贴状态栏电量下方；快捷方式置于最底部，避开手势条
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(top = 8.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.End,
    ) {
            Box(Modifier.padding(end = panelWidthDp * 0.12f)) {
            RotateClockwise {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = timeText,
                        color = Color.White,
                        fontSize = 48.sp,
                        fontWeight = FontWeight.Light,
                        letterSpacing = 3.sp,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BatteryPictogram(Color.White)
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "$batteryPercent%",
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Light,
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "您有${unread}条未读消息",
                            color = Color.White.copy(alpha = 0.70f),
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
            }

            Spacer(Modifier.weight(1f))

            // 底部快捷方式：从上往下依次
            // 支付宝 / NextTodo / 记账鸭 / 阅读R / 拼多多 / 菜鸟驿站 / 微信 / Nullgram / QQ，
            // 图标不旋转、水平居中
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SideShortcutIcon(R.drawable.ic_side_alipay, "支付宝") {
                    controller.openApp(LauncherController.ALIPAY_PACKAGE)
                }
                SideShortcutIcon(R.drawable.ic_side_quickadd, "快捷添加") {
                    controller.openNextTodoQuickAdd()
                }
                SideShortcutIcon(R.drawable.ic_side_duck, "快捷记账") {
                    controller.openDuckQuickBill()
                }
                SideShortcutIcon(R.drawable.ic_side_read, "最近阅读") {
                    controller.openLegadoLastRead()
                }
                SideShortcutIcon(R.drawable.ic_side_pinduoduo, "拼多多") {
                    controller.openApp(LauncherController.PINDUODUO_PACKAGE)
                }
                // 复刻淘宝「万能组件」（我的驿站）的点击事件：直接进菜鸟驿站
                SideShortcutIcon(R.drawable.ic_side_taobao, "淘宝万能组件") {
                    controller.openTaobaoStation()
                }
                SideShortcutIcon(R.drawable.ic_side_wechat, "微信") {
                    controller.openApp(LauncherController.WECHAT_PACKAGE)
                }
                SideShortcutIcon(R.drawable.ic_side_telegram, "Nullgram") {
                    controller.openApp(LauncherController.NULLGRAM_PACKAGE)
                }
                SideShortcutIcon(R.drawable.ic_side_qq, "QQ") {
                    controller.openApp(LauncherController.QQ_PACKAGE)
                }
            }
        }
}

/** 侧栏底部快捷图标：46dp 触控区，白色单色。 */
@Composable
private fun SideShortcutIcon(
    @DrawableRes res: Int,
    label: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .sideShortcutTap(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(res),
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(33.dp),
        )
    }
}

/**
 * 图标点击在 Initial pass 自己判定：侧栏里有一层拦截触摸的透明层，
 * 走普通 clickable 的 Main pass 会先看到已被消费的事件，点不动。
 * 这里按下不要求未被消费，只要抬手时位移不超过 slop 就算点击。
 */
private fun Modifier.sideShortcutTap(onClick: () -> Unit): Modifier = pointerInput(onClick) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val slop = viewConfiguration.touchSlop
        var moved = false
        var released = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if ((change.position - down.position).getDistance() > slop) moved = true
            if (!change.pressed) {
                released = true
                break
            }
        }
        if (released && !moved) onClick()
    }
}

/** 把内容顺时针旋转 90°，并把布局尺寸换成旋转后的尺寸（宽高互换）。 */
@Composable
private fun RotateClockwise(content: @Composable () -> Unit) {
    Layout(content = content) { measurables, _ ->
        val child = measurables.first().measure(Constraints())
        val w = child.height
        val h = child.width
        layout(w, h) {
            child.placeWithLayer(
                x = (w - child.width) / 2,
                y = (h - child.height) / 2,
            ) {
                rotationZ = 90f
            }
        }
    }
}

/** 竖向小电池图标：顶部正极帽 + 实心身体。 */
@Composable
private fun BatteryPictogram(color: Color) {
    Canvas(Modifier.size(width = 9.dp, height = 17.dp)) {
        val capW = size.width * 0.42f
        val capH = size.height * 0.07f
        val bodyTop = capH + size.height * 0.03f
        drawRoundRect(
            color = color,
            topLeft = Offset((size.width - capW) / 2f, 0f),
            size = Size(capW, capH),
            cornerRadius = CornerRadius(capH / 2f),
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(0f, bodyTop),
            size = Size(size.width, size.height - bodyTop),
            cornerRadius = CornerRadius(size.width * 0.30f),
        )
    }
}
