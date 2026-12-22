package com.hebeu.jw.ui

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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import com.hebeu.jw.ui.components.JwCapsuleAction
import com.hebeu.jw.ui.components.JwCard
import com.hebeu.jw.ui.components.JwCircleAction
import com.hebeu.jw.ui.components.JwGlassCapsule
import com.hebeu.jw.ui.components.JwTagKind
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.components.jwPressable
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

private val queryExamples = listOf(
    "明天有什么安排",
    "最近有哪些考试",
    "还有哪些作业没交",
    "明天上午有哪些空教室",
)

private val noteExamples = listOf(
    "添加日程 明天15:00 组会",
    "添加补课 明天第3-4节 高数",
)

/** 查询优先：答案是可核对的数据卡片，聊天仅承载问题和次要说明。 */
@Composable
internal fun AssistantScreen(controller: AssistantController, onBack: () -> Unit, onOpen: (ServiceEntry) -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    val cs = CampusTheme.colorScheme
    val styles = CampusTheme.textStyles
    val focus = LocalFocusManager.current
    var settings by remember { mutableStateOf(false) }
    var fullAnswer by remember { mutableStateOf<Answer?>(null) }
    var input by remember { mutableStateOf("") }
    var submittedQuestion by remember { mutableStateOf<String?>(null) }
    val scroll = rememberLazyListState()
    val ready = !state.busy && state.pending == null
    fun send(question: String) {
        if (!ready || question.isBlank()) return
        focus.clearFocus()
        submittedQuestion = question.trim()
        controller.ask(question)
        input = ""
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
            ModelSettings(state, controller::configure)
            return@Column
        }
        CampusCompactTitleScaffold(
            title = "AI 助手",
            scrollContent = false,
            navigationIcon = { CampusBackButton(onClick = onBack) },
            actions = {
                if (state.turns.isNotEmpty()) JwTextAction("清空", controller::clear, enabled = !state.busy)
                JwTextAction("高级设置", { settings = true }, enabled = ready)
            },
        ) {
            val mode = when {
                state.demo -> "演示数据"
                state.model.isEmpty() -> "本机查询 · 无需配置模型"
                else -> "${state.model} · 主动查询教务数据"
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.size(6.dp).clip(CampusTheme.shapes.full).background(
                    if (state.model.isNotEmpty() && !state.demo) cs.primary else cs.onSurfaceVariant
                ))
                Text(mode, style = JwText.meta(), color = cs.onSurfaceVariant)
            }
            LaunchedEffect(state.busy) {
                if (!state.busy) submittedQuestion = null
            }
            LaunchedEffect(state.turns, state.busy, submittedQuestion) {
                val position = when {
                    state.busy && submittedQuestion != null -> state.turns.size
                    state.turns.isNotEmpty() -> state.turns.lastIndex
                    else -> 0
                }
                scroll.scrollToItem(position)
                if (fullAnswer != null && state.turns.none { it.answer == fullAnswer }) fullAnswer = null
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(), state = scroll,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                if (state.turns.isEmpty() && !(state.busy && submittedQuestion != null)) {
                    item { AssistantStart(ready, ::send) }
                }
                items(state.turns) { turn ->
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        AssistantQuestion(turn.question)
                        // 滚动窗口移除旧对话时不会继承另一条的展开状态。
                        key(turn) {
                            AssistantResultCard(turn, onOpenDetails = { fullAnswer = turn.answer }, onOpen = onOpen)
                        }
                    }
                }
                if (state.busy && submittedQuestion != null) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            submittedQuestion?.let { AssistantQuestion(it) }
                            AssistantProgress(state.activity, controller::cancelQuery)
                        }
                    }
                }
            }
            if (state.busy && submittedQuestion == null) {
                AssistantProgress(state.activity, controller::cancelQuery)
            }
            val pending = state.pending
            if (pending != null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    JwTextAction("取消", { controller.confirm(pending, false) }, color = cs.onSurfaceVariant)
                    JwTextAction("修改", {
                        input = state.turns.last().question
                        controller.confirm(pending, false)
                    })
                    JwCapsuleAction("确认添加", { controller.confirm(pending, true) }, tone = JwTagKind.ACCENT)
                }
            } else {
                JwGlassCapsule(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    contentPadding = 6.dp,
                ) {
                    Box(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
                        BasicTextField(
                            value = input,
                            onValueChange = { input = it.take(500) },
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = JwText.body().copy(color = cs.onSurface),
                            maxLines = 3,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { send(input) }),
                            cursorBrush = SolidColor(cs.primary),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (input.isEmpty()) {
                                        Text("问课表、考试或空教室", style = JwText.body(), color = cs.onSurfaceVariant, maxLines = 1)
                                    }
                                    inner()
                                }
                            },
                        )
                    }
                    JwCircleAction(
                        icon = "arrow-up",
                        onClick = { send(input) },
                        enabled = ready && input.isNotBlank(),
                        contentDescription = "发送",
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
                    if (entries.isNotEmpty()) {
                        Text("相关功能", style = JwText.cardTitle(), color = cs.onSurface)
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

/** 视觉系统保持校园原有灰白/学校蓝；分割线而不是色块承担层级。 */
@Composable
private fun AssistantRule(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(CampusTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)))
}

@Composable
private fun AssistantStart(enabled: Boolean, send: (String) -> Unit) {
    val cs = CampusTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.padding(horizontal = 4.dp, vertical = 10.dp)) {
            CampusIcon("sparkles", size = 26.dp, tint = cs.primary, contentDescription = null)
            Spacer(Modifier.height(12.dp))
            Text("今天想查什么？", Modifier.semantics { heading() }, style = JwText.metric(), color = cs.onSurface)
            Spacer(Modifier.height(4.dp))
            Text("用一句话查课表、考试和空教室。", style = JwText.body(), color = cs.onSurfaceVariant)
        }
        SuggestionGroup("常用查询", queryExamples, enabled, send)
        SuggestionGroup("记事项", noteExamples, enabled, send)
        Text("新增日程和补课会先生成草稿，经确认后才保存。", Modifier.padding(horizontal = 4.dp), style = JwText.meta(), color = cs.onSurfaceVariant)
    }
}

@Composable
private fun AssistantQuestion(question: String) {
    val cs = CampusTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Text("我", style = JwText.meta(), color = cs.onSurfaceVariant, modifier = Modifier.padding(end = 4.dp, bottom = 4.dp))
        Text(
            question,
            Modifier.fillMaxWidth(0.88f).wrapContentWidth(Alignment.End)
                .clip(CampusTheme.shapes.medium).background(cs.surfaceVariant)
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
        CampusIcon("sparkles", size = 16.dp, tint = cs.primary, contentDescription = null)
        Text(activity ?: "正在处理…", Modifier.weight(1f), color = cs.onSurfaceVariant, style = JwText.meta())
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

@Composable
private fun AssistantResultCard(turn: Turn, onOpenDetails: () -> Unit, onOpen: (ServiceEntry) -> Unit) {
    val answer = turn.answer
    val result = remember(turn) { answer.presentation(turn.question) }
    val entries = remember(answer) { assistantEntries(answer) }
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

    JwCard(padding = 16.dp) {
        // 主标题、结果行、说明各占自己的层次；无彩色背景嵌套。
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CampusIcon("sparkles", size = 14.dp, tint = cs.onSurfaceVariant, contentDescription = null)
            Text(sourceLabel, style = JwText.meta(), color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.height(9.dp))
        Text(result.title, Modifier.semantics { heading() }, style = JwText.metric(), color = cs.onSurface)
        val summary = result.summary?.takeIf(String::isNotBlank)
        if (summary != null) {
            Spacer(Modifier.height(5.dp))
            Text(
                summary,
                style = if (result.items.isEmpty()) JwText.body() else JwText.meta(),
                color = if (result.items.isEmpty()) cs.onSurface else cs.onSurfaceVariant,
            )
        }
        if (result.items.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            AssistantRule()
            result.items.forEachIndexed { index, item ->
                AssistantResultRow(item)
                if (index < result.items.lastIndex) AssistantRule()
            }
        }

        // 范围、估算、缓存和鉴权失败等信息绝不折叠或静默吞掉。
        val caution = result.caution?.takeIf(String::isNotBlank)
            ?: answer.notice?.takeIf(String::isNotBlank)
        if (caution != null) {
            Spacer(Modifier.height(10.dp))
            AssistantCaution(caution)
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
            if (expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    secondary.forEach { Text(it, style = JwText.meta(), color = cs.onSurfaceVariant) }
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        if (answer.draft == null && (answer.text.isNotBlank() || answer.facts.isNotEmpty() || entries.isNotEmpty())) {
            Spacer(Modifier.height(8.dp))
            AssistantRule()
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                AssistantFooterLink("查看详情", onOpenDetails)
                // 一个明确入口才直接展示；多模块入口放入详情，不再用彩色胶囊堆满结果。
                if (entries.size == 1) {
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
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(item.title, style = JwText.cardTitle(), color = cs.onSurface)
            item.detail?.takeIf(String::isNotBlank)?.let {
                Spacer(Modifier.height(3.dp))
                Text(it, style = JwText.meta(), color = cs.onSurfaceVariant)
            }
        }
        item.value?.takeIf(String::isNotBlank)?.let {
            Text(
                it,
                modifier = Modifier.widthIn(max = 124.dp),
                style = JwText.bodyStrong().copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End),
                color = cs.primary,
            )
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
private fun SuggestionGroup(title: String, examples: List<String>, enabled: Boolean, send: (String) -> Unit) {
    val cs = CampusTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Text(title, Modifier.padding(start = 4.dp, bottom = 6.dp), style = JwText.meta(), color = cs.onSurfaceVariant)
        JwCard(padding = 12.dp) {
            examples.forEachIndexed { index, example ->
                if (index > 0) AssistantRule()
                AssistantLinkRow(example, enabled) { send(example) }
            }
        }
    }
}

@Composable
private fun ModelSettings(state: AssistantState, configure: (ModelConfig?) -> Unit) {
    var endpoint by remember { mutableStateOf(state.endpoint.ifBlank { "https://api.deepseek.com/chat/completions" }) }
    var model by remember { mutableStateOf(state.model.ifBlank { "deepseek-flash" }) }
    var key by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val cs = CampusTheme.colorScheme
    val styles = CampusTheme.textStyles
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            when {
                state.demo -> "离线演示 · 可查看配置"
                state.model.isBlank() -> "DeepSeek 默认配置 · 未启用"
                else -> "当前模型 · ${state.model}"
            },
            style = styles.body, color = cs.primary,
        )
        Text("完整 HTTPS 地址", style = styles.subhead, color = cs.onSurface)
        CampusTextField(endpoint, { endpoint = it.take(500) }, Modifier.fillMaxWidth(), placeholder = "https://…/v1/chat/completions", singleLine = true)
        Text("模型 ID", style = styles.subhead, color = cs.onSurface)
        CampusTextField(model, { model = it.take(128) }, Modifier.fillMaxWidth(), placeholder = "模型 ID", singleLine = true)
        CampusTextField(
            key, { key = it.take(1024) }, Modifier.fillMaxWidth(), placeholder = "API 密钥", secure = true, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        (error ?: state.settingsMessage)?.let { Text(it, color = cs.onSurface, style = styles.footnote) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (state.model.isNotBlank()) {
                JwTextAction("删除配置", {
                    endpoint = "https://api.deepseek.com/chat/completions"; model = "deepseek-flash"; key = ""; error = null
                    configure(null)
                }, enabled = !state.busy, color = cs.error)
            }
            CampusButton(
                onClick = {
                    val config = ModelConfig(endpoint.trim(), model.trim(), key.trim())
                    if (!config.valid()) error = "请检查完整地址、模型 ID 和密钥。" else {
                        error = null
                        key = ""
                        configure(config)
                    }
                },
                enabled = !state.busy && !state.demo,
                modifier = Modifier.padding(start = 8.dp),
            ) { Text("同意并启用", style = CampusTheme.textStyles.body) }
        }
        JwCard {
            Text("模型可以读取哪些数据？", style = styles.navTitle, color = cs.onSurface)
            Spacer(Modifier.height(8.dp))
            Text(
                "启用模型后，教务问题及相关查询摘要（课表、考试、成绩、作业、通知等）会发往所选服务。学籍、校园卡、快递及用电只在本机查询。新增日程或补课须确认后才保存。",
                style = styles.footnote, color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "每个问题最多 4 次模型请求、8 项教务查询。模型会根据结果补查并标明依据。数据读取失败、缓存或范围不足时会提示。API 密钥按账号加密保存，模型服务按使用量计费。",
                style = styles.footnote, color = cs.onSurfaceVariant,
            )
        }
    }
}
