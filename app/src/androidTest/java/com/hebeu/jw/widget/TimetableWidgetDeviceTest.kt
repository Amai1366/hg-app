package com.hebeu.jw.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import com.hebeu.jw.R
import com.hebeu.jw.notify.ReminderSession
import com.hebeu.jw.notify.ReminderSnapshot
import java.time.LocalDate
import java.util.concurrent.FutureTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Real Android widget registration and host-side inflation. All course data is synthetic. */
class TimetableWidgetDeviceTest {
    private val device = InstrumentationRegistry.getInstrumentation()
    private val context = device.targetContext
    private val monday = LocalDate.of(2026, 12, 21)
    private val schedule = ReminderSnapshot(
        termKey = "test", currentWeek = 12, anchorEpochDay = monday.toEpochDay(), estimated = false,
        sessions = listOf(ReminderSession("测试课", "甲老师", 1, 3, 4, listOf(12), room = "测试教室")),
    )

    private fun inflate(views: RemoteViews, host: Context = context): View {
        val task = FutureTask { views.apply(host, FrameLayout(host)) }
        device.runOnMainSync(task)
        return task.get()
    }

    @Test fun mintAndCompactStyleInflateOnLargeHost() {
        val prefs = context.getSharedPreferences("jw_prefs", Context.MODE_PRIVATE)
        val original = prefs.getInt("widget_style",0)
        val options = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,260)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,260)
        }
        try {
            prefs.edit().putInt("widget_style",1).apply()
            val small = inflate(TimetableWidgetProvider.render(context,schedule,monday,options))
            assertNotNull(small.findViewById<View>(R.id.widget_small_root))
            prefs.edit().putInt("widget_style",2).apply()
            val full = inflate(TimetableWidgetProvider.render(context,schedule,monday,options))
            assertNotNull(full.findViewById<View>(R.id.widget_root))
            assertNotNull(full.background)
        } finally { prefs.edit().putInt("widget_style",original).apply() }
    }

    @Test fun longPressLauncherShortcutOpensThisInstalledVariantNotTheProductionAccount() {
        val shortcuts = requireNotNull(context.getSystemService(android.content.pm.ShortcutManager::class.java))
        val pin = shortcuts.manifestShortcuts.single { it.id == "pin_timetable" }
        val intent = requireNotNull(pin.intent)
        assertEquals("com.hebeu.jw.action.PIN_TIMETABLE", intent.action)
        val expected = ComponentName(context, com.hebeu.jw.MainActivity::class.java)
        assertEquals(expected, intent.component)
        assertEquals(expected, intent.resolveActivity(context.packageManager))
    }

    @Test fun managementQueriesSameProfileAndProviderAsSystemPicker() = kotlinx.coroutines.runBlocking {
        val manager = AppWidgetManager.getInstance(context)
        val provider = ComponentName(context, TimetableWidgetProvider::class.java)
        val status = TimetableWidgetProvider.hostStatus(context)
        assertEquals(true, status.registered)
        assertEquals(manager.getAppWidgetIds(provider).size, status.count)
        assertEquals(manager.isRequestPinAppWidgetSupported, status.supportsPin)
    }

    @Test fun systemDiscoversOurHomeScreenProviderAndLoadsThePickerLayout() {
        val component = ComponentName(context, TimetableWidgetProvider::class.java)
        val info = AppWidgetManager.getInstance(context).installedProviders.single { it.provider == component }
        assertTrue(info.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0)
        assertTrue(info.initialLayout != 0)
        assertNotNull(inflate(RemoteViews(context.packageName, info.initialLayout)))
        if (Build.VERSION.SDK_INT >= 31) {
            assertTrue(info.previewLayout != 0)
            assertNotNull(inflate(RemoteViews(context.packageName, info.previewLayout)))
        }
    }

    @Test fun beforeHostReportsSizeWeShowAnActionableCompactCardNotACroppedFullList() {
        val view = inflate(TimetableWidgetProvider.render(context, null, monday, Bundle()))
        assertEquals(R.id.widget_small_root, view.id)
        assertEquals("尚未同步课表", view.findViewById<TextView>(R.id.widget_small_title).text.toString())
        assertTrue(view.hasOnClickListeners())
    }

    @Test fun mixedLegacyHeightOptionsShowTheCourseListInPortraitAndCompactCardInLandscape() {
        val options = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 90)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 250)
        }
        val views = TimetableWidgetProvider.render(context, schedule, monday, options)
        fun host(orientation: Int) = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { this.orientation = orientation },
        )
        val tall = inflate(views, host(Configuration.ORIENTATION_PORTRAIT))
        assertEquals(R.id.widget_root, tall.id)
        assertEquals("测试课", tall.findViewById<TextView>(R.id.widget_row_name).text.toString())
        assertEquals("测试教室 · 甲老师", tall.findViewById<TextView>(R.id.widget_row_room).text.toString())
        assertTrue(tall.hasOnClickListeners())
        assertEquals(R.id.widget_small_root, inflate(views, host(Configuration.ORIENTATION_LANDSCAPE)).id)
    }

    @Test fun exactSizeLauncherCanDisplayCoursesEvenWithNoLegacyHeightOptions() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        val options = Bundle().apply {
            putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(250f, 240f)))
        }
        val views = TimetableWidgetProvider.render(context, schedule, monday, options)
        val view = inflate(views)
        assertEquals("测试课", view.findViewById<TextView>(R.id.widget_row_name).text.toString())
        val noCourses = inflate(TimetableWidgetProvider.render(context, schedule, monday.plusDays(1), options))
        assertEquals("今天没有课", noCourses.findViewById<TextView>(R.id.widget_empty).text.toString())
        val cleared = inflate(TimetableWidgetProvider.render(context, null, monday, options))
        assertTrue(cleared.findViewById<TextView>(R.id.widget_empty).text.contains("尚未同步"))
        assertEquals(0, cleared.findViewById<android.view.ViewGroup>(R.id.widget_rows).childCount)
    }
}
