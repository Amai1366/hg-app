package com.hebeu.jw.ui

import com.hebeu.jw.ui.kit.isDark
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.BuildConfig
import com.hebeu.jw.data.SettingsGroup
import com.hebeu.jw.data.repo.AuthState
import com.hebeu.jw.feedback.FeedbackDialog
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.components.CampusGlass
import com.hebeu.jw.ui.components.JwIconBlock
import com.hebeu.jw.ui.components.JwIconTrack
import com.hebeu.jw.ui.components.jwPressable
import com.hebeu.jw.ui.theme.JwText
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

/**
 * 我的：清爽克制的控制中心。
 *
 * 个人名片用 CampusGlass + 圆形首字徽章；图标底块收敛成「强调 / 中性」双轨；
 * 每项右侧直接显示当前状态值（主题与材质、课前提醒提前量、课表外观），不用点进去才知道。
 */
@Composable
fun MineScreen(
    vm: MainViewModel,
    onOpenRoute: (String) -> Unit,
    listMode: Boolean = false,
    themeMode: String = "system",
    glassOn: Boolean = true,
) {
    val auth by vm.authState.collectAsStateWithLifecycle()
    val loggedIn = auth as? AuthState.LoggedIn
    val profileState by vm.profile.collectAsStateWithLifecycle()
    val profile = profileState.data
    val layout by vm.layout.collectAsStateWithLifecycle()
    var cacheText by remember { mutableStateOf<String?>(null) }
    var cacheLoaded by remember { mutableStateOf(false) }
    var feedbackOpen by remember { mutableStateOf(false) }
    VisibleRefresh {
        vm.loadProfile(it)
        if (!cacheLoaded) {
            cacheLoaded = true
            vm.cacheInfoAsync { n, bytes -> cacheText = "$n 个文件 · ${MainViewModel.formatCacheSize(bytes)}" }
        }
    }
    LaunchedEffect(Unit) {
        if (!cacheLoaded) {
            cacheLoaded = true
            vm.cacheInfoAsync { n, bytes -> cacheText = "$n 个文件 · ${MainViewModel.formatCacheSize(bytes)}" }
        }
    }
    val cs = CampusTheme.colorScheme

    val name = profile.firstOrNull { it.label.contains("姓名") }?.value
        ?: loggedIn?.displayName ?: loggedIn?.username.orEmpty().ifEmpty { "同学" }
    val sid = profile.firstOrNull { it.label.contains("学号") }?.value ?: loggedIn?.studentId ?: loggedIn?.username
    val major = profile.firstOrNull { it.label == "专业" }?.value
    val demo = loggedIn?.demo == true
    val reminderOn = vm.classReminderEnabled()
    val reminderLead = vm.classReminderLeadMinutes()

    val themeLabel = when (themeMode) {
        "light" -> "浅色"
        "dark" -> "深色"
        else -> "系统"
    } + if (glassOn) " · 半透明" else " · 纯色"
    val visibleCards = layout.visibleModules().size

    CampusCompactTitleScaffold(title = "我的") {
        CampusGlass {
            Row(
                Modifier.fillMaxWidth().jwPressable(onClick = { onOpenRoute("profile") }).padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InitialBadge(name)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        name,
                        style = CampusTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (!major.isNullOrEmpty()) {
                        Text(major, style = CampusTheme.textStyles.subhead, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    sid?.let { Text("学号 ${maskSid(it)}", style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 1) }
                }
                CampusIcon("chevron-right", tint = cs.onSurface, size = 16.dp, contentDescription = "学籍信息")
            }
        }

        CampusListSection(header = "个性化") {
            MineRow("首页布局", "卡片顺序与快捷动作", "${visibleCards} 张卡片", "layout-grid", JwIconTrack.ACCENT) { onOpenRoute("layout") }
            MineRow("课表外观", "周视图或列表", if (listMode) "列表" else "周视图", "palette", JwIconTrack.ACCENT) { onOpenRoute(SettingsGroup.APPEARANCE.route) }
            MineRow("主题与材质", "跟随系统 / 浅色 / 深色", themeLabel, "sparkles", JwIconTrack.ACCENT) { onOpenRoute(SettingsGroup.THEME.route) }
        }

        CampusListSection(header = "提醒与快捷方式") {
            MineRow(
                "提醒中心",
                "课前、待办和通知检测",
                if (reminderOn) "提前 $reminderLead 分钟" else "未开启",
                "bell-ring",
                JwIconTrack.NEUTRAL,
            ) { onOpenRoute(SettingsGroup.REMINDERS.route) }
            MineRow("桌面组件", "今日课表小组件", null, "layout-grid", JwIconTrack.NEUTRAL) { onOpenRoute(SettingsGroup.WIDGET.route) }
            MineRow(
                "取件磁贴与快捷方式",
                "系统磁贴与桌面快捷方式",
                if (demo) "演示版不可用" else null,
                "qr-code",
                JwIconTrack.NEUTRAL,
            ) { onOpenRoute(SettingsGroup.PICKUP.route) }
        }

        CampusListSection(header = "账号与数据") {
            MineRow("教务账号", null, loggedIn?.username?.let { maskAccount(it) } ?: "未登录", "user-round", JwIconTrack.NEUTRAL) { onOpenRoute(SettingsGroup.ACCOUNT.route) }
            MineRow("校园服务管理", "快递 · 校园卡 · 宿舍用电", null, "package", JwIconTrack.NEUTRAL) { onOpenRoute(SettingsGroup.SERVICES.route) }
            MineRow("数据与备份", "同步状态、加密备份与缓存", cacheText, "trash-2", JwIconTrack.NEUTRAL) { onOpenRoute(SettingsGroup.CACHE.route) }
        }

        CampusListSection(
            header = "帮助与关于",
            footer = "HUE助手 v${BuildConfig.VERSION_NAME} · 学生独立开发的非官方校园工具\n教务数据以学校官方发布为准",
        ) {
            MineRow("使用帮助与隐私说明", "数据来源、权限与边界", null, "circle-help", JwIconTrack.NEUTRAL) { onOpenRoute(SettingsGroup.HELP.route) }
            MineRow("问题反馈", "功能问题、数据问题或改进建议", null, "message-square", JwIconTrack.NEUTRAL) { feedbackOpen = true }
            MineRow("诊断", "接口连通性与登录记录", null, "stethoscope", JwIconTrack.NEUTRAL) { onOpenRoute("diagnostics") }
            MineRow("关于", "非官方声明、版本与许可", "v${BuildConfig.VERSION_NAME}", "info", JwIconTrack.NEUTRAL) { onOpenRoute(SettingsGroup.ABOUT.route) }
        }
        JwBottomSpacer()
    }
    if (feedbackOpen) FeedbackDialog(demo = demo, onDismiss = { feedbackOpen = false })
}

/** 圆形玻璃首字徽章：1px 内高光描边 + 主色淡底，和 Hero 卡的顶光一致。 */
@Composable
private fun InitialBadge(name: String) {
    val cs = CampusTheme.colorScheme
    Box(
        Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(cs.primary.copy(alpha = if (cs.isDark) 0.28f else 0.14f))
            .border(1.dp, Color.White.copy(alpha = if (cs.isDark) 0.18f else 0.7f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).ifEmpty { "同" },
            style = JwText.hero().copy(fontSize = 24.sp, lineHeight = 28.sp),
            color = cs.primary,
            maxLines = 1,
        )
    }
}

internal fun maskSid(sid: String): String = when {
    sid.length <= 4 -> sid.take(1) + "***"
    else -> sid.take(4) + "****" + sid.takeLast(2)
}

private fun maskAccount(name: String): String = when {
    name.length <= 2 -> name.take(1) + "*"
    name.length <= 4 -> name.take(1) + "***"
    else -> name.take(2) + "****" + name.takeLast(2)
}

@Composable
private fun MineRow(
    title: String,
    subtitle: String?,
    value: String?,
    icon: String,
    track: JwIconTrack,
    onClick: () -> Unit,
) {
    CampusListRow(
        title = title,
        subtitle = subtitle,
        value = value,
        leadingStyle = com.hebeu.jw.ui.kit.CampusListLeadingStyle.Tile,
        leading = { JwIconBlock(icon, track) },
        chevron = true,
        onClick = onClick,
    )
}
