// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.assistant

import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.ExamItem
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.schedule.Occurrence
import com.hebeu.jw.schedule.sessionKey
import com.hebeu.jw.todo.TaskCourse
import kotlinx.serialization.Serializable

/** Stable within one semester/teaching group; never infer links for old title-only notes. */
@Serializable
internal data class StudyCourse(val term: String, val course: TaskCourse) {
    val label get() = listOf(term, course.name, course.code, course.className, course.group, course.teacher)
        .filter(String::isNotBlank).joinToString(" · ")
}

private fun CourseSession.identity() =
    TaskCourse(name.trim(), courseCode.trim(), className.trim(), groupName.trim(), teacher.trim())

private fun TaskCourse.identifiable() = name.isNotBlank() &&
    (code.isNotBlank() || className.isNotBlank() || group.isNotBlank())

internal fun studyCourses(schedule: ScheduleData?): List<StudyCourse> {
    if (schedule == null || schedule.partialForChanges) return emptyList()
    return (schedule.sessions + schedule.practical).map { it.identity() }
        .filter { it.identifiable() }.distinct().map { StudyCourse(schedule.term.key,it) }
        .sortedBy { it.label }
}

internal fun courseForOccurrence(schedule: ScheduleData?, occ: Occurrence): StudyCourse? {
    if (schedule == null || schedule.partialForChanges) return null
    val rows = schedule.sessions + schedule.practical
    val template = occ.key.substringBeforeLast('@')
    val exact = rows.filter { sessionKey(it) == template }.map { it.identity() }.distinct()
    if (exact.isNotEmpty()) return exact.singleOrNull()?.takeIf { it.identifiable() }?.let { StudyCourse(schedule.term.key,it) }
    // A locally moved class can have a changed room. Do not infer from a bare name.
    if (occ.courseCode.isBlank() && occ.className.isBlank()) return null
    return studyCourses(schedule).singleOrNull { (_,id) -> id.name == occ.name.trim() &&
        (occ.courseCode.isBlank() || id.code == occ.courseCode.trim()) &&
        (occ.className.isBlank() || id.className == occ.className.trim()) &&
        (occ.teacher.isBlank() || id.teacher == occ.teacher.trim()) }
}

internal fun StudyCourse.examMatches(exam: ExamItem, examTerm: String?, choices: List<StudyCourse>): Boolean {
    if (examTerm != term) return false
    return choices.filter { it.term == term && it.course.name == exam.courseName.trim() &&
        (exam.courseCode.isBlank() || it.course.code == exam.courseCode.trim()) }.singleOrNull() == this
}

/** Same titles may be used in different courses. Never replace a file or bind by title alone. */
internal fun StudyDesk.noteIssue(note: StudyNote, replacing: StudyNote? = null): String? = when {
    replacing != null && replacing !in notes -> "资料已变更，请重新选择。"
    replacing == null && notes.size >= 8 -> "最多保存 8 份资料，请先移除不需要的资料。"
    note.title.isBlank() || note.title.length > 80 -> "资料标题应为 1 至 80 字。"
    note.text.isBlank() || note.text.length > 20000 -> "资料正文应为 1 至 2 万字。"
    notes.any { it != replacing && it.binding == note.binding && it.title.trim() == note.title.trim() } ->
        "这里已有同名资料，请改用章节名或其他标题。"
    else -> null
}
