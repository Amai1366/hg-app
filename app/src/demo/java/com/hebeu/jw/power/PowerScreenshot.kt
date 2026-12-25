package com.hebeu.jw.power

import android.content.Context
import android.net.Uri

@Suppress("UNUSED_PARAMETER")
internal suspend fun readPowerScreenshot(context: Context, uri: Uri): List<PowerResult> =
    error("演示版不读取你的截图，请选择示例结果")
