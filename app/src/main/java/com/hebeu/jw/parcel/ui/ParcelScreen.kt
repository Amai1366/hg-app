package com.hebeu.jw.parcel.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.parcel.Parcel
import com.hebeu.jw.parcel.ParcelCapabilities
import com.hebeu.jw.parcel.ParcelPhase
import com.hebeu.jw.parcel.ParcelState
import com.hebeu.jw.parcel.ParcelStatus
import com.hebeu.jw.parcel.PendingSummary
import com.hebeu.jw.parcel.PickupCodeState
import com.hebeu.jw.parcel.PickupDestination
import com.hebeu.jw.parcel.codeHint
import com.hebeu.jw.parcel.historyParcels
import com.hebeu.jw.parcel.inTransitParcels
import com.hebeu.jw.parcel.pendingGroups
import com.hebeu.jw.parcel.visibleParcels
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.CampusGlass
import com.hebeu.jw.ui.components.ErrorView
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.components.JwPrimaryCapsule
import com.hebeu.jw.ui.components.Pill
import com.hebeu.jw.ui.components.SectionHeader
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import androidx.compose.material3.IconButton
import com.hebeu.jw.ui.kit.CampusButton
import com.hebeu.jw.ui.kit.CampusButtonStyle
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListButton
import com.hebeu.jw.ui.kit.CampusListCard
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusLazyCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusDefaults
import com.hebeu.jw.ui.kit.CampusTheme

/**
 * 「我的快递」独立页面。页面只负责展示与转发操作，状态与同步规则都在 [com.hebeu.jw.parcel.ParcelRepository]。
 * 取件码只存在于内存与当前组合中，不写入可恢复状态、剪贴板或日志。
 */
@Composable
fun ParcelScreen(vm: ParcelViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val now = rememberCodeClock(state)
    var confirmConnect by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var enlarged by remember { mutableStateOf<Parcel?>(null) }
    var externalDialog by remember { mutableStateOf<String?>(null) }
    var identityDialog by remember { mutableStateOf<PickupDestination?>(null) }

    CampusLazyCompactTitleScaffold(
        title = "我的快递",
        subtitle = when {
            state.demo -> "${state.providerName} · 离线演示"
            state.connected -> state.providerName
            else -> "独立于教务的快递服务"
        },
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            if (state.connected) {
                IconButton(onClick = vm::refresh) {
                    CampusIcon("refresh-cw", contentDescription = "刷新快递")
                }
            }
        },
    ) {
        if (state.demo) {
            item { Banner("离线演示：以下包裹、取件点和取件码均为虚构样例。", BannerKind.DEMO) }
        }
        item {
            CampusListCard {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("取件平台", style = CampusTheme.textStyles.navTitle, color = CampusTheme.colorScheme.onSurface)
                    Text(
                        "点击对应平台进入取件页面（演示）。",
                        style = CampusTheme.textStyles.footnote, color = CampusTheme.colorScheme.onSurfaceVariant,
                    )
                    PickupDestination.entries.take(3).forEach { destination ->
                        JwPrimaryCapsule(destination.label, { identityDialog = destination }, modifier = Modifier.fillMaxWidth(), icon = "external-link")
                    }
                    PickupDestination.entries.drop(3).chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth()) {
                            pair.forEach { destination ->
                                JwTextAction(destination.label, { identityDialog = destination }, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        state.notice?.let { notice -> item { Banner(notice, BannerKind.INFO) } }

        when {
            state.phase == ParcelPhase.CONNECTING && !state.connected -> item { ConnectingCard() }
            !state.connected -> item {
                ConnectCard(state) {
                    if (state.demo) confirmConnect = true else vm.connect()
                }
            }
            else -> connectedItems(
                state = state,
                now = now,
                onRetry = vm::refresh,
                onEnlarge = { enlarged = it },
                onOfficial = { url ->
                    if (state.demo) {
                        externalDialog = "演示版不打开外部页面。\n真实版本会在此打开服务商官方查看入口。"
                    } else {
                        openExternal(context, url) { externalDialog = it }
                    }
                },
                onDisconnect = { confirmDisconnect = true },
            )
        }
        item { JwBottomSpacer() }
    }

    if (confirmConnect) {
        AlertDialog(
            onDismissRequest = { confirmConnect = false },
            containerColor = CampusTheme.colorScheme.surface,
            title = { Text("连接我的快递（演示）", style = CampusTheme.textStyles.titleLarge, color = CampusTheme.colorScheme.onSurface) },
            text = {
                Text(
                    "演示版将模拟一次服务商授权：授权后列出本人待取包裹、取件点和取件码。不会访问网络，也不会读取短信或通知。",
                    color = CampusTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmConnect = false; vm.connect() }) {
                    Text("同意并连接", color = CampusTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmConnect = false }) {
                    Text("取消", color = CampusTheme.colorScheme.onSurfaceVariant)
                }
            },
        )
    }

    if (confirmDisconnect && state.connected) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            containerColor = CampusTheme.colorScheme.surface,
            title = { Text("解除连接？", style = CampusTheme.textStyles.titleLarge, color = CampusTheme.colorScheme.onSurface) },
            text = {
                Text(
                    "本机会立即清除包裹摘要和取件码，并按服务商约定撤销授权。之后查看需要重新连接。退出教务与解除快递连接是两个独立操作。",
                    color = CampusTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDisconnect = false; vm.disconnect() }) {
                    Text("确认解除", color = CampusTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisconnect = false }) {
                    Text("取消", color = CampusTheme.colorScheme.onSurfaceVariant)
                }
            },
        )
    }

    enlarged?.let { selected ->
        val current = state.visibleParcels(now).firstOrNull { it.id == selected.id }
        val value = current?.code?.takeIf { it.state == PickupCodeState.AVAILABLE }?.value
        AlertDialog(
            onDismissRequest = { enlarged = null },
            containerColor = CampusTheme.colorScheme.surface,
            title = { Text("取件码", style = CampusTheme.textStyles.titleLarge, color = CampusTheme.colorScheme.onSurface) },
            text = {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (value != null) {
                        Text(
                            value,
                            style = CampusTheme.textStyles.largeTitle.copy(fontWeight = FontWeight.Bold, letterSpacing = 3.sp, textAlign = TextAlign.Center),
                            color = CampusTheme.colorScheme.primary,
                        )
                    } else {
                        Text("取件码当前不可用", style = CampusTheme.textStyles.subhead, color = CampusTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "${selected.carrier} · 尾号 ${selected.waybillTail}\n${selected.stationName ?: "取件点待确认"}",
                        style = CampusTheme.textStyles.subhead.copy(textAlign = TextAlign.Center),
                        color = CampusTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "取件码仅用于本人取件，请勿分享给他人。",
                        style = CampusTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                        color = CampusTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { enlarged = null }) { Text("关闭", color = CampusTheme.colorScheme.primary) }
            },
        )
    }

    externalDialog?.let { message ->
        AlertDialog(
            onDismissRequest = { externalDialog = null },
            containerColor = CampusTheme.colorScheme.surface,
            title = { Text("去官方查看", style = CampusTheme.textStyles.titleLarge, color = CampusTheme.colorScheme.onSurface) },
            text = { Text(message, color = CampusTheme.colorScheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(onClick = { externalDialog = null }) { Text("知道了", color = CampusTheme.colorScheme.primary) }
            },
        )
    }

    identityDialog?.let { destination ->
        AlertDialog(
            onDismissRequest = { identityDialog = null },
            containerColor = CampusTheme.colorScheme.surface,
            title = { Text(destination.label, style = CampusTheme.textStyles.titleLarge, color = CampusTheme.colorScheme.onSurface) },
            text = { Text("演示版：模拟打开${destination.label}。", color = CampusTheme.colorScheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(onClick = { identityDialog = null }) { Text("知道了", color = CampusTheme.colorScheme.primary) }
            },
        )
    }
}

private fun LazyListScope.connectedItems(
    state: ParcelState,
    now: Long,
    onRetry: () -> Unit,
    onEnlarge: (Parcel) -> Unit,
    onOfficial: (String) -> Unit,
    onDisconnect: () -> Unit,
) {
    val parcels = state.visibleParcels(now)
    val groups = state.pendingGroups(now)
    val inTransit = state.inTransitParcels(now)
    val history = state.historyParcels(now)
    val summary = state.pendingSummary

    state.error?.let { error ->
        if (!state.loadedOnce && parcels.isEmpty()) {
            item { ErrorView(error, onRetry = onRetry, title = "更新失败") }
        } else {
            item { RetryBanner("更新失败", error, onRetry) }
        }
    }
    if (state.partial) {
        item { RetryBanner("部分包裹未更新", "部分分页未能获取，已核对的包裹仍可查看。", onRetry) }
    }

    when {
        state.phase == ParcelPhase.CONNECTING -> item { SyncingCard("正在恢复连接…") }
        state.refreshing && !state.loadedOnce -> item { SyncingCard("正在获取包裹") }
    }

    if (summary != null) {
        if (state.loadedOnce && state.complete && summary.pendingCount == 0) {
            item { EmptyPendingCard(state.lastVerifiedAt, now) }
        } else if (summary.pendingCount > 0) {
            item { SummaryCard(summary, state.lastVerifiedAt, stale = !state.complete, now = now) }
        }
    }

    if (groups.isNotEmpty()) {
        if (summary != null && summary.pendingCount > 0) {
            item { SectionHeader("待取件", subtitle = if (state.complete) null else "未收全，暂不更新总数") }
        }
        for (group in groups) {
            item(key = "group-${group.key}") {
                val cs = CampusTheme.colorScheme
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CampusIcon("map-pin", tint = cs.primary, size = 16.dp, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        group.title,
                        style = CampusTheme.textStyles.subhead.copy(fontWeight = FontWeight.Bold),
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.complete && summary != null) {
                        Text("${group.items.size} 件", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    }
                }
            }
            items(group.items, key = { "parcel-${it.id}" }) { parcel ->
                ParcelCard(parcel, now, state.capabilities, onEnlarge, onOfficial)
            }
        }
    }

    if (inTransit.isNotEmpty()) {
        item { SectionHeader("在途") }
        items(inTransit, key = { "transit-${it.id}" }) { parcel ->
            ParcelCard(parcel, now, state.capabilities, onEnlarge, onOfficial)
        }
    }

    if (history.isNotEmpty()) {
        item { SectionHeader("已取与历史") }
        items(history, key = { "history-${it.id}" }) { parcel ->
            ParcelCard(parcel, now, state.capabilities, onEnlarge, onOfficial)
        }
    }

    item {
        CampusListSection(
            header = "管理连接",
            footer = "快递授权独立保存，退出教务不会解除快递连接。解除后本机会立即清除包裹摘要与取件码。",
        ) {
            CampusListButton("解除连接", onClick = onDisconnect, destructive = true, centered = true)
        }
    }
}

@Composable
internal fun ParcelCard(
    parcel: Parcel,
    now: Long,
    capabilities: ParcelCapabilities,
    onEnlarge: (Parcel) -> Unit,
    onOfficial: (String) -> Unit,
    onCollected: (() -> Unit)? = null,
) {
    val cs = CampusTheme.colorScheme
    CampusListCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        parcel.carrier,
                        style = CampusTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                    )
                    val arrival = parcel.arrivedAt?.let { " · " + formatArrival(it, now) } ?: ""
                    val tail = parcel.waybillTail.takeIf { it.isNotBlank() }?.let { "尾号 $it" }
                    val detail = listOfNotNull(tail, arrival.removePrefix(" · ").takeIf { it.isNotBlank() })
                        .joinToString(" · ")
                    Text(if (onCollected != null) detail.replace("到站", "收录") else detail,
                        style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                }
                if (onCollected != null) JwTextAction("已取件", onClick = onCollected)
                if (!parcel.isPending || parcel.status == ParcelStatus.NEEDS_CONFIRMATION) {
                    val warning = parcel.status == ParcelStatus.NEEDS_CONFIRMATION
                    Pill(
                        parcel.status.label,
                        if (warning) cs.tertiaryContainer else CampusDefaults.fill(),
                        if (warning) cs.onTertiaryContainer else cs.onSurfaceVariant,
                    )
                }
            }
            if (parcel.isPending) {
                val code = parcel.code
                val value = code?.takeIf { it.state == PickupCodeState.AVAILABLE }?.value
                if (value != null) {
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(CampusTheme.shapes.medium)
                            .background(CampusDefaults.fill())
                            .clickable { onEnlarge(parcel) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text("取件码", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                        Text(
                            value,
                            style = CampusTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp),
                            color = cs.primary,
                            modifier = Modifier.semantics { contentDescription = "取件码 $value，点按放大" },
                        )
                        Text("点按放大", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            parcel.codeHint() ?: "平台暂未提供取件码",
                            style = CampusTheme.textStyles.subhead,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        val official = parcel.officialUrl
                        if (code?.state == PickupCodeState.OFFICIAL_ONLY && official != null && capabilities.canOfficialView) {
                            JwTextAction("去官方查看", onClick = { onOfficial(official) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(summary: PendingSummary, lastVerifiedAt: Long?, stale: Boolean, now: Long) {
    val cs = CampusTheme.colorScheme
    CampusGlass {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Text(
                summary.text,
                style = CampusTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = cs.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            val label = verifiedLabel(lastVerifiedAt, stale, now)
            Text(
                label.ifEmpty { "正在核对" },
                style = CampusTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyPendingCard(lastVerifiedAt: Long?, now: Long) {
    val cs = CampusTheme.colorScheme
    CampusListCard {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(52.dp).clip(CampusTheme.shapes.medium).background(CampusDefaults.fill()),
                contentAlignment = Alignment.Center,
            ) {
                CampusIcon("package-check", tint = cs.onSurfaceVariant, size = 26.dp, contentDescription = null)
            }
            Spacer(Modifier.height(10.dp))
            Text("当前授权范围内暂无待取件", style = CampusTheme.textStyles.subhead.copy(textAlign = TextAlign.Center), color = cs.onSurface)
            val label = verifiedLabel(lastVerifiedAt, false, now)
            if (label.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(label, style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RetryBanner(title: String, detail: String, onRetry: () -> Unit) {
    val cs = CampusTheme.colorScheme
    CampusListCard {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CampusIcon("circle-alert", tint = cs.error, size = 18.dp, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = CampusTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold), color = cs.onSurface)
                Text(detail, style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
            }
            JwTextAction("重试", onClick = onRetry)
        }
    }
}

@Composable
private fun SyncingCard(text: String) {
    CampusListCard {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), color = CampusTheme.colorScheme.primary, strokeWidth = 2.5.dp)
            Spacer(Modifier.width(12.dp))
            Text(text, style = CampusTheme.textStyles.subhead, color = CampusTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ConnectingCard() {
    CampusListCard {
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), color = CampusTheme.colorScheme.primary, strokeWidth = 2.5.dp)
            Spacer(Modifier.width(12.dp))
            Text("正在连接服务商…", style = CampusTheme.textStyles.subhead, color = CampusTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ConnectCard(state: ParcelState, onConnect: () -> Unit) {
    val cs = CampusTheme.colorScheme
    CampusListCard {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(44.dp).clip(CampusTheme.shapes.medium).background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    CampusIcon("package", tint = cs.onPrimaryContainer, size = 24.dp, contentDescription = null)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        state.providerName,
                        style = CampusTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = cs.onSurface,
                    )
                    Text("收件人包裹聚合服务", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                }
            }
            if (state.expired) {
                Banner("授权已过期，请重新连接。过期后不再显示旧取件码。", BannerKind.WARNING)
            }
            Text(
                "连接后做什么",
                style = CampusTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                color = cs.onSurface,
            )
            PrivacyLine("一次授权后直接列出本人待取包裹、取件点和有效取件码，无需输入运单号。")
            PrivacyLine("不读取短信、通知或剪贴板；运单号和取件码不写入本机存储。")
            PrivacyLine("快递授权与教务登录相互独立：退出教务不会解除快递连接，可在页内「管理连接」单独解除。")
            CampusButton(
                onClick = onConnect,
                style = CampusButtonStyle.Prominent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state.expired) "重新连接" else "连接我的快递", style = CampusTheme.textStyles.body)
            }
            Text(
                if (state.demo) "演示版使用虚构样例数据，点击后仅在本机模拟一次授权，不会访问网络。"
                else "点击后将前往服务商完成本人验证与授权。",
                style = CampusTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PrivacyLine(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        CampusIcon("shield-check", tint = CampusTheme.colorScheme.primary, size = 16.dp, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            style = CampusTheme.textStyles.footnote,
            color = CampusTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun rememberCodeClock(state: ParcelState): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val expiring = state.parcels.any { it.code?.state == PickupCodeState.AVAILABLE && it.code.expiresAt != null }
    LaunchedEffect(expiring, state.round) {
        now = System.currentTimeMillis()
        if (expiring) {
            while (true) {
                delay(1000)
                now = System.currentTimeMillis()
            }
        }
    }
    return now
}

internal fun formatArrival(at: Long, now: Long): String {
    val zone = SCHOOL_ZONE
    val time = Instant.ofEpochMilli(at).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val date = time.toLocalDate()
    val clock = time.format(DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA))
    return when (date) {
        today -> "今天 $clock 到站"
        today.minusDays(1) -> "昨天 $clock 到站"
        else -> time.format(DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)) + " 到站"
    }
}

private fun verifiedLabel(at: Long?, stale: Boolean, now: Long): String {
    if (at == null || at <= 0) return ""
    val zone = SCHOOL_ZONE
    val time = Instant.ofEpochMilli(at).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val pattern = if (time.toLocalDate() == today) "HH:mm" else "M月d日 HH:mm"
    val text = time.format(DateTimeFormatter.ofPattern(pattern, Locale.CHINA))
    return if (stale) "上次完整核对 $text" else "$text 已核对"
}

private fun openExternal(context: Context, url: String, onError: (String) -> Unit) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (e: Exception) {
        onError("没有可打开该链接的应用，请前往服务商官方渠道查看。")
    }
}
