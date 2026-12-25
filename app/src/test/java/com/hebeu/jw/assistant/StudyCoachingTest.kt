// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.assistant

import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StudyCoachingTest {
    private val now = LocalDateTime.of(2026,12,24,10,0)
    private val cfg = ModelConfig("https://example.invalid/v1/chat/completions","mock","fake")
    @Test fun onlineStudyFollowUpGetsOnlyGenericTopicAndDoesNotRequestSchoolData() = runBlocking {
        val prior = Turn("私有课表和约定", Answer("内部事项", dayPlan = DayPlanRequest(now.toLocalDate())))
        val q="那怎么开始？"
        var calls=0
        val engine=AssistantEngine(Completion { _, req ->
            calls++
            val sent = req.messages.joinToString("")
            listOf("内部事项","私有课表",q,now.toLocalDate().toString()).forEach { assertFalse(sent.contains(it)) }
            assertNull(req.tools)
            ModelReply("先从最近截止的一件事开始，把第一步缩短到十分钟。")
        }) { _,_,_ -> error("不该读取教务数据") }
        val r=engine.ask(q,now,prior,cfg) {}
        assertEquals(1,calls); assertTrue(r.synthesized); assertEquals(prior.answer.dayPlan,r.dayPlan)
        assertTrue(r.queries.isEmpty()); assertNull(r.draft)
    }
    @Test fun studyMethodWorksWithoutModelAndOnProviderFailure() = runBlocking {
        val engine = AssistantEngine(Completion { _, _ -> error("不可用") }) { _,_,_ -> error("不该读取教务数据") }
        val a=engine.ask("怎么有效记单词",now,null,null) {}
        assertEquals(0,a.calls); assertTrue(a.text.contains("笔记"))
        val b=engine.ask("怎么有效记单词",now,null,cfg) {}
        assertEquals(1,b.calls); assertEquals(a.text,b.text); assertTrue(b.notice!!.contains("本机学习方法"))
    }
}
