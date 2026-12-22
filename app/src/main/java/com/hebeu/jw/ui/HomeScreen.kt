package com.hebeu.jw.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.HomeModule
import com.hebeu.jw.card.CardState
import com.hebeu.jw.data.ServiceDirectory
import com.hebeu.jw.data.ServiceEntry
import com.hebeu.jw.data.model.ExamItem
import com.hebeu.jw.data.model.NoticeItem
import com.hebeu.jw.data.model.PeriodClock
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.data.model.weekdayName
import com.hebeu.jw.data.repo.AuthState
import com.hebeu.jw.parcel.ParcelSummary
import com.hebeu.jw.power.PowerUiState
import com.hebeu.jw.power.formatMilli
import com.hebeu.jw.todo.TodoItem
import com.hebeu.jw.todo.dueTodayOrOverdue
import com.hebeu.jw.todo.todoDueLabel
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.adaptive.LocalJwLayout
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.CampusGlass
import com.hebeu.jw.ui.components.JwCapsuleAction
import com.hebeu.jw.ui.components.JwStatusTag
import com.hebeu.jw.ui.components.JwTagKind
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.components.SkeletonBox
import com.hebeu.jw.ui.components.functionIconName
import com.hebeu.jw.ui.components.formatUpdated
import com.hebeu.jw.ui.components.jwPressable
import com.hebeu.jw.ui.components.rememberJwTick
import com.hebeu.jw.ui.theme.JwText
import com.hebeu.jw.ui.theme.jwSemanticColors
import java.time.LocalDate
import kotlinx.coroutines.delay
import androidx.compose.material3.IconButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListCard
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusListSectionHeader
import com.hebeu.jw.ui.kit.CampusLazyCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusDefaults
import com.hebeu.jw.ui.kit.CampusTheme

/**
 * 今日：一眼掌控此刻。
 * 卡片顺序与隐藏由首页布局偏好决定；本地内容（随手办、待办、用电、快递摘要）在教务数据加载期间也先渲染。
 *
 * 顶栏只留 AI 与搜索两个按钮；「编辑首页」下移为正文底部的轻量胶囊。
 */
@Composable
fun HomeScreen(
    vm: MainViewModel,
    onOpenRoute: (String) -> Unit,
    onOpenNotice: (NoticeItem) -> Unit,
    onOpenEntry: (ServiceEntry) -> Unit,
    onEditLayout: () -> Unit,
    onSearch: () -> Unit,
    onOpenParcels: () -> Unit,
) {
    val home by vm.home.collectAsStateWithLifecycle()
    val auth by vm.authState.collectAsStateWithLifecycle()
    val loggedIn = auth as? AuthState.LoggedIn
    val layout by vm.layout.collectAsStateWithLifecycle()
    val todos by vm.todos.collectAsStateWithLifecycle()
    val power by vm.power.collectAsStateWithLifecycle()
    val card by vm.card.state.collectAsStateWithLifecycle()
    val summary by vm.parcelSummary.collectAsStateWithLifecycle()
    val notices by vm.notices.collectAsStateWithLifecycle()
    val exams by vm.exams.collectAsStateWithLifecycle()
    var nowMin by remember { mutableIntStateOf(PeriodClock.nowMinutes()) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var lastDone by remember { mutableStateOf<TodoItem?>(null) }
    val tick = rememberJwTick()
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    // Hero 卡折光微视差：首屏上滑的前 96dp 内，弧面光斑位移 0 → -6dp
    val heroParallax = remember(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, density) {
        val px = if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset else 96
        -(px / density.density).coerceIn(0f, 96f) / 96f * 6f
    }

    VisibleRefresh { force ->
        nowMin = PeriodClock.nowMinutes()
        nowMs = System.currentTimeMillis()
        vm.refreshVisibleHome(force)
        vm.refreshParcelSummary()
        if (force) vm.card.balance()
    }
    val date = LocalDate.now(SCHOOL_ZONE)
    val weekText = home.currentWeek?.let { "第 $it 周" + if (home.weekEstimated) "（估算）" else "" } ?: "周次待核对"
    val pending = dueTodayOrOverdue(todos, nowMs, limit = 2)
    val exam = home.nextExam?.takeIf { daysUntil(it.date)?.let { d -> d in 0..7 } == true }
    val configured = layout.visibleModules()
    // Keep each service accessible under Campus, without presenting an unbound account as a balance.
    val autoArrange = !vm.prefs.contains(com.hebeu.jw.data.HomeLayoutStore.KEY)
    val visible = configured.filterNot {
        autoArrange && configured.size > 1 && (it == HomeModule.POWER && !power.hasBinding ||
            it == HomeModule.CARD && !card.connected && layout.isVisible(HomeModule.QUICK.id) &&
            ServiceDirectory.ID_CAMPUS_CARD in layout.quickActions)
    }

    val weekday = weekdayName(home.todayWeekday)
    val dateText = "${date.monthValue}月${date.dayOfMonth}日"
    val student = loggedIn?.displayName ?: "同学"
    // 右侧操作项与标题共用一行，窄屏需为导航和文字缩放保留余量。
    // 窄屏使用短标题，日期与姓名下沉到正文首行。
    val roomy = LocalJwLayout.current.widthDp >= 600f && LocalDensity.current.fontScale <= 1.2f
    TodoFeedbackFrame(lastDone, { lastDone = null }, { item -> if (todos.any { it.id == item.id && it.done }) vm.toggleTodo(item.id) }) {
    CampusLazyCompactTitleScaffold(
        listState = listState,
        title = if (roomy) "$weekday · $weekText" else weekday,
        subtitle = if (roomy) "$dateText · $student" else weekText,
        actions = {
            AssistantAction { onOpenRoute("assistant") }
            IconButton(onClick = onSearch) {
                CampusIcon("search", contentDescription = "搜索")
            }
        },
        onRefresh = {
            nowMin = PeriodClock.nowMinutes()
            nowMs = System.currentTimeMillis()
            vm.refreshHome(force = true)
            vm.refreshParcelSummary()
            vm.card.balance()
        },
    ) {
        if (!roomy) item(key = "date") {
            Text(
                "$dateText · $student",
                style = CampusTheme.textStyles.subhead,
                color = CampusTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
        loggedIn?.warning?.let { item { Banner(it, BannerKind.WARNING) } }
        home.termWarning?.let { item { Banner(it, BannerKind.WARNING) } }
        home.courseWarning?.let { item { Banner(it, BannerKind.WARNING) } }

        if (visible.isEmpty()) {
            item {
                CampusListCard {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("今日卡片已全部隐藏", style = CampusTheme.textStyles.navTitle, color = CampusTheme.colorScheme.onSurface)
                        Text("日期、搜索与底栏保持固定；可通过搜索或底栏进入学习、校园页。", style = CampusTheme.textStyles.footnote, color = CampusTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            JwCapsuleAction("搜索功能", onClick = onSearch, icon = "search", tone = JwTagKind.ACCENT)
                            JwCapsuleAction("编辑首页", onClick = onEditLayout, icon = "pencil")
                        }
                    }
                }
            }
        }

        for (unit in homeUnits(visible)) {
            when (unit) {
                is HomeUnit.Single -> when (unit.module) {
                    HomeModule.COURSE -> item(key = unit.key) {
                        if (home.loading && home.updatedAt == 0L && !home.courseAvailable) {
                            CampusListCard { SkeletonBox(Modifier.fillMaxWidth().padding(20.dp).height(118.dp)) }
                        } else {
                            TodayHero(
                                home = home,
                                parallax = heroParallax,
                                nowMin = nowMin,
                                onRetry = { vm.refreshHome(true) },
                                onTimetable = { onOpenRoute("timetable") },
                            )
                        }
                    }

                    HomeModule.QUICK -> item(key = unit.key) {
                        // 快捷槽是用户的肌肉记忆，不因校园卡连接状态改变位置或动作。
                        val entries = ServiceDirectory.quickEntries(layout.quickActions)
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            entries.forEach { entry ->
                                QuickTile(
                                    icon = functionIconName(entry.iconKey),
                                    label = ServiceDirectory.quickLabel(entry),
                                ) { onOpenEntry(entry) }
                            }
                        }
                    }

                    HomeModule.POWER -> item(key = unit.key) {
                        PowerTile(power, Modifier.fillMaxWidth()) { onOpenRoute("power") }
                    }

                    HomeModule.CARD -> item(key = unit.key) {
                        CampusCardTile(card, Modifier.fillMaxWidth()) { onOpenRoute("campus_card") }
                    }

                    HomeModule.PARCELS -> item(key = unit.key) {
                        ParcelTile(summary, Modifier.fillMaxWidth(), onOpenParcels)
                    }

                    HomeModule.TASKS -> if (pending.isNotEmpty()) item(key = unit.key) {
                        TodayTasks(
                            pending = pending,
                            nowMs = nowMs,
                            undone = todos.count { !it.done },
                            onToggle = { todo ->
                                tick()
                                vm.toggleTodo(todo.id)
                                lastDone = todo
                            },
                            onOpenAll = { onOpenRoute("todos") },
                        )
                    }

                    HomeModule.UPCOMING -> exam?.let { e ->
                        item(key = unit.key) {
                            CampusListSection(header = "近期安排") {
                                CampusListRow(
                                    title = "${e.courseName} · 考试",
                                    subtitle = examWhen(e) + " · " + examPlace(e),
                                    value = examCountdown(e),
                                    chevron = true,
                                    onClick = { onOpenRoute("exams") },
                                )
                            }
                        }
                    }

                    HomeModule.NOTICES -> {
                        val latest = notices.data.firstOrNull()
                        if (latest != null) {
                            item(key = unit.key) {
                                CampusListSection(header = "教务通知") {
                                    CampusListRow(
                                        title = latest.title,
                                        subtitle = noticeTime(latest.date),
                                        chevron = true,
                                        onClick = { onOpenNotice(latest) },
                                    )
                                    CampusListRow(
                                        title = "全部通知",
                                        value = "${notices.data.size} 条",
                                        chevron = true,
                                        onClick = { onOpenRoute("notices") },
                                    )
                                }
                            }
                        }
                    }
                }

                // 两项生活服务相邻时合并，顺序由首页布局决定。
                is HomeUnit.LifeOverview -> item(key = unit.key) {
                    Column(Modifier.fillMaxWidth()) {
                        CampusListSectionHeader("生活速览")
                        Row(
                            Modifier.fillMaxWidth().padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            listOf(unit.first, unit.second).forEach { module ->
                                Box(Modifier.weight(1f)) {
                                    if (module == HomeModule.CARD) CampusCardTile(card, Modifier.fillMaxWidth()) { onOpenRoute("campus_card") }
                                    else ParcelTile(summary, Modifier.fillMaxWidth(), onOpenParcels)
                                }
                            }
                        }
                    }
                }
            }
        }

        (notices.warning ?: notices.error)?.let { if (layout.isVisible(HomeModule.NOTICES.id)) item { Banner("通知 · " + it, BannerKind.WARNING) } }
        (exams.warning ?: exams.error)?.let { if (layout.isVisible(HomeModule.UPCOMING.id)) item { Banner("考试 · " + it, BannerKind.WARNING) } }

        item(key = "edit-layout") {
            Box(Modifier.fillMaxWidth().padding(top = 14.dp), contentAlignment = Alignment.Center) {
                JwCapsuleAction("编辑首页布局", onClick = onEditLayout, icon = "pencil")
            }
        }

        item(key = "source") {
            Text(
                "非官方客户端 · 校园卡仅提供虚构演示",
                style = JwText.meta().copy(textAlign = TextAlign.Center),
                color = CampusTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, start = 8.dp, end = 8.dp),
            )
        }
        item { JwBottomSpacer() }
    }
    }
}

/** 首页渲染单元：单个模块，或校园卡与待取快递合并的生活速览。 */
private sealed interface HomeUnit {
    val key: String

    data class Single(val module: HomeModule) : HomeUnit {
        override val key: String get() = module.id
    }

    data class LifeOverview(val first: HomeModule, val second: HomeModule) : HomeUnit {
        override val key: String get() = "${first.id}+${second.id}"
    }
}

/** 只在两个模块都可见且相邻时合并，保留用户在「编辑首页」里的排序与隐藏控制。 */
private fun homeUnits(visible: List<HomeModule>): List<HomeUnit> {
    val out = ArrayList<HomeUnit>(visible.size)
    var i = 0
    while (i < visible.size) {
        val current = visible[i]
        val next = visible.getOrNull(i + 1)
        val pair = current to next
        if (pair == HomeModule.CARD to HomeModule.PARCELS || pair == HomeModule.PARCELS to HomeModule.CARD) {
            out.add(HomeUnit.LifeOverview(current, next!!))
            i += 2
        } else {
            out.add(HomeUnit.Single(current))
            i++
        }
    }
    return out
}

@Composable
private fun TodayTasks(
    pending: List<TodoItem>,
    nowMs: Long,
    undone: Int,
    onToggle: (TodoItem) -> Unit,
    onOpenAll: () -> Unit,
) {
    val cs = CampusTheme.colorScheme
    CampusListSection(header = "今天要做") {
        pending.forEach { todo ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).jwPressable(onClick = onOpenAll)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = false,
                    onCheckedChange = { onToggle(todo) },
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(todo.title, style = JwText.bodyStrong(), color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(todoDueLabel(todo, nowMs), todo.courseName).filter { it.isNotBlank() }.joinToString(" · "),
                        style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                CampusIcon("chevron-right", size = 16.dp, tint = cs.onSurfaceVariant, contentDescription = null)
            }
        }
        CampusListRow(
            title = "查看全部待办",
            value = "$undone 项未完成",
            chevron = true,
            onClick = onOpenAll,
        )
    }
}

/**
 * Hero 课卡：上课中给实时进度条，教室单独加粗高亮——「上课前 5 分钟看教室」是最高频场景。
 */
@Composable
private fun TodayHero(
    home: HomeUiState,
    parallax: Float,
    nowMin: Int,
    onRetry: () -> Unit,
    onTimetable: () -> Unit,
) {
    val cs = CampusTheme.colorScheme
    val semantic = jwSemanticColors()
    val today = home.todayCourses
    val next = today.firstOrNull { PeriodClock.hasTimes(it.startPeriod, it.endPeriod) && PeriodClock.endMin(it.endPeriod) > nowMin }
    val untimed = today.firstOrNull { !PeriodClock.hasTimes(it.startPeriod, it.endPeriod) }
    val nextStart = next?.let { PeriodClock.startMin(it.startPeriod) } ?: 0
    val nextEnd = next?.let { PeriodClock.endMin(it.endPeriod) } ?: 0
    val ongoing = next != null && nextStart in 1..nowMin
    val retry = !home.courseAvailable || (next == null && home.courseWarning != null)
    val tomorrow = home.tomorrowCourses.firstOrNull()
    val overlap = if (next != null) {
        today.filter {
            it !== next && PeriodClock.hasTimes(it.startPeriod, it.endPeriod) &&
                PeriodClock.startMin(it.startPeriod) < nextEnd && PeriodClock.endMin(it.endPeriod) > nextStart
        }
    } else emptyList()

    val label: String
    val title: String
    val room: String
    val detail: String
    val onClick: () -> Unit
    when {
        next != null && ongoing -> {
            label = "上课中 · ${PeriodClock.timeText(nextEnd)} 下课"
            title = next.name
            room = next.room.ifBlank { "教室待定" }
            detail = "还有 ${(nextEnd - nowMin).coerceAtLeast(1)} 分钟下课"
            onClick = onTimetable
        }
        next != null -> {
            val remain = (nextStart - nowMin).coerceAtLeast(1)
            label = "下一节 · ${PeriodClock.timeText(nextStart)}–${PeriodClock.timeText(nextEnd)}"
            title = next.name
            room = next.room.ifBlank { "教室待定" }
            detail = if (nextStart > nowMin) "还有 $remain 分钟" else "即将开始"
            onClick = onTimetable
        }
        untimed != null -> {
            label = "今日课程 · 时钟待核对"
            title = untimed.name
            room = untimed.room.ifBlank { "教室待定" }
            detail = "第 ${untimed.startPeriod}–${untimed.endPeriod} 节 · 请核对作息"
            onClick = onTimetable
        }
        retry -> {
            label = "课程待核对"
            title = "暂时无法获取课表"
            room = ""
            detail = "轻点重试"
            onClick = onRetry
        }
        today.isNotEmpty() -> {
            label = "今日课程已结束"
            if (tomorrow != null) {
                title = tomorrow.name
                room = tomorrow.room.ifBlank { "教室待定" }
                detail = "明日首课 · " + (PeriodClock.timeText(PeriodClock.startMin(tomorrow.startPeriod)).ifEmpty { "第 ${tomorrow.startPeriod} 节" })
            } else {
                title = "今天的课已上完"
                room = ""
                detail = "查看本周课表"
            }
            onClick = onTimetable
        }
        home.courseConfirmed -> {
            label = if (tomorrow != null) "今天没有课 · 明日首课" else "今天没有课"
            title = tomorrow?.name ?: "今天没有课"
            room = tomorrow?.room.orEmpty().ifBlank { if (tomorrow != null) "教室待定" else "" }
            detail = tomorrow?.let { "明日首课 · " + (PeriodClock.timeText(PeriodClock.startMin(it.startPeriod)).ifEmpty { "第 ${it.startPeriod} 节" }) } ?: "查看本周课表"
            onClick = onTimetable
        }
        else -> {
            label = "课程待核对"
            title = "今日课程待核对"
            room = ""
            detail = "查看周课表与实践安排"
            onClick = onTimetable
        }
    }
    val updated = formatUpdated(home.updatedAt, home.fromCache)
    val progress = if (next != null && ongoing && nextEnd > nextStart) {
        ((nowMin - nextStart).toFloat() / (nextEnd - nextStart).toFloat()).coerceIn(0f, 1f)
    } else null

    CampusGlass(parallax = parallax) {
        Column(
            Modifier.fillMaxWidth().jwPressable(onClick = onClick).padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CampusIcon(if (next != null) "clock" else "calendar-days", size = 16.dp, tint = cs.primary, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    label,
                    style = CampusTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.primary,
                    modifier = Modifier.weight(1f),
                )
                if (overlap.isNotEmpty()) {
                    JwStatusTag("另有 ${overlap.size} 门重叠", JwTagKind.DANGER)
                    Spacer(Modifier.width(6.dp))
                }
                CampusIcon("chevron-right", tint = cs.onSurface, size = 16.dp, contentDescription = null)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                title,
                style = JwText.hero(),
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            // 教室单独一行并加粗——「上课前 5 分钟看教室」是最高频场景；
            // 倒计时另起一行，320dp + 1.2x 大字下也不会被截成「还有 31…」
            if (room.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CampusIcon("map-pin", size = 15.dp, tint = cs.onSurface, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        room,
                        style = JwText.body().copy(fontWeight = FontWeight.Bold),
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (detail.isNotEmpty()) {
                Text(
                    detail,
                    style = JwText.body(),
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = if (room.isNotEmpty()) 2.dp else 0.dp),
                )
            }
            if (progress != null) {
                Spacer(Modifier.height(12.dp))
                CourseProgressBar(progress)
            }
            if (overlap.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text("重叠：" + overlap.joinToString("、") { it.name }, style = JwText.meta(), color = semantic.danger, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (updated.isNotEmpty() || home.refreshing) {
                Spacer(Modifier.height(8.dp))
                Text(
                    if (home.refreshing) "正在更新…" else updated,
                    style = JwText.meta(),
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

/** 上课进度条：跟手 1:1 映射到当前节次内的时间占比。 */
@Composable
private fun CourseProgressBar(progress: Float) {
    val cs = CampusTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(cs.primary.copy(alpha = 0.16f)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(cs.primary),
        )
    }
}

/** 宿舍用电微卡：只放核心大数字 + 一行结论，算法口径下沉到详情页。 */
@Composable
private fun PowerTile(power: PowerUiState, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = CampusTheme.colorScheme
    val semantic = jwSemanticColors()
    val remaining = power.estimate.remainingMilli
    val low = power.estimate.low || (remaining != null && power.data.binding?.unitName == "元" && remaining <= 5_000L)
    CampusListCard(modifier = modifier.heightIn(min = 112.dp).jwPressable(onClick = onClick)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CampusIcon("zap", tint = cs.primary, size = 16.dp, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(power.balanceLabel, style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(2.dp))
            if (power.hasBinding && remaining != null) {
                Text(
                    "${formatMilli(remaining)} ${power.estimate.unit}",
                    style = JwText.metric(),
                    color = if (low) semantic.warning else cs.onSurface,
                    maxLines = 1,
                )
            } else {
                Text("—", style = JwText.metric(), color = cs.onSurfaceVariant, maxLines = 1)
            }
            Text(power.estimateTail, style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CampusCardTile(card: CardState, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = CampusTheme.colorScheme
    CampusListCard(modifier = modifier.heightIn(min = 112.dp).jwPressable(onClick = onClick)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CampusIcon("credit-card", tint = cs.primary, size = 16.dp, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("校园卡", style = JwText.meta(), color = cs.onSurfaceVariant)
            }
            Spacer(Modifier.height(2.dp))
            val balance = card.balance?.takeUnless { card.hidden }
            Text(balance?.let { "¥$it" } ?: if (card.hidden) "····" else "—", style = JwText.metric(), color = cs.onSurface, maxLines = 1)
            Text(when {
                !card.connected -> "公开版未接入"
                card.hidden -> "余额已隐藏"
                card.demo -> "离线演示余额"
                card.balanceLoading -> "更新中…"
                card.balanceError != null -> if (balance == null) "查询失败 · 重试" else "更新失败 · 上次余额"
                balance == null -> "点击查看余额"
                else -> formatUpdated(card.updatedAt, false)
            }, style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 待取快递微卡：件数 + 站点数，点按打开平台代取与本机记录。 */
@Composable
private fun ParcelTile(summary: ParcelSummary, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = CampusTheme.colorScheme
    CampusListCard(modifier = modifier.heightIn(min = 112.dp).jwPressable(onClick = onClick)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CampusIcon("package", tint = cs.primary, size = 16.dp, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("快递记录", style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(2.dp))
            Text(if (!summary.localKnown) "本机未核对" else if (summary.hasRecords) "本机 ${summary.count} 条" else "本机未收录",
                style = JwText.bodyStrong(), color = cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(summary.platformText, style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 随手办磁贴：柔和圆角底块 + 语义图标，四等分。 */
@Composable
private fun RowScope.QuickTile(icon: String, label: String, onClick: () -> Unit) {
    val cs = CampusTheme.colorScheme
    Column(
        Modifier
            .weight(1f)
            .clip(CampusTheme.shapes.medium)
            .background(cs.primaryContainer.copy(alpha = 0.45f))
            .jwPressable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CampusIcon(icon, tint = cs.primary, size = 22.dp, contentDescription = null)
        Spacer(Modifier.height(6.dp))
        val narrow = LocalJwLayout.current.widthDp < 360f
        Text(
            label,
            style = JwText.meta().copy(
                fontSize = if (narrow) 11.sp else 12.sp,
                textAlign = TextAlign.Center,
            ),
            color = cs.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun examWhen(exam: ExamItem): String = listOfNotNull(
    exam.date.takeIf { it.length >= 10 }?.let { monthDay(it) },
    exam.startTime.takeIf { it.isNotEmpty() },
).joinToString(" ").ifEmpty { exam.time.ifEmpty { "时间待定" } }

internal fun examPlace(exam: ExamItem): String = listOfNotNull(
    exam.room.takeIf { it.isNotEmpty() }?.let { "考场 $it" },
    exam.seat.takeIf { it.isNotEmpty() }?.let { "座位 $it" },
).joinToString(" ").ifEmpty { "考场待定" }

private fun examCountdown(exam: ExamItem): String {
    val days = daysUntil(exam.date)
    return when {
        days == null -> "待定"
        days == 0L -> "今天"
        days == 1L -> "明天"
        days > 0 -> "${days} 天后"
        else -> "已结束"
    }
}

fun monthDay(date: String): String {
    if (date.length < 10) return date
    val m = date.substring(5, 7).toIntOrNull() ?: return date
    val d = date.substring(8, 10).toIntOrNull() ?: return date
    return "${m}月${d}日"
}

fun daysUntil(date: String): Long? {
    if (date.length < 10) return null
    return try {
        val target = LocalDate.parse(date.substring(0, 10))
        java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(SCHOOL_ZONE), target)
    } catch (e: Exception) {
        null
    }
}

fun noticeTime(date: String): String {
    val s = date.trim()
    return when {
        s.length >= 16 -> s.substring(5, 16)
        s.length >= 10 -> s.substring(5, 10)
        else -> s
    }
}
