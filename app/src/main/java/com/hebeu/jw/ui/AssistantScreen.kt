package com.hebeu.jw.ui

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.assistant.*
import com.hebeu.jw.data.ServiceDirectory
import com.hebeu.jw.data.ServiceEntry
import com.hebeu.jw.data.model.Dest
import com.hebeu.jw.ui.components.CampusGlass
import com.hebeu.jw.ui.components.JwCapsuleAction
import com.hebeu.jw.ui.components.JwCard
import com.hebeu.jw.ui.components.JwCircleAction
import com.hebeu.jw.ui.components.JwGlassCapsule
import com.hebeu.jw.ui.components.JwTagKind
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.components.jwPressable
import com.hebeu.jw.ui.pet.AssistantPetCompanion
import com.hebeu.jw.ui.pet.rememberCampusPetState
import com.hebeu.jw.ui.theme.JwText
import com.hebeu.jw.ui.theme.jwSemanticColors
import androidx.compose.material3.IconButton
import com.hebeu.jw.ui.kit.CampusButton
import com.hebeu.jw.ui.kit.CampusTextField
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusDefaults
import com.hebeu.jw.ui.kit.CampusTheme

/** 顶栏的 AI 入口：只在「今日」与「校园」这两个查询型页面常驻，其余页面从搜索进入。 */
@Composable
internal fun AssistantAction(open: () -> Unit) {
    IconButton(onClick = open) {
        CampusIcon("sparkles", contentDescription = "AI 助手", tint = CampusTheme.colorScheme.primary)
    }
}

private data class AssistantPrompt(val icon: String, val label: String, val question: String)
private val queryExamples = listOf(
    AssistantPrompt("calendar-days", "规划明天", "帮我规划一下明天"),
    AssistantPrompt("graduation-cap", "近期考试", "最近有哪些考试"),
    AssistantPrompt("clipboard-check", "待交作业", "还有哪些作业没交"),
    AssistantPrompt("door-open", "明早空教室", "明天上午有哪些空教室"),
)
private val noteExamples = listOf(
    AssistantPrompt("calendar-check-2", "记日程", "添加日程 "),
    AssistantPrompt("pencil", "记补课", "添加补课 "),
)

/** 查询优先：答案是可核对的数据卡片，聊天仅承载问题和次要说明。 */
@Composable
internal fun AssistantScreen(
    controller: AssistantController, vm: MainViewModel, prefs: SharedPreferences, onBack: () -> Unit,
    onOpen: (ServiceEntry) -> Unit, onLocalRoute: (String) -> Unit,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val panel = remember(state.thread) { DeskPanel() }
    var online by remember(state.thread,state.model,state.endpoint) { mutableStateOf(false) }
    val home by vm.home.collectAsStateWithLifecycle()
    val todos by vm.todos.collectAsStateWithLifecycle()
    val pet by rememberCampusPetState(prefs)
    val cs = CampusTheme.colorScheme
    val styles = CampusTheme.textStyles
    val focus = LocalFocusManager.current
    val composer = remember { FocusRequester() }
    var settings by remember { mutableStateOf(false) }
    var fullAnswer by remember { mutableStateOf<Answer?>(null) }
    var input by remember(state.thread) { mutableStateOf(TextFieldValue("")) }
    var submittedQuestion by remember { mutableStateOf<String?>(null) }
    val scroll = rememberLazyListState()
    val ready = !state.busy && state.pending == null
    val activity = androidx.activity.compose.LocalActivity.current as? com.hebeu.jw.MainActivity
    val incoming = activity?.sharedNotice?.value
    LaunchedEffect(incoming, ready, panel.page) {
        if (incoming != null && ready && panel.page.isEmpty()) {
            panel.shared = incoming
            activity.sharedNotice.value = null
            panel.page = "识别通知"
        }
    }
    fun send(question: String) {
        if (!ready || question.isBlank()) return
        focus.clearFocus()
        submittedQuestion = question.trim()
        controller.ask(question, online)
        online=false
        input = TextFieldValue("")
    }
    key(state.thread) {
        if (panel.page == "课程知识库") {
            val timetable by vm.timetable.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { vm.ensureTimetableLoaded() }
            val choices = remember(timetable.schedule) { studyCourses(timetable.schedule) }
            CourseLibraryDialog(state,controller,choices,onDismiss={ panel.page="" })
        } else DeskDialog(panel,state,controller,voice={ input=TextFieldValue(it,TextRange(it.length)) },online={online=true},notices=vm::notificationDrafts)
    }
    BackHandler(enabled = settings) { settings = false }
    Column(
        Modifier.fillMaxSize().background(CampusDefaults.groupedBackground())
            .statusBarsPadding().navigationBarsPadding().imePadding(),
    ) {
        if (settings) {
            // 模型表单自行滚动，避免在已经纵向滚动的标题 Scaffold 内再次创建滚动容器。
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                CampusBackButton(onClick = { settings = false })
                Text("模型设置", Modifier.weight(1f), style = styles.navTitle, color = cs.onSurface)
                JwTextAction("完成", { settings = false })
            }
            ModelSettings(state, controller::saveModel, { controller.configure(null) }, controller::checkSavedModel)
            return@Column
        }
        val mode = when {
            state.demo -> "离线演示"
            state.model.isBlank() -> "本机查询"
            state.checkingModel -> "正在测试在线模型"
            state.modelCheck == null -> "在线模型已保存 · 未检测"
            state.modelCheck?.result == ModelCheckResult.READY -> "在线模型 · 上次检测通过"
            else -> "在线模型 · 上次检测未通过"
        }
        val density = LocalDensity.current
        // Leave room for the transcript while typing, in landscape, or with large accessibility fonts.
        val inlinePet = LocalConfiguration.current.screenHeightDp < 520 || density.fontScale >= 1.35f ||
            WindowInsets.ime.getBottom(density) > 0
        val companion: @Composable () -> Unit = {
            AssistantPetCompanion(
                prefs = prefs, pet = pet, busy = state.busy, latestTurn = state.turns.lastOrNull(),
                modifier = Modifier.padding(horizontal = if (inlinePet) 0.dp else 16.dp),
            )
        }
        CampusCompactTitleScaffold(
            title = "AI 助手", subtitle = mode,
            scrollContent = false,
            navigationIcon = { CampusBackButton(onClick = onBack) },
            actions = {
                if (state.turns.isNotEmpty()) JwTextAction("清空", controller::clear, enabled = ready)
                JwTextAction("工具",{panel.page="工具"},enabled=ready)
                IconButton(onClick = { settings = true }, enabled = ready) {
                    CampusIcon("sliders-horizontal", contentDescription = "高级设置", size = 21.dp, tint = cs.onSurfaceVariant)
                }
            },
        ) {
            if (!inlinePet && state.turns.isEmpty()) companion()
            state.deskError?.let { AssistantCaution(it) }
            if (online) JwTextAction("下一条允许使用在线模型 · 点此取消",{online=false})
            LaunchedEffect(state.busy) {
                if (!state.busy) submittedQuestion = null
            }
            LaunchedEffect(state.turns, state.busy, submittedQuestion) {
                val position = when {
                    state.busy && submittedQuestion != null -> state.turns.size
                    state.turns.isNotEmpty() -> state.turns.lastIndex
                    else -> 0
                }
                scroll.scrollToItem(position + if (inlinePet && (state.busy || state.turns.isNotEmpty())) 1 else 0)
                if (fullAnswer != null && state.turns.none { it.answer == fullAnswer }) fullAnswer = null
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(), state = scroll,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                if (inlinePet) item(key = "assistant-companion") { companion() }
                if (state.turns.isEmpty() && !(state.busy && submittedQuestion != null)) {
                    item {
                        AssistantStart(ready, ::send, state.desk, home, todos, panel, onReview = { onLocalRoute("study_review") }, onTemplate = { prefix ->
                            input = TextFieldValue(prefix, TextRange(prefix.length))
                            composer.requestFocus()
                        })
                    }
                    if (state.desk.history.isNotEmpty()) item {
                        Column {
                            AssistantSectionLabel("最近对话")
                            state.desk.history.take(3).forEach { log ->
                                JwTextAction(log.lines.first().question.take(24),{controller.switchThread(log)},enabled=ready)
                            }
                        }
                    }
                }
                items(state.turns) { turn ->
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        AssistantQuestion(turn.question)
                        if (turn === state.turns.lastOrNull() && turn.answer.dayPlan!=null && ready) {
                            FlowRow {
                                if (turn.answer.proposals.isNotEmpty()) JwTextAction("采用计划",{ panel.preview(turn.answer.proposals) })
                                JwTextAction("重新规划",{send("重新规划")})
                                JwTextAction("继续调整",{
                                    input=TextFieldValue("避开", TextRange(2))
                                    composer.requestFocus()
                                })
                            }
                            Text("可说「上午想睡懒觉」「晚上六点到九点有事」或「取消避让」。",style=JwText.meta(),color=cs.onSurfaceVariant)
                        }
                        // 滚动窗口移除旧对话时不会继承另一条的展开状态。
                        key(turn) {
                            AssistantResultCard(turn, onOpenDetails = { fullAnswer = turn.answer }, onOpen = onOpen, onLocalRoute = onLocalRoute)
                        }
                    }
                }
                if (state.busy && !state.checkingModel && submittedQuestion != null) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            submittedQuestion?.let { AssistantQuestion(it) }
                            AssistantProgress(state.activity, controller::cancelQuery)
                        }
                    }
                }
            }
            if (state.busy && !state.checkingModel && submittedQuestion == null) {
                AssistantProgress(state.activity, controller::cancelQuery)
            }
            val pending = state.pending
            if (pending != null) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    JwTextAction("取消", { controller.confirm(pending, false) }, color = cs.onSurfaceVariant)
                    JwTextAction("修改", {
                        val original = state.turns.last().question
                        input = TextFieldValue(original, TextRange(original.length))
                        controller.confirm(pending, false)
                    })
                    JwCapsuleAction("确认添加", { controller.confirm(pending, true) }, tone = JwTagKind.ACCENT)
                }
            } else {
                JwGlassCapsule(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    contentPadding = 6.dp,
                ) {
                    JwTextAction("语音",{ panel.page="语音输入" },enabled=ready)
                    Box(Modifier.weight(1f).padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
                        BasicTextField(
                            value = input,
                            onValueChange = { next -> if (next.text.length <= 500) input = next },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 30.dp).focusRequester(composer),
                            textStyle = JwText.body().copy(color = cs.onSurface),
                            maxLines = 3,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { send(input.text) }),
                            cursorBrush = SolidColor(cs.primary),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (input.text.isEmpty()) {
                                        Text("问课表、考试或空教室", style = JwText.body(), color = cs.onSurfaceVariant, maxLines = 1)
                                    }
                                    inner()
                                }
                            },
                        )
                    }
                    JwCircleAction(
                        icon = "arrow-up",
                        onClick = { send(input.text) },
                        enabled = ready && input.text.isNotBlank(),
                        contentDescription = "发送", size = 48.dp,
                    )
                }
            }
        }
    }
    fullAnswer?.let { answer ->
        var showRawAnswer by remember(answer) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { fullAnswer = null },
            containerColor = cs.surface,
            title = { Text("回答详情", style = styles.navTitle, color = cs.onSurface) },
            text = {
                Column(
                    Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    answer.notice?.takeIf(String::isNotBlank)?.let { AssistantCaution(it) }
                    val entries = assistantEntries(answer)
                    val localAction = answer.readOnlyLocalAction()
                    if (entries.isNotEmpty() || localAction != null) {
                        Text("相关功能", style = JwText.cardTitle(), color = cs.onSurface)
                        localAction?.let { (label, route) ->
                            AssistantLinkRow(label) {
                                fullAnswer = null
                                onLocalRoute(route)
                            }
                        }
                        entries.forEach { (label, entry) ->
                            AssistantLinkRow("打开$label") {
                                fullAnswer = null
                                onOpen(entry)
                            }
                        }
                        AssistantRule()
                    }
                    if (answer.synthesized || answer.facts.isEmpty()) {
                        Text(answer.text, style = JwText.body(), color = cs.onSurface)
                    } else {
                        // 回退的原始正文往往全量复制查询记录，不默认在依据上方再重复一遍。
                        AssistantFooterLink(if (showRawAnswer) "收起原始回答" else "展开原始回答") { showRawAnswer = !showRawAnswer }
                        if (showRawAnswer) Text(answer.text, style = JwText.body(), color = cs.onSurface)
                    }
                    if (answer.facts.isNotEmpty()) {
                        AssistantRule()
                        Text("查询依据", style = JwText.cardTitle(), color = cs.onSurface)
                        if (answer.evidenceIds.isNotEmpty()) {
                            Text("回答引用 ${answer.evidenceIds.joinToString("、")}", style = JwText.meta(), color = cs.onSurfaceVariant)
                        }
                        // 分条呈现原始依据，引用记录优先，仍保留失败和回退记录供核对。
                        val cited = answer.evidenceIds.toSet()
                        answer.facts.sortedByDescending { it.recordId in cited }.forEachIndexed { index, fact ->
                            if (index > 0) AssistantRule()
                            Text(fact.render(), style = JwText.meta(), color = cs.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = { JwTextAction("关闭", { fullAnswer = null }) },
        )
    }
}

@Composable
private fun AssistantRule(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(CampusTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)))
}

@Composable
private fun AssistantStart(enabled: Boolean, send: (String) -> Unit, desk: StudyDesk, home: HomeUiState,
    todos: List<com.hebeu.jw.todo.TodoItem>, panel: DeskPanel, onReview: () -> Unit, onTemplate: (String) -> Unit) {
    val cs = CampusTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    val now = java.time.ZonedDateTime.now(com.hebeu.jw.data.model.SCHOOL_ZONE)
    val spacious = LocalDensity.current.fontScale < 1.35f
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        CampusGlass {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 17.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {

                    AssistantSectionLabel("今日安排 · ${now.monthValue} 月 ${now.dayOfMonth} 日")
                    Text(desk.greeting(now.hour), Modifier.semantics { heading() }, style = JwText.metric(), color = cs.onSurface)
                    val next = home.todayCourses.filter {
                        com.hebeu.jw.data.model.PeriodClock.hasTimes(it.startPeriod,it.endPeriod) &&
                        com.hebeu.jw.data.model.PeriodClock.endMin(it.endPeriod)>now.hour*60+now.minute
                    }.minByOrNull { it.startPeriod }
                    val due = todos.filter { !it.done && it.dueAt?.let { at ->
                        java.time.Instant.ofEpochMilli(at).atZone(now.zone).toLocalDate()==now.toLocalDate()
                    }==true }.sortedBy { it.dueAt }
                    Text(if (home.courseConfirmed && !home.weekEstimated && !home.fromCache && home.todayWeekday==now.dayOfWeek.value && next!=null)
                        "第 ${next.startPeriod} 节 · ${next.name} ${next.room}" else if (now.hour >= 18) "点「规划明天」准备明日安排" else "点「规划今天」核对课表和考试",
                        style = JwText.body(), color = cs.onSurfaceVariant)
                    Text("今天待处理 ${due.size} 项" + (due.firstOrNull()?.let { " · ${it.title}" } ?: ""),
                        style=JwText.meta(),color=cs.onSurfaceVariant)
                }
                if (spacious) AssistantFolioMark(Modifier.size(58.dp))
            }
        }
        Column(Modifier.padding(horizontal = 3.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {

            val evening = now.hour >= 18
            val suggested = if (todos.any { !it.done && it.dueAt != null && it.dueAt <= System.currentTimeMillis()+86400000L }) "待交作业"
                else if (home.nextExam != null) "近期考试" else "学业分析"
            AssistantSectionLabel("常用查询")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val plan = if (evening) "规划明天" else "规划今天"
                AssistantShortcut("calendar-days",plan,enabled) { send(plan) }
                AssistantShortcut("clipboard-check","识别通知",enabled) { panel.page="识别通知" }
                val prompt = queryExamples.find { it.label == suggested }
                AssistantShortcut(prompt?.icon ?: "graduation-cap",suggested,enabled) { send(prompt?.question ?: suggested) }
            }
            JwTextAction(if (expanded) "收起" else "全部工具与复习", { expanded = !expanded })
            if (expanded)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (evening) AssistantShortcut("calendar-days","规划今天",enabled) { send("规划今天") }
                if (suggested != "学业分析") AssistantShortcut("graduation-cap","学业分析",enabled) { send("学业分析") }
                AssistantShortcut("pencil","课程知识库",enabled) { panel.page="课程知识库" }
                queryExamples.filterNot { it.label == suggested || evening && it.label == "规划明天" }.forEach { p -> AssistantShortcut(p.icon, p.label, enabled) { send(p.question) } }
            }
        }
        if (expanded) Column(Modifier.padding(horizontal = 3.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            AssistantSectionLabel("复习与回顾")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("考试倒计时","复习计划").forEach { label ->
                    JwTextAction(label,{send(label)},enabled=enabled)
                }
                JwTextAction("学习复盘", onReview, enabled = enabled)
            }
            AssistantSectionLabel("记一笔")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                noteExamples.forEach { p -> AssistantShortcut(p.icon, p.label, enabled) { onTemplate(p.question) } }
            }
            Text("选择类型，补上时间和内容。发送后先预览，不会自动保存。", style = JwText.meta(), color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun AssistantQuestion(question: String) {
    val cs = CampusTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Text(
            question,
            Modifier.fillMaxWidth(0.88f).wrapContentWidth(Alignment.End)
                .clip(CampusTheme.shapes.medium).background(cs.primaryContainer.copy(alpha = .48f))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            style = JwText.body(), color = cs.onSurface,
        )
    }
}

@Composable
private fun AssistantProgress(activity: String?, onStop: () -> Unit) {
    val cs = CampusTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AssistantSignal()
        Text(activity ?: "正在处理…", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            color = cs.onSurfaceVariant, style = JwText.body())
        if (activity != null) JwTextAction("停止", onStop)
    }
}

private fun assistantEntries(answer: Answer): List<Pair<String, ServiceEntry>> =
    answer.query?.sources.orEmpty().distinct().mapNotNull { source ->
        val entry = ServiceDirectory.byId(source.route) ?: ServiceDirectory.local.firstOrNull {
            (it.dest as? Dest.Native)?.route == source.route
        }
        entry?.let { source.label to it }
    }

/** Explicit native destinations only. Never interpret prose or model output as a navigation target. */
private val assistantReadOnlyRoutes = setOf("changes", "todos", "rooms", "rooms_gap")
private fun Answer.readOnlyLocalAction(): Pair<String, String>? = localAction?.takeIf { (label, route) ->
    !synthesized && draft == null && label.isNotBlank() && route in assistantReadOnlyRoutes
}

@Composable
private fun AssistantResultCard(
    turn: Turn, onOpenDetails: () -> Unit, onOpen: (ServiceEntry) -> Unit, onLocalRoute: (String) -> Unit,
) {
    val answer = turn.answer
    val result = remember(turn) { answer.presentation(turn.question) }
    val entries = remember(answer) { assistantEntries(answer) }
    val localAction = answer.readOnlyLocalAction()
    val cs = CampusTheme.colorScheme
    val isFallback = answer.calls > 0 && !answer.synthesized
    val sourceLabel = when {
        answer.draft != null -> "待确认 · 不会自动保存"
        answer.synthesized -> "AI · 引用 ${answer.evidenceIds.size} 项依据"
        isFallback && answer.facts.isNotEmpty() -> "已回退 · 本机查询"
        isFallback -> "AI · 暂未取得有效结论"
        else -> "本机处理"
    }
    val secondary = result.secondary.filter(String::isNotBlank).distinct()
    var expanded by remember(turn) { mutableStateOf(false) }
    var showAllRows by remember(turn) { mutableStateOf(false) }

    JwCard(padding = 16.dp) {
        // 主标题、结果行、说明各占自己的层次；无彩色背景嵌套。
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistantSectionLabel(sourceLabel)
        }
        Spacer(Modifier.height(9.dp))
        Text(if (answer.trend.isEmpty()) result.title else "学业分析", Modifier.semantics { heading() }, style = JwText.metric(), color = cs.onSurface)
        val summary = result.summary?.takeIf(String::isNotBlank)
        if (answer.trend.isNotEmpty()) {
            val lines = answer.text.lines()
            Spacer(Modifier.height(8.dp))
            Text(lines.first().removePrefix("学业分析 · "),style=JwText.cardTitle(),color=cs.primary)
            Text(lines[1],style=JwText.meta(),color=cs.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            AssistantSectionLabel("学期加权均分 · 百分制")
            answer.trend.forEach { term ->
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("${term.label} · ${term.credits} 学分",Modifier.weight(1f),style=JwText.meta(),color=cs.onSurface)
                    Text("%.2f".format(java.util.Locale.ROOT,term.score),style=JwText.cardTitle(),color=cs.primary)
                }
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth().height(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(cs.primaryContainer)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((term.score/100).toFloat().coerceIn(0f,1f)).background(cs.primary))
                }
            }
            Spacer(Modifier.height(16.dp))
            AssistantRule()
            lines.drop(2+answer.trend.size).forEachIndexed { index,line ->
                Spacer(Modifier.height(if (index==0) 12.dp else 5.dp))
                Text(line,style=if (index==0) JwText.meta() else JwText.body(),color=if (index==0) cs.onSurfaceVariant else cs.onSurface)
            }
        } else if (summary != null) {
            Spacer(Modifier.height(5.dp))
            Text(
                summary,
                style = if (result.items.isEmpty()) JwText.body() else JwText.meta(),
                color = if (result.items.isEmpty()) cs.onSurface else cs.onSurfaceVariant,
            )
        }
        // 范围、估算、缓存和鉴权失败等信息绝不折叠或静默吞掉。
        val caution = result.caution?.takeIf(String::isNotBlank)
            ?: answer.notice?.takeIf(String::isNotBlank)
        if (caution != null) {
            Spacer(Modifier.height(10.dp))
            AssistantCaution(caution)
        }

        if (result.items.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            AssistantRule()
            val preview = result.items.take(3)
            preview.forEachIndexed { index, item ->
                if (index > 0) AssistantRule()
                AssistantResultRow(item)
            }
            if (result.items.size > preview.size) {
                AssistantDisclosure(showAllRows) {
                    Column {
                        result.items.drop(preview.size).forEach {
                            AssistantRule()
                            AssistantResultRow(it)
                        }
                    }
                }
                AssistantFooterLink(
                    if (showAllRows) "收起结果" else "查看其余 ${result.items.size - preview.size} 项",
                ) { showAllRows = !showAllRows }
            }
        }

        if (secondary.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            AssistantRule()
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .jwPressable { expanded = !expanded }
                    .semantics { stateDescription = if (expanded) "已展开" else "已折叠" }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (expanded) "收起补充建议" else "补充建议 · ${secondary.size} 条",
                    modifier = Modifier.weight(1f),
                    style = JwText.meta(), color = cs.onSurfaceVariant,
                )
                CampusIcon(if (expanded) "chevron-up" else "chevron-down", size = 16.dp, tint = cs.onSurfaceVariant, contentDescription = null)
            }
            AssistantDisclosure(expanded) {
                Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    secondary.forEach { Text(it, style = JwText.meta(), color = cs.onSurfaceVariant) }
                }
            }
        }

        if (answer.draft == null && (answer.text.isNotBlank() || answer.facts.isNotEmpty() || entries.isNotEmpty() || localAction != null)) {
            Spacer(Modifier.height(8.dp))
            AssistantRule()
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                localAction?.let { (label, route) -> AssistantFooterLink(label) { onLocalRoute(route) } }
                AssistantFooterLink("查看详情", onOpenDetails)
                // 一个明确入口才直接展示；多模块入口放入详情，不再用彩色胶囊堆满结果。
                if (entries.size == 1 && localAction == null) {
                    val (label, entry) = entries.single()
                    AssistantFooterLink("打开$label") { onOpen(entry) }
                }
            }
        }
    }
}

@Composable
private fun AssistantResultRow(item: AnswerItem) {
    val cs = CampusTheme.colorScheme
    val largeType = LocalDensity.current.fontScale >= 1.3f
    val name: @Composable () -> Unit = {
        Text(item.title, style = JwText.cardTitle(), color = cs.onSurface)
        item.detail?.takeIf(String::isNotBlank)?.let {
            Spacer(Modifier.height(3.dp))
            Text(it, style = JwText.meta(), color = cs.onSurfaceVariant)
        }
    }
    if (largeType) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            name()
            item.value?.takeIf(String::isNotBlank)?.let { Text(it, style = JwText.bodyStrong(), color = cs.primary) }
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) { name() }
            item.value?.takeIf(String::isNotBlank)?.let {
                Text(it, Modifier.widthIn(max = 124.dp), style = JwText.bodyStrong().copy(textAlign = TextAlign.End),
                    color = cs.primary)
            }
        }
    }
}

@Composable
private fun AssistantCaution(text: String) {
    val warning = jwSemanticColors().warning
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CampusIcon("info", size = 14.dp, tint = warning, contentDescription = null)
        Text(text, Modifier.weight(1f), style = JwText.meta(), color = CampusTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AssistantFooterLink(label: String, onClick: () -> Unit) {
    val cs = CampusTheme.colorScheme
    Box(
        modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .jwPressable(onClick = onClick).padding(end = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(label, style = JwText.meta().copy(fontWeight = FontWeight.Medium), color = cs.primary)
    }
}

@Composable
private fun AssistantLinkRow(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val cs = CampusTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).jwPressable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, Modifier.weight(1f), style = JwText.body(), color = if (enabled) cs.onSurface else cs.onSurfaceVariant)
        CampusIcon("chevron-right", size = 15.dp, tint = if (enabled) cs.primary else cs.onSurfaceVariant, contentDescription = null)
    }
}

@Composable
private fun ModelSettings(
    state: AssistantState, save: (String, String, String) -> Unit, remove: () -> Unit, check: () -> Unit,
) {
    val savedEndpoint = state.endpoint.ifBlank { "https://api.deepseek.com/chat/completions" }
    val savedModel = state.model.ifBlank { "deepseek-flash" }
    var endpoint by remember(savedEndpoint) { mutableStateOf(savedEndpoint) }
    var model by remember(savedModel) { mutableStateOf(savedModel) }
    var key by remember { mutableStateOf("") } // Never restore an API key via saved instance state.
    var error by remember { mutableStateOf<String?>(null) }
    var confirmTest by remember { mutableStateOf(false) }
    val changes = endpoint.trim() != savedEndpoint || model.trim() != savedModel || key.isNotEmpty()
    val hasSavedKey = state.model.isNotBlank() && endpoint.trim() == state.endpoint
    val editable = !state.busy && !state.demo
    val result = state.modelCheck
    val cs = CampusTheme.colorScheme
    val styles = CampusTheme.textStyles
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        JwCard {
            val heading = when {
                state.demo -> "离线演示"
                changes -> "修改尚未保存"
                state.checkingModel -> "正在测试在线模型…"
                state.model.isBlank() -> "仅本机查询 · 未配置在线模型"
                result == null -> "配置已保存 · 尚未检测"
                else -> result.result.label
            }
            Text(heading, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = styles.navTitle,
                color = if (!changes && result != null && result.result != ModelCheckResult.READY && !state.checkingModel) cs.error else cs.primary)
            Spacer(Modifier.height(6.dp))
            Text(when {
                state.demo -> "演示模式不会保存密钥或联网。"
                changes -> "新的地址、模型或密钥需要保存后重新测试。"
                state.checkingModel -> "正在等待所选模型回复，不发送任何校园数据。"
                state.model.isBlank() -> "查课表、考试等本机功能不需要密钥。"
                result == null -> "仅保存配置不能证明模型可用；点下方按钮发送一次测试。"
                else -> result.result.advice
            }, style = styles.footnote, color = cs.onSurfaceVariant)
            if (!changes && result != null) {
                val checked = remember(result.checkedAt) {
                    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.MEDIUM)
                        .format(java.util.Date(result.checkedAt))
                }
                Text("最近检测：$checked · ${state.model}", style = styles.footnote, color = cs.onSurfaceVariant)
            }
            if (state.model.isNotBlank() && !state.demo) JwTextAction(
                if (state.checkingModel) "检测中…" else "测试连接", { confirmTest = true }, enabled = editable && !changes)
        }
        Text("完整 HTTPS 地址", style = styles.subhead, color = cs.onSurface)
        CampusTextField(endpoint, { if (editable) { endpoint = it.take(500); error = null } }, Modifier.fillMaxWidth(),
            placeholder = "https://…/v1/chat/completions", singleLine = true)
        Text("模型 ID", style = styles.subhead, color = cs.onSurface)
        CampusTextField(model, { if (editable) { model = it.take(128); error = null } }, Modifier.fillMaxWidth(),
            placeholder = "模型 ID", singleLine = true)
        Text("API 密钥", style = styles.subhead, color = cs.onSurface)
        CampusTextField(
            key, { if (editable) { key = it.take(1024); error = null } }, Modifier.fillMaxWidth(),
            placeholder = if (hasSavedKey) "已安全保存 · 留空沿用" else "请输入 API 密钥",
            secure = true, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        (error ?: state.settingsMessage?.takeIf { !changes || "失败" in it || "未能" in it })?.let {
            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = cs.onSurface, style = styles.footnote)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (state.model.isNotBlank()) JwTextAction("删除配置", {
                key = ""; error = null
                remove()
            }, enabled = editable, color = cs.error)
            CampusButton(
                onClick = {
                    val e = endpoint.trim(); val m = model.trim(); val k = key.trim()
                    if (!ModelConfig(e, m, k.ifBlank { if (hasSavedKey) "saved" else "" }).valid())
                        error = "请核对 HTTPS 聊天接口、模型 ID 和密钥；更换地址时需重新输入密钥。"
                    else { error = null; save(e, m, k); key = "" }
                },
                enabled = editable && (changes || state.model.isBlank()), modifier = Modifier.padding(start = 8.dp),
            ) { Text("同意并保存", style = CampusTheme.textStyles.body) }
        }
        JwCard {
            Text("本机查询与在线模型", style = styles.navTitle, color = cs.onSurface)
            Spacer(Modifier.height(8.dp))
            Text("保存后，可在工具中单次允许使用在线模型。获准处理的问题及其相关教务摘要（课表、考试、成绩等）会发往所选服务。本机查询不依赖在线模型；学籍、校园卡、快递及用电只在本机查询。新增日程或补课仍须确认。",
                style = styles.footnote, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text("密钥按账号加密保存。测试连接只发送一条固定消息，不带聊天记录或校园数据；模型服务可能按使用量计费。",
                style = styles.footnote, color = cs.onSurfaceVariant)
        }
    }
    if (confirmTest) AlertDialog(
        onDismissRequest = { confirmTest = false },
        title = { Text("测试已保存的模型？") },
        text = { Text("向 ${state.endpoint} 的 ${state.model} 发送固定消息并校验回复。不发送教务数据；服务商可能收取一次请求费用。") },
        confirmButton = { JwTextAction("发送测试", { confirmTest = false; check() }, enabled = editable && !changes) },
        dismissButton = { JwTextAction("取消", { confirmTest = false }) },
    )
}
