package com.hebeu.jw.parcel

import android.content.Context
import com.hebeu.jw.parcel.ui.parcelLinks

/** 系统快捷方式和应用内入口共用经过验证的平台页面。 */
internal class LiveParcelIdentityLauncher(private val context: Context) : ParcelIdentityLauncher {
    override fun open(platform: ParcelPlatform, parcelList: Boolean): IdentityResult {
        val link = parcelLinks.first { it.destination.platform == platform }
        val via = link.openVia(context)
        return if (via != null) IdentityResult.Opened(platform, via) else IdentityResult.Failed(
            platform, "未能打开${platform.label}，请确认已安装对应应用或浏览器。",
        )
    }
}

internal fun createParcelIdentityLauncher(context: Context): ParcelIdentityLauncher =
    LiveParcelIdentityLauncher(context)
