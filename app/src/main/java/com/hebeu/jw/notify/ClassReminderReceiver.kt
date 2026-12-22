package com.hebeu.jw.notify

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hebeu.jw.widget.TimetableWidgetProvider

/** 上课提醒、每日重排、开机 / 时间变化后恢复提醒与课表小组件。 */
class ClassReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val manager = ClassReminderManager(app, app.getSharedPreferences("jw_prefs", Context.MODE_PRIVATE))
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            com.hebeu.jw.power.PowerSyncScheduler.restore(app)
        }
        when (intent.action) {
            ClassReminderManager.ACTION_CLASS -> {
                manager.showClassNotification(intent)
                TimetableWidgetProvider.updateAll(app)
            }
            ClassReminderManager.ACTION_MAINTENANCE -> {
                manager.reschedule()
                TimetableWidgetProvider.updateAll(app)
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> {
                manager.reschedule()
                TimetableWidgetProvider.updateAll(app)
            }
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                if (manager.canScheduleExactAlarms()) manager.reschedule()
                TimetableWidgetProvider.updateAll(app)
            }
        }
    }
}
