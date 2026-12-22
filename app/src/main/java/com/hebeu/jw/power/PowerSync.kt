package com.hebeu.jw.power

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hebeu.jw.JwApp
import com.hebeu.jw.MainActivity
import com.hebeu.jw.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal fun canRestorePowerSync(syncOwner: String, savedOwner: String?, binding: MeterBinding?, blocked: Boolean): Boolean =
    !blocked && syncOwner == savedOwner && binding?.account == syncOwner && binding.source == MeterBinding.SOURCE_ELEPAY

/** 约每小时一次的非精确闹钟；系统省电策略可能延后，不依赖精确闹钟权限。 */
object PowerSyncScheduler {
    const val ACTION = "com.hebeu.jw.action.POWER_SYNC"
    private const val REQUEST = 4301
    private const val INTERVAL_MS = 60L * 60 * 1000
    private const val FIRST_DELAY_MS = 30L * 60 * 1000

    /** No login or network during boot. Restore only an already enabled, same-owner meter. */
    fun restore(context: Context) {
        if (!powerProvider().capabilities().canAutoRefresh) {
            setEnabled(context, false)
            return
        }
        val accountPrefs = context.getSharedPreferences("jw_prefs", Context.MODE_PRIVATE)
        val store = PowerStore(context.getSharedPreferences("hg_personal", Context.MODE_PRIVATE))
        val account = store.syncAccount() ?: return
        if (canRestorePowerSync(account, accountPrefs.getString("username", null), store.load(account).binding,
                accountPrefs.getBoolean("explicit_exit", false) || accountPrefs.getBoolean("exit_cleanup_pending", false) ||
                    accountPrefs.getBoolean("session_blocked", false))) setEnabled(context, true)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, PowerSyncReceiver::class.java).setAction(ACTION)
        val pending = PendingIntent.getBroadcast(
            context, REQUEST, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (!enabled) {
            runCatching { manager.cancel(pending) }
            PowerNotifier.cancel(context)
            return
        }
        runCatching {
            manager.setInexactRepeating(
                AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + FIRST_DELAY_MS, INTERVAL_MS, pending,
            )
        }
    }
}

class PowerSyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PowerSyncScheduler.ACTION) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try {
                (context.applicationContext as JwApp).container.power.syncInBackground()
            } finally {
                pending.finish()
            }
        }
    }
}

object PowerNotifier {
    private const val CHANNEL_ID = "power_low"
    private const val NOTIFY_ID = 4202

    private fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, "宿舍用电提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "空调余额偏低时提醒"
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(channel)
    }

    fun notificationsAllowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun notifyLow(context: Context, estimate: PowerEstimate, token: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        ensureChannel(context)
        val channel = context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CHANNEL_ID)
        if (channel == null || channel.importance == NotificationManager.IMPORTANCE_NONE) return false
        val balance = estimate.remainingMilli?.let { formatMilli(it) } ?: "—"
        val tail = when {
            estimate.zero -> "余量已用尽，请及时充值"
            estimate.hasPrediction -> "${estimateShortText(estimate)}，请及时充值"
            else -> "余额偏低，请及时充值"
        }
        val text = "空调余额 $balance 元（非实时），$tail"
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_OPEN_TAB, "power-alert/$token")
        }
        val pending = PendingIntent.getActivity(
            context, NOTIFY_ID, intent, PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_class)
            .setContentTitle("宿舍空调余额偏低")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        return runCatching { manager.notify(NOTIFY_ID, notification) }.isSuccess
    }

    fun cancel(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFY_ID) }
    }
}
