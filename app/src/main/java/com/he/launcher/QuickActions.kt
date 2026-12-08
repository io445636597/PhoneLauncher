package com.he.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri

/** -1 屏白色快捷条上的四个动作。 */
enum class QuickAction {
    AlipayRideCode,
    WeChatPayCode,
    WeChatScan,
    AlipayScan,
}

/** 快捷动作的落地结果：直达功能页 / 只打开了 App / 没装 App。 */
sealed interface QuickActionOutcome {
    data object Opened : QuickActionOutcome
    data class OpenedAppOnly(val hint: String) : QuickActionOutcome
    data class AppMissing(val appName: String) : QuickActionOutcome
}

/**
 * 微信 / 支付宝的快捷入口。
 *
 * 两家都没有稳定的公开深链，因此每个动作按「最具体的入口 → 次选 → 只打开 App」
 * 依次尝试；任何一跳抛 SecurityException / ActivityNotFoundException 就继续下一个。
 * 最终只打开了 App 时，由 UI 用 Toast 告诉用户手动进入功能页。
 */
object QuickActions {
    private const val WECHAT_PACKAGE = "com.tencent.mm"
    private const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"

    fun launch(context: Context, action: QuickAction): QuickActionOutcome {
        return when (action) {
            QuickAction.AlipayRideCode -> resolve(
                context = context,
                candidates = {
                    listOf(
                        // 支付宝「出行」乘车码；saId 是支付宝内部服务编号
                        scheme("alipays://platformapi/startapp?saId=200011235", ALIPAY_PACKAGE),
                        scheme("alipays://platformapi/startapp?appId=200011235", ALIPAY_PACKAGE),
                    )
                },
                appPackage = ALIPAY_PACKAGE,
                appName = "支付宝",
                hint = "已打开支付宝，请点击首页「出行」进入乘车码",
            )

            QuickAction.WeChatPayCode -> resolve(
                context = context,
                candidates = {
                    listOf(
                        bizShortcut(
                            "android-app://com.tencent.mm/#Intent;action=com.tencent.mm.action.BIZSHORTCUT;" +
                                "launchFlags=0x4000000;S.LauncherUI.Shortcut.LaunchType=launch_type_offline_wallet;end",
                        ),
                        component(WECHAT_PACKAGE, "com.tencent.mm.plugin.offline.ui.WalletOfflineCoinPurseUI"),
                        scheme("weixin://paycode", WECHAT_PACKAGE),
                    )
                },
                appPackage = WECHAT_PACKAGE,
                appName = "微信",
                hint = "已打开微信，请点击「我 → 服务 → 收付款」",
            )

            QuickAction.WeChatScan -> resolve(
                context = context,
                candidates = {
                    listOf(
                        bizShortcut(
                            "android-app://com.tencent.mm/#Intent;action=com.tencent.mm.action.BIZSHORTCUT;" +
                                "launchFlags=0x4000000;B.LauncherUI.From.Scaner.Shortcut=true;end",
                        ),
                        scheme("weixin://scanqrcode", WECHAT_PACKAGE),
                        Intent(Intent.ACTION_VIEW)
                            .setComponent(ComponentName(WECHAT_PACKAGE, "com.tencent.mm.ui.LauncherUI"))
                            .putExtra("LauncherUI.From.Scaner.Shortcut", true),
                    )
                },
                appPackage = WECHAT_PACKAGE,
                appName = "微信",
                hint = "已打开微信，请点击右上角「+ → 扫一扫」",
            )

            QuickAction.AlipayScan -> resolve(
                context = context,
                candidates = {
                    listOf(
                        scheme("alipays://platformapi/startapp?appId=10000007", ALIPAY_PACKAGE),
                    )
                },
                appPackage = ALIPAY_PACKAGE,
                appName = "支付宝",
                hint = "已打开支付宝，请点击首页「扫一扫」",
            )
        }
    }

    private fun resolve(
        context: Context,
        candidates: () -> List<Intent>,
        appPackage: String,
        appName: String,
        hint: String,
    ): QuickActionOutcome {
        val list = runCatching { candidates() }.getOrDefault(emptyList())
        if (tryLaunch(context, list)) return QuickActionOutcome.Opened
        return if (launchMain(context, appPackage)) {
            QuickActionOutcome.OpenedAppOnly(hint)
        } else {
            QuickActionOutcome.AppMissing(appName)
        }
    }

    private fun tryLaunch(context: Context, candidates: List<Intent>): Boolean {
        for (intent in candidates) {
            val launched = runCatching {
                val candidate = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (candidate.resolveActivity(context.packageManager) == null) return@runCatching false
                context.startActivity(candidate)
                true
            }.getOrDefault(false)
            if (launched) return true
        }
        return false
    }

    private fun launchMain(context: Context, packageName: String): Boolean = runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return@runCatching false
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    private fun scheme(uri: String, packageName: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(packageName)

    private fun component(packageName: String, className: String): Intent =
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(packageName, className))

    private fun bizShortcut(uri: String): Intent =
        Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).setPackage(WECHAT_PACKAGE)
}
