package com.hebeu.jw.todo

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.hebeu.jw.MainActivity
import com.hebeu.jw.R
import java.util.UUID
import java.util.concurrent.Executors

/** Inexact, local, opt-in alarms. No exact alarm permission, network or shared class/power alarm IDs. */
internal object CourseTaskAlarms {
    private const val CHANNEL = "hue_course_tasks_v1"
    private const val PREF = "hue_task_reminders"
    internal const val ALARM = "com.hebeu.jw.todo.REMIND"
    @Volatile private var liveDemo = false // Demo login is intentionally not persisted.
    private fun prefs(c: Context) = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    private fun token() = UUID.randomUUID().toString()
    private fun active(c: Context, owner: String, demo: Boolean): Boolean {
        val p = c.getSharedPreferences("jw_prefs", Context.MODE_PRIVATE)
        return taskOwnerMatches(owner, demo, liveDemo, p.getString("username", null),
            p.getBoolean("explicit_exit", false), p.getBoolean("session_blocked", false))
    }
    fun canNotify(c: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = c.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }
    private fun uri(gen: String, id: String) = Uri.Builder().scheme("hue-task").authority("reminder").appendPath(gen).appendPath(id).build()
    private fun tag(gen: String, id: String) = "hue-task/$gen/$id"
    private fun alarmIntent(c: Context, gen: String, id: String, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(c, 0, Intent(c, TaskReminderReceiver::class.java).setAction(ALARM).setData(uri(gen, id)), flags or PendingIntent.FLAG_IMMUTABLE)
    private fun ids(p: SharedPreferences) = p.getStringSet("ids", emptySet()).orEmpty().toSet()
    private fun cancel(c: Context, gen: String, id: String) {
        alarmIntent(c, gen, id, PendingIntent.FLAG_NO_CREATE)?.let { pi ->
            c.getSystemService(AlarmManager::class.java)?.cancel(pi)
            pi.cancel()
        }
        c.getSystemService(NotificationManager::class.java)?.cancel(tag(gen,id), 1)
    }
    @Synchronized fun clear(c: Context) {
        liveDemo = false
        val p = prefs(c)
        val gen = p.getString("generation", null)
        val prior = ids(p)
        p.edit().clear().apply() // revoke first, even if an already queued broadcast arrives
        if (gen != null) prior.forEach { runCatching { cancel(c, gen, it) } }
    }
    @Synchronized fun bind(c: Context, owner: String, demo: Boolean, items: List<TodoItem>) {
        val p = prefs(c)
        if (p.getString("owner", null) != owner || p.getBoolean("demo", false) != demo || p.getString("generation", null).isNullOrEmpty()) {
            clear(c)
            p.edit().putString("owner",owner).putBoolean("demo",demo).putString("generation",token()).apply()
        }
        liveDemo = demo
        sync(c, owner, demo, items, force = true)
    }
    @Synchronized fun sync(c: Context, owner: String, demo: Boolean, items: List<TodoItem>, force: Boolean = false) {
        val p = prefs(c)
        if (p.getString("owner",null) != owner || p.getBoolean("demo", false) != demo) return
        if (!active(c, owner, demo)) { clear(c); return }
        val gen = p.getString("generation",null) ?: return
        val now = System.currentTimeMillis()
        val alarm = c.getSystemService(AlarmManager::class.java) ?: return
        val desired = if (canNotify(c)) taskAlarmPlan(items, now) else emptyMap()
        val current = ids(p)
        val edit = p.edit()
        val kept = mutableSetOf<String>()
        for (id in current - desired.keys) {
            runCatching { cancel(c, gen, id) }; edit.remove("plan:$id").remove("sent:$id")
        }
        for ((id, plan) in desired) {
            val changed = p.getString("plan:$id",null) != plan.signature
            if (changed && id in current) { runCatching { cancel(c, gen, id) }; edit.remove("sent:$id") }
            val delivered = !changed && p.getString("sent:$id",null) == plan.signature
            if (!delivered && (changed || force || id !in current)) {
                val scheduled = runCatching {
                    val pi = checkNotNull(alarmIntent(c, gen, id, PendingIntent.FLAG_UPDATE_CURRENT))
                    alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(now + 250L,plan.at), pi)
                }.isSuccess
                if (!scheduled) { edit.remove("plan:$id").remove("sent:$id"); continue }
            }
            edit.putString("plan:$id", plan.signature); kept.add(id)
        }
        edit.putStringSet("ids", kept).apply()
    }
    @Synchronized fun restore(c: Context) {
        val p = prefs(c)
        val owner = p.getString("owner",null) ?: return
        val demo = p.getBoolean("demo",false)
        if (!active(c,owner,demo)) { clear(c); return }
        sync(c,owner,demo,load(c,owner), force = true)
    }
    private fun load(c: Context, owner: String) =
        TodoStore(c.getSharedPreferences("hg_personal", Context.MODE_PRIVATE)).load(owner)
    @SuppressLint("MissingPermission")
    @Synchronized fun fire(c: Context, data: Uri?) {
        if (data?.scheme != "hue-task" || data.authority != "reminder" || data.pathSegments.size != 2) return
        val (gen,id) = data.pathSegments
        val p = prefs(c)
        if (p.getString("generation",null) != gen || id !in ids(p)) return
        val owner = p.getString("owner",null) ?: return
        val demo = p.getBoolean("demo",false)
        if (!active(c,owner,demo)) { clear(c); return }
        val now = System.currentTimeMillis()
        val tasks = load(c,owner)
        val plan = taskAlarmPlan(tasks,now)[id]
        if (plan == null || plan.signature != p.getString("plan:$id",null) || now < plan.at || !canNotify(c)) {
            sync(c,owner,demo,tasks,force = true); return
        }
        if (p.getString("sent:$id",null) == plan.signature) return
        val manager = c.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "作业与携带提醒", NotificationManager.IMPORTANCE_DEFAULT))
        val open = Intent(c,MainActivity::class.java).setData(uri(gen,id))
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_TAB,"todo-alert/$gen/$id")
        val pi = PendingIntent.getActivity(c,0,open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_stat_class)
            .setContentTitle("HUE 助手 · 待办提醒").setContentText("有一项待办即将截止，打开应用查看。")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true)
            .setTimeoutAfter((plan.due - now).coerceAtLeast(1L)).setContentIntent(pi).build()
        if (runCatching { manager.notify(tag(gen,id),1,n) }.isSuccess) p.edit().putString("sent:$id",plan.signature).apply()
    }
}

class TaskReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != CourseTaskAlarms.ALARM && action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED)) return
        val result = goAsync()
        val app = context.applicationContext
        val data = intent.data
        worker.execute {
            try {
                if (action == CourseTaskAlarms.ALARM) CourseTaskAlarms.fire(app,data) else CourseTaskAlarms.restore(app)
            } finally { result.finish() }
        }
    }

    private companion object { val worker = Executors.newSingleThreadExecutor() }
}
