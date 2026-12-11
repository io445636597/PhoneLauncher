package com.he.launcher

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * 只为主屏「下滑展开通知栏」服务。
 *
 * Android 没有给普通应用展开通知栏的公开 API（EXPAND_STATUS_BAR 是系统签名权限），
 * 唯一可靠的方式是无障碍服务的 GLOBAL_ACTION_NOTIFICATIONS。
 * 不读取窗口内容、不请求触摸探索，只执行这一个全局操作。
 */
class LauncherAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    companion object {
        @Volatile
        private var instance: LauncherAccessibilityService? = null

        /** 展开通知栏；无障碍服务未连接时返回 false。 */
        fun expandNotifications(): Boolean =
            instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) == true

        /** 用户是否已在系统设置里为该服务开启无障碍（不要求进程内已连接）。 */
        fun isEnabled(context: Context): Boolean {
            val raw = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            return raw.split(':').any { entry ->
                val name = ComponentName.unflattenFromString(entry) ?: return@any false
                name.packageName == context.packageName &&
                    name.className == LauncherAccessibilityService::class.java.name
            }
        }
    }
}
