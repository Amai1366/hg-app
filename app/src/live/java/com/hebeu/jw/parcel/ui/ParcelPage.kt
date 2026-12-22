package com.hebeu.jw.parcel.ui

import android.content.Context
import android.service.notification.NotificationListenerService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.parcel.LocalPickup
import com.hebeu.jw.parcel.ParcelGraph
import com.hebeu.jw.parcel.ParcelIdentityPrefs
import com.hebeu.jw.parcel.PickupDestination
import com.hebeu.jw.parcel.ParcelState
import com.hebeu.jw.parcel.ParcelPhase
import com.hebeu.jw.parcel.PickupCodeState
import com.hebeu.jw.parcel.visibleParcels
import com.hebeu.jw.parcel.groupParcelSources
import com.hebeu.jw.parcel.PickupImport
import com.hebeu.jw.parcel.RETENTION
import com.hebeu.jw.parcel.parcelSources
import com.hebeu.jw.parcel.pendingGroups
import com.hebeu.jw.parcel.readScreenshot
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.components.SectionHeader
import com.hebeu.jw.ui.components.JwPrimaryCapsule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.hebeu.jw.ui.kit.CampusTextField
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusListCard
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusLazyCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

@Composable
internal fun ParcelPage(graph: ParcelGraph, viewModels: List<ParcelViewModel>, onBack: () -> Unit) {
    val context = LocalContext.current
    val inbox = graph.inbox
    val scope = rememberCoroutineScope()
    val revision by inbox.revision.collectAsStateWithLifecycle()
    val listening by inbox.listening.collectAsStateWithLifecycle()
    val error by inbox.error.collectAsStateWithLifecycle()
    var foreground by remember { mutableStateOf(false) }
    var granted by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<LocalPickup>?>(null) }
    var enlarged by remember { mutableStateOf<String?>(null) }
    var askAccess by remember { mutableStateOf(false) }
    var askClear by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(emptyList<LocalPickup>()) }
    var message by remember { mutableStateOf<String?>(null) }
    var selectedPlatform by remember { mutableStateOf<String?>(null) }
    var platformNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val identityPrefs = remember { ParcelIdentityPrefs(context.getSharedPreferences("jw_prefs", Context.MODE_PRIVATE)) }
    var identityNote by remember { mutableStateOf<String?>(null) }
    fun openDestination(destination: PickupDestination) {
        if (openPickupDestination(context, destination)) {
            destination.platform?.let(identityPrefs::setPreferred)
            identityNote = null
        } else {
            identityNote = "无法打开${destination.label}，请检查对应应用或浏览器。"
        }
    }
    val platformStates = viewModels.map { it.state.collectAsStateWithLifecycle().value }
    val hasExpiry = platformStates.any { s -> s.parcels.any { it.code?.expiresAt != null } }
    LaunchedEffect(hasExpiry, foreground) {
        platformNow = System.currentTimeMillis()
        while (hasExpiry && foreground) {
            delay(1000)
            platformNow = System.currentTimeMillis()
        }
    }
    val clusters = groupParcelSources(platformStates.associate { s ->
        s.sourceId to s.visibleParcels(platformNow)
    })
    val platformDisplay = ParcelState(parcels = clusters.map { it.display })
    val sourceNames = platformStates.associate { it.sourceId to it.providerName }

    LifecycleResumeEffect(Unit) {
        foreground = true
        granted = context.hasAccess()
        if (granted && inbox.enabled) {
            if (!inbox.listening.value) runCatching { NotificationListenerService.requestRebind(context.listener()) }
            inbox.scanRequests.tryEmit(Unit)
        }
        onPauseOrDispose {
            foreground = false
            enlarged = null
            selectedPlatform = null
            entries = null
        }
    }
    LaunchedEffect(foreground, revision) {
        if (!foreground) return@LaunchedEffect
        while (true) {
            val records = inbox.read()
            entries = records
            val firstExpiry = records.minOfOrNull { it.at + RETENTION } ?: break
            delay((firstExpiry - System.currentTimeMillis()).coerceAtLeast(1))
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            message = null
            try {
                preview = readScreenshot(context, uri)
                if (preview.isEmpty()) message = "未找到取件码，请选清晰的取件页截图，或点「添加」粘贴文字。"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = "无法识别这张图片，请换一张或粘贴取件文字。"
            } finally {
                busy = false
            }
        }
    }

    fun settings() {
        if (!context.accessSettings()) message = "请在系统设置中搜索「通知使用权」，选择「HUE助手 · 快递取件码」。"
    }

    val cs = CampusTheme.colorScheme
    val state = ParcelState(parcels = entries.orEmpty().map { it.asParcel() })
    val now = System.currentTimeMillis()
    val groups = state.pendingGroups(now)
    val enabled = remember(revision) { inbox.enabled }
    CampusLazyCompactTitleScaffold(
        title = "我的快递",
        subtitle = "本机记录与平台包裹",
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = { JwTextAction("添加", onClick = { importing = true }) },
    ) {
        item { SectionHeader("本机记录", subtitle = "通知、截图和手动收录的取件码，未经平台核验。") }
        error?.let { item { Banner(it, BannerKind.WARNING) } }
        message?.let { item { Banner(it, BannerKind.INFO) } }
        if (entries != null && error == null && groups.isEmpty()) {
            item { SectionHeader("还没有取件记录", subtitle = "这里只显示已收录的码，全部包裹请到平台查看。") }
        }
        if (groups.isNotEmpty()) {
            item { SectionHeader("待取记录 · " + state.parcels.size, subtitle = "请核对原码，取走后点「已取件」移除。") }
            for (group in groups) {
                item(key = group.key) { SectionHeader(group.title) }
                items(group.items, key = { it.id }) { parcel ->
                    ParcelCard(parcel, now, state.capabilities, { enlarged = it.id }, {}, onCollected = {
                        scope.launch { inbox.remove(parcel.id) }
                    })
                }
            }
        }
        item {
            CampusListCard {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("取件平台", style = CampusTheme.textStyles.navTitle, color = cs.onSurface)
                    Text("优先打开对应应用，未安装时尝试网页。仅菜鸟入口直达身份码，其他入口需在平台内查看。", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    PickupDestination.entries.take(3).forEach { destination ->
                        JwPrimaryCapsule(destination.label, { openDestination(destination) },
                            modifier = Modifier.fillMaxWidth(), icon = "external-link")
                    }
                    PickupDestination.entries.drop(3).chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth()) {
                            pair.forEach { destination ->
                                JwTextAction(destination.label, { openDestination(destination) }, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    identityNote?.let { note ->
                        Text(note, style = CampusTheme.textStyles.footnote, color = cs.error)
                    }
                }
            }
        }
        item {
            CampusListCard {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        when {
                            !enabled -> "自动收取取件码"
                            !granted -> "等待通知授权"
                            !listening -> "通知服务尚未连接"
                            else -> "正在接收快递通知"
                        },
                        style = CampusTheme.textStyles.navTitle, color = cs.onSurface,
                    )
                    Text(
                        if (enabled && granted && listening) "从通知栏收录取件码。通知已清除或未显示码时，可导入平台截图。"
                        else "开启后自动识别购物与快递应用的通知。也可直接导入截图，无需授权通知。",
                        style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        JwTextAction(
                            when {
                                !enabled -> "开启自动收取"
                                !granted || !listening -> "检查授权"
                                else -> "扫描通知栏"
                            },
                            onClick = {
                                when {
                                    !enabled -> askAccess = true
                                    !granted || !listening -> settings()
                                    else -> {
                                        inbox.scanRequests.tryEmit(Unit)
                                        message = "已请求扫描当前通知。只能收录仍在通知栏、含明确取件码的快递通知。"
                                    }
                                }
                            },
                        )
                        JwTextAction(if (busy) "识别中…" else "导入截图", onClick = {
                            runCatching { pick.launch("image/*") }.onFailure { message = "无法打开图片选择器，请粘贴文字。" }
                        }, enabled = !busy)
                    }
                }
            }
        }
        item { SectionHeader("平台包裹", subtitle = "各来源独立授权和刷新，关闭来源可停止同步。") }
        if (viewModels.isEmpty()) {
            item { Banner("尚未配置获授权的包裹列表服务。你仍可使用本机记录或前往平台查看。", BannerKind.INFO) }
        }
        items(viewModels) { vm -> PlatformSourceCard(vm) }
        for (group in platformDisplay.pendingGroups(platformNow)) {
            item(key = "platform-group:" + group.key) { SectionHeader(group.title) }
            for (parcel in group.items) {
                val cluster = clusters.first { it.display === parcel }
                item(key = "platform:" + cluster.key) {
                    Column {
                        Text(cluster.members.mapNotNull { sourceNames[it.sourceId] }.distinct().joinToString(" · "),
                            style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                        ParcelCard(parcel, platformNow, com.hebeu.jw.parcel.ParcelCapabilities(),
                            { selectedPlatform = cluster.key }, {})
                    }
                }
            }
        }
        item {
            Column {
                SectionHeader("本机管理", subtitle = "记录在本机加密保存，7 天后不再显示。退出或切换教务账号会清空记录并停用自动收取。")
                if (enabled) JwTextAction("停用自动收取", onClick = { inbox.setEnabled(false) })
                if (granted) JwTextAction("管理系统通知使用权", onClick = ::settings)
                JwTextAction("清空本机记录", onClick = { askClear = true }, color = cs.error)
                JwBottomSpacer()
            }
        }
    }

    if (!foreground) return
    selectedPlatform?.let { key ->
        val code = clusters.firstOrNull { it.key == key }?.display?.code
            ?.takeIf { it.state == PickupCodeState.AVAILABLE }?.value
        Confirm("平台取件码", "关闭", { selectedPlatform = null }, { selectedPlatform = null }) {
            Text(code ?: "取件码当前不可用", style = CampusTheme.textStyles.largeTitle, color = cs.primary)
        }
    }
    if (askAccess) Confirm("开启自动收取？", "同意并开启", { askAccess = false }, {
        askAccess = false
        inbox.setEnabled(true)
        if (granted) {
            inbox.scanRequests.tryEmit(Unit)
            if (!listening) runCatching { NotificationListenerService.requestRebind(context.listener()) }
        } else settings()
    }) {
        Text("系统的通知使用权允许访问所有应用的通知。本功能仅检查" +
            parcelSources.values.joinToString("、") +
            "的当前和新增通知，提取取件码、站点、快递公司和运单尾号。本机加密保存，不上传通知、不读取短信。可随时停用，并在系统设置撤销权限。",
            color = cs.onSurfaceVariant)
    }
    if (askClear) Confirm("清空本机记录？", "确认清空", { askClear = false }, {
        askClear = false
        scope.launch { inbox.clear(disable = false) }
    }) { Text("所有已收录的取件码都会移除，平台上的包裹不受影响。", color = cs.onSurfaceVariant) }
    if (importing) TextImport({ importing = false }) {
        importing = false
        preview = it
    }
    if (preview.isNotEmpty()) Review(preview, { preview = emptyList() }) { selected ->
        scope.launch {
            if (inbox.add(selected)) {
                preview = emptyList()
                message = "已保存到本机，相同来源的重复记录会合并。"
            } else preview = emptyList()
        }
    }
    entries?.firstOrNull { it.id == enlarged }?.let { entry ->
        AlertDialog(
            onDismissRequest = { enlarged = null }, containerColor = cs.surface,
            title = { Text(entry.station.ifBlank { "取件码" }, color = cs.onSurface) },
            text = { Text(entry.code, style = CampusTheme.textStyles.largeTitle.copy(fontWeight = FontWeight.Bold), color = cs.primary) },
            confirmButton = { JwTextAction("关闭", onClick = { enlarged = null }) },
        )
    }
}

@Composable
private fun PlatformSourceCard(vm: ParcelViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    var disconnect by remember { mutableStateOf(false) }
    val cs = CampusTheme.colorScheme
    CampusListCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(state.providerName, style = CampusTheme.textStyles.navTitle, color = cs.onSurface)
            state.notice?.let { Text(it, color = cs.onSurfaceVariant) }
            when (state.phase) {
                ParcelPhase.DISCONNECTED -> {
                    Text("连接本人账号后查询此来源的包裹。", color = cs.onSurfaceVariant)
                    if (state.deviceLocked) JwTextAction("验证设备锁", onClick = vm::onForeground)
                    else JwTextAction("连接此来源", onClick = vm::connect)
                }
                ParcelPhase.CONNECTING -> {
                    Text("等待平台授权", color = cs.onSurfaceVariant)
                    JwTextAction("取消连接", onClick = vm::cancelConnect)
                }
                ParcelPhase.CONNECTED -> {
                    state.lastVerifiedAt?.let {
                        val time = java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm")
                            .withZone(java.time.ZoneId.of("Asia/Shanghai"))
                            .format(java.time.Instant.ofEpochMilli(it))
                        Text("上次完整核对 $time", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    }
                    if (state.refreshing) Text("正在核对…", color = cs.onSurfaceVariant)
                    state.error?.let { Banner(it, BannerKind.WARNING) }
                    if (state.partial) Banner("包裹未收全，请稍后刷新。", BannerKind.WARNING)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        JwTextAction("刷新此来源", onClick = vm::refresh, enabled = !state.refreshing)
                        JwTextAction("解除连接", onClick = { disconnect = true })
                    }
                    if (state.confirmedEmpty) Text("此来源暂无待取件", color = cs.onSurfaceVariant)
                }
            }
        }
    }
    if (disconnect && state.connected) {
        Confirm("解除此来源？", "确认解除", { disconnect = false }, {
            disconnect = false
            vm.disconnect()
        }) { Text("清除本机授权并尝试撤销服务商授权。其他来源不受影响。", color = cs.onSurfaceVariant) }
    }
}

@Composable
private fun Confirm(title: String, action: String, cancel: () -> Unit, confirm: () -> Unit, body: @Composable () -> Unit) {
    val cs = CampusTheme.colorScheme
    AlertDialog(
        onDismissRequest = cancel, containerColor = cs.surface,
        title = { Text(title, color = cs.onSurface, style = CampusTheme.textStyles.titleLarge) },
        text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) { body() } },
        confirmButton = { JwTextAction(action, onClick = confirm) },
        dismissButton = { JwTextAction("取消", onClick = cancel) },
    )
}

@Composable
private fun TextImport(cancel: () -> Unit, onParsed: (List<LocalPickup>) -> Unit) {
    var raw by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    Confirm("添加取件码", "下一步", cancel, {
        val code = PickupImport.normalize(raw)
        val at = System.currentTimeMillis()
        val parsed = if (PickupImport.valid(code)) listOf(LocalPickup("手动添加", at, code))
            else PickupImport.parse(raw, "粘贴文字", at, automatic = false)
        if (parsed.isEmpty()) invalid = true else onParsed(parsed)
    }) {
        CampusTextField(value = raw, onValueChange = { raw = it.take(8192); invalid = false },
            placeholder = "输入取件码或粘贴取件通知", singleLine = false)
        if (invalid) Text("未找到可用的取件码，请单独输入码值。", color = CampusTheme.colorScheme.error)
    }
}

@Composable
private fun Review(initial: List<LocalPickup>, cancel: () -> Unit, save: (List<LocalPickup>) -> Unit) {
    var rows by remember(initial) { mutableStateOf(initial) }
    val valid = rows.all { PickupImport.valid(it.code) }
    Confirm("核对取件码", "保存", cancel, { if (valid) save(rows) }) {
        Text("请对照原文修正，删除无关记录。", color = CampusTheme.colorScheme.onSurfaceVariant)
        rows.forEachIndexed { index, row ->
            fun edit(next: LocalPickup) { rows = rows.toMutableList().apply { set(index, next) } }
            if (rows.size > 1) JwTextAction("移除第 " + (index + 1) + " 条", onClick = { rows = rows - row })
            CampusTextField(value = row.code, onValueChange = { edit(row.copy(code = PickupImport.normalize(it).take(20))) },
                placeholder = "取件码", singleLine = true)
            if (!PickupImport.valid(row.code)) Text("请核对码值", color = CampusTheme.colorScheme.error)
            CampusTextField(value = row.station, onValueChange = { edit(row.copy(station = it.take(48))) },
                placeholder = "取件点（选填）", singleLine = true)
        }
    }
}
