package com.hebeu.jw.card

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/** 易校园官方包名与下载页；校园卡的刷码、余额、充值都由官方应用提供。 */
internal const val YIXIAOYUAN_PACKAGE = "cn.com.yunma.school.app"
internal const val YIXIAOYUAN_DOWNLOAD = "https://h5.xiaofubao.com/app"

internal sealed interface LaunchResult {
    data object Opened : LaunchResult
    data object Download : LaunchResult
    data class Failed(val message: String) : LaunchResult
}

/**
 * 拉起官方易校园；未安装时打开官方下载页。
 * 本应用不收集校园卡账号、密码、验证码，也不模拟登录，避免与官方应用互相挤下线。
 */
internal fun openYixiaoyuan(context: Context): LaunchResult {
    val launch = runCatching { context.packageManager.getLaunchIntentForPackage(YIXIAOYUAN_PACKAGE) }.getOrNull()
    if (launch != null) {
        return try {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            LaunchResult.Opened
        } catch (e: ActivityNotFoundException) {
            LaunchResult.Failed("无法打开易校园，请检查应用是否完整安装")
        } catch (e: Exception) {
            LaunchResult.Failed("打开易校园失败，请稍后重试")
        }
    }
    return try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(YIXIAOYUAN_DOWNLOAD))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        LaunchResult.Download
    } catch (e: ActivityNotFoundException) {
        LaunchResult.Failed("本机没有浏览器，请手动到应用商店搜索「易校园」")
    } catch (e: Exception) {
        LaunchResult.Failed("无法打开下载页，请到应用商店搜索「易校园」")
    }
}

/** 供各入口统一调用：未安装或失败时用 Toast 给出可读提示。 */
internal fun launchYixiaoyuan(context: Context) {
    if (context.packageName.endsWith(".demo")) {
        Toast.makeText(context, "离线演示：正式使用时会打开官方易校园。", Toast.LENGTH_SHORT).show()
        return
    }
    when (val result = openYixiaoyuan(context)) {
        LaunchResult.Opened -> Unit
        LaunchResult.Download -> Toast.makeText(
            context, "未安装易校园，已打开官方下载页，安装后可刷码、查余额。", Toast.LENGTH_LONG
        ).show()
        is LaunchResult.Failed -> Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
    }
}
