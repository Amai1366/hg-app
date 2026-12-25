package com.hebeu.jw.power

import android.content.Context
import android.net.Uri
import com.hebeu.jw.parcel.readSelectedScreenshotText

internal suspend fun readPowerScreenshot(context: Context, uri: Uri): List<PowerResult> =
    PowerResultImport.parse(readSelectedScreenshotText(context, uri))
