package com.hebeu.jw

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.hebeu.jw.todo.CourseTaskAlarms
import com.hebeu.jw.todo.TaskReminderReceiver
import com.hebeu.jw.todo.TodoItem
import com.hebeu.jw.todo.TodoStore
import java.util.UUID
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Synthetic prefs/IDs only. No real account or academic data is read/written by these tests. */
class TaskAlarmsDeviceTest {
    private val device = InstrumentationRegistry.getInstrumentation().targetContext
    private val namespace = "qa_task_" + UUID.randomUUID().toString()
    private val scope = object : ContextWrapper(device) {
        override fun getSharedPreferences(name: String, mode: Int) = device.getSharedPreferences(namespace + name,mode)
    }
    private val state get() = scope.getSharedPreferences("hue_task_reminders",0)
    private fun session(owner: String, blocked: Boolean = false) =
        scope.getSharedPreferences("jw_prefs",0).edit().putString("username",owner).putBoolean("session_blocked",blocked).commit()
    private fun task(id: String = "x") = TodoItem(id, "测试记录，勿显示在锁屏", dueAt = System.currentTimeMillis()+3_600_000L,
        remindMinutes = 5, systemReminder = true)
    private fun destination(gen: String, id: String) =
        Uri.Builder().scheme("hue-task").authority("reminder").appendPath(gen).appendPath(id).build()
    private fun pending(gen: String, id: String): PendingIntent? = PendingIntent.getBroadcast(scope,0,
        Intent(scope,TaskReminderReceiver::class.java).setAction(CourseTaskAlarms.ALARM).setData(destination(gen,id)),
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
    private fun withClean(block: () -> Unit) {
        try { block() } finally {
            CourseTaskAlarms.clear(scope)
            for (name in listOf("jw_prefs","hg_personal","hue_task_reminders")) device.deleteSharedPreferences(namespace + name)
        }
    }

    @Test fun receiverIsNotExportedAndTasksCanStillBeSavedWithNotificationsOff() = withClean {
        val info = device.packageManager.getReceiverInfo(ComponentName(device,TaskReminderReceiver::class.java),0)
        assertFalse(info.exported)
        val store = TodoStore(scope.getSharedPreferences("hg_personal",0))
        val t = task().copy(systemReminder=false)
        session("one"); store.save("one",listOf(t)); CourseTaskAlarms.bind(scope,"one",false,listOf(t))
        assertEquals(t,store.load("one").single())
        assertTrue(state.getStringSet("ids",emptySet()).isNullOrEmpty())
    }

    @Test fun editCompleteDeleteRestoreLogoutAndSwitchHaveIsolatedAndroidPendingIntents() = withClean {
        assumeTrue("Enable POST_NOTIFICATIONS in the isolated emulator to test system delivery",CourseTaskAlarms.canNotify(scope))
        val store = TodoStore(scope.getSharedPreferences("hg_personal",0))
        val a = task(); val b = task("b")
        session("one"); store.save("one",listOf(a,b)); CourseTaskAlarms.bind(scope,"one",false,listOf(a,b))
        val gen = state.getString("generation",null)!!
        assertNotNull(pending(gen,a.id)); assertNotNull(pending(gen,b.id))
        assertNotEquals(pending(gen,a.id),pending(gen,b.id))
        val previous = state.getString("plan:x",null)
        val changed = a.copy(remindMinutes = 20)
        store.save("one",listOf(changed)); CourseTaskAlarms.sync(scope,"one",false,listOf(changed))
        assertNotEquals(previous,state.getString("plan:x",null)); assertNull(pending(gen,b.id))
        val alarm = pending(gen,a.id)!!
        scope.getSystemService(AlarmManager::class.java)!!.cancel(alarm); alarm.cancel()
        assertNull(pending(gen,a.id))
        CourseTaskAlarms.restore(scope) // same path as BOOT_COMPLETED and wall-clock change
        assertNotNull(pending(gen,a.id))
        val done = changed.copy(done=true)
        store.save("one",listOf(done)); CourseTaskAlarms.sync(scope,"one",false,listOf(done)); assertNull(pending(gen,a.id))
        store.save("one",listOf(a)); CourseTaskAlarms.sync(scope,"one",false,listOf(a)); assertNotNull(pending(gen,a.id))
        session("two"); CourseTaskAlarms.bind(scope,"two",false,emptyList())
        assertNull(pending(gen,a.id)); assertNotEquals(gen,state.getString("generation",null))
        CourseTaskAlarms.fire(scope,destination(gen,a.id))
        assertNull(state.getString("sent:x",null))
        store.save("two",listOf(a)); CourseTaskAlarms.sync(scope,"two",false,listOf(a))
        val gen2 = state.getString("generation",null)!!
        session("two",blocked=true); CourseTaskAlarms.restore(scope)
        assertNull(pending(gen2,a.id)); assertNull(state.getString("owner",null))
    }

    @Test fun dueWindowPostsOnceWithGenericPrivateContentAndCompletingCancelsIt() = withClean {
        assumeTrue(CourseTaskAlarms.canNotify(scope))
        val store = TodoStore(scope.getSharedPreferences("hg_personal",0))
        val a = task().copy(dueAt=System.currentTimeMillis()+300_000L,remindMinutes=10)
        session("owner"); store.save("owner",listOf(a)); CourseTaskAlarms.bind(scope,"owner",false,listOf(a))
        val gen = state.getString("generation",null)!!
        val manager = scope.getSystemService(NotificationManager::class.java)!!
        val tag = "hue-task/$gen/${a.id}"
        CourseTaskAlarms.fire(scope,destination(gen,a.id))
        CourseTaskAlarms.fire(scope,destination(gen,a.id))
        assertEquals(state.getString("plan:x",null),state.getString("sent:x",null))
        val posted = manager.activeNotifications.single { it.tag == tag }.notification
        assertEquals(android.app.Notification.VISIBILITY_PRIVATE,posted.visibility)
        assertFalse(posted.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains(a.title))
        assertNotNull(posted.contentIntent)
        val done = a.copy(done=true)
        store.save("owner",listOf(done)); CourseTaskAlarms.sync(scope,"owner",false,listOf(done))
        assertFalse(manager.activeNotifications.any { it.tag == tag })
    }
}
