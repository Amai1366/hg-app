// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.GetContent
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hebeu.jw.assistant.*
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.kit.CampusTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Shared by the timetable detail and AI desk: both edit exactly the same account-local notes. */
@Composable
internal fun CourseLibraryDialog(
    state: AssistantState, controller: AssistantController, choices: List<StudyCourse>,
    scopeCourse: StudyCourse? = null, initial: StudyNote? = null, onDismiss: () -> Unit,
) {
    val desk = state.desk
    val ctx = LocalContext.current
    val jobs = rememberCoroutineScope()
    var active by remember(scopeCourse, initial) { mutableStateOf(initial) }
    var binding by remember(scopeCourse) { mutableStateOf(scopeCourse) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var pickingOld by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<StudyNote?>(null) }
    val writable = !state.busy && !loading
    fun read(block: suspend () -> String) {
        jobs.launch {
            loading=true
            try {
                val raw=block()
                if (raw.isBlank()) info="未识别到正文，可直接粘贴。"
                else { body=raw.take(20000); info=if(raw.length>20000) "已截取前 2 万字，请核对后保存。" else "已读入，请核对后保存。" }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { info="未能读取，请检查格式、权限或改用粘贴。" }
            finally { loading=false }
        }
    }
    val file = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if(uri!=null) read { importNotes(ctx,uri) }
    }
    val image = rememberLauncherForActivityResult(GetContent()) { uri ->
        if(uri!=null) read { com.hebeu.jw.parcel.readSelectedScreenshotText(ctx,uri) }
    }
    fun replaceNote(old:StudyNote, next:StudyNote) {
        val issue=desk.noteIssue(next,old)
        if(issue!=null) info=issue else {
            controller.updateDesk(desk.copy(notes=desk.notes.map { if(it==old) next else it }))
            active=next; info=""
        }
    }
    val selected = active
    AlertDialog(onDismissRequest=onDismiss,containerColor=CampusTheme.colorScheme.surface,
        title={Text(if(selected!=null) "复习与自测" else if(scopeCourse!=null) "本课资料" else "课程知识库")},
        confirmButton={JwTextAction("关闭",onDismiss)},
        text={
            key(selected?.title, selected?.binding) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    if(info.isNotEmpty()) Text(info)
                    state.deskError?.let { Text(it,color=MaterialTheme.colorScheme.error) }
                    if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if(selected!=null) {
                        JwTextAction("返回资料列表",{active=null;info=""; binding=scopeCourse})
                        Text(selected.binding?.label ?: "未关联学期与课程，不会自动归到同名课。")
                        ReviewNote(selected)
                        if(selected.reviewedAt!=null) Text("最近复习 · "+com.hebeu.jw.todo.formatTodoDateTime(selected.reviewedAt))
                        JwTextAction("记为已复习",{ replaceNote(selected,selected.copy(reviewedAt=System.currentTimeMillis())) },enabled=writable)
                        if(scopeCourse==null) CoursePicker(choices,binding) { binding=it }
                        if(binding!=selected.binding && (binding==null || binding in choices))
                            JwTextAction(if(binding==null) "确认解除课程关联" else "确认关联到 "+binding!!.label,
                                {replaceNote(selected,selected.copy(binding=binding))},enabled=writable)
                    } else {
                        Text(scopeCourse?.label ?: "本机资料（最多 8 份）。课程和资料标题分开：一门课可以保存多章讲义。")
                        val visible=desk.notes.filter { scopeCourse==null || it.binding==scopeCourse }
                        visible.forEach { note ->
                            Row {
                                JwTextAction(note.title,{active=note;binding=scopeCourse?:note.binding;info=""},Modifier.weight(1f))
                                JwTextAction("删除",{deleting=note},enabled=writable)
                            }
                            if(scopeCourse==null) Text(note.binding?.label ?: "未关联课程",style=MaterialTheme.typography.bodySmall)
                        }
                        if(scopeCourse!=null && visible.isEmpty()) Text("暂无已关联资料。可从下方导入，或手动关联原有资料。")
                        val unbound=desk.notes.filter { it.binding==null }
                        if(scopeCourse!=null && unbound.isNotEmpty()) {
                            JwTextAction(if(pickingOld) "收起未关联资料" else "关联原有资料（${unbound.size}）",{pickingOld=!pickingOld})
                            if(pickingOld) unbound.forEach { n ->
                                JwTextAction(n.title,{ active=n; binding=scopeCourse; info="请检查内容，核对后点击确认关联。" })
                            }
                        }
                        HorizontalDivider()
                        if(scopeCourse==null) CoursePicker(choices,binding) { binding=it }
                        OutlinedTextField(title,{if(it.length<=80) title=it},Modifier.fillMaxWidth(),label={ Text("资料标题，例如第一章讲义") },singleLine=true)
                        Text("可粘贴文字、选图片或导入 TXT、Markdown、PPTX、DOCX；Android 15 及以上也支持文字型 PDF。")
                        FlowRow {
                            JwTextAction("导入文件",{file.launch(arrayOf("text/*","application/pdf",
                                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))},enabled=writable)
                            if(!state.demo) JwTextAction("识别图片",{image.launch("image/*")},enabled=writable)
                        }
                        OutlinedTextField(body,{if(it.length<=20000) body=it},Modifier.fillMaxWidth(),label={Text("课件文字或笔记")},minLines=3,maxLines=6)
                        Button(enabled=writable && title.isNotBlank() && body.isNotBlank() &&
                            (binding==null || binding in choices),onClick={
                            val note=StudyNote(title.trim(),body.trim(),binding)
                            val issue=desk.noteIssue(note)
                            if(issue!=null) info=issue else {
                                controller.updateDesk(desk.copy(notes=desk.notes+note))
                                active=note; title=""; body=""; info=""
                            }
                        }) { Text("保存并复习") }
                    }
                }
            }
        })
    deleting?.let { n ->
        AlertDialog(onDismissRequest={deleting=null},title={Text("删除「${n.title}」？")},text={Text("只删除本机提取的文字，不影响原文件。")},
            confirmButton={JwTextAction("删除资料",{controller.updateDesk(desk.copy(notes=desk.notes-n));deleting=null},enabled=writable)},
            dismissButton={JwTextAction("取消",{deleting=null})})
    }
}

@Composable
private fun CoursePicker(options: List<StudyCourse>, value: StudyCourse?, choose: (StudyCourse?)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        JwTextAction(value?.label ?: "选择关联课程（可跳过）",{open=true})
        DropdownMenu(expanded=open,onDismissRequest={open=false},modifier=Modifier.heightIn(max=320.dp)) {
            DropdownMenuItem(text={Text("暂不关联课程")},onClick={choose(null);open=false})
            options.forEach { id ->
                DropdownMenuItem(text={Text(id.label)},onClick={choose(id);open=false})
            }
        }
    }
    if(options.isEmpty()) Text("尚无可确认学期和课程身份的课表。可先保存，再从课表手动关联。", style=MaterialTheme.typography.bodySmall)
}
