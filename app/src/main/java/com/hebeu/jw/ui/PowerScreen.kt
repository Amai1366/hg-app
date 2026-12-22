package com.hebeu.jw.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.power.MeterBinding
import com.hebeu.jw.power.POWER_SOURCE_NAME
import com.hebeu.jw.power.PowerAdjustment
import com.hebeu.jw.power.PowerAutoMerge
import com.hebeu.jw.power.PowerBuilding
import com.hebeu.jw.power.PowerCommunity
import com.hebeu.jw.power.PowerController
import com.hebeu.jw.power.PowerEstimate
import com.hebeu.jw.power.PowerFloor
import com.hebeu.jw.power.PowerReading
import com.hebeu.jw.power.PowerRoom
import com.hebeu.jw.power.PowerUiState
import com.hebeu.jw.power.estimateShortText
import com.hebeu.jw.power.formatDaysLeft
import com.hebeu.jw.power.formatMilli
import com.hebeu.jw.power.parseMilli
import com.hebeu.jw.power.powerTime
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.CampusGlass
import com.hebeu.jw.ui.components.DetailRow
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.components.Pill
import com.hebeu.jw.ui.components.SelectChip
import com.hebeu.jw.ui.components.formatDateTime
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.hebeu.jw.ui.kit.CampusButton
import androidx.compose.material3.Switch
import com.hebeu.jw.ui.kit.CampusTextField
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusListCard
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusLazyCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

/**
 * 宿舍用电 · 空调。
 * 离线演示模式（虚构数据）：选社区/楼号/楼层/房间后自动获取余额与充值记录；
 * 手动模式：数据源未接入时的兜底，手动记录读数与充值。
 */
@Composable
fun PowerScreen(vm: MainViewModel, onBack: () -> Unit) {
    val state by vm.power.collectAsStateWithLifecycle()
    val controller = vm.powerController
    val cs = CampusTheme.colorScheme
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var editingDorm by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    var showReading by remember { mutableStateOf(false) }
    var showRecharge by remember { mutableStateOf(false) }
    var confirmUnbind by remember { mutableStateOf(false) }
    var rechargeHelp by remember { mutableStateOf(false) }
    val auto = state.autoMode && state.data.binding?.source != MeterBinding.SOURCE_MANUAL
    val binding = state.data.binding
    val estimate = state.estimate
    val autoBound = auto && binding?.source == MeterBinding.SOURCE_ELEPAY
    val unit = binding?.unitName?.ifBlank { estimate.unit } ?: estimate.unit
    val balanceLabel = state.balanceLabel

    VisibleRefresh {
        nowMs = System.currentTimeMillis()
        if (auto) controller.autoRefresh(force = false)
    }
    LaunchedEffect(auto) {
        if (auto) controller.loadCommunities()
    }

    CampusLazyCompactTitleScaffold(
        title = "宿舍用电 · 空调",
        subtitle = binding?.roomLabel ?: "尚未绑定宿舍",
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            if (autoBound) JwTextAction(if (state.syncing) "更新中…" else "刷新", onClick = {
                nowMs = System.currentTimeMillis()
                controller.refresh()
            })
        },
    ) {
        if (auto) {
            item {
                if (state.demo) {
                    Banner("演示数据：房间、余额、预测与充值记录均为虚构样例，不访问网络。", BannerKind.DEMO)
                } else {
                    Banner("自动获取：读数非实时，仅供参考。", BannerKind.INFO)
                }
            }
        }
        state.message?.let { item { Banner(it, BannerKind.INFO) } }
        if (auto) {
            state.syncError?.let { item { Banner("${state.statusText}。$it", BannerKind.WARNING) } }
        }
        if (state.data.ledgerUnavailable) item { Banner("余额已取得，但充值明细未核对。保留以往记录，暂停预测，点击刷新可重试。", BannerKind.WARNING) }
        if (estimate.stale) {
            item { Banner(estimate.reason ?: "读数已过期，暂停余量提醒", BannerKind.WARNING) }
        }
        if (state.data.reminderEnabled && PowerAutoMerge.isLow(estimate, binding)) {
            item { Banner("余量偏低，请及时充值。", BannerKind.WARNING) }
        }

        if (binding == null) {
            item {
                if (auto && !editingDorm) {
                    Column {
                        AutoBindCard(state, onPick = { pickerOpen = true })
                        JwTextAction("改用手动记录（度）", onClick = { editingDorm = true })
                    }
                } else {
                    DormSetupCard(null, if (auto) ({ editingDorm = false }) else null) { c, b, u, r ->
                        if (controller.saveDorm(c, b, u, r)) editingDorm = false
                    }
                }
            }
        } else if (editingDorm && !auto) {
            item {
                DormSetupCard(binding, onCancel = { editingDorm = false }) { c, b, u, r ->
                    if (controller.saveDorm(c, b, u, r)) editingDorm = false
                }
            }
        }

        if (binding != null) {
            item { BalanceCard(state, binding, estimate, nowMs, balanceLabel, unit) }

            item {
                CampusListSection(header = "管理") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (autoBound) JwTextAction(if (state.syncing) "更新中…" else "立即刷新", onClick = {
                            nowMs = System.currentTimeMillis()
                            controller.refresh()
                        })
                        if (autoBound && state.demo) {
                            JwTextAction("去微信充值（演示）", onClick = { rechargeHelp = true })
                        } else if (!auto) {
                            JwTextAction("记录读数", onClick = { showReading = true })
                            JwTextAction("记录充值", onClick = { showRecharge = true })
                        }
                        Spacer(Modifier.weight(1f))
                        JwTextAction("解绑", onClick = { confirmUnbind = true }, color = cs.error)
                    }
                    CampusListRow(
                        title = if (state.autoMode && !auto) "切换到自动查询" else "更换宿舍",
                        subtitle = if (auto) "重新选择社区、楼号、楼层与房间" else "更换后旧表的读数不会进入新曲线",
                        chevron = true,
                        onClick = { if (state.autoMode) pickerOpen = true else editingDorm = true },
                    )
                    if (auto) {
                        Text(
                            "此演示不发起支付。正式版请自行从运营方官方渠道充值。",
                            style = CampusTheme.textStyles.footnote,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            item { ReminderSection(state, controller) }
            if (estimate.latest != null) item { ExplanationSection(state, estimate, auto) }
            item { ReadingsSection(state, nowMs, auto, controller) }
            item { AdjustmentsSection(state, controller) }
        }
        item { JwBottomSpacer() }
    }

    if (pickerOpen) {
        RoomPickerDialog(state, controller, onDismiss = { pickerOpen = false })
    }
    if (showReading) {
        ValueEntryDialog(
            title = "记录读数",
            valuePlaceholder = "当前余量（${binding?.unitName ?: "度"}）",
            confirmLabel = "保存读数",
            showTime = true,
            onDismiss = { showReading = false },
            onSave = { value, at, note ->
                if (controller.addReading(value, at, note)) showReading = false
            },
        )
    }
    if (showRecharge) {
        ValueEntryDialog(
            title = "记录充值",
            valuePlaceholder = "充值数额（${binding?.unitName ?: "度"}）",
            confirmLabel = "保存入账",
            showTime = false,
            onDismiss = { showRecharge = false },
            onSave = { value, at, note ->
                if (controller.addRecharge(value, at, note)) showRecharge = false
            },
        )
    }
    if (confirmUnbind) {
        AlertDialog(
            onDismissRequest = { confirmUnbind = false },
            containerColor = cs.surface,
            title = { Text("解绑宿舍？", style = CampusTheme.textStyles.titleLarge, color = cs.onSurface) },
            text = { Text("将清除本机保存的宿舍绑定、读数与入账记录，并停止后台自动同步；其他账号不受影响。", color = cs.onSurfaceVariant) },
            confirmButton = {
                JwTextAction("确认解绑", onClick = {
                    confirmUnbind = false
                    controller.unbind()
                }, color = cs.error)
            },
            dismissButton = { JwTextAction("取消", onClick = { confirmUnbind = false }) },
        )
    }
    if (rechargeHelp) {
        AlertDialog(
            onDismissRequest = { rechargeHelp = false },
            containerColor = cs.surface,
            title = { Text("去微信充值（演示）", style = CampusTheme.textStyles.titleLarge, color = cs.onSurface) },
            text = {
                Text(
                    "演示版不会打开微信、访问宿舍账户或发起支付。",
                    color = cs.onSurfaceVariant,
                )
            },
            confirmButton = { JwTextAction("知道了", onClick = { rechargeHelp = false }) },
        )
    }
}

@Composable
private fun AutoBindCard(state: PowerUiState, onPick: () -> Unit) {
    val cs = CampusTheme.colorScheme
    val dir = state.directory
    CampusListCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(state.statusText, style = CampusTheme.textStyles.navTitle, color = cs.onSurface)
            Text(
                if (state.demo) "选择演示宿舍后自动显示虚构余额与充值记录。"
                else "选择社区、楼号、楼层和房间后，应用会自动从「$POWER_SOURCE_NAME」查询余额与充值记录。",
                style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant,
            )
            Text(
                "查询余额无需登录微信。充值需自行在微信小程序内完成。",
                style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant,
            )
            if (dir.loadingCommunities) {
                Text("正在加载房间列表…", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
            }
            dir.error?.let { Text("加载失败：$it", style = CampusTheme.textStyles.footnote, color = cs.error) }
            CampusButton(onClick = onPick, modifier = Modifier.fillMaxWidth()) {
                Text("选择宿舍")
            }
        }
    }
}

@Composable
private fun BalanceCard(
    state: PowerUiState,
    binding: MeterBinding,
    estimate: PowerEstimate,
    nowMs: Long,
    label: String,
    unit: String,
) {
    val cs = CampusTheme.colorScheme
    val sourceLabel = if (binding.source == MeterBinding.SOURCE_MANUAL) "手动记录" else state.modeLabel
    CampusGlass {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = CampusTheme.textStyles.subhead, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                Pill(
                    sourceLabel,
                    if (state.demo) cs.secondaryContainer else cs.tertiaryContainer,
                    if (state.demo) cs.onSecondaryContainer else cs.onTertiaryContainer,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                estimate.remainingMilli?.let { "${formatMilli(it)} $unit" } ?: "暂未获取",
                style = CampusTheme.textStyles.largeTitle.copy(fontSize = 40.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold),
                color = cs.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                state.summary(nowMs, includeEstimate = false),
                style = CampusTheme.textStyles.subhead, color = cs.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                estimateShortText(estimate),
                style = CampusTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold),
                color = if (estimate.stale || estimate.reason != null) cs.error else cs.primary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    state.demo -> "演示模拟数据 · 不访问网络"
                    binding.source == MeterBinding.SOURCE_ELEPAY -> "数据来自「$POWER_SOURCE_NAME」· 系统不定时采集，非实时值"
                    else -> "手动记录，更新后才能反映变化；不替代自动查询。"
                },
                style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ExplanationSection(state: PowerUiState, estimate: PowerEstimate, auto: Boolean) {
    CampusListSection(header = "预测解释", footer = "净消耗 = 前次余额 + 期间同单位入账 − 本次余额；读数跨度过大或余额无故上升的区间会被排除。") {
        if (auto) DetailRow("数据来源", "$POWER_SOURCE_NAME · 不定时采集")
        if (estimate.basedOnQueries) DetailRow("估算依据", "余额变化时的查询快照，非电表采集时间")
        DetailRow("估算窗口", estimate.windowDays?.let { "最近 $it 天" } ?: "—")
        DetailRow("有效消耗日", "${estimate.validDays} 天（至少 3 天）")
        DetailRow("有效跨度", String.format(Locale.CHINA, "%.1f 小时（至少 72 小时）", estimate.spanHours))
        DetailRow("区间净消耗", "${formatMilli(estimate.consumptionMilli)} ${estimate.unit}")
        DetailRow("日均用量", estimate.dailyAvgMilli?.let { "${formatMilli(it)} ${estimate.unit}/天" } ?: "—")
        DetailRow("预计可用", formatDaysLeft(estimate.daysLeft) ?: "—")
        if (estimate.excludedSegments > 0) DetailRow("排除区间", "${estimate.excludedSegments} 段待核对")
        estimate.reason?.let { DetailRow("说明", it) }
        if (state.demo) DetailRow("提示", "演示数据为虚构样例")
    }
}

@Composable
private fun ReminderSection(state: PowerUiState, controller: PowerController) {
    val context = LocalContext.current
    val autoBound = state.autoMode && state.data.binding?.source == MeterBinding.SOURCE_ELEPAY
    fun notificationsAllowed() = com.hebeu.jw.power.PowerNotifier.notificationsAllowed(context)
    var allowed by remember { mutableStateOf(notificationsAllowed()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        allowed = notificationsAllowed()
        onPauseOrDispose { }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = notificationsAllowed()
    }
    CampusListSection(
        header = "余量提醒",
        footer = if (autoBound) "持续低位每天最多通知一次，22:30 至次日 08:00 静默。系统通知需要通知权限。"
            else "手动模式仅在用电页提示。",
    ) {
        if (autoBound && state.data.reminderEnabled && !allowed) {
            CampusListRow(title = "仅在应用内提示", subtitle = "系统通知或本提醒频道已关闭，点击查看设置", onClick = {
                runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                    .onFailure { Toast.makeText(context, "请在系统设置中打开本应用通知", Toast.LENGTH_SHORT).show() }
            })
        }
        CampusListRow(
            title = "低余量提醒",
            subtitle = "预计可用 ≤ ${state.data.lowDaysThreshold} 天" + if (autoBound) "，或余额 ≤ 5 元时提示" else "时提示",
            trailing = {
                Switch(
                    checked = state.data.reminderEnabled,
                    onCheckedChange = { enabled ->
                        controller.setReminder(enabled)
                        if (enabled && autoBound && Build.VERSION.SDK_INT >= 33) {
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
            },
        )
    }
}

@Composable
private fun ReadingsSection(state: PowerUiState, nowMs: Long, auto: Boolean, controller: PowerController) {
    var expanded by remember(state.data.binding?.meterId) { mutableStateOf(false) }
    CampusListSection(
        header = "读数记录 · ${state.data.readings.size}",
        footer = if (auto) {
            "余额变化时新增记录。相同余额仅更新查询时间，无法据此判断电表是否更新。"
        } else {
            "同一读表时刻重复保存会覆盖为最新值；自动读数保留原值。"
        },
    ) {
        if (state.data.readings.isEmpty()) {
            CampusListRow(
                title = state.statusText,
                subtitle = if (auto) "点「立即刷新」重试，或检查网络后稍后再试" else "点下方「记录读数」手动填写余量与读表时间",
            )
        } else {
            if (state.data.readings.size > 3) JwTextAction(if (expanded) "收起" else "查看全部读数", onClick = { expanded = !expanded })
            state.data.readings.sortedByDescending { it.observedAt }.let { if (expanded) it else it.take(3) }.forEach { reading ->
                ReadingRow(
                    reading, nowMs,
                    onDelete = if (reading.source == "manual") ({ controller.removeReading(reading.id) }) else null,
                )
            }
        }
    }
}

@Composable
private fun AdjustmentsSection(state: PowerUiState, controller: PowerController) {
    var expanded by remember(state.data.binding?.meterId) { mutableStateOf(false) }
    CampusListSection(
        header = "入账记录 · ${state.data.adjustments.size}",
        footer = if ((state.autoMode && state.data.binding?.source == MeterBinding.SOURCE_ELEPAY)) "来自「$POWER_SOURCE_NAME」的充值记录会自动导入；金额与电量不混算。" else "充值、赠电按同单位计入对应区间；金额与电量不混算。",
    ) {
        if (state.data.adjustments.isEmpty()) {
            val hint = when {
                !(state.autoMode && state.data.binding?.source == MeterBinding.SOURCE_ELEPAY) -> "点「记录充值」手动添加入账"
                state.demo -> "此演示宿舍没有充值样例"
                else -> "在微信小程序充值后会自动出现在这里"
            }
            CampusListRow(title = if (state.data.ledgerUnavailable) "充值明细未核对" else "还没有入账记录", subtitle = if (state.data.ledgerUnavailable) "刷新后重试" else hint)
        } else {
            if (state.data.adjustments.size > 3) JwTextAction(if (expanded) "收起" else "查看全部入账", onClick = { expanded = !expanded })
            state.data.adjustments.sortedByDescending { it.at }.let { if (expanded) it else it.take(3) }.forEach { adj ->
                AdjustmentRow(
                    adj,
                    onDelete = if (adj.source == "manual") ({ controller.removeAdjustment(adj.id) }) else null,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomPickerDialog(state: PowerUiState, controller: PowerController, onDismiss: () -> Unit) {
    val cs = CampusTheme.colorScheme
    val dir = state.directory
    var community by remember { mutableStateOf<PowerCommunity?>(null) }
    var building by remember { mutableStateOf<PowerBuilding?>(null) }
    var floor by remember { mutableStateOf<PowerFloor?>(null) }
    var room by remember { mutableStateOf<PowerRoom?>(null) }
    var confirmReplace by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { controller.loadCommunities(force = true) }
    val summary = listOfNotNull(community?.name, building?.name, floor?.name, room?.name).joinToString(" ")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = cs.surface,
        title = { Text("选择宿舍", style = CampusTheme.textStyles.titleLarge, color = cs.onSurface) },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (dir.loadingCommunities) {
                    Text("正在加载社区列表…", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                }
                dir.error?.let { message ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(message, style = CampusTheme.textStyles.footnote, color = cs.error, modifier = Modifier.weight(1f))
                        JwTextAction("重试", onClick = {
                            when {
                                community == null -> controller.loadCommunities(force = true)
                                building == null -> community?.let { controller.loadFloors(it.buildings.firstOrNull()?.id.orEmpty()) }
                                floor == null -> building?.let { controller.loadFloors(it.id) }
                                else -> floor?.let { controller.loadRooms(it.id) }
                            }
                        })
                    }
                }
                if (dir.communities.isNotEmpty()) {
                    Text("社区", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        dir.communities.forEach { c ->
                            SelectChip(c.name, community?.id == c.id, onClick = {
                                community = c
                                building = null
                                floor = null
                                room = null
                            })
                        }
                    }
                }
                community?.let { selected ->
                    Text("楼号", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        selected.buildings.forEach { b ->
                            SelectChip(b.name, building?.id == b.id, onClick = {
                                building = b
                                floor = null
                                room = null
                                controller.loadFloors(b.id)
                            })
                        }
                    }
                }
                building?.let {
                    Text("楼层", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    if (dir.loadingFloors) {
                        Text("正在加载楼层…", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            dir.floors.forEach { f ->
                                SelectChip(f.name, floor?.id == f.id, onClick = {
                                    floor = f
                                    room = null
                                    controller.loadRooms(f.id)
                                })
                            }
                        }
                    }
                }
                floor?.let {
                    Text("房间号", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    if (dir.loadingRooms) {
                        Text("正在加载房间…", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            dir.rooms.forEach { r ->
                                SelectChip(r.name, room?.id == r.id, onClick = { room = r })
                            }
                        }
                    }
                }
                if (summary.isNotBlank()) {
                    Text("已选：$summary", style = CampusTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold), color = cs.onSurface)
                }
                Text(
                    "余额由「$POWER_SOURCE_NAME」系统不定时采集，非实时值；充值请在微信小程序内完成。",
                    style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            JwTextAction("绑定并自动获取", enabled = room != null, onClick = {
                val c = community
                val b = building
                val f = floor
                val r = room
                if (c != null && b != null && f != null && r != null) {
                    val old = state.data.binding
                    if (old != null && (old.source != MeterBinding.SOURCE_ELEPAY || old.meterId != r.id)) confirmReplace = true
                    else { controller.bindRoom(c, b, f, r); onDismiss() }
                }
            })
        },
        dismissButton = { JwTextAction("取消", onClick = onDismiss) },
    )
    if (confirmReplace) AlertDialog(
        onDismissRequest = { confirmReplace = false },
        title = { Text("更换宿舍并清除旧记录？") },
        text = { Text("将从「${state.data.binding?.roomLabel}」切换至「$summary」。旧宿舍的 ${state.data.readings.size} 条读数和 ${state.data.adjustments.size} 条入账将从本机移除，无法恢复。") },
        confirmButton = { JwTextAction("确认更换并清除", onClick = {
            val c = community; val b = building; val f = floor; val r = room
            if (c != null && b != null && f != null && r != null) controller.bindRoom(c, b, f, r)
            confirmReplace = false
            onDismiss()
        }) },
        dismissButton = { JwTextAction("保留原宿舍", onClick = { confirmReplace = false }) },
    )
}

@Composable
private fun DormSetupCard(
    initial: MeterBinding?,
    onCancel: (() -> Unit)?,
    onSave: (String, String, String, String) -> Unit,
) {
    val cs = CampusTheme.colorScheme
    var campus by remember { mutableStateOf(initial?.campus ?: "") }
    var building by remember { mutableStateOf(initial?.building ?: "") }
    var unit by remember { mutableStateOf(initial?.unit ?: "") }
    var room by remember { mutableStateOf(initial?.room ?: "") }
    var replacing by remember(initial) { mutableStateOf(false) }
    CampusListCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (initial == null) "设置宿舍" else "更换宿舍", style = CampusTheme.textStyles.navTitle, color = cs.onSurface)
            Text("空调表与寝室照明、校园卡余额分别记录；本功能只对应宿舍空调电表。", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
            CampusTextField(value = campus, onValueChange = { campus = it.take(20) }, placeholder = "校区（如 新校区）", singleLine = true)
            CampusTextField(value = building, onValueChange = { building = it.take(20) }, placeholder = "楼栋（如 学生公寓 3 号楼）", singleLine = true)
            CampusTextField(value = unit, onValueChange = { unit = it.take(20) }, placeholder = "单元 / 楼层（选填）", singleLine = true)
            CampusTextField(value = room, onValueChange = { room = it.take(12) }, placeholder = "宿舍号（保留前导零和字母）", singleLine = true)
            Text(
                "手动模式按度数记录余电与补电，不会自动更新，也不需要微信。",
                style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                CampusButton(onClick = {
                    if (initial != null && campus.isNotBlank() && building.isNotBlank() && room.isNotBlank() &&
                        (initial.campus != campus.trim() || initial.building != building.trim() || initial.unit != unit.trim() || initial.room != room.trim())
                    ) replacing = true else onSave(campus, building, unit, room)
                }, modifier = Modifier.weight(1f)) {
                    Text(if (initial == null) "保存宿舍" else "保存更换")
                }
                if (onCancel != null) {
                    Spacer(Modifier.width(8.dp))
                    JwTextAction("取消", onClick = onCancel)
                }
            }
        }
    }
    if (replacing) AlertDialog(
        onDismissRequest = { replacing = false },
        title = { Text("确认更换手动电表？") },
        text = { Text("更换后会清除本机旧宿舍的读数与入账，无法恢复。") },
        confirmButton = { JwTextAction("确认更换并清除", onClick = {
            replacing = false
            onSave(campus, building, unit, room)
        }) },
        dismissButton = { JwTextAction("保留原宿舍", onClick = { replacing = false }) },
    )
}

@Composable
private fun ReadingRow(reading: PowerReading, nowMs: Long, onDelete: (() -> Unit)?) {
    val cs = CampusTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                "${formatMilli(reading.valueMilli)} ${reading.unit}",
                style = CampusTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold), color = cs.onSurface,
            )
            Text(
                listOfNotNull(
                    if (reading.source == PowerAutoMerge.SOURCE_AUTO) {
                        "首次查到 ${powerTime(reading.observedAt, nowMs)} · 查询于 ${powerTime(reading.fetchedAt, nowMs)}"
                    } else "记录于 ${powerTime(reading.observedAt, nowMs)}",
                    reading.sampledAt?.let { "采集于 ${powerTime(it, nowMs)}" },
                    when (reading.source) {
                        "auto" -> "自动获取"
                        "manual" -> "手动记录"
                        else -> "自动读数"
                    },
                    reading.note.takeIf { it.isNotBlank() && it != "自动获取" },
                ).joinToString(" · "),
                style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        if (onDelete != null) {
            JwTextAction("删除", onClick = onDelete, color = cs.error)
        }
    }
}

@Composable
private fun AdjustmentRow(adj: PowerAdjustment, onDelete: (() -> Unit)?) {
    val cs = CampusTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                "+${formatMilli(adj.amountMilli)} ${adj.unit}",
                style = CampusTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold), color = cs.primary,
            )
            Text(
                listOfNotNull(formatDateTime(adj.at), adj.note.takeIf { it.isNotBlank() }).joinToString(" · "),
                style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant,
            )
        }
        if (onDelete != null) {
            JwTextAction("删除", onClick = onDelete, color = cs.error)
        }
    }
}

@Composable
private fun ValueEntryDialog(
    title: String,
    valuePlaceholder: String,
    confirmLabel: String,
    showTime: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, Long, String) -> Unit,
) {
    val cs = CampusTheme.colorScheme
    val zone = SCHOOL_ZONE
    var value by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var timeText by remember {
        mutableStateOf(Instant.ofEpochMilli(System.currentTimeMillis()).atZone(zone).toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)))
    }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = cs.surface,
        title = { Text(title, style = CampusTheme.textStyles.titleLarge, color = cs.onSurface) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CampusTextField(value = value, onValueChange = { value = it.take(12); error = null }, placeholder = valuePlaceholder, singleLine = true)
                if (showTime) {
                    CampusTextField(value = timeText, onValueChange = { timeText = it.filter { ch -> ch.isDigit() || ch == ':' }.take(5); error = null }, placeholder = "读表时间 HH:mm（今天）", singleLine = true)
                }
                CampusTextField(value = note, onValueChange = { note = it.take(60) }, placeholder = "备注（选填）", singleLine = true)
                error?.let { Text(it, style = CampusTheme.textStyles.footnote, color = cs.error) }
            }
        },
        confirmButton = {
            JwTextAction(confirmLabel, onClick = {
                if (parseMilli(value) == null) {
                    error = "请输入有效的非负数值"
                    return@JwTextAction
                }
                var at = System.currentTimeMillis()
                if (showTime) {
                    val parts = timeText.split(":")
                    val h = parts.getOrNull(0)?.toIntOrNull()
                    val m = parts.getOrNull(1)?.toIntOrNull()
                    if (parts.size != 2 || h == null || m == null || h !in 0..23 || m !in 0..59) {
                        error = "时间格式应为 HH:mm，例如 08:00"
                        return@JwTextAction
                    }
                    val today = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
                    at = today.atTime(LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()
                }
                onSave(value.trim(), at, note.trim())
            })
        },
        dismissButton = { JwTextAction("取消", onClick = onDismiss) },
    )
}
