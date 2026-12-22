package com.hebeu.jw.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.BuildConfig
import com.hebeu.jw.data.ServiceDirectory
import com.hebeu.jw.data.ServiceEntry
import com.hebeu.jw.data.SettingsGroup
import com.hebeu.jw.data.repo.AuthState
import com.hebeu.jw.feedback.LegalNotices
import com.hebeu.jw.feedback.FeedbackDialog
import com.hebeu.jw.notify.ClassReminderManager
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.components.AccountAction
import com.hebeu.jw.ui.components.DetailRow
import com.hebeu.jw.ui.components.rememberConfirmation
import com.hebeu.jw.ui.theme.JwText
import com.hebeu.jw.update.CheckUpdateAction
import com.hebeu.jw.widget.TimetableWidgetProvider
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.hebeu.jw.ui.kit.CampusSegmentedControl
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusListButton
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusDefaults
import com.hebeu.jw.ui.kit.CampusTheme

@Composable
fun SettingsScreen(
    vm: MainViewModel,
    group: SettingsGroup?,
    listMode: Boolean,
    onListModeChange: (Boolean) -> Unit,
    onOpenEntry: (ServiceEntry) -> Unit,
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    glassOn: Boolean = true,
    onGlassChange: (Boolean) -> Unit = {},
    themeMode: String = "system",
    onThemeChange: (String) -> Unit = {},
) {
    val auth by vm.authState.collectAsStateWithLifecycle()
    val savedPwd by vm.savedPassword.collectAsStateWithLifecycle()
    val loggedIn = auth as? AuthState.LoggedIn
    val context = LocalContext.current
    val cs = CampusTheme.colorScheme
    val widgetScope = rememberCoroutineScope()
    var widgetCount by remember { mutableIntStateOf(-1) }
    var widgetCheck by remember { mutableIntStateOf(0) }
    var pinBusy by remember { mutableStateOf(false) }
    var widgetRequest by rememberSaveable { mutableStateOf<Int?>(null) }
    var widgetStatus by rememberSaveable { mutableStateOf<String?>(null) }
    val hostChange by TimetableWidgetProvider.hostChanges.collectAsStateWithLifecycle()
    LaunchedEffect(group, hostChange, widgetCheck) {
        if (group != null && group != SettingsGroup.WIDGET) return@LaunchedEffect
        widgetCount = TimetableWidgetProvider.installedCount(context)
        if (widgetRequest?.let { widgetCount > it } == true) {
            widgetRequest = null
            widgetStatus = "已添加到桌面"
        } else if (widgetCount == 0 && widgetStatus == "已添加到桌面") widgetStatus = null
    }
    var widgetSyncStatus by remember { mutableStateOf<String?>(null) }
    var widgetSyncing by remember { mutableStateOf(false) }
    fun syncWidget(force: Boolean) {
        if (widgetSyncing) return
        widgetSyncing = true
        widgetSyncStatus = "正在同步本学期课表…"
        vm.syncWidgetTimetable(force) {
            widgetSyncing = false
            widgetSyncStatus = it
        }
    }
    LaunchedEffect(group) {
        if (group == SettingsGroup.WIDGET && !vm.hasCurrentWidgetSnapshot()) syncWidget(false)
    }
    var cacheInfo by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    var feedbackOpen by remember { mutableStateOf(false) }
    fun show(section: SettingsGroup) = group == null || group == section
    LaunchedEffect(group) { if (show(SettingsGroup.CACHE)) cacheInfo = vm.cacheInfo() }
    val confirm = rememberConfirmation { action ->
        when (action) {
            AccountAction.Logout -> vm.logout()
            AccountAction.Password -> vm.clearSavedPassword {
                Toast.makeText(context, "已清除保存的密码", Toast.LENGTH_SHORT).show()
            }
            AccountAction.Cache -> vm.clearCache { n, remaining ->
                cacheInfo = remaining
                Toast.makeText(context, "已清除 $n 个缓存文件", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 上课提醒：开关、提前分钟、通知权限与精确闹钟状态（返回设置页时刷新）
    var remindersEnabled by remember { mutableStateOf(vm.classReminderEnabled()) }
    var leadMinutes by remember { mutableIntStateOf(vm.classReminderLeadMinutes()) }
    var hasSnapshot by remember { mutableStateOf(vm.hasClassReminderSnapshot()) }
    var canExact by remember { mutableStateOf(vm.canScheduleExactReminders()) }
    var hasNotifPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var notificationsAvailable by remember { mutableStateOf(vm.classNotificationsAvailable()) }
    var pendingEnable by remember { mutableStateOf(false) }
    var notifRequestDenied by remember { mutableStateOf(false) }

    fun enableReminders() {
        vm.setClassReminderEnabled(true)
        remindersEnabled = vm.classReminderEnabled()
        hasSnapshot = vm.hasClassReminderSnapshot()
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPermission = granted
        notificationsAvailable = vm.classNotificationsAvailable()
        if (granted) {
            if (pendingEnable) {
                pendingEnable = false
                enableReminders()
            } else if (remindersEnabled) {
                vm.rescheduleClassReminders()
            }
        } else {
            pendingEnable = false
            notifRequestDenied = true
            Toast.makeText(context, "未授予通知权限，无法显示上课提醒", Toast.LENGTH_SHORT).show()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                widgetCheck++
                val exactNow = vm.canScheduleExactReminders()
                if (exactNow != canExact) {
                    canExact = exactNow
                    if (exactNow && remindersEnabled) vm.rescheduleClassReminders()
                }
                hasNotifPermission = Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                val availableNow = vm.classNotificationsAvailable()
                if (availableNow && !notificationsAvailable && remindersEnabled) vm.rescheduleClassReminders()
                notificationsAvailable = availableNow
                if (hasNotifPermission) notifRequestDenied = false
                hasSnapshot = vm.hasClassReminderSnapshot()
                remindersEnabled = vm.classReminderEnabled()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    CampusCompactTitleScaffold(
        title = group?.title ?: "设置",
        navigationIcon = { CampusBackButton(onClick = onBack) },
    ) {
        if (show(SettingsGroup.APPEARANCE)) CampusListSection(header = "课表显示方式") {
            CampusSegmentedControl(
                items = persistentListOf("周视图", "列表"),
                selectedIndex = if (listMode) 1 else 0,
                onSelect = { onListModeChange(it == 1) },
                modifier = Modifier.fillMaxWidth().padding(14.dp),
            )
        }
        if (show(SettingsGroup.THEME)) CampusListSection(header = "外观", footer = "外观设置自动保存") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text("主题", style = CampusTheme.textStyles.body, color = cs.onSurface)
                Spacer(Modifier.height(3.dp))
                Text(
                    "选择应用的明暗外观",
                    style = CampusTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                CampusSegmentedControl(
                    items = persistentListOf("跟随系统", "浅色", "深色"),
                    selectedIndex = when (themeMode) {
                        "light" -> 1
                        "dark" -> 2
                        else -> 0
                    },
                    onSelect = { idx ->
                        onThemeChange(
                            when (idx) {
                                1 -> "light"
                                2 -> "dark"
                                else -> "system"
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            CampusListRow(
                title = "半透明材质",
                subtitle = "为首页主卡与浮层添加柔光和半透明背景",
                trailing = { Switch(checked = glassOn, onCheckedChange = onGlassChange) },
            )
        }

        if (show(SettingsGroup.REMINDERS)) CampusListSection(
            header = "上课提醒",
            footer = when {
                !notificationsAvailable -> "请在系统设置中开启上课提醒通知"
                !hasSnapshot -> "尚未同步课表，课表刷新成功后自动发送提醒"
                !canExact -> "请授权系统定时提醒权限，以便准时发送应用通知"
                else -> "课前自动发送应用通知，显示课程、教室和上课时间"
            },
        ) {
            CampusListRow(
                title = "课前提醒",
                subtitle = "通过应用通知提醒课程名称、教室和时间",
                trailing = {
                    Switch(
                        checked = remindersEnabled,
                        onCheckedChange = { checked ->
                            if (checked) {
                                if (Build.VERSION.SDK_INT >= 33 && !hasNotifPermission) {
                                    pendingEnable = true
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    enableReminders()
                                }
                            } else {
                                vm.setClassReminderEnabled(false)
                                remindersEnabled = false
                            }
                        },
                    )
                },
            )
            if (remindersEnabled) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Text(
                        "提前时间",
                        style = CampusTheme.textStyles.body,
                        color = cs.onSurface,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ClassReminderManager.LEAD_OPTIONS.forEach { m ->
                            val selected = m == leadMinutes
                            // 外层 48dp 可点区域，内层保持紧凑胶囊视觉，避免相邻选项误触
                            Box(
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(CampusTheme.shapes.full)
                                    .selectable(selected = selected, role = Role.RadioButton) {
                                        vm.setClassReminderLeadMinutes(m)
                                        leadMinutes = m
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$m 分钟",
                                    style = CampusTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                                    color = if (selected) cs.onPrimary else cs.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(CampusTheme.shapes.full)
                                        .background(if (selected) cs.primary else CampusDefaults.fill())
                                        .padding(vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }
            if (!notificationsAvailable) {
                if (notifRequestDenied || hasNotifPermission) {
                    CampusListButton(
                        "前往系统设置开启通知",
                        onClick = {
                            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(intent) }
                                .onFailure { Toast.makeText(context, "无法打开系统设置", Toast.LENGTH_SHORT).show() }
                        },
                    )
                } else if (Build.VERSION.SDK_INT >= 33) {
                    CampusListButton(
                        "授予通知权限",
                        onClick = {
                            pendingEnable = false
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                    )
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !canExact) {
                CampusListButton(
                    "允许准时通知",
                    onClick = {
                        val intent = vm.exactAlarmSettingsIntent()
                        if (intent != null) {
                            runCatching { context.startActivity(intent) }
                                .onFailure { Toast.makeText(context, "无法打开系统设置", Toast.LENGTH_SHORT).show() }
                        }
                    },
                )
            }
        }

        if (show(SettingsGroup.WIDGET)) CampusListSection(
            header = "桌面小组件",
            footer = "手动添加：长按桌面空白处 → 小组件（或桌面插件）→ HUE助手 → 今日课表。扩大组件即可显示当天课程列表。",
        ) {
            CampusListRow(
                title = "今日课表",
                subtitle = when {
                    widgetCount < 0 -> "桌面查看今日课程 · 正在查询桌面状态"
                    widgetCount == 0 -> "桌面查看今日课程 · 尚未添加"
                    else -> "已添加 $widgetCount 个 · 小尺寸显示下一节 / 上课中"
                },
            )
            CampusListButton(if (pinBusy) "正在请求桌面…" else if (widgetRequest != null) "重新请求添加" else "添加到桌面", onClick = {
                if (!pinBusy) {
                    pinBusy = true
                    widgetStatus = "正在联系系统桌面…"
                    widgetScope.launch {
                        try {
                            val before = TimetableWidgetProvider.installedCount(context)
                            if (TimetableWidgetProvider.requestPin(context)) {
                                widgetRequest = before.takeIf { it >= 0 }
                                widgetStatus = "请在系统桌面确认添加。如未弹出窗口，请使用下方手动添加。"
                                widgetCheck++
                                // Do not queue a second system prompt on a double tap.
                                delay(1500)
                            } else {
                                widgetRequest = null
                                widgetStatus = "桌面未接受添加请求，请手动添加。"
                            }
                        } finally {
                            pinBusy = false
                        }
                    }
                }
            })
            widgetStatus?.let { CampusListRow("添加状态", subtitle = it) }
            CampusListButton("前往桌面手动添加", onClick = {
                if (!TimetableWidgetProvider.openHome(context)) Toast.makeText(context, "请按系统 Home 键返回桌面", Toast.LENGTH_SHORT).show()
            })
            CampusListRow("课表数据", subtitle = widgetSyncStatus ?: if (vm.hasCurrentWidgetSnapshot()) "已有本机课表，添加后即可显示。" else "尚未同步课表，组件会提示打开应用。")
            CampusListButton("重新同步课表", onClick = { syncWidget(true) })
        }

        if (show(SettingsGroup.PICKUP)) CampusListSection(header = "取件平台") {
            if (vm.isDemo()) {
                CampusListRow("演示模式", subtitle = "演示版仅模拟打开身份码，不提供系统磁贴，也不会启动外部应用。")
            } else {
                CampusListRow("快捷设置磁贴", subtitle = "下拉系统快捷设置，点编辑，将「取件码」拖到已启用区域。点按磁贴打开最近选择的取件平台。")
                CampusListRow("桌面快捷方式", subtitle = "长按HUE助手图标，选择取件平台。支持的桌面可以把快捷方式拖到桌面。")
            }
            CampusListButton("打开我的快递", onClick = { onOpenEntry(ServiceDirectory.byId("parcels")!!) })
        }
        if (show(SettingsGroup.SERVICES)) CampusListSection(header = "服务管理") {
            listOf("parcels", "campus_card", "power").forEach { id ->
                val entry = ServiceDirectory.byId(id)!!
                CampusListRow(entry.title, chevron = true, onClick = { onOpenEntry(entry) })
            }
        }
        if (show(SettingsGroup.ACCOUNT)) CampusListSection(header = "账号") {
            CampusListRow("当前账号", value = loggedIn?.username.orEmpty().ifEmpty { "—" })
            CampusListRow("登录方式", value = if (vm.isDemo()) "演示数据" else "学号与密码")
            CampusListRow(
                "保存密码",
                value = if (savedPwd) "已加密保存" else "未保存",
            )
            if (savedPwd) {
                CampusListButton("清除已保存的密码", onClick = {
                    confirm(AccountAction.Password)
                })
            }
        }

        if (show(SettingsGroup.CACHE)) CampusListSection(header = "查询缓存", footer = "清除查询缓存会保留待办、调课和宿舍用电记录。") {
            CampusListRow(
                title = "本地缓存",
                subtitle = cacheInfo?.let { "${it.first} 个文件 · ${MainViewModel.formatCacheSize(it.second)}" } ?: "正在统计…",
                value = "清除",
                onClick = { confirm(AccountAction.Cache) },
            )
            CampusListRow(
                title = "接口诊断",
                subtitle = "检测服务器连通性与数据接口",
                value = "打开",
                onClick = onOpenDiagnostics,
            )
        }

        if (show(SettingsGroup.HELP)) CampusListSection(header = "使用说明") {
            CampusListRow("课前提醒没有收到", subtitle = "刷新本学期课表，再到「我的」打开课前提醒，检查通知权限和准时通知权限。")
            CampusListRow("余额没有变化", subtitle = "空调余额由「空调有电了」不定时采集。查询时间仅表示上次成功获取数据的时间。")
            CampusListRow("隐私与权限", subtitle = "教务查询缓存保存在本机。校园卡、快递和宿舍用电分别管理，查询空调余额无需微信凭据。")
            CampusListRow("问题反馈", subtitle = "由你确认发送，不自动上传账号、诊断日志或截图", chevron = true, onClick = { feedbackOpen = true })
        }
        if (show(SettingsGroup.ABOUT)) {
            CampusListSection(header = "关于HUE助手") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("学生独立开发 · 非官方校园工具", style = JwText.cardTitle(), color = cs.onSurface)
                    Text(
                        "HUE助手是河北工程大学学生独立开发的校园综合服务软件，非学校官方应用。软件通过非官方对接方式获取相关数据，不代表学校。",
                        style = JwText.body(), color = cs.onSurface,
                    )
                    Text(
                        "教务安排、成绩、考试等均以学校官方平台发布的信息为准；校园卡以易校园显示为准，空调余额以「空调有电了」显示为准。请遵守学校教务系统的使用规定。",
                        style = JwText.meta(), color = cs.onSurfaceVariant,
                    )
                }
            }
            CampusListSection(header = "版本与更新", footer = "数据来自河北工程大学教务管理信息服务平台（正方 V9）") {
                DetailRow("版本", "v${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）")
                CheckUpdateAction()
                DetailRow("数据来源", "河北工程大学教务平台 · 正方 V9")
                DetailRow("接口地址", com.hebeu.jw.data.remote.JwClient.BASE)
                LegalNotices()
            }
        }

        if (show(SettingsGroup.ACCOUNT)) CampusListSection {
            CampusListButton(
                "退出登录",
                onClick = { confirm(AccountAction.Logout) },
                destructive = true,
                centered = true,
            )
        }
        JwBottomSpacer()
    }
    if (feedbackOpen) FeedbackDialog(demo = vm.isDemo(), onDismiss = { feedbackOpen = false })
}
