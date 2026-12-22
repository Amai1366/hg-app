package com.hebeu.jw.parcel

import android.app.Notification
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Base64
import com.hebeu.jw.JwApp
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ParcelNotificationService : NotificationListenerService() {
    private val inbox by lazy { (application as JwApp).container.parcels.inbox }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        scope.launch { inbox.scanRequests.collect { scan() } }
    }

    override fun onListenerConnected() {
        inbox.listening.value = true
        scan()
    }

    override fun onListenerDisconnected() {
        inbox.listening.value = false
    }

    override fun onDestroy() {
        inbox.listening.value = false
        scope.cancel()
        super.onDestroy()
    }

    private fun scan() {
        if (!inbox.enabled || !inbox.listening.value) return
        val current = runCatching { activeNotifications }.getOrNull()
        if (current == null) {
            inbox.error.value = "无法读取当前通知，请检查通知使用权后重试。"
            return
        }
        current.forEach(::onNotificationPosted)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val source = parcelSources[sbn.packageName] ?: return
        if (!inbox.enabled || sbn.user != Process.myUserHandle()) return
        val at = sbn.postTime
        if (at <= System.currentTimeMillis() - RETENTION) return
        val message = runCatching {
            val n = sbn.notification
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
            val extras = n.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)
            val body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?.takeIf { it.isNotBlank() } ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            listOfNotNull(title, body).joinToString("\n").take(8192)
        }.getOrNull() ?: return
        val key = sbn.key
        scope.launch(Dispatchers.Default) {
            val items = PickupImport.parse(message, source, at, automatic = true)
            if (items.isEmpty()) return@launch
            val bytes = "$key\n$at\n$message".toByteArray()
            val event = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes), Base64.NO_WRAP)
            inbox.add(items, event)
        }
    }
}
