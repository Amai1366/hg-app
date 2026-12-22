package com.hebeu.jw.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.hebeu.jw.AppContainer
import com.hebeu.jw.data.model.weekdayName
import com.hebeu.jw.data.repo.AuthState
import com.hebeu.jw.data.repo.OfflinePreview
import com.hebeu.jw.data.repo.readOfflinePreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material3.Text

/** Isolated from MainScaffold: an offline unlock does not create a lease or start a personal service. */
@Composable
internal fun LoggedOutAccess(vm: MainViewModel, container: AppContainer, state: AuthState.LoggedOut,
    onOpenParcels: () -> Unit, onOpenIdentity: () -> Unit) {
    val ctx = LocalContext.current
    val owner = state.offlineOwner
    var pending by remember(owner) { mutableStateOf<String?>(null) }
    var unlocked by remember(owner) { mutableStateOf(false) }
    var message by remember(owner) { mutableStateOf<String?>(null) }
    val result = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        unlocked = it.resultCode == Activity.RESULT_OK && pending != null && pending == owner &&
            (container.auth.state.value as? AuthState.LoggedOut)?.offlineOwner == owner
        pending = null
        if (!unlocked) message = "设备锁未验证，未显示本机资料。"
    }
    if (owner == null || !unlocked) {
        @Suppress("DEPRECATION")
        val open: (() -> Unit)? = owner?.let { allowed -> {
            val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            val challenge = if (km?.isDeviceSecure == true) km.createConfirmDeviceCredentialIntent("离线只读查看", "验证后只显示此账号的本机课表和待办标题") else null
            if (challenge == null) message = "本机没有可用的设备锁，暂不能离线查看。"
            else if (pending == null) {
                pending = allowed
                runCatching { result.launch(challenge) }.onFailure { pending = null; message = "无法启动设备锁验证。" }
            }
        } }
        LoginScreen(vm, state, onOpenParcels, open, onOpenIdentity, message)
        return
    }

    BackHandler { unlocked = false }
    LifecycleStartEffect(owner) { onStopOrDispose { unlocked = false } }
    val window = (ctx as? Activity)?.window
    DisposableEffect(window) {
        val wasSecure = window?.attributes?.flags?.let { it and WindowManager.LayoutParams.FLAG_SECURE != 0 } == true
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (!wasSecure) window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    var preview by remember(owner) { mutableStateOf<OfflinePreview?>(null) }
    LaunchedEffect(owner) {
        val data = withContext(Dispatchers.IO) {
            runCatching { readOfflinePreview(container.cache, owner, container.todos.offlineTitles(owner)) }.getOrDefault(OfflinePreview())
        }
        if ((container.auth.state.value as? AuthState.LoggedOut)?.offlineOwner == owner) preview = data
    }
    LazyColumn(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TextButton(onClick = { unlocked = false }) { Text("返回登录") } }
        item { Text("离线只读 · 本机副本") }
        item { Text("未连接教务，仅显示上次核对的课表原排课，不包含本地调课或最新变动。成绩、校园卡和修改操作未开放。") }
        val data = preview
        if (data == null) item { Text("正在读取本机副本…") }
        else {
            item { Text(data.term?.let { "课表 · " + it + " · 上次核对 " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(data.asOf ?: 0L)) } ?: "本机没有已核对的本学期课表。") }
            if (data.term != null && data.courses.isEmpty()) item { Text("上次核对时无排课。") }
            items(data.courses) { c -> Text(listOf(c.name, weekdayName(c.weekday), c.periodText, c.weeksRaw, c.room).filter { it.isNotBlank() }.joinToString(" · ")) }
            item { Text("未完成待办 · 本机") }
            if (data.pendingTitles.isEmpty()) item { Text("没有可离线显示的待办。历史版本的待办需登录后编辑一次才能在这里显示。") }
            items(data.pendingTitles) { Text(it) }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}
