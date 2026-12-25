package com.hebeu.jw.ui

import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.changes.DemoChangeControls
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.schedule.ScheduleEdit
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.DetailRow
import com.hebeu.jw.ui.kit.*
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val changeDateFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(SCHOOL_ZONE)
private fun changeStamp(ms:Long) = changeDateFormat.format(Instant.ofEpochMilli(ms))

@Composable fun ChangesScreen(vm: MainViewModel, onBack: ()->Unit) {
    val feed by vm.changes.collectAsStateWithLifecycle()
    val selected by vm.selectedChange.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val edits by vm.scheduleEdits.collectAsStateWithLifecycle()
    val tasks by vm.todos.collectAsStateWithLifecycle()
    val context=androidx.compose.ui.platform.LocalContext.current
    val exams by vm.exams.collectAsStateWithLifecycle()
    val conflicts=remember(home,exams,edits) { vm.currentAcademicConflicts() }
    val event = feed.events.firstOrNull { it.id==selected }
    CampusCompactTitleScaffold(title="教务变化", subtitle=if(feed.demo) "离线演示 · 保留近30天" else "成功同步时比对 · 保留近30天",
        navigationIcon={ CampusBackButton(onClick={ vm.closeChange(); onBack() }) }) {
        val problem=feed.warning ?: home.courseWarning ?: home.termWarning
        problem?.let { Banner(it,BannerKind.WARNING) }
        if(feed.events.isNotEmpty()) CampusListSection(header=if(feed.unreadCount>0) "${feed.unreadCount} 条未读" else "已读记录") {
            feed.events.forEach { item ->
                CampusListRow(title=item.title, subtitle="${item.kind} · ${changeStamp(item.detectedAt)}",
                    value=if(item.read) null else "未读", chevron=true,onClick={ vm.openChange(item.id) })
            }
        } else CampusListSection {
            CampusListRow(title="暂无可确认的变化",subtitle="首次可靠同步只建立基线；缓存、失败或无法核对的结果不会生成变化。")
        }
        if (conflicts.isNotEmpty()) CampusListSection(header="考试与上课时间重叠",footer="考试按教务时刻，上课按常用作息和本机调课记录。请以学校通知为准。") {
            conflicts.forEach { c -> CampusListRow(title=c.exam+"考试 · "+c.examTime,subtitle=c.date.toString()+" · "+c.course+" "+c.periods) }
        }
        CampusListSection(header="各来源最近比对",footer="不会实时监控学校系统。未比对不代表没有变化。") {
            listOf("课程","考试","成绩","公告").forEach { source ->
                CampusListRow(title=source,value=feed.checked[source]?.let(::changeStamp) ?: "尚未比对")
            }
        }
        DemoChangeControls(vm)
    }
    event?.let { e ->
        LaunchedEffect(e.id) { if(!e.read) vm.markChangeRead(e.id) }
        CampusSheet(onDismiss={ vm.closeChange() }) {
            CampusSheetHeader(title=e.subject)
            CampusSheetContent {
                CampusListSection(header=e.kind) {
                    DetailRow("原记录",e.before.ifBlank { "此前未公布" })
                    DetailRow("同步后",e.after.ifBlank { "暂未提供，请核对" })
                    if(e.start>0) DetailRow("节次","第${e.start}–${e.end}节")
                    if(e.dates.isNotEmpty()) DetailRow("涉及日期",e.dates.joinToString("、"))
                    if(e.term.isNotBlank()) DetailRow("学期",e.term)
                    if(e.kind=="新公告") DetailRow("说明","普通教务公告，不代表需要你办理。")
                    DetailRow("发现时间",changeStamp(e.detectedAt))
                    DetailRow("来源",if(feed.demo) "本机合成课表 / 演示教务" else "校方教务数据 · 同步比对")
                }
                if (e.kind in setOf("考试时间","考场","考试公布") && e.term==exams.term?.key) {
                    val current=exams.exams.singleOrNull { it.courseName==e.subject &&
                        (e.sourceGroup.isBlank() || com.hebeu.jw.changes.ChangeSnapshots.examGroup(it)==e.sourceGroup) }
                    if(current!=null) ExamAlertOptions(current,vm)
                    else CampusListSection { CampusListRow("请到考试安排核对场次",subtitle="同名或缺少可靠对应时，不改动原提醒。") }
                }
                if(e.kind=="课程时间") {
                    val candidates=remember(e,home,edits,tasks) { vm.linkedLessonChanges(e) }
                    if(candidates.isNotEmpty()) CampusListSection(header="随课待办",footer="只列能唯一匹配的随课事项。逐项确认前保留原时间、提醒设置。") {
                        candidates.forEach { (task,next) ->
                            CampusListRow(task.title,subtitle=com.hebeu.jw.todo.formatTodoDateTime(task.dueAt!!) +
                                " → "+com.hebeu.jw.todo.formatTodoDateTime(next.due))
                            CampusListButton("确认更新这项待办",{ val ok=vm.applyLessonChange(e,task,next)
                                android.widget.Toast.makeText(context,if(ok) "已更新原待办" else "数据已变化，请重新核对",android.widget.Toast.LENGTH_SHORT).show()
                            })
                        }
                    }
                }
                // Local edits remain separate even if the official room changed its original occurrence key.
                val matched=edits.filter { edit ->
                    e.start>0 && !edit.undone && edit.termKey==e.term && edit.name==e.subject &&
                    (e.kind=="课程时间" || (edit.originalStart==e.start && edit.originalEnd==e.end)) &&
                    edit.op in listOf(ScheduleEdit.MOVE,ScheduleEdit.CANCEL) &&
                    LocalDate.ofEpochDay(edit.originalDate).toString() in e.dates
                }
                if(matched.isNotEmpty()) CampusListSection(header="同日有本地调整",footer="此处仅供对照，不会覆盖你保存的安排。") {
                    matched.forEach { m ->
                        CampusListRow(title=if(m.op==ScheduleEdit.CANCEL) "本机停课" else "本机调课",
                            subtitle=if(m.op==ScheduleEdit.CANCEL) LocalDate.ofEpochDay(m.originalDate).toString() else
                                "${LocalDate.ofEpochDay(m.date)} · 第${m.startPeriod}–${m.endPeriod}节 · ${m.room.ifBlank { "教室待定" }}")
                    }
                }
            }
        }
    }
}
