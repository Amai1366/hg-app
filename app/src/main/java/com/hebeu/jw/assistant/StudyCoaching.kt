// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.assistant

import kotlinx.coroutines.CancellationException

/** Generic study coaching is distinct from factual campus queries. Only the selected generic
 * topic travels to the configured model, never the original text, plan, course names or tasks. */
private enum class StudyTopic(val label: String, val offline: String) {
    START("怎么执行一天的计划", "先选最早截止的一项，把它拆成十分钟内能做完的第一步。完成后再看下一项，别把所有空档排满。"),
    EXAM("怎么有效备考", "先合上书写出三个薄弱点；挑最不熟的一个做两道题，核对错误后，再不用笔记重做一道。"),
    MEMORY("怎么记牢知识点", "先尝试不看笔记说出答案，再核对遗漏。把想错的内容改写成一道小问题，下次先自测。"),
    READING("怎么预习和整理笔记", "先看目录和小标题，写下两个想弄清的问题。读完关书，用自己的话各答一句，再回看没答出的部分。"),
}
private fun studyTopic(text: String, previous: DayPlanRequest?): StudyTopic? {
    if (AssistantRules.privateQuestion(text) || Regex("我(?:的|哪门|明天)|哪天考|哪场|什么时候考|还有几天|成绩|绩点|学分|教室|课表|截止|提醒|添加|写入|保存").containsMatchIn(text)) return null
    val q = text.trim().replace(" ", "").trimEnd('？','?','。')
    val advice = Regex("怎么|怎样|如何|方法|技巧|建议|从哪|如何开始")
    return when {
        previous != null && Regex("^(?:那|这个计划|这个安排|我)?(?:怎么开始|怎么执行|从哪开始|从哪入手|还有什么建议|还有建议吗|给点具体建议)$").matches(q) -> StudyTopic.START
        !advice.containsMatchIn(q) -> null
        Regex("背单词|记单词|记忆|记牢|记住|背诵").containsMatchIn(q) -> StudyTopic.MEMORY
        Regex("预习|整理笔记|听课").containsMatchIn(q) -> StudyTopic.READING
        Regex("复习|备考|准备考试|错题").containsMatchIn(q) -> StudyTopic.EXAM
        else -> null
    }
}

internal suspend fun studyCoaching(
    question: String, previous: DayPlanRequest?, model: ModelConfig?, gateway: Completion,
    progress: (String) -> Unit, checkAccount: () -> Unit,
): Answer? {
    val topic = studyTopic(question,previous) ?: return null
    checkAccount()
    fun local(attempted: Boolean) = Answer(topic.offline, notice = if (attempted) "模型未返回可用建议，显示本机学习方法。" else null,
        dayPlan=previous, calls=if (attempted) 1 else 0)
    if (model == null) return local(false)
    progress("正在整理学习方法…")
    val reply = try {
        gateway.run(model, ModelRequest(listOf(
            message("system","你是学习伙伴。只针对给定的通用学习问题，给两三个简短、具体、能立即执行的建议。不要假设某所学校的安排、日期、课程、考试或成绩，不声称操作任何日程。160字以内，不加标题。"),
            message("user",topic.label)),budget=330))
    } catch (cancel: CancellationException) { throw cancel }
      catch (_: Exception) { return local(true) }
    checkAccount()
    val text=reply.content.trim()
    if (reply.toolCalls.isNotEmpty() || text.isBlank() || text.length > 400 ||
        Regex("已(?:添加|安排|保存|写入)|你的课表|你明天有|学号|座位号|https?://|\\d{1,2}[:：]\\d{2}|\\d{1,2}月\\d{1,2}日").containsMatchIn(text)) return local(true)
    return Answer(text,calls=1,synthesized=true,dayPlan=previous)
}
