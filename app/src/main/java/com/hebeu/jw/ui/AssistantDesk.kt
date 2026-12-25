// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui

import android.content.Intent as VoiceIntent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hebeu.jw.assistant.*
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.kit.CampusTheme
import kotlinx.coroutines.*
import java.time.*

internal class DeskPanel {
    var shared: com.hebeu.jw.MainActivity.Share? = null
    var page by mutableStateOf("")
    var drafts by mutableStateOf(emptyList<Draft>())
    fun preview(items: List<Draft>) {
        drafts = items
        page = "核对待办"
    }
}

@Composable
private fun Field(label: String, value: String, limit: Int = 500, lines: Int = 1, change: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length<=limit) change(it) }, Modifier.fillMaxWidth(),
        label={ Text(label) }, minLines=lines, maxLines=if (lines==1) 1 else 8, singleLine=lines==1)
}

@Composable
internal fun DeskDialog(panel: DeskPanel, state: AssistantState, controller: AssistantController,
                        voice: (String)->Unit, online: ()->Unit, notices: (List<String>, LocalDate)->List<Draft>) {
    val page = panel.page
    if (page.isEmpty()) return
    val desk = state.desk
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember(page) { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(panel.shared?.text.orEmpty()) }
    var baseDate by remember { mutableStateOf(LocalDate.now(SCHOOL_ZONE).toString()) }
    var beforeCleanup by remember { mutableStateOf<String?>(null) }
    fun close() { panel.shared=null; panel.page=""; panel.drafts=emptyList() }
    fun load(read: suspend ()->String) {
        scope.launch {
            loading=true
            try {
                val raw = read()
                val cap = if (page=="识别通知") 5000 else 20000
                if (raw.isBlank()) info="没有读到文字，请改用粘贴。"
                else {
                    text=raw.take(cap)
                    info=if (raw.length>cap) "已截取前 $cap 字，请核对。" else "请核对识别结果。"
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { info="未能读取。请检查格式、文件大小或直接粘贴文字。" }
            finally { loading=false }
        }
    }
    LaunchedEffect(Unit) {
        panel.shared?.image?.let { uri ->
            if (!state.demo) load { com.hebeu.jw.parcel.readSelectedScreenshotText(ctx,uri) }
            else info = "演示模式请粘贴文字。"
        }
    }
    val image = rememberLauncherForActivityResult(GetContent()) { uri ->
        if (uri!=null) load { com.hebeu.jw.parcel.readSelectedScreenshotText(ctx,uri) }
    }
    val speech = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        val line = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (result.resultCode==android.app.Activity.RESULT_OK && !line.isNullOrBlank()) {
            voice(line.take(500)); close()
        } else info="没有收到语音文字，可重新尝试或直接打字。"
    }
    AlertDialog(onDismissRequest={ close() },containerColor=CampusTheme.colorScheme.surface,
        title={ Text(page) },confirmButton={ JwTextAction("关闭",::close) },
        text={
            val scroll = key(page) { rememberScrollState() }
            Column(Modifier.fillMaxWidth().verticalScroll(scroll),
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (info.isNotBlank()) Text(info,color=CampusTheme.colorScheme.primary)
                when (page) {
                    "工具" -> {
                        listOf("最近对话","记忆与伙伴","识别通知","课程知识库","语音输入").forEach { label ->
                            JwTextAction(label,{ panel.page=label })
                        }
                        if (state.model.isNotBlank()) JwTextAction("本次使用在线模型",{ panel.page="本次使用在线模型" })
                        Text("默认本机处理。教务查询仍需访问学校服务。")
                    }
                    "本次使用在线模型" -> {
                        Text("允许下一条消息使用 ${state.model}？可能向 ${state.endpoint} 发送问题、上一轮相关查询和所需教务摘要（含成绩、课表、考试、待办等）。不附加学习记忆或课件库，已保存的待办可能含有其内容。可在发送前取消。")
                        JwTextAction("允许下一条",{ online(); close() })
                    }
                    "语音输入" -> {
                        Text("将调用设备语音服务，服务商可能联网处理声音。结果先填入输入框，由你核对并发送。")
                        Button(onClick={
                            runCatching { speech.launch(VoiceIntent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"zh-CN")
                                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)) }
                                .onFailure { info="设备没有可用的语音识别服务，请使用键盘输入。" }
                        }) { Text("开始说话") }
                    }
                    "最近对话" -> {
                        Text("开启后加密保存最近 8 个会话，每个最多 10 轮摘要。可能包含成绩等个人信息。关闭会删除本机历史。")
                        JwTextAction(if (desk.keep) "关闭并删除历史" else "开启本机历史",{
                            controller.updateDesk(desk.copy(keep=!desk.keep,history=emptyList()))
                        })
                        JwTextAction("新建对话",{ controller.switchThread(); close() })
                        desk.history.forEach { log ->
                            Row {
                                JwTextAction(log.lines.first().question.take(18),{ controller.switchThread(log); close() },Modifier.weight(1f))
                                JwTextAction("删除",{
                                    if (state.thread==log.id) controller.switchThread()
                                    controller.updateDesk(desk.copy(history=desk.history-log))
                                })
                            }
                        }
                    }
                    "记忆与伙伴" -> {
                        var memory by remember { mutableStateOf(desk.memory) }
                        var tone by remember { mutableStateOf(desk.tone) }
                        var pace by remember { mutableStateOf(desk.pace) }
                        Text("只在本机保存。每行一条，例如「八点半起床」「高数比较差」「准备四级」。排程会参考起床时间和学习重点。")
                        Field("作息、目标、薄弱科目和偏好",memory,500,3) { memory=it }
                        JwTextAction("清空记忆",{ memory="" })
                        Text("伙伴性格 · $tone")
                        FlowRow { listOf("温柔","活泼","高冷","毒舌").forEach { JwTextAction(it,{tone=it}) } }
                        Text("首页主动气泡 · $pace")
                        FlowRow { listOf("正常","少一些","关闭").forEach { JwTextAction(it,{pace=it}) } }
                        Button(onClick={
                            if (AssistantRules.privateQuestion(memory)) info="请移除敏感信息后再保存。"
                            else { controller.updateDesk(desk.copy(memory=memory.trim(),tone=tone,pace=pace)); close() }
                        }) { Text("保存设置") }
                    }
                    "识别通知" -> {
                        Text("仅处理所选截图。请先校对日期和地点，合并断行，每条通知一行，最多 12 条。")
                        if (!state.demo) JwTextAction("选择截图",{ image.launch("image/*") },enabled=!loading)
                        Field("粘贴或编辑群通知",text,5000,5) { text=it }
                        Field("消息日期 · 明天、下周以此为准",baseDate,10) { baseDate=it }
                        val base = runCatching { LocalDate.parse(baseDate) }.getOrNull()
                        if (base == null) Text("请填写 yyyy-MM-dd 格式的日期")
                        JwTextAction(if (beforeCleanup == null) "整理断行与编号" else "还原原文", {
                            val prior = beforeCleanup
                            beforeCleanup = if (prior == null) text else null
                            text = prior ?: groupNotice(text).joinToString("\n")
                        })
                        val lines = text.lines().map(String::trim).filter(String::isNotBlank)
                        if (lines.size>12 || lines.any { it.length>500 }) Text("请分批处理，每行不超过 500 字。")
                        Button(enabled=!loading && base != null && lines.size in 1..12 && lines.all { it.length<=500 },onClick={
                            val parsed = notices(lines,requireNotNull(base))
                            if (parsed.size>12) info="拆分后超过 12 项，请分批处理。" else panel.preview(parsed)
                        }) { Text("提取并预览") }
                    }
                    "核对待办" -> BatchEditor(panel,controller)

                }

            }
        })
}

@Composable
internal fun ReviewNote(note: StudyNote) {
    var search by remember { mutableStateOf("") }
    val cards = remember(note) { note.drills().shuffled() }
    var exam by remember { mutableStateOf(false) }
    var answers by remember { mutableStateOf(List(cards.size){""}) }
    var marked by remember { mutableStateOf(false) }
    Text(note.title,style=MaterialTheme.typography.titleMedium)
    if (!exam) {
        if (cards.isEmpty()) Text("请添加含定义或公式的完整句子以生成试题。")
        else JwTextAction("原文填空自测 · ${cards.size} 题",{exam=true})
        Field("搜索原文，留空提取重点",search,60) {search=it}
        Text(remember(note,search) { note.review(search) })
    } else {
        fun correct(i: Int) = cards[i].answer.equals(answers[i].trim(),true)
        Text("仅匹配原文用词，不判断近义表达，也不是考试成绩。")
        if (marked) Text("原文匹配 ${cards.indices.count(::correct)} / ${cards.size}")
        cards.forEachIndexed { i,card ->
            Text("${i+1}. ${card.prompt}")
            if (marked) Text((if (correct(i)) "正确" else "再复习 · ${answers[i]}") + "\n原文 · ${card.original}")
            else Field("答案",answers[i],100) { answers=answers.toMutableList().apply { set(i,it) } }
        }
        JwTextAction(if (marked) "再试一次" else "核对原文",{
            if (marked) answers=List(cards.size){""}
            marked=!marked
        })
        JwTextAction("回到复习",{ exam=false })
    }
}

@Composable
private fun BatchEditor(panel: DeskPanel, controller: AssistantController) {
    var rows by remember { mutableStateOf(panel.drafts.map { EditTask(it) }) }
    var receipt by remember { mutableStateOf("") }
    if (receipt.isNotBlank()) { Text(receipt); return }
    Text(if (rows.any { it.draft.notice }) "核对原文与截止时间。未提到日期可留空，仅日期默认 23:59；识别不清的日期或钟点必须先补全。系统通知逐项自选，默认关闭。"
        else "核对后保存至本机待办。学习时段按开始时间提醒自己，日期留空表示无截止，仅填日期默认 23:59。不设置系统闹钟。")
    rows.forEachIndexed { i,row ->
        fun change(next: EditTask) { rows=rows.toMutableList().apply { set(i,next) } }
        HorizontalDivider()
        if (row.draft.reschedule!=null) Text("将移动已有任务「${row.draft.reschedule.title}」，保留完成状态。")
        if (row.draft.lesson!=null) Text("关联下次课 · ${row.draft.lesson.course.name}，修改时间将解除关联。")
        Field("标题 ${i+1}",row.draft.title,60) { change(row.copy(draft=row.draft.copy(title=it))) }
        if (row.draft.lesson == null && row.draft.studyMinutes == 0) {
            Field("关联课程（可选）", row.draft.courseName,60) { change(row.copy(draft=row.draft.copy(courseName=it))) }
        }
        Field("日期 YYYY-MM-DD",row.date,10) { change(row.copy(date=it)) }
        Field("时间 HH:mm",row.time,5) { change(row.copy(time=it)) }
        Field("备注、地点及提交方式",row.draft.note,500,2) { change(row.copy(draft=row.draft.copy(note=it))) }
        FlowRow {
            if (row.draft.studyMinutes==0) JwTextAction(if (row.draft.bring) "携带" else if (row.draft.homework) "作业" else "待办",{
                change(row.copy(draft=row.draft.copy(bring=row.draft.homework && !row.draft.bring,
                    homework=!row.draft.homework && !row.draft.bring)))
            })
            JwTextAction("移除",{rows=rows.filterIndexed { n,_ -> n!=i }})
        }
        val item = row.parse()
        if (row.draft.notice) NoticeReminderOptions(
            enabled = item?.date != null && item.time != null,
            minutes = row.draft.remindMinutes,
            select = { minutes -> change(row.copy(draft=row.draft.copy(remindMinutes=minutes))) },
        )
        val issue = if (item==null) "格式有误，请核对日期与时间。" else item.validate(LocalDateTime.now(SCHOOL_ZONE)) ?: controller.conflicts(item)
        if (issue.isNotBlank()) Text(issue,color=CampusTheme.colorScheme.primary)
    }
    val drafts = rows.mapNotNull { it.parse() }
    Button(enabled=rows.isNotEmpty() && rows.size==drafts.size && drafts.all { it.validate(LocalDateTime.now(SCHOOL_ZONE))==null },
        onClick={ receipt=controller.batch(drafts) }) { Text("确认添加 ${rows.size} 项") }
}

private data class EditTask(val draft: Draft, val date: String = draft.date?.toString().orEmpty(),
                            val time: String = draft.time?.toString().orEmpty()) {
    fun parse() = runCatching { draft.copy(
        lesson=draft.lesson?.takeIf { date==draft.date.toString() && time==draft.time.toString() },date=date.takeIf(String::isNotBlank)?.let(LocalDate::parse),
        time=time.takeIf(String::isNotBlank)?.let(LocalTime::parse)) }.getOrNull()
}
