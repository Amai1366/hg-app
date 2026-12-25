package com.hebeu.jw

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import com.hebeu.jw.card.LocalCardStorage
import com.hebeu.jw.data.local.AndroidSessionStorage
import com.hebeu.jw.data.local.CacheStore
import com.hebeu.jw.data.local.SecureStore
import com.hebeu.jw.data.repo.AuthManager
import com.hebeu.jw.data.repo.JwRepository
import com.hebeu.jw.notify.ClassReminderManager
import com.hebeu.jw.parcel.ParcelGraph
import com.hebeu.jw.parcel.ParcelIdentityPrefs
import com.hebeu.jw.power.PowerController
import com.hebeu.jw.power.PowerNotifier
import com.hebeu.jw.power.PowerStore
import com.hebeu.jw.power.PowerSyncScheduler
import com.hebeu.jw.power.powerProvider
import com.hebeu.jw.schedule.ScheduleEditStore
import com.hebeu.jw.todo.TodoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** 手写依赖容器。每次登录由 AuthManager 建立独立的网络会话。 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val prefs = appContext.getSharedPreferences("jw_prefs", Context.MODE_PRIVATE)

    /** 个人内容（作业待办、调课记录、宿舍用电）独立存放：清查询缓存不会误删。 */
    val personalPrefs = appContext.getSharedPreferences("hg_personal", Context.MODE_PRIVATE)
    val todos = TodoStore(personalPrefs)
    /** 自动模式调用「空调有电了」只读接口；演示版为模拟数据源。 */
    val power = PowerController(
        store = PowerStore(personalPrefs),
        provider = powerProvider(),
        notifyLow = { estimate, token -> PowerNotifier.notifyLow(appContext, estimate, token) },
        cancelAlert = { PowerNotifier.cancel(appContext) },
        onSyncChanged = { enabled -> PowerSyncScheduler.setEnabled(appContext, enabled) },
    )
    val scheduleEdits = ScheduleEditStore(personalPrefs)
    val parcelIdentity = ParcelIdentityPrefs(prefs)
    val cache = CacheStore(appContext)
    val reminders = ClassReminderManager(appContext, prefs)
    private val secure = SecureStore(appContext)
    internal val models = com.hebeu.jw.assistant.ModelStore(secure)
    internal val cardStorage = LocalCardStorage(appContext, secure)
    /** 独立快递模块：惰性创建，使用自己的加密存储与数据源。 */
    val parcels: ParcelGraph by lazy { ParcelGraph(appContext) }
    val auth = AuthManager(
        AndroidSessionStorage(prefs, secure),
        clearAccountData = {
            // 只传递「本机用户可能变化」事件：关闭快递页，清除本机取件记录并停用自动导入
            withContext(Dispatchers.Main) { power.attach(null) }
            parcels.onHostUserChanged()
            cardStorage.clear()
            cache.clear()
            com.hebeu.jw.changes.ChangeStore.purge(appContext)
            withContext(Dispatchers.Main) { reminders.clearAccount() }
            clearWebSession()
        },
        clearWebData = {
            parcels.onHostUserChanged()
            cardStorage.clear()
            withContext(Dispatchers.Main) { reminders.clearAccount() }
            clearWebSession()
        },
    )
    init {
        // Purge known older profile snapshots out of band even when a cold start cannot authenticate.
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            prefs.getString("username", null)?.let(cache::dropLegacyProfile)
        }
    }
    val repository = JwRepository(cache, auth) { term -> com.hebeu.jw.changes.variantDemoSchedule(appContext, term) }

    private suspend fun clearWebSession() = withContext(Dispatchers.Main) {
        WebStorage.getInstance().deleteAllData()
        val cookies = CookieManager.getInstance()
        suspendCancellableCoroutine { continuation ->
            cookies.removeAllCookies {
                cookies.flush()
                if (continuation.isActive) continuation.resume(Unit)
            }
        }
    }
}
