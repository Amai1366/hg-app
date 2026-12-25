package com.hebeu.jw.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import com.hebeu.jw.MainActivity
import com.hebeu.jw.R
import com.hebeu.jw.data.model.PeriodClock
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.notify.ReminderSession
import com.hebeu.jw.notify.ReminderSnapshot
import com.hebeu.jw.notify.ScheduleSnapshotStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.Executors

/** 桌面课表小组件：显示今日课程；小尺寸显示下一节 / 上课中。 */
class TimetableWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        refreshAsync(context, notifiedIds = ids)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        refreshAsync(context, notifiedIds = intArrayOf(id))

    override fun onDeleted(context: Context, ids: IntArray) = refreshAsync(context)
    override fun onDisabled(context: Context) = refreshAsync(context)

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_TICK -> refreshAsync(context)
            ACTION_PINNED -> refreshAsync(context, pinned = true)
            else -> super.onReceive(context, intent)
        }
    }

    private fun refreshAsync(context: Context, pinned: Boolean = false, notifiedIds: IntArray = intArrayOf()) {
        val app = context.applicationContext
        val result = goAsync()
        refreshWorker.execute {
            try {
                // Read the *current* IDs, sizes and account snapshot inside this serial queue.
                // A slow pre-logout update must not land after a completed post-logout refresh.
                val count = refreshInstalled(app, notifiedIds)
                signalHostChange()
                if (pinned && count > 0) Handler(Looper.getMainLooper()).post {
                    Toast.makeText(app, "课表小组件已添加", Toast.LENGTH_SHORT).show()
                }
            } catch (e: RuntimeException) {
                Log.w("TimetableWidget", "Host refresh failed: ${e.javaClass.simpleName}")
            } finally {
                result.finish()
            }
        }
    }

    companion object {
        private val WEEKDAY_CN = listOf("一", "二", "三", "四", "五", "六", "日")
        private const val PREFS = "jw_prefs"
        private const val ACTION_TICK = "com.hebeu.jw.action.WIDGET_TICK"
        private const val ACTION_PINNED = "com.hebeu.jw.action.WIDGET_PINNED"
        private const val TICK_REQUEST = 3002

        // The launcher may finish binding long after the pin dialog was opened.
        private val refreshWorker = Executors.newSingleThreadExecutor()
        private val hostEvents = MutableStateFlow(0L)
        val hostChanges = hostEvents.asStateFlow()
        private fun signalHostChange() { hostEvents.value += 1 }

        private fun component(context: Context) = ComponentName(context, TimetableWidgetProvider::class.java)

        data class HostStatus(val count: Int?, val registered: Boolean?, val supportsPin: Boolean?)

        suspend fun hostStatus(context: Context): HostStatus = withContext(Dispatchers.IO) {
            val manager = context.getSystemService(AppWidgetManager::class.java)
                ?: return@withContext HostStatus(null, false, false)
            val provider = component(context)
            HostStatus(
                runCatching { manager.getAppWidgetIds(provider).size }.getOrNull(),
                runCatching { manager.getInstalledProvidersForPackage(context.packageName, android.os.Process.myUserHandle())
                    .any { it.provider == provider } }.getOrNull(),
                runCatching { manager.isRequestPinAppWidgetSupported }.getOrNull(),
            )
        }

        suspend fun installedCount(context: Context): Int = withContext(Dispatchers.IO) {
            runCatching { AppWidgetManager.getInstance(context).getAppWidgetIds(component(context)).size }.getOrDefault(-1)
        }

        suspend fun requestPin(context: Context): Boolean = withContext(Dispatchers.IO) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                if (!manager.isRequestPinAppWidgetSupported) return@runCatching false
                val callback = PendingIntent.getBroadcast(context, 3003,
                    Intent(context, TimetableWidgetProvider::class.java).setAction(ACTION_PINNED),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                manager.requestPinAppWidget(component(context), null, callback)
            }.getOrDefault(false)
        }

        fun openHome(context: Context): Boolean = runCatching {
            context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)

        fun updateAll(context: Context) {
            val app = context.applicationContext
            app.sendBroadcast(Intent(app, TimetableWidgetProvider::class.java).setAction(ACTION_TICK))
        }

        private fun refreshInstalled(app: Context, notifiedIds: IntArray): Int {
            val manager = AppWidgetManager.getInstance(app) ?: return 0
            // The first UPDATE can arrive before an OEM launcher's ID query reflects the binding.
            val ids = (notifiedIds + manager.getAppWidgetIds(component(app))).distinct()
            val snapshot = ScheduleSnapshotStore.load(app.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
            val today = LocalDate.now(SCHOOL_ZONE)
            for (id in ids) {
                try {
                    manager.updateAppWidget(id, render(app, snapshot, today, manager.getAppWidgetOptions(id)))
                } catch (e: RuntimeException) {
                    // One stale or malformed launcher size bundle must not starve the other widgets.
                    Log.w("TimetableWidget", "Retry compact layout: ${e.javaClass.simpleName}")
                    runCatching { manager.updateAppWidget(id, render(app, snapshot, today, Bundle())) }
                        .onFailure { Log.w("TimetableWidget", "Compact update failed: ${it.javaClass.simpleName}") }
                }
            }
            // 没有小组件时不再保留切换闹钟
            if (ids.isEmpty()) cancelTick(app) else scheduleNextTick(app)
            return ids.size
        }

        /** 每五分钟以及上课、下课、跨天时更新；桌面刷新无需唤醒休眠设备。 */
        private fun scheduleNextTick(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val now = ZonedDateTime.now(SCHOOL_ZONE)
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val snapshot = ScheduleSnapshotStore.load(prefs)
            val nextMs = nextWidgetRefresh(snapshot, now)
            val intent = Intent(context, TimetableWidgetProvider::class.java).setAction(ACTION_TICK)
            val pi = PendingIntent.getBroadcast(
                context,
                TICK_REQUEST,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            runCatching {
                if (canExact) {
                    am.setExact(AlarmManager.RTC, nextMs, pi)
                } else {
                    am.set(AlarmManager.RTC, nextMs, pi)
                }
            }.onFailure {
                runCatching { am.set(AlarmManager.RTC, nextMs, pi) }
            }
        }

        private fun cancelTick(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, TimetableWidgetProvider::class.java).setAction(ACTION_TICK)
            val pi = PendingIntent.getBroadcast(
                context,
                TICK_REQUEST,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            ) ?: return
            am.cancel(pi)
            pi.cancel()
        }

        /** The launcher supplies a range across rotations, not the current widget height. */
        internal fun render(context: Context, snapshot: ReminderSnapshot?, today: LocalDate, options: Bundle): RemoteViews {
            val week = snapshot?.takeIf { ScheduleSnapshotStore.inTerm(it, today) }?.let { ScheduleSnapshotStore.weekOn(it, today) }
            val sessions = snapshot?.let { ScheduleSnapshotStore.sessionsOn(it, today) }.orEmpty()
            val contentPi = openTimetablePendingIntent(context)
            val style = context.getSharedPreferences("jw_prefs",Context.MODE_PRIVATE).getInt("widget_style",0)
            fun forHeight(height: Int): RemoteViews {
                val compact = height <= 150 || style == 1
                val views = if (compact) {
                buildSmall(context, snapshot, week, today, sessions, contentPi)
            } else {
                buildFull(context, snapshot, week, today, sessions, height, contentPi)
                }
                if (style == 2) views.setInt(if (compact) R.id.widget_small_root else R.id.widget_root,
                    "setBackgroundResource", R.drawable.widget_mint)
                return views
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                @Suppress("DEPRECATION")
                val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                    .orEmpty().filter { it.width.isFinite() && it.height.isFinite() && it.width > 0 && it.height > 0 }.distinct()
                // Android supports at most 16 exact-size alternatives.
                if (sizes.size in 1..16) {
                    if (sizes.size == 1) return forHeight(sizes.single().height.toInt())
                    return RemoteViews(sizes.associateWith { forHeight(it.height.toInt()) })
                }
            }
            val min = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
            val max = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
            val landscape = min.takeIf { it > 0 } ?: max
            val portrait = max.takeIf { it > 0 } ?: min
            return if (landscape == portrait) forHeight(portrait)
                else RemoteViews(forHeight(landscape), forHeight(portrait))
        }

        private fun studyLabel(snapshot: ReminderSnapshot?, day: LocalDate): String {
            val count = snapshot?.studyDays?.count { it==day.toEpochDay() } ?: 0
            return if (count>0) " · 学习 $count 项" else ""
        }

        private fun buildSmall(
            context: Context,
            snapshot: com.hebeu.jw.notify.ReminderSnapshot?,
            week: Int?,
            today: LocalDate,
            sessions: List<ReminderSession>,
            contentPi: PendingIntent,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_timetable_small)
            views.setOnClickPendingIntent(R.id.widget_small_root, contentPi)
            val weekdayText = "周" + WEEKDAY_CN.getOrElse(today.dayOfWeek.value - 1) { "" }
            val weekText = week?.takeIf { it > 0 }?.let { "第 $it 周 · $weekdayText" + if (snapshot?.estimated == true) "（待核对）" else "" }.let { if (it==null) weekdayText else it+studyLabel(snapshot,today) }

            when {
                snapshot == null -> {
                    views.setTextViewText(R.id.widget_small_label, "课表小组件")
                    views.setTextViewText(R.id.widget_small_week, weekText)
                    views.setTextViewText(R.id.widget_small_title, "尚未同步课表")
                    views.setTextViewText(R.id.widget_small_detail, "打开应用查看课表")
                }
                week == null -> {
                    views.setTextViewText(R.id.widget_small_label, "课表待更新")
                    views.setTextViewText(R.id.widget_small_week, weekdayText)
                    views.setTextViewText(R.id.widget_small_title, "不在已同步学期范围内")
                    views.setTextViewText(R.id.widget_small_detail, "点按打开课表，同步当前学期")
                }
                sessions.isEmpty() -> {
                    views.setTextViewText(R.id.widget_small_label, "今日课表")
                    views.setTextViewText(R.id.widget_small_week, weekText)
                    views.setTextViewText(R.id.widget_small_title, if (snapshot.estimated) "今日课程待核对" else "今天没有课")
                    views.setTextViewText(R.id.widget_small_detail, if (snapshot.estimated) "打开课表核对周次和实践课" else "好好休息，或去空闲教室自习")
                }
                else -> {
                    val nowMin = PeriodClock.nowMinutes()
                    val next = sessions.firstOrNull { PeriodClock.hasTimes(it.startPeriod, it.endPeriod) && PeriodClock.endMin(it.endPeriod) > nowMin }
                    val untimed = sessions.firstOrNull { !PeriodClock.hasTimes(it.startPeriod, it.endPeriod) }
                    if (next == null && untimed != null) {
                        views.setTextViewText(R.id.widget_small_label, "课程时间待核对")
                        views.setTextViewText(R.id.widget_small_week, weekText)
                        views.setTextViewText(R.id.widget_small_title, untimed.name)
                        views.setTextViewText(R.id.widget_small_detail, "第 ${untimed.startPeriod}-${untimed.endPeriod} 节 · 未配置作息")
                    } else if (next == null) {
                        views.setTextViewText(R.id.widget_small_label, "今日课表")
                        views.setTextViewText(R.id.widget_small_week, weekText)
                        views.setTextViewText(R.id.widget_small_title, "今天的课已上完")
                        views.setTextViewText(R.id.widget_small_detail, "共 ${sessions.size} 节 · 明天见")
                    } else {
                        val inClass = PeriodClock.startMin(next.startPeriod) in 1..nowMin
                        views.setTextViewText(R.id.widget_small_label, if (inClass) "上课中" else "下一节")
                        views.setTextViewText(R.id.widget_small_week, weekText)
                        views.setTextViewText(R.id.widget_small_title, next.name)
                        val time = PeriodClock.timeText(PeriodClock.startMin(next.startPeriod))
                        val detail = listOfNotNull(
                            "${next.startPeriod}-${next.endPeriod}节",
                            next.room.ifBlank { "教室待定" },
                            time.takeIf { it.isNotEmpty() },
                        ).joinToString(" · ")
                        views.setTextViewText(R.id.widget_small_detail, detail)
                    }
                }
            }
            return views
        }

        private fun buildFull(
            context: Context,
            snapshot: com.hebeu.jw.notify.ReminderSnapshot?,
            week: Int?,
            today: LocalDate,
            sessions: List<ReminderSession>,
            minHeight: Int,
            contentPi: PendingIntent,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_timetable)
            views.setOnClickPendingIntent(R.id.widget_root, contentPi)
            val weekdayText = "周" + WEEKDAY_CN.getOrElse(today.dayOfWeek.value - 1) { "" }
            val title = week?.takeIf { it > 0 }?.let { "第 $it 周 · $weekdayText" + if (snapshot?.estimated == true) "（待核对）" else "" } ?: weekdayText
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_sub, if (snapshot == null || week == null) "待同步" else "共 ${sessions.size} 节"+studyLabel(snapshot,today))
            views.removeAllViews(R.id.widget_rows)

            if (snapshot == null) {
                views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
                views.setTextViewText(R.id.widget_empty, "尚未同步课表，点按打开应用")
                views.setViewVisibility(R.id.widget_more, View.GONE)
                return views
            }
            if (week == null) {
                views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
                views.setTextViewText(R.id.widget_empty, "不在已同步学期范围内，点按更新")
                views.setViewVisibility(R.id.widget_more, View.GONE)
                return views
            }
            if (sessions.isEmpty()) {
                views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
                views.setTextViewText(R.id.widget_empty, if (snapshot.estimated) "今日课程待核对" else "今天没有课")
                views.setViewVisibility(R.id.widget_more, View.GONE)
                return views
            }

            views.setViewVisibility(R.id.widget_empty, View.GONE)
            val maxRows = if (minHeight <= 0) 4 else ((minHeight - 56) / 40).coerceIn(2, 7)
            sessions.take(maxRows).forEach { s ->
                val row = RemoteViews(context.packageName, R.layout.widget_timetable_row)
                row.setTextViewText(R.id.widget_row_period, "${s.startPeriod}-${s.endPeriod}")
                row.setTextViewText(R.id.widget_row_name, s.name)
                val roomAndTeacher = listOfNotNull(
                    s.room.takeIf { it.isNotBlank() },
                    s.teacher.takeIf { it.isNotBlank() },
                ).joinToString(" · ").ifEmpty { "教室待定" }
                row.setTextViewText(R.id.widget_row_room, roomAndTeacher)
                views.addView(R.id.widget_rows, row)
            }
            if (sessions.size > maxRows) {
                views.setViewVisibility(R.id.widget_more, View.VISIBLE)
                views.setTextViewText(R.id.widget_more, "还有 ${sessions.size - maxRows} 节 · 点按查看完整课表")
            } else {
                views.setViewVisibility(R.id.widget_more, View.GONE)
            }
            return views
        }

        private fun openTimetablePendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_TIMETABLE)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            return PendingIntent.getActivity(
                context,
                3001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}

internal fun nextWidgetRefresh(snapshot: ReminderSnapshot?, now: ZonedDateTime): Long {
    val schoolNow = now.withZoneSameInstant(SCHOOL_ZONE)
    val today = schoolNow.toLocalDate()
    val nowMillis = schoolNow.toInstant().toEpochMilli()
    val regularRefresh = schoolNow.plusMinutes(5).toInstant().toEpochMilli()
    val midnight = today.plusDays(1).atStartOfDay(SCHOOL_ZONE).toInstant().toEpochMilli()
    val periodRanges = snapshot?.let { ScheduleSnapshotStore.sessionsOn(it, today) }.orEmpty()
        .map { it.startPeriod to it.endPeriod }
    val nextBoundary = periodRanges
        .flatMap { listOf(PeriodClock.startMin(it.first), PeriodClock.endMin(it.second)) }
        .filter { it in 1 until 24 * 60 }
        .map { today.atTime(it / 60, it % 60).atZone(SCHOOL_ZONE).toInstant().toEpochMilli() }
        .filter { it > nowMillis }
        .minOrNull()
    return minOf(regularRefresh, midnight, nextBoundary ?: Long.MAX_VALUE)
}
