package com.hebeu.jw.parcel

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.hebeu.jw.MainActivity

/**
 * 系统快捷设置里的「取件码」磁贴：只执行打开默认平台身份码的动作，不伪装成已连接开关。
 * 首次使用若尚未选择默认平台，先打开应用内的平台选择。
 */
class PickupTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            label = "取件码"
            state = Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= 29) subtitle = "打开取件平台"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val prefs = ParcelIdentityPrefs(getSharedPreferences("jw_prefs", Context.MODE_PRIVATE))
        if (!prefs.hasChosen()) {
            val intent = Intent(this, MainActivity::class.java).apply {
                action = "com.hebeu.jw.action.OPEN_IDENTITY"
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= 34) {
                    val pi = PendingIntent.getActivity(
                        this, 0, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    startActivityAndCollapse(pi)
                } else {
                    startActivity(intent)
                }
            }.onFailure {
                runCatching { startActivity(intent) }
            }
            return
        }
        when (val result = parcelIdentityLauncher(this).open(prefs.preferred())) {
            is IdentityResult.Failed -> Toast.makeText(applicationContext, result.message, Toast.LENGTH_LONG).show()
            else -> Unit
        }
    }
}
