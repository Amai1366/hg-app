package com.hebeu.jw.notify

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import com.hebeu.jw.MainActivity
import com.hebeu.jw.R
import com.hebeu.jw.data.model.PeriodClock
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.schedule.ScheduleEdit
import com.hebeu.jw.widget.TimetableWidgetProvider
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 根据课表在本地定时投递应用通知，提前提示课程、教室、节次及开始时间。
 * 设置保存在 SharedPreferences，重启 / 时间变化后由 Receiver 重新排程。
 */
class ClassReminderManager(
    private val context: Context,
    private val prefs: SharedPreferences,
) {
    companion object {
        const val ACTION_CLASS = "com.hebeu.jw.action.CLASS_REMINDER"
        const val ACTION_MAINTENANCE = "com.hebeu.jw.action.REMINDER_MAINTENANCE"

        const val EXTRA_NAME = "course_name"
        const val EXTRA_ROOM = "course_room"
        const val EXTRA_TEACHER = "course_teacher"
        const val EXTRA_START_PERIOD = "start_period"
        const val EXTRA_END_PERIOD = "end_period"
        const val EXTRA_START_MIN = "start_min"
        private const val EXTRA_START_AT = "start_at"
        private const val EXTRA_OCCURRENCE = "occurrence"

        private const val KEY_ENABLED = "class_reminder_enabled"
        private const val KEY_LEAD = "class_reminder_lead_minutes"
        private const val KEY_SCHEDULED_IDS = "class_reminder_scheduled_ids"
        private const val KEY_GENERATION = "class_reminder_generation"
        private const val KEY_DELIVERED_DATE = "class_reminder_delivered_date"
        private const val KEY_DELIVERED_KEYS = "class_reminder_delivered_keys"
        private const val CHANNEL_ID = "class_reminders"
        private const val MAINTENANCE_REQUEST = 1999
        private const val NOTIFICATION_CONTENT_REQUEST = 1998
        private const val FIRST_REQUEST = 2000

        val LEAD_OPTIONS = listOf(5, 10, 15, 20, 30)
        const val DEFAULT_LEAD = 15

        private val json = Json { ignoreUnknownKeys = true }
    }

    val enabled: Boolean get() = prefs.getBoolean(KEY_ENABLED, false)
    val leadMinutes: Int get() = prefs.getInt(KEY_LEAD, DEFAULT_LEAD).coerceIn(1, 120)
    val lastSyncAt: Long get() = ScheduleSnapshotStore.load(prefs)?.updatedAt ?: 0L

    fun setEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_ENABLED, value) }
        if (value) {
            ensureChannel()
            reschedule()
        } else {
            cancelAllAlarms()
            prefs.edit { remove(KEY_SCHEDULED_IDS) }
            cancelClassNotifications()
        }
    }

    private fun cancelClassNotifications() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            manager.activeNotifications.filter { it.notification.channelId == CHANNEL_ID }
                .forEach { manager.cancel(it.tag, it.id) }
        }
    }

    fun setLeadMinutes(minutes: Int) {
        prefs.edit { putInt(KEY_LEAD, minutes.coerceIn(1, 120)) }
        if (enabled) reschedule()
    }

    /** 课表刷新或本地调课成功后调用：保存小组件 / 提醒共用的快照，并重排提醒。 */
    fun saveSnapshot(
        schedule: ScheduleData,
        term: Term,
        currentWeek: Int,
        updatedAt: Long,
        estimated: Boolean,
        edits: List<ScheduleEdit>,
        studyDays: List<Long> = emptyList(),
    ) {
        val snapshot = ScheduleSnapshotStore.fromSchedule(schedule, term, currentWeek,
            updatedAt = updatedAt, estimated = estimated, edits = edits).copy(studyDays=studyDays)
        if (ScheduleSnapshotStore.load(prefs) == snapshot) return
        ScheduleSnapshotStore.save(prefs, snapshot)
        if (enabled) reschedule()
        TimetableWidgetProvider.updateAll(context)
    }

    /** 退出登录 / 切换账号时清除个人课表并取消提醒。 */
    fun clearAccount() {
        // 取消时仍需读取已登记的 PendingIntent 编号。
        cancelAllAlarms()
        ScheduleSnapshotStore.clear(prefs)
        prefs.edit {
            remove(KEY_SCHEDULED_IDS)
            remove("class_reminder_last_sync")
            remove(KEY_ENABLED)
            remove(KEY_DELIVERED_DATE)
            remove(KEY_DELIVERED_KEYS)
        }
        cancelClassNotifications()
        TimetableWidgetProvider.updateAll(context)
    }

    /** 根据当前快照重排未来一周（含次周同日）的提醒和次日维护任务。 */
    fun reschedule() {
        cancelAllAlarms()
        if (!enabled) return
        val snapshot = ScheduleSnapshotStore.load(prefs) ?: return
        ensureChannel()

        val now = ZonedDateTime.now(SCHOOL_ZONE)
        val delivered = deliveredKeys(now.toLocalDate())
        val occurrences = planClassReminders(snapshot, now, leadMinutes).filter { it.key !in delivered }
        val ids = occurrences.indices.map { FIRST_REQUEST + it }
        // 先登记编号，进程即使在逐条排程期间被回收，下次也能取消这些任务。
        prefs.edit(commit = true) { putString(KEY_SCHEDULED_IDS, json.encodeToString(ids)) }
        occurrences.forEachIndexed { index, occurrence ->
            scheduleAlarm(occurrence.triggerAtMillis, classPendingIntent(ids[index], occurrence))
        }
        scheduleMaintenance()
    }

    /** 视图层使用的课表快照是否存在（用于提醒设置提示）。 */
    fun hasSnapshot(): Boolean = ScheduleSnapshotStore.load(prefs) != null

    fun showClassNotification(intent: Intent) {
        // 关闭提醒或退出账号后，已触发到广播的旧闹钟不再弹出通知
        if (!enabled || !hasSnapshot() ||
            intent.getLongExtra(KEY_GENERATION, -1) != prefs.getLong(KEY_GENERATION, 0)
        ) return
        if (!notificationsAvailable()) return
        val now = ZonedDateTime.now(SCHOOL_ZONE)
        val nowMillis = now.toInstant().toEpochMilli()
        val occurrence = intent.getStringExtra(EXTRA_OCCURRENCE)
        val startAtMillis = intent.getLongExtra(EXTRA_START_AT, 0)
        // 旧版本登记的任务没有课程日期和唯一标识，按当前快照重新排程即可恢复。
        if (occurrence == null || startAtMillis <= 0) {
            reschedule()
            return
        }
        val date = Instant.ofEpochMilli(startAtMillis).atZone(SCHOOL_ZONE).toLocalDate()
        if (startAtMillis <= nowMillis || date != now.toLocalDate()) return
        if (occurrence in deliveredKeys(date)) return
        val name = intent.getStringExtra(EXTRA_NAME) ?: return
        val room = intent.getStringExtra(EXTRA_ROOM).orEmpty()
        val teacher = intent.getStringExtra(EXTRA_TEACHER).orEmpty()
        val startPeriod = intent.getIntExtra(EXTRA_START_PERIOD, 0)
        val endPeriod = intent.getIntExtra(EXTRA_END_PERIOD, startPeriod)
        val startMin = intent.getIntExtra(EXTRA_START_MIN, 0)
        if (name.isBlank()) return

        val text = classNotificationText(name, room, teacher, startPeriod, endPeriod, startMin, startAtMillis, nowMillis)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_TIMETABLE)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentPi = PendingIntent.getActivity(
            context,
            NOTIFICATION_CONTENT_REQUEST,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_class)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setSubText("上课提醒")
            .setContentTitle(text.title)
            .setContentText(text.summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.expanded))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPi)
            .addAction(R.drawable.ic_stat_class, "查看课表", contentPi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(occurrence, FIRST_REQUEST, notification)
        } catch (_: SecurityException) {
            // 系统通知权限可能在检查后、实际发送前被撤销。
            return
        }
        prefs.edit(commit = true) {
            putLong(KEY_DELIVERED_DATE, date.toEpochDay())
            putStringSet(KEY_DELIVERED_KEYS, deliveredKeys(date) + occurrence)
        }
    }

    private fun deliveredKeys(date: LocalDate): Set<String> =
        if (prefs.getLong(KEY_DELIVERED_DATE, Long.MIN_VALUE) == date.toEpochDay()) {
            prefs.getStringSet(KEY_DELIVERED_KEYS, emptySet()).orEmpty()
        } else emptySet()

    fun testNotification(): Boolean = runCatching {
        ensureChannel()
        check(notificationsAvailable())
        val manager = requireNotNull(context.getSystemService(android.app.NotificationManager::class.java))
        val note = android.app.Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.hebeu.jw.R.drawable.ic_stat_class)
            .setContentTitle("HUE · 提醒测试")
            .setContentText("课前通知渠道正常。测试不改变你的提醒设置。")
            .setTimeoutAfter(60000L).build()
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false
        manager.notify("hue-test", 10, note)
        true
    }.getOrDefault(false)

    fun notificationsAvailable(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        ensureChannel()
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "上课提醒",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "上课前提醒课程、节次和教室"
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(channel)
    }

    fun canScheduleExactAlarms(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return am.canScheduleExactAlarms()
    }

    fun exactAlarmSettingsIntent(): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = "package:${context.packageName}".toUri()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun classPendingIntent(id: Int, occurrence: ClassReminderOccurrence): PendingIntent {
        val session = occurrence.session
        val intent = Intent(context, ClassReminderReceiver::class.java).apply {
            action = ACTION_CLASS
            putExtra(EXTRA_NAME, session.name)
            putExtra(EXTRA_ROOM, session.room)
            putExtra(EXTRA_TEACHER, session.teacher)
            putExtra(EXTRA_START_PERIOD, session.startPeriod)
            putExtra(EXTRA_END_PERIOD, session.endPeriod)
            putExtra(EXTRA_START_MIN, PeriodClock.startMin(session.startPeriod))
            putExtra(EXTRA_START_AT, occurrence.startAtMillis)
            putExtra(EXTRA_OCCURRENCE, occurrence.key)
            putExtra(KEY_GENERATION, prefs.getLong(KEY_GENERATION, 0))
        }
        return PendingIntent.getBroadcast(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun scheduleAlarm(triggerAtMillis: Long, pi: PendingIntent) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val exact = canScheduleExactAlarms()
        runCatching {
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        }.onFailure {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi) }
        }
    }

    private fun scheduleMaintenance() {
        if (!enabled) return
        val next = LocalDate.now(SCHOOL_ZONE).plusDays(1).atTime(0, 5).atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
        val intent = Intent(context, ClassReminderReceiver::class.java).setAction(ACTION_MAINTENANCE)
        val pi = PendingIntent.getBroadcast(
            context,
            MAINTENANCE_REQUEST,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        scheduleAlarm(next, pi)
    }

    private fun cancelScheduledClassAlarms() {
        val raw = prefs.getString(KEY_SCHEDULED_IDS, null) ?: return
        val ids = runCatching { json.decodeFromString<List<Int>>(raw) }.getOrDefault(emptyList())
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        ids.forEach { id ->
            val intent = Intent(context, ClassReminderReceiver::class.java).setAction(ACTION_CLASS)
            val pi = PendingIntent.getBroadcast(
                context,
                id,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
            if (pi != null) {
                am?.cancel(pi)
                pi.cancel()
            }
        }
    }

    private fun cancelMaintenance() {
        val intent = Intent(context, ClassReminderReceiver::class.java).setAction(ACTION_MAINTENANCE)
        val pi = PendingIntent.getBroadcast(
            context,
            MAINTENANCE_REQUEST,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pi != null) {
            (context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.cancel(pi)
            pi.cancel()
        }
    }

    private fun cancelAllAlarms() {
        // 已进入广播队列的旧提醒即使晚到，也不能跨账号或跨课表显示。
        prefs.edit { putLong(KEY_GENERATION, prefs.getLong(KEY_GENERATION, 0) + 1) }
        cancelScheduledClassAlarms()
        cancelMaintenance()
    }
}
