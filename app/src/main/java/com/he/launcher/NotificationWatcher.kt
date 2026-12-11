package com.he.launcher

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * 侧边栏「未读消息」计数。
 *
 * 只有拿到通知使用权才能看到其他应用的通知，所以这里用一个
 * NotificationListenerService 维护当前活动通知数；用户在系统设置里
 * 打开「通知使用权」后才会生效，未开启时保持 0。
 */
object UnreadNotifications {
    var count by mutableIntStateOf(0)
}

/**
 * 统计未读通知：排除常驻通知（音乐、下载等）和分组汇总，
 * 剩下的就是状态栏上能看到的那几条。
 */
class LauncherNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        refresh()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refresh()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refresh()
    }

    override fun onListenerDisconnected() {
        UnreadNotifications.count = 0
    }

    private fun refresh() {
        // 未授权时读 activeNotifications 会抛 SecurityException
        val list = runCatching { activeNotifications }.getOrNull() ?: return
        UnreadNotifications.count = list.count { sbn ->
            !sbn.isOngoing &&
                (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
        }
    }
}
