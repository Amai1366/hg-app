package com.hebeu.jw.parcel.ui

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.hebeu.jw.parcel.ParcelNotificationService
import com.hebeu.jw.parcel.PickupDestination

internal fun Context.listener() = ComponentName(this, ParcelNotificationService::class.java)

internal fun Context.hasAccess() = runCatching {
    if (Build.VERSION.SDK_INT >= 27) {
        getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(listener())
    } else {
        packageName in androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(this)
    }
}.getOrDefault(false)

internal fun Context.tryLaunch(intent: Intent) = runCatching { startActivity(intent) }.isSuccess

internal fun Context.accessSettings(): Boolean {
    if (Build.VERSION.SDK_INT >= 30 && tryLaunch(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener().flattenToString())
        )
    ) return true
    return tryLaunch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
}

// 仅打开固定的应用页面，地址参考 PickTool 的 Destination 清单。绝不拼接通知或用户输入。
internal class ParcelLink(val destination: PickupDestination, val web: String, val pkg: String = "", val app: String = "") {
    fun openVia(context: Context): String? {
        if (pkg.isNotEmpty() && context.tryLaunch(Intent(Intent.ACTION_VIEW, Uri.parse(app)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
            return destination.platform?.label ?: destination.label
        }
        return if (context.tryLaunch(Intent(Intent.ACTION_VIEW, Uri.parse(web)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) "网页" else null
    }
}

private const val TAOBAO = "https://pages-fast.m.taobao.com/wow/z/uniapp/1100333/last-mile-fe/m-end-school-tab/home"
internal val parcelLinks = listOf(
    ParcelLink(PickupDestination.CAINIAO, "https://market.m.taobao.com/app/cn-yz/multi-activity/authCode.html?bizEntry=ALIPAY_GUOGUO",
        "com.cainiao.wireless", "cainiao://desktop/station_code"),
    ParcelLink(PickupDestination.TAOBAO, TAOBAO, "com.taobao.taobao", "taobao://m.taobao.com/tbopen/index.html?h5Url=" + Uri.encode(TAOBAO)),
    ParcelLink(PickupDestination.PINDUODUO, "https://m.pinduoduo.net/mdkd/package?entry_source=18",
        "com.xunmeng.pinduoduo", "pinduoduo://com.xunmeng.pinduoduo/mdkd/package"),
    ParcelLink(PickupDestination.JD, "https://order.jd.com/center/list.action", "com.jingdong.app.mall",
        "openjd://virtual?params=" + Uri.encode("""{"category":"jump","des":"orderlist"}""")),
    ParcelLink(PickupDestination.DOUYIN, "https://www.douyin.com/", "com.ss.android.ugc.aweme", "snssdk1128://mall/xtab"),
    ParcelLink(PickupDestination.WEIKUAIDI, "https://m.kuaidihelp.com/"),
)

internal fun openPickupDestination(context: Context, destination: PickupDestination): Boolean =
    parcelLinks.first { it.destination == destination }.openVia(context) != null
