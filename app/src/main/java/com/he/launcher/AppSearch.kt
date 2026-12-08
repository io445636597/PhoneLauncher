package com.he.launcher

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.he.launcher.data.AppEntry
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.roundToInt

private const val SEARCH_COLUMNS = 4

private val SearchMuted = Color.White.copy(alpha = 0.55f)
private val SearchLabel = Color(0xFFE6EDF5)
private val SearchLabelShadow = TextStyle(
    shadow = Shadow(
        color = Color.Black.copy(alpha = 0.34f),
        offset = Offset.Zero,
        blurRadius = 8f,
    )
)

/**
 * 应用搜索页。
 *
 * 外壳走 [DashboardGlassPanel] 的透明玻璃档，背后是随打开动画加深的模糊壁纸；
 * 只保留搜索结果：空输入时是一枚紧凑的搜索条，输入后才展开结果格子。
 * 输入框自动聚焦并拉起键盘，回车 / 右侧按钮直接启动第一候选。
 */
@Composable
fun AppSearchOverlay(
    controller: LauncherController,
    focusTick: Int,
    onClose: () -> Unit,
    onOpenDrawer: () -> Unit,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val scrimInteraction = remember { MutableInteractionSource() }
    val sheetInteraction = remember { MutableInteractionSource() }

    var query by rememberSaveable { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }

    fun dismiss() {
        keyboard?.hide()
        onClose()
    }

    BackHandler { dismiss() }

    // 主页键从外部关掉搜索页时也要收起键盘
    DisposableEffect(Unit) {
        onDispose { keyboard?.hide() }
    }

    // 打开时聚焦并拉起键盘
    LaunchedEffect(focusTick) {
        delay(120)
        focusRequester.requestFocus()
        keyboard?.show()
    }

    val trimmed = query.trim()
    val searching = trimmed.isNotEmpty()
    val results = remember(trimmed, controller.apps) {
        if (!searching) {
            emptyList()
        } else {
            controller.apps
                .filter {
                    it.label.contains(trimmed, ignoreCase = true) ||
                        it.packageName.contains(trimmed, ignoreCase = true)
                }
                .sortedWith(
                    compareByDescending<AppEntry> {
                        it.label.startsWith(trimmed, ignoreCase = true)
                    }.thenBy { it.label.lowercase() }
                )
        }
    }
    fun launch(entry: AppEntry?) {
        if (entry == null || submitting) return
        submitting = true
        if (controller.launchApp(entry)) {
            keyboard?.hide()
            onClose()
        } else {
            submitting = false
            Toast.makeText(context, "无法启动 ${entry.label}", Toast.LENGTH_SHORT).show()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val screenW = constraints.maxWidth.toFloat()
        val screenH = constraints.maxHeight.toFloat()
        val maxHeightDp = with(density) { constraints.maxHeight.toDp() }
        // 结果行数决定展开高度：空输入是同心胶囊，有结果时按行数增长，超出上限再滚动
        val rows = (results.size + SEARCH_COLUMNS - 1) / SEARCH_COLUMNS
        val desiredHeight = when {
            !searching -> 64.dp
            results.isEmpty() -> 150.dp
            else -> (98 + rows * 80 + (rows - 1) * 4).dp
        }
        val sheetHeight by animateDpAsState(
            targetValue = minOf(desiredHeight, maxHeightDp * 0.56f),
            animationSpec = tween(180),
            label = "searchSheet",
        )
        val panelLeft = with(density) { 12.dp.toPx() }
        val panelTop = WindowInsets.statusBars.getTop(density).toFloat() +
            with(density) { 10.dp.toPx() }
        // 用预先模糊好的壁纸层，在玻璃板内部按屏幕坐标裁切：
        // 板外壁纸仍然清晰，只有搜索玻璃板里是虚化的
        val frostLayer = controller.wallpaperLayers?.heavy
            ?: controller.wallpaperLayers?.medium
        val panelBackdrop: (DrawScope.() -> Unit)? = frostLayer?.let { image ->
            {
                drawPanelBackdrop(
                    image = image,
                    screenW = screenW,
                    screenH = screenH,
                    offsetX = panelLeft,
                    offsetY = panelTop,
                )
            }
        }

        Box(Modifier.fillMaxSize()) {
            // 点空白处收起；壁纸保持清晰，不压暗
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = scrimInteraction,
                        indication = null,
                        onClick = { dismiss() },
                    )
            )

            DashboardGlassPanel(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .statusBarsPadding()
                    .height(sheetHeight)
                    .clickable(
                        interactionSource = sheetInteraction,
                        indication = null,
                        onClick = {},
                    ),
                cornerRadius = 32.dp,
                contentPadding = PaddingValues(0.dp),
                contentAlignment = Alignment.TopStart,
                backdrop = panelBackdrop,
            ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(10.dp)
            ) {
                SearchField(
                    query = query,
                    onQueryChange = { query = it },
                    focusRequester = focusRequester,
                    canSubmit = results.isNotEmpty(),
                    onSubmit = { launch(results.firstOrNull()) },
                    onOpenDrawer = {
                        keyboard?.hide()
                        onOpenDrawer()
                    },
                )

                if (searching) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "搜索结果 · ${results.size}",
                        color = SearchMuted,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(4.dp))

                    if (results.isEmpty()) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "没有找到「$trimmed」",
                                color = SearchMuted,
                                fontSize = 13.sp,
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(SEARCH_COLUMNS),
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentPadding = PaddingValues(top = 2.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(items = results, key = { it.key }) { entry ->
                                SearchAppTile(
                                    controller = controller,
                                    entry = entry,
                                    onClick = { launch(entry) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/** 把整屏壁纸按 cover 方式画进玻璃板的局部坐标系，裁切后与板外壁纸对齐。 */
private fun DrawScope.drawPanelBackdrop(
    image: ImageBitmap,
    screenW: Float,
    screenH: Float,
    offsetX: Float,
    offsetY: Float,
) {
    val iw = image.width.toFloat()
    val ih = image.height.toFloat()
    if (iw <= 0f || ih <= 0f) return
    val scale = max(screenW / iw, screenH / ih)
    val dw = (iw * scale).roundToInt()
    val dh = (ih * scale).roundToInt()
    drawImage(
        image = image,
        dstOffset = IntOffset(
            ((screenW - dw) / 2f - offsetX).roundToInt(),
            ((screenH - dh) / 2f - offsetY).roundToInt(),
        ),
        dstSize = IntSize(dw, dh),
    )
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
    onOpenDrawer: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color.White.copy(alpha = 0.10f))
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onOpenDrawer,
            modifier = Modifier.size(38.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_apps_grid),
                contentDescription = "打开应用抽屉",
                tint = Color.White.copy(alpha = 0.84f),
                modifier = Modifier.size(20.dp),
            )
        }

        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { event ->
                    val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                    if (enter && event.type == KeyEventType.KeyDown) {
                        onSubmit()
                        true
                    } else {
                        false
                    }
                },
            singleLine = true,
            textStyle = TextStyle(
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Normal,
            ),
            cursorBrush = SolidColor(Color.White.copy(alpha = 0.9f)),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = { onSubmit() },
                onDone = { onSubmit() },
            ),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            "搜索应用",
                            color = SearchMuted,
                            fontSize = 16.sp,
                        )
                    }
                    innerTextField()
                }
            },
        )

        IconButton(
            onClick = onSubmit,
            enabled = canSubmit,
            modifier = Modifier.size(38.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_send),
                contentDescription = "启动第一个候选",
                tint = if (canSubmit) Color.White.copy(alpha = 0.92f)
                else Color.White.copy(alpha = 0.28f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun SearchAppTile(
    controller: LauncherController,
    entry: AppEntry,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIconView(controller, entry, 52.dp)
        Spacer(Modifier.height(3.dp))
        Text(
            text = entry.label,
            color = SearchLabel,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = SearchLabelShadow,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 1.dp),
        )
    }
}
