package com.hebeu.jw.update

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.BuildConfig
import com.hebeu.jw.ui.components.JwTextAction
import java.io.File
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusTheme

private sealed interface UpdateDialog {
    data object Checking : UpdateDialog
    data class Message(val title: String, val message: String) : UpdateDialog
    data class Offer(val metadata: UpdateMetadata, val message: String? = null) : UpdateDialog
    data class Downloading(val metadata: UpdateMetadata, val received: Long = 0) : UpdateDialog
    data class Ready(val metadata: UpdateMetadata, val file: File, val message: String? = null) : UpdateDialog
    data class Verifying(val metadata: UpdateMetadata, val file: File) : UpdateDialog
}

private data class UpdateUi(val dialog: UpdateDialog? = null, val checking: Boolean = false, val summary: String)

private class UpdateController(private val context: Context, private val scope: CoroutineScope) {
    private val config = runCatching {
        configuredUpdateSources(BuildConfig.UPDATE_MANIFEST_URLS, BuildConfig.LEGACY_UPDATE_BASE_URL)
    }
    private val sources = config.getOrNull().orEmpty()
    private val configurationMessage = if (config.isFailure) "更新来源配置无效" else "更新来源未配置"
    private val client = LiveUpdateClient(context)
    private val prefs = context.getSharedPreferences("app_update_v1", Context.MODE_PRIVATE)
    // Include installed version and configured origin/path, so a new build or service starts fresh.
    private val preferencePrefix = "${BuildConfig.VERSION_CODE}_${sources.hashCode()}_"
    private fun key(name: String): String = preferencePrefix + name
    val ui = MutableStateFlow(UpdateUi(summary = if (sources.isEmpty()) configurationMessage else "回到前台时自动检查"))
    private var job: Job? = null
    @Volatile private var generation = 0

    fun check(manual: Boolean = false) {
        if (job?.isActive == true || !manual && ui.value.dialog != null) return
        if (sources.isEmpty()) {
            if (manual) ui.value = UpdateUi(UpdateDialog.Message("检查更新", configurationMessage), summary = configurationMessage)
            return
        }
        val now = System.currentTimeMillis()
        if (!manual && !automaticCheckDue(now, prefs.getLong(key("last_attempt"), 0))) return
        // Persist the attempt before the request (including failed attempts) to avoid retry storms.
        prefs.edit().putLong(key("last_attempt"), now).apply()
        val run = ++generation
        ui.value = UpdateUi(if (manual) UpdateDialog.Checking else null, checking = true, summary = "正在检查更新…")
        job = scope.launch {
            try {
                val metadata = client.metadata(sources)
                if (generation != run) return@launch
                if (metadata == null) {
                    ui.value = UpdateUi(if (manual) UpdateDialog.Message("暂未发布更新", "更新服务已连接，但尚未发布可下载的新版本。") else null,
                        summary = "暂未发布更新")
                    return@launch
                }
                val installed = withContext(Dispatchers.IO) { client.installedVersion() }
                if (generation != run) return@launch
                val decision = decideUpdate(metadata, installed, Build.VERSION.SDK_INT)
                val result = when (decision) {
                    UpdateDecision.CURRENT -> UpdateUi(
                        if (manual) UpdateDialog.Message("已是最新版本", "当前版本 v${BuildConfig.VERSION_NAME}。") else null,
                        summary = "当前已是最新版本",
                    )
                    UpdateDecision.OLDER -> UpdateUi(
                        if (manual) UpdateDialog.Message("当前版本较新", "服务发布版本 v${metadata.versionName} 低于本机版本，不允许降级安装。") else null,
                        summary = "当前版本高于发布版本",
                    )
                    UpdateDecision.INCOMPATIBLE -> UpdateUi(
                        if (manual) UpdateDialog.Message("新版本暂不兼容", "v${metadata.versionName} 需要更高的 Android 版本（API ${metadata.minSdk}）。") else null,
                        summary = "有新版本，但当前系统不兼容",
                    )
                    UpdateDecision.AVAILABLE -> {
                        val prompt = manual || canAutoPrompt(
                            metadata.versionCode, prefs.getInt(key("skip"), 0), prefs.getInt(key("later_version"), 0),
                            prefs.getLong(key("later_at"), 0), System.currentTimeMillis(),
                        )
                        UpdateUi(if (prompt) UpdateDialog.Offer(metadata) else null, summary = "发现新版 v${metadata.versionName}")
                    }
                }
                ui.value = result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation != run) return@launch
                val message = if (e is UpdateFailure) e.message.orEmpty() else "暂时无法检查更新，请稍后重试。"
                ui.value = UpdateUi(if (manual) UpdateDialog.Message("检查更新失败", message) else null,
                    summary = "暂时无法检查更新")
            }
        }
    }

    fun postpone(metadata: UpdateMetadata, skip: Boolean = false) {
        if (skip) prefs.edit().putInt(key("skip"), metadata.versionCode).apply()
        else prefs.edit().putInt(key("later_version"), metadata.versionCode)
            .putLong(key("later_at"), System.currentTimeMillis()).apply()
        ui.value = UpdateUi(summary = "发现新版 v${metadata.versionName}")
    }

    fun download(metadata: UpdateMetadata) {
        if (job?.isActive == true) return
        val run = ++generation
        ui.value = UpdateUi(UpdateDialog.Downloading(metadata), summary = "正在下载更新…")
        job = scope.launch {
            try {
                val file = client.download(metadata) { received ->
                    // The callback is on the HTTP worker. StateFlow updates are thread-safe; ignore stale callbacks.
                    ui.update { current ->
                        val downloading = current.dialog as? UpdateDialog.Downloading
                        if (generation == run && downloading?.metadata == metadata)
                            current.copy(dialog = UpdateDialog.Downloading(metadata, received)) else current
                    }
                }
                if (generation == run) ui.value = UpdateUi(UpdateDialog.Ready(metadata, file),
                    summary = "更新包已验证，等待安装")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == run) ui.value = UpdateUi(
                    UpdateDialog.Offer(metadata, if (e is UpdateFailure) e.message else "下载失败，请重试。"),
                    summary = "更新下载未完成",
                )
            }
        }
    }

    fun install(metadata: UpdateMetadata, file: File) {
        if (job?.isActive == true) return
        // Never request settings permission until the user explicitly taps the install action.
        if (!context.packageManager.canRequestPackageInstalls()) {
            try {
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                ui.value = UpdateUi(UpdateDialog.Ready(metadata, file, "请在系统设置允许本应用安装，返回后再次点安装。"),
                    summary = "等待安装权限")
            } catch (_: Exception) {
                ui.value = UpdateUi(UpdateDialog.Ready(metadata, file, "无法打开安装权限设置，请检查设备的安装限制。"),
                    summary = "安装权限不可用")
            }
            return
        }
        val run = ++generation
        ui.value = UpdateUi(UpdateDialog.Verifying(metadata, file), summary = "正在再次校验安装包…")
        job = scope.launch {
            try {
                client.recheckForInstall(file, metadata)
                if (generation != run) return@launch
                val uri = client.contentUri(file)
                // Android's package installer validates and prompts; this app never silently installs.
                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    .apply { clipData = ClipData.newUri(context.contentResolver, "HUE助手更新包", uri) }
                context.startActivity(intent)
                ui.value = UpdateUi(UpdateDialog.Ready(metadata, file, "请在系统安装界面确认；尚未确认安装结果。"),
                    summary = "已打开系统安装界面")
            } catch (e: CancellationException) {
                throw e
            } catch (e: UpdateFailure) {
                if (generation == run) {
                    // A changed or unverified archive is never shared with the installer.
                    ui.value = UpdateUi(UpdateDialog.Offer(metadata, e.message), summary = "安装包需重新下载")
                }
            } catch (_: Exception) {
                if (generation == run) ui.value = UpdateUi(UpdateDialog.Ready(metadata, file,
                    "无法打开系统安装界面，请确认设备允许安装外部应用。"), summary = "系统安装界面不可用")
            }
        }
    }

    fun dismiss() {
        when (val current = ui.value.dialog) {
            is UpdateDialog.Offer -> postpone(current.metadata)
            is UpdateDialog.Ready -> postpone(current.metadata)
            is UpdateDialog.Downloading -> {
                generation++
                job?.cancel()
                ui.value = UpdateUi(UpdateDialog.Offer(current.metadata, "下载已取消。"), summary = "发现新版 v${current.metadata.versionName}")
            }
            is UpdateDialog.Verifying -> {
                generation++
                job?.cancel()
                ui.value = UpdateUi(UpdateDialog.Ready(current.metadata, current.file), summary = "更新包已验证，等待安装")
            }
            UpdateDialog.Checking -> {
                generation++
                job?.cancel()
                ui.value = UpdateUi(summary = "检查更新已取消")
            }
            else -> ui.update { it.copy(dialog = null) }
        }
    }
}

private val LocalUpdater = staticCompositionLocalOf<UpdateController?> { null }

/**
 * One updater per main themed app composition. Only the ON_RESUME event performs a lightweight,
 * throttled check; no WorkManager, background service, scheduled alarms or persistent network task.
 */
@Composable
fun AppUpdateHost(content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val controller = remember(context, scope) { UpdateController(context, scope) }
    val state by controller.ui.collectAsStateWithLifecycle()
    DisposableEffect(lifecycle, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) controller.check()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    CompositionLocalProvider(LocalUpdater provides controller) {
        content()
        state.dialog?.let { UpdateDialogContent(it, controller) }
    }
}

/** Insert directly as a row in the About screen's existing CampusListSection. */
@Composable
fun CheckUpdateAction() {
    val controller = LocalUpdater.current
    if (controller == null) {
        CampusListRow("检查更新", subtitle = "更新模块未就绪")
        return
    }
    val state by controller.ui.collectAsStateWithLifecycle()
    CampusListRow("检查更新", subtitle = state.summary, chevron = !state.checking,
        onClick = { if (!state.checking) controller.check(manual = true) })
}

@Composable
private fun UpdateDialogContent(dialog: UpdateDialog, controller: UpdateController) {
    val cs = CampusTheme.colorScheme
    val styles = CampusTheme.textStyles
    val title = when (dialog) {
        UpdateDialog.Checking -> "检查更新"
        is UpdateDialog.Message -> dialog.title
        is UpdateDialog.Offer -> "发现新版本 v${dialog.metadata.versionName}"
        is UpdateDialog.Downloading -> "正在下载更新"
        is UpdateDialog.Ready -> "安装包已准备好"
        is UpdateDialog.Verifying -> "正在校验安装包"
    }
    AlertDialog(
        onDismissRequest = controller::dismiss, containerColor = cs.surface,
        title = { Text(title, style = styles.navTitle, color = cs.onSurface) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (dialog) {
                    UpdateDialog.Checking -> {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = cs.primary)
                        Text("正在读取发布版本信息…", color = cs.onSurfaceVariant, style = styles.body)
                    }
                    is UpdateDialog.Message -> Text(dialog.message, color = cs.onSurface, style = styles.body)
                    is UpdateDialog.Offer -> {
                        Text("当前 v${BuildConfig.VERSION_NAME} · 安装包 ${formatBytes(dialog.metadata.sizeBytes)}",
                            color = cs.onSurfaceVariant, style = styles.footnote)
                        Text("更新内容", color = cs.onSurface, style = styles.navTitle)
                        Text(dialog.metadata.notes.ifBlank { "本次发布未提供详细说明。" }, color = cs.onSurface, style = styles.body)
                        dialog.message?.let { Text(it, color = cs.onSurfaceVariant, style = styles.footnote) }
                        Text("下载后会校验完整性、版本和应用签名，仍需你确认安装。",
                            color = cs.onSurfaceVariant, style = styles.footnote)
                    }
                    is UpdateDialog.Downloading -> {
                        val fraction = (dialog.received.toDouble() / dialog.metadata.sizeBytes).toFloat().coerceIn(0f, 1f)
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = cs.primary)
                        Text("${(fraction * 100).toInt()}% · ${formatBytes(dialog.received)} / ${formatBytes(dialog.metadata.sizeBytes)}",
                            color = cs.onSurface, style = styles.body)
                        Text("下载完成后还需校验安装包。", color = cs.onSurfaceVariant, style = styles.footnote)
                    }
                    is UpdateDialog.Ready -> {
                        Text("v${dialog.metadata.versionName} · 完整性与应用签名已校验。",
                            color = cs.onSurface, style = styles.body)
                        Text(dialog.message ?: "点安装更新后，Android 将显示系统安装确认。如需授权安装来源，请返回应用再次点安装。",
                            color = cs.onSurfaceVariant, style = styles.footnote)
                    }
                    is UpdateDialog.Verifying -> {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = cs.primary)
                        Text("安装前再次校验完整性与签名…", color = cs.onSurfaceVariant, style = styles.body)
                    }
                }
            }
        },
        confirmButton = {
            when (dialog) {
                is UpdateDialog.Offer -> JwTextAction("下载更新", { controller.download(dialog.metadata) })
                is UpdateDialog.Ready -> JwTextAction("安装更新", { controller.install(dialog.metadata, dialog.file) })
                is UpdateDialog.Message -> JwTextAction("知道了", controller::dismiss)
                else -> JwTextAction("取消", controller::dismiss)
            }
        },
        dismissButton = {
            when (dialog) {
                is UpdateDialog.Offer -> Row {
                    JwTextAction("跳过此版本", { controller.postpone(dialog.metadata, skip = true) })
                    JwTextAction("稍后", { controller.postpone(dialog.metadata) })
                }
                is UpdateDialog.Ready -> JwTextAction("稍后", { controller.postpone(dialog.metadata) })
                else -> Unit
            }
        },
    )
}

private fun formatBytes(bytes: Long): String = String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
