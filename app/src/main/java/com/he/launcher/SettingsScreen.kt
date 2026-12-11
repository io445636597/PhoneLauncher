package com.he.launcher

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BgTop = Color(0xFF101418)
private val BgBottom = Color(0xFF1B2430)
private val Muted = Color(0xFF9AA7B4)
private val Faint = Color(0xFF66727E)
private val Accent = Color(0xFF8AB4F8)
private val Success = Color(0xFF7BD88F)
private val Danger = Color(0xFFFF8A80)

@Composable
fun SettingsScreen(controller: LauncherController, onBack: () -> Unit) {
    BackHandler(onBack = onBack)

    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var showPassword by remember { mutableStateOf(false) }
    var showIconPackDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { controller.refreshIconPacks() }

    val bindWidgetLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val id = result.data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1) ?: -1
        if (result.resultCode == Activity.RESULT_OK && id > 0) {
            controller.confirmWidget(id)
        } else {
            controller.cancelWidgetSetup(id)
            Toast.makeText(context, "未添加小组件", Toast.LENGTH_SHORT).show()
        }
    }

    val bindAgendaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val id = result.data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1) ?: -1
        if (result.resultCode == Activity.RESULT_OK && id > 0) {
            controller.confirmAgendaWidget(id)
        } else {
            controller.cancelWidgetSetup(id)
            Toast.makeText(context, "未添加日程组件", Toast.LENGTH_SHORT).show()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(BgTop, BgBottom)))
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(28.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(0x1AFFFFFF))
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Text("←", color = Color.White, fontSize = 20.sp)
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("设置", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                    Text("数据同步 · WebDAV", color = Faint, fontSize = 13.sp)
                }
            }

            Spacer(Modifier.height(22.dp))

            SettingsCard("WebDAV 服务器") {
                SettingsField(
                    label = "服务器地址",
                    value = controller.webdav.serverUrl,
                    placeholder = "https://dav.jianguoyun.com/dav/",
                    keyboardType = KeyboardType.Uri,
                    onValueChange = { controller.updateWebdav(controller.webdav.copy(serverUrl = it)) },
                )
                SettingsField(
                    label = "用户名",
                    value = controller.webdav.username,
                    placeholder = "WebDAV 账号",
                    onValueChange = { controller.updateWebdav(controller.webdav.copy(username = it)) },
                )
                SettingsField(
                    label = "密码 / 应用密码",
                    value = controller.webdav.password,
                    placeholder = "WebDAV 密码",
                    keyboardType = KeyboardType.Password,
                    visualTransformation =
                        if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailing = {
                        Text(
                            if (showPassword) "隐藏" else "显示",
                            color = Muted,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clickable { showPassword = !showPassword }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    },
                    onValueChange = { controller.updateWebdav(controller.webdav.copy(password = it)) },
                )
                SettingsField(
                    label = "远程文件路径",
                    value = controller.webdav.remotePath,
                    placeholder = "/PhoneLauncher/launcher.json",
                    onValueChange = { controller.updateWebdav(controller.webdav.copy(remotePath = it)) },
                )

                Spacer(Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (testing) return@OutlinedButton
                            testing = true
                            testResult = null
                            scope.launch {
                                val result = controller.testConnection()
                                testing = false
                                testResult = result.fold(
                                    onSuccess = { true to "连接成功" },
                                    onFailure = { false to (it.message ?: "连接失败") },
                                )
                            }
                        },
                        enabled = !testing,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (testing) "测试中…" else "测试连接", fontSize = 13.sp)
                    }
                    testResult?.let { (ok, message) ->
                        Text(message, color = if (ok) Success else Danger, fontSize = 13.sp)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            SettingsCard("同步") {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("自动同步", color = Color.White, fontSize = 15.sp)
                        Text("应用打开时按间隔自动同步", color = Faint, fontSize = 12.sp)
                    }
                    Switch(
                        checked = controller.autoSyncEnabled,
                        onCheckedChange = controller::setAutoSync,
                    )
                }

                if (controller.autoSyncEnabled) {
                    Spacer(Modifier.height(14.dp))
                    Text("同步间隔", color = Muted, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (minutes in listOf(15, 30, 60)) {
                            FilterChip(
                                selected = controller.syncIntervalMinutes == minutes,
                                onClick = { controller.setIntervalMinutes(minutes) },
                                label = {
                                    Text(
                                        if (minutes < 60) "$minutes 分钟" else "${minutes / 60} 小时",
                                        fontSize = 12.sp
                                    )
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                Button(
                    onClick = { scope.launch { controller.syncNow() } },
                    enabled = controller.syncState != SyncUiState.Syncing,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (controller.syncState == SyncUiState.Syncing) {
                        CircularProgressIndicator(
                            Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("正在同步…", fontSize = 14.sp)
                    } else {
                        Text("立即同步", fontSize = 14.sp)
                    }
                }

                Spacer(Modifier.height(10.dp))
                SyncStatusLine(controller)
            }

            Spacer(Modifier.height(12.dp))

            SettingsCard("桌面") {
                Text(
                    "长按主屏图标或文件夹可单独移除；下方按钮清空全部。",
                    color = Faint,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { controller.resetHomeLayout() },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("清空桌面", fontSize = 13.sp)
                }
            }

            Spacer(Modifier.height(12.dp))

            SettingsCard("桌面小组件") {
                if (controller.appWidgetId > 0) {
                    Text(
                        "网易云音乐 4×2 已显示在 -1 屏最下方。",
                        color = Faint,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { controller.removeWidget() },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("移除小组件", fontSize = 13.sp)
                    }
                } else {
                    Text(
                        "把网易云音乐 4×2 播放器小组件放到 -1 屏最下方。",
                        color = Faint,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            when (val setup = controller.prepareNeteaseWidget()) {
                                is WidgetSetup.Bound -> Unit
                                is WidgetSetup.NeedsApproval -> runCatching {
                                    bindWidgetLauncher.launch(setup.intent)
                                }.onFailure {
                                    controller.cancelWidgetSetup(setup.widgetId)
                                    Toast.makeText(
                                        context,
                                        "无法打开小组件授权页",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }

                                WidgetSetup.Unavailable -> Toast.makeText(
                                    context,
                                    "未找到网易云音乐小组件，请确认已安装",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("添加网易云音乐 4×2", fontSize = 13.sp)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            SettingsCard("日程组件") {
                if (controller.agendaWidgetId > 0) {
                    Text(
                        "NextTodo「日程」4×2 已显示在 -1 屏快捷条上方。",
                        color = Faint,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { controller.removeAgendaWidget() },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("移除日程组件", fontSize = 13.sp)
                    }
                } else {
                    Text(
                        "把 NextTodo 的「日程」4×2 小组件放到 -1 屏快捷条上方。",
                        color = Faint,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            when (val setup = controller.prepareAgendaWidget()) {
                                is WidgetSetup.Bound -> Unit
                                is WidgetSetup.NeedsApproval -> runCatching {
                                    bindAgendaLauncher.launch(setup.intent)
                                }.onFailure {
                                    controller.cancelWidgetSetup(setup.widgetId)
                                    Toast.makeText(
                                        context,
                                        "无法打开小组件授权页",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }

                                WidgetSetup.Unavailable -> Toast.makeText(
                                    context,
                                    "未找到 NextTodo 日程小组件，请确认已安装",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("添加日程组件", fontSize = 13.sp)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            SettingsCard("通知使用权") {
                val enabled = NotificationManagerCompat
                    .getEnabledListenerPackages(context)
                    .contains(context.packageName)
                Text(
                    if (enabled) {
                        "已开启：侧边栏显示当前未读通知数。"
                    } else {
                        "未开启：侧边栏未读数会一直是 0。"
                    },
                    color = Faint,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("打开通知使用权设置", fontSize = 13.sp)
                }
            }

            Spacer(Modifier.height(12.dp))

            SettingsCard("通知栏手势") {
                val enabled = LauncherAccessibilityService.isEnabled(context)
                Text(
                    if (enabled) {
                        "已开启：主屏下滑可展开系统通知栏。"
                    } else {
                        "未开启：主屏下滑无法展开通知栏。"
                    },
                    color = Faint,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("打开无障碍服务设置", fontSize = 13.sp)
                }
            }

            Spacer(Modifier.height(12.dp))

            SettingsCard("图标包") {
                val currentPack = controller.iconPacks
                    .firstOrNull { it.packageName == controller.iconPackPackage }?.label
                Text(
                    if (controller.iconPackPackage == null) {
                        "当前使用系统默认图标。"
                    } else {
                        "当前使用：${currentPack ?: controller.iconPackPackage}"
                    },
                    color = Faint,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        controller.refreshIconPacks()
                        showIconPackDialog = true
                    },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("选择图标包", fontSize = 13.sp)
                }
            }

            Spacer(Modifier.height(12.dp))

            SettingsCard("常用应用分类") {
                Text(
                    if (controller.usageAccessGranted) {
                        "已开启使用情况访问：常用分类基于最近 30 天使用情况。"
                    } else {
                        "开启使用情况访问后，常用/不常用分类更准确；未开启时按桌面图标和本启动器的启动记录分类。"
                    },
                    color = Faint,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { controller.openUsageAccessSettings() },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        if (controller.usageAccessGranted) "管理使用情况访问" else "开启使用情况访问",
                        fontSize = 13.sp,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            SettingsCard("关于") {
                Text("PhoneLauncher ${BuildConfig.VERSION_NAME}", color = Color.White, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Text(
                    "同步内容：桌面卡片、主屏图标布局、自动同步偏好。账号密码仅保存在本机，不会写入云端文件。",
                    color = Faint,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(4.dp))
                Text("冲突策略：按修改时间新者胜。", color = Faint, fontSize = 12.sp)
            }

            Spacer(Modifier.height(40.dp))
        }
    }

    if (showIconPackDialog) {
        AlertDialog(
            onDismissRequest = { showIconPackDialog = false },
            title = { Text("选择图标包") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    IconPackRow(
                        label = "系统默认",
                        selected = controller.iconPackPackage == null,
                        onClick = {
                            controller.setIconPack(null)
                            showIconPackDialog = false
                        },
                    )
                    controller.iconPacks.forEach { pack ->
                        IconPackRow(
                            label = pack.label,
                            selected = controller.iconPackPackage == pack.packageName,
                            onClick = {
                                controller.setIconPack(pack.packageName)
                                showIconPackDialog = false
                            },
                        )
                    }
                    if (controller.iconPacks.isEmpty()) {
                        Text("未检测到已安装的图标包", color = Faint, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showIconPackDialog = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun IconPackRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, color = Color.White, fontSize = 14.sp)
    }
}

@Composable
private fun SyncStatusLine(controller: LauncherController) {
    val fmt = remember { SimpleDateFormat("M月d日 HH:mm", Locale.getDefault()) }
    Column {
        when (val state = controller.syncState) {
            is SyncUiState.Done -> Text(
                state.message,
                color = if (state.success) Success else Danger,
                fontSize = 13.sp,
            )
            SyncUiState.Syncing -> Text("正在与云端同步…", color = Muted, fontSize = 13.sp)
            SyncUiState.Idle -> Text("尚未同步", color = Faint, fontSize = 13.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            if (controller.lastSyncAt > 0) {
                "上次同步：${fmt.format(Date(controller.lastSyncAt))}"
            } else {
                "上次同步：从未"
            },
            color = Faint,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0x14FFFFFF))
            .padding(18.dp)
    ) {
        Text(title, color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
private fun SettingsField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: @Composable (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        label = { Text(label, fontSize = 12.sp) },
        placeholder = { Text(placeholder, color = Faint, fontSize = 13.sp) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = visualTransformation,
        trailingIcon = trailing,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color(0xFFD5DEE7),
            focusedBorderColor = Accent,
            unfocusedBorderColor = Color(0x33FFFFFF),
            focusedLabelColor = Accent,
            unfocusedLabelColor = Muted,
            cursorColor = Accent,
            focusedContainerColor = Color(0x0AFFFFFF),
            unfocusedContainerColor = Color(0x0AFFFFFF),
        ),
    )
}
