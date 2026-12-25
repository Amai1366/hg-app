package com.hebeu.jw

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.activity.compose.setContent
import com.hebeu.jw.parcel.IdentityResult
import com.hebeu.jw.parcel.ParcelPlatform
import com.hebeu.jw.parcel.parcelIdentityLauncher
import com.hebeu.jw.ui.AppRoot
import com.hebeu.jw.data.SettingsGroup
import com.hebeu.jw.widget.TimetableWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    internal data class Share(val text: String = "", val image: android.net.Uri? = null)
    internal val sharedNotice = androidx.compose.runtime.mutableStateOf<Share?>(null)

    @Suppress("DEPRECATION")
    private fun receiveShare(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        val value = runCatching {
            when {
                intent.type == "text/plain" -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                    ?.takeIf { it.isNotBlank() && it.length <= 5000 }?.let { Share(text = it) }
                intent.type?.startsWith("image/") == true -> {
                    val uri = intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                        ?: intent.clipData?.let { if (it.itemCount == 1) it.getItemAt(0).uri else null }
                    uri?.takeIf { it.scheme == "content" && it.authority != null &&
                        !it.authority.orEmpty().startsWith(packageName) &&
                        intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0 }?.let { Share(image = it) }
                }
                else -> null
            }
        }.getOrNull()
        intent.action = Intent.ACTION_MAIN
        if (value == null) Toast.makeText(this, "请分享 5000 字以内的文字或一张可读取的截图", Toast.LENGTH_LONG).show()
        else {
            sharedNotice.value = value
            openTab.value = "assistant" to System.nanoTime()
        }
    }

    private val openTab = MutableStateFlow<Pair<String, Long>?>(null)
    private var widgetPinRequested = false
    private var widgetPinJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleOpenTabIntent(intent)
        handleIdentityIntent(intent)
        handleWidgetIntent(intent)
        receiveShare(intent)
        val container = (application as JwApp).container
        // 用户重新打开应用时恢复可能因强制停止而被系统取消的通知任务。
        if (container.reminders.enabled) container.reminders.reschedule()
        setContent { AppRoot(container, openTab) }
    }

    override fun onStart() {
        super.onStart()
        TimetableWidgetProvider.updateAll(this)
    }

    override fun onPostResume() {
        super.onPostResume()
        if (!widgetPinRequested) return
        widgetPinRequested = false
        if (widgetPinJob?.isActive == true) return
        widgetPinJob = lifecycleScope.launch {
            if (!TimetableWidgetProvider.requestPin(this@MainActivity)) {
                Toast.makeText(this@MainActivity, "请长按桌面空白处 → 小组件 → HUE助手 · 今日课表", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpenTabIntent(intent)
        handleIdentityIntent(intent)
        handleWidgetIntent(intent)
        receiveShare(intent)
    }

    private fun handleWidgetIntent(intent: Intent?) {
        if (intent?.action != "com.hebeu.jw.action.PIN_TIMETABLE") return
        intent.action = Intent.ACTION_MAIN
        openTab.value = SettingsGroup.WIDGET.route to System.nanoTime()
        // 等 Activity 完成恢复并处于前台后再请求。
        widgetPinRequested = true
    }

    private fun handleOpenTabIntent(intent: Intent?) {
        val tab = intent?.getStringExtra(EXTRA_OPEN_TAB) ?: return
        intent.removeExtra(EXTRA_OPEN_TAB)
        openTab.value = tab to System.nanoTime()
    }

    /** 桌面快捷方式 / 磁贴直达身份码：只发起打开固定目标，不插入校园页，也不声称页面已出码。 */
    private fun handleIdentityIntent(intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_OPEN_IDENTITY) ?: return
        intent.removeExtra(EXTRA_OPEN_IDENTITY)
        val platform = ParcelPlatform.fromId(id) ?: return
        when (val result = parcelIdentityLauncher(this).open(platform)) {
            is IdentityResult.Simulated -> Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
            is IdentityResult.Failed -> Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
            is IdentityResult.Opened -> Unit
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "open_tab"
        const val EXTRA_OPEN_IDENTITY = "open_identity"
        const val TAB_TIMETABLE = "timetable"
    }
}
