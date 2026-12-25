package com.hebeu.jw.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.model.FreeRoom
import com.hebeu.jw.data.model.RoomQuery
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.model.WEEKDAY_NAMES
import com.hebeu.jw.data.model.todayWeekday
import com.hebeu.jw.data.model.weekdayName
import com.hebeu.jw.data.parse.FIELD_LABELS
import com.hebeu.jw.data.parse.isInternalKey
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.DetailRow
import com.hebeu.jw.ui.components.EmptyOrFailedView
import com.hebeu.jw.ui.components.ErrorView
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.components.LoadingView
import com.hebeu.jw.ui.components.SelectChip
import com.hebeu.jw.ui.components.formatUpdated
import androidx.compose.material3.IconButton
import com.hebeu.jw.ui.kit.CampusButton
import com.hebeu.jw.ui.kit.CampusButtonStyle
import com.hebeu.jw.ui.kit.CampusSheet
import com.hebeu.jw.ui.kit.CampusSheetContent
import com.hebeu.jw.ui.kit.CampusSheetHeader
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

private const val ROOMS_WEB_PATH = "/cdjy/cdjy_cxKxcdlb.html?gnmkdm=N2155"

private val PERIOD_BLOCKS = listOf(1 to "1-2节", 3 to "3-4节", 5 to "5-6节", 7 to "7-8节", 9 to "9-10节", 11 to "11-12节")

/**
 * 空闲教室：原生查询（正方 N2155 jqGrid 接口）。
 * 首屏常驻「星期 + 节次」两组高频条件，打开即可看到教室结果；
 * 周次、校区、教学楼收进底部筛选弹层，摘要行始终显示当前完整条件。
 *
 * @param presetCurrentPeriod 从校园页「查当前节次」进来时，直接落到今天当前（或下一）节次所在的节次块。
 */
@Composable
fun RoomsScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onOpenWeb: (String, String) -> Unit,
    presetCurrentPeriod: Boolean = false,
    presetStudyGap: Boolean = false,
    onOpenTask: ((String) -> Unit)? = null,
) {
    var manual by rememberSaveable { mutableStateOf(false) }
    if (presetStudyGap && !manual) {
        StudyGapRooms(vm, onBack, onOpenTask) { manual = true }
        return
    }
    val state by vm.rooms.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val options by vm.roomOptions.collectAsStateWithLifecycle()

    val term = home.term ?: Term.heuristic()
    val curWeek = home.currentWeek
    var week by rememberSaveable { mutableIntStateOf(0) }
    var weekday by rememberSaveable { mutableIntStateOf(if (presetCurrentPeriod) todayWeekday() else 0) }
    val suggested = remember { currentPeriodBlock(com.hebeu.jw.data.model.PeriodClock.nowMinutes()) }
    var afterHours by rememberSaveable { mutableStateOf(presetCurrentPeriod && suggested == null) }
    var periodStart by rememberSaveable { mutableIntStateOf(if (presetCurrentPeriod) suggested ?: 1 else 1) }
    var campusId by rememberSaveable { mutableStateOf("") }
    var buildingId by rememberSaveable { mutableStateOf("") }
    var detail by remember { mutableStateOf<FreeRoom?>(null) }
    var showFilters by remember { mutableStateOf(false) }

    VisibleRefresh { force -> vm.prepareRooms(force) }

    val unknownWeek = week == 0 && curWeek == null
    val w = if (week == 0) curWeek?.coerceIn(1, 30) ?: 1 else week
    val d = if (weekday == 0) todayWeekday() else weekday
    val maxWeek = maxOf(20, curWeek ?: 1)

    // 楼宇由当前校区、当前时段的实际结果生成，不能复用初始表单中的默认校区楼宇。
    val query = RoomQuery(term, w, d, listOf(periodStart, periodStart + 1), campusId)
    val currentRooms = if (state.query == query) state.rooms.map { room ->
        val label = options.buildings.firstOrNull { it.value == room.building }?.label
        if (label == null) room else room.copy(building = label)
    } else emptyList()
    val buildings = roomBuildingOptions(currentRooms)
    val visibleRooms = currentRooms.filter { buildingId.isBlank() || it.building.trim() == buildingId }
    LaunchedEffect(query, state.query, state.loading, buildings) {
        if (state.query == query && !state.loading && state.error == null &&
            buildingId.isNotEmpty() && buildings.none { it.value == buildingId }) buildingId = ""
    }
    VisibleRefresh(key = Triple(query, options.campuses, home.term != null && !afterHours && !unknownWeek), interval = 60_000) { force ->
        if (home.term != null && !afterHours && !unknownWeek) vm.loadRooms(query, force)
    }

    fun refresh() {
        vm.prepareRooms(true)
        if (home.term != null && !afterHours && !unknownWeek) vm.loadRooms(query, true)
    }

    fun resetFilters() {
        week = 0
        weekday = 0
        afterHours = false
        periodStart = 1
        campusId = ""
        buildingId = ""
    }

    val cs = CampusTheme.colorScheme
    val campusLabel = options.campuses.firstOrNull { it.value == campusId }?.label
    val buildingLabel = buildingId.takeIf { it.isNotBlank() }
    val filterSummary = listOf(
        if (unknownWeek) "请选择教学周" else "第 $w 周" + if (home.weekEstimated && week == 0) "（估算）" else "",
        campusLabel ?: "全部校区",
        buildingLabel ?: "全部教学楼",
    ).joinToString(" · ")

    CampusCompactTitleScaffold(
        title = "空闲教室",
        subtitle = if (afterHours) "今日教学时段已结束" else if (unknownWeek) "当前教学周待核对" else "第 $w 周 · ${weekdayName(d)} · 第 $periodStart-${periodStart + 1} 节",
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            IconButton(onClick = { refresh() }) {
                CampusIcon("rotate-cw", contentDescription = "刷新")
            }
        },
        onRefresh = { refresh() },
    ) {
        state.warning?.takeIf { state.query == query }?.let { Banner(it, BannerKind.WARNING) }

        // 常驻条件：星期 + 节次（高频，直接改），下方一行摘要进入周次 / 校区 / 楼宇筛选
        CampusListSection {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WEEKDAY_NAMES.forEachIndexed { idx, name ->
                    SelectChip(name, d == idx + 1, { weekday = idx + 1; afterHours = false })
                }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PERIOD_BLOCKS.forEach { (start, label) ->
                    SelectChip(label, !afterHours && periodStart == start, { periodStart = start; afterHours = false })
                }
            }
            // 摘要行：整行 48dp 可点，进入周次 / 校区 / 楼宇筛选弹层
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { showFilters = true }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CampusIcon("sliders-horizontal", tint = cs.primary, size = 18.dp, contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text(
                    filterSummary,
                    style = CampusTheme.textStyles.subhead,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text("筛选", style = CampusTheme.textStyles.subhead, color = cs.primary, maxLines = 1)
                CampusIcon("chevron-right", tint = cs.primary, size = 16.dp, contentDescription = null)
            }
        }

        // 查询结果
        when {
            unknownWeek && home.term != null -> CampusListRow("当前教学周待核对", subtitle = "请选择实际教学周后查询", chevron = true, onClick = { showFilters = true })
            afterHours -> Banner("今天没有剩余教学节次。请选择要查询的星期和节次。", BannerKind.INFO)
            home.term == null || state.query != query || state.loading && state.rooms.isEmpty() -> LoadingView("正在查询空闲教室…")
            state.error != null && state.rooms.isEmpty() -> ErrorView(state.error ?: "查询失败", onRetry = { refresh() })
            !state.loading && visibleRooms.isEmpty() -> EmptyOrFailedView(
                text = if (state.warning != null) "已返回的校区暂无结果" else "第 $w 周 ${weekdayName(d)} 第 $periodStart-${periodStart + 1} 节没有查到空闲教室",
                onRetry = { refresh() },
                hint = "可以换一个周次、星期或节次再查。若本应有空教室，可能是该时段确实被排满，或教务平台查询条件有调整。",
            )
            else -> {
                CampusListSection(
                    header = "空闲教室 · ${visibleRooms.size} 间" + (formatUpdated(state.updatedAt, state.fromCache).let { if (it.isNotEmpty()) " · $it" else "" }),
                ) {
                    visibleRooms.forEach { r ->
                        val sub = listOfNotNull(
                            r.campus.takeIf { it.isNotEmpty() },
                            r.building.takeIf { it.isNotEmpty() && it != r.name },
                            r.type.takeIf { it.isNotEmpty() },
                        ).joinToString(" · ").ifEmpty { "点击查看详情" }
                        CampusListRow(
                            title = r.name,
                            subtitle = sub,
                            value = r.seats.takeIf { it.isNotEmpty() }?.let { "${it}座" },
                            chevron = true,
                            onClick = { detail = r },
                        )
                    }
                }
            }
        }

        CampusListSection(footer = "空闲教室按所选时段查询，临时调课 / 借用可能未同步，请以现场为准") {
            CampusListRow(
                title = "网页版空闲教室",
                subtitle = "如查询异常，可在教务平台原页面查询",
                chevron = true,
                onClick = { onOpenWeb(ROOMS_WEB_PATH, "空闲教室") },
            )
        }
        JwBottomSpacer()
    }

    // 高级筛选：周次 / 校区 / 教学楼，保留已选值并可一键重置
    if (showFilters) {
        CampusSheet(onDismiss = { showFilters = false }) {
            CampusSheetHeader(
                title = "筛选条件",
                actions = {
                    JwTextAction("重置", onClick = { resetFilters() })
                },
            )
            CampusSheetContent {
                CampusListSection(header = "周次") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { if (w > 1) week = w - 1 }, enabled = w > 1) {
                            CampusIcon("chevron-left", contentDescription = "上一周")
                        }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("第 $w 周", style = CampusTheme.textStyles.navTitle, color = cs.onSurface)
                            androidx.compose.material3.Text(
                                when { curWeek == null -> "当前教学周待核对"
                                    home.weekEstimated -> "估算当前第 $curWeek 周"
                                    w == curWeek -> "本周"
                                    else -> "当前为第 $curWeek 周" },
                                style = CampusTheme.textStyles.footnote,
                                color = cs.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                        IconButton(onClick = { if (w < maxWeek) week = w + 1 }, enabled = w < maxWeek) {
                            CampusIcon("chevron-right", contentDescription = "下一周")
                        }
                    }
                }
                if (unknownWeek) JwTextAction("选择第 $w 周", onClick = { week = w })
                if (options.campuses.isNotEmpty()) {
                    CampusListSection(header = "校区") {
                        FilterChipFlow {
                            SelectChip("全部校区", campusId.isEmpty(), { campusId = ""; buildingId = "" })
                            options.campuses.forEach { c ->
                                SelectChip(c.label, campusId == c.value, { campusId = c.value; buildingId = "" })
                            }
                        }
                    }
                }
                CampusListSection(header = "教学楼", footer = if (state.query != query || state.loading) "正在读取当前校区教学楼…" else "显示当前时段有空闲教室的教学楼") {
                        CampusListRow(
                            title = "全部教学楼",
                            value = if (buildingId.isEmpty()) "已选" else null,
                            onClick = { buildingId = "" },
                        )
                        buildings.forEach { b ->
                            CampusListRow(
                                title = b.label,
                                value = if (buildingId == b.value) "已选" else null,
                                onClick = { buildingId = b.value },
                            )
                        }
                }
                CampusButton(
                    onClick = { showFilters = false },
                    modifier = Modifier.fillMaxWidth(),
                    style = CampusButtonStyle.Prominent,
                ) {
                    Text("查看结果", style = CampusTheme.textStyles.body)
                }
            }
        }
    }

    // 教室详情
    detail?.let { r ->
        CampusSheet(onDismiss = { detail = null }) {
            CampusSheetHeader(title = r.name)
            CampusSheetContent {
                CampusListSection {
                    DetailRow("教室", r.name)
                    if (r.code.isNotEmpty() && r.code != r.name) DetailRow("编号", r.code)
                    if (r.campus.isNotEmpty()) DetailRow("校区", r.campus)
                    if (r.building.isNotEmpty()) DetailRow("教学楼", r.building)
                    if (r.type.isNotEmpty()) DetailRow("类别", r.type)
                    if (r.seats.isNotEmpty()) DetailRow("座位数", r.seats)
                }
                val extra = r.raw.entries
                    .filter { !isInternalKey(it.key) }
                    .map { (k, v) -> (FIELD_LABELS[k] ?: k) to v }
                    .filter { it.second.length <= 60 }
                    .filter { (k, v) -> k !in setOf("教室", "教室编号", "校区", "教学楼", "教室类别", "座位数") && v != r.name }
                    .distinctBy { it.first }
                    .take(10)
                if (extra.isNotEmpty()) {
                    CampusListSection(header = "更多字段") {
                        extra.forEach { (k, v) -> DetailRow(k, v) }
                    }
                }
            }
        }
    }
}

/** 弹层内的胶囊组：自动换行，保持 6dp 间距，避免横向滚动藏住选项。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterChipFlow(content: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        content()
    }
}

/**
 * 现在（或下一节）所在的节次块起点（1 / 3 / 5 / 7 / 9 / 11）。
 * 已经下课后返回下一块的起点；当天没有剩余教学时段则不发起查询。
 */
internal fun currentPeriodBlock(now: Int): Int? {
    val block = (1..12).firstOrNull { com.hebeu.jw.data.model.PeriodClock.endMin(it) > now } ?: return null
    return if (block % 2 == 1) block else block - 1
}
