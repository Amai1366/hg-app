package com.hebeu.jw.parcel

import android.content.Context

/** 演示版只展示模拟结果，不启动任何外部应用。 */
internal class DemoParcelIdentityLauncher : ParcelIdentityLauncher {
    override fun open(platform: ParcelPlatform, parcelList: Boolean): IdentityResult = IdentityResult.Simulated(
        platform,
        if (parcelList) "演示版不启动外部应用。\n真实版本会打开${platform.label}的包裹列表。"
        else "演示版不启动外部应用。\n真实版本会在${platform.label}中打开取件身份码页面。",
    )
}

@Suppress("UNUSED_PARAMETER")
internal fun createParcelIdentityLauncher(context: Context): ParcelIdentityLauncher = DemoParcelIdentityLauncher()
