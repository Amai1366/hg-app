package com.hebeu.jw.assistant

import com.hebeu.jw.data.model.FreeRoom
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking

class AssistantPresentationTest {
    private val now = LocalDateTime.of(2026, 12, 22, 20, 17)
    private val question = "明天上午主校区基础一西的一楼有哪些教室是空着的"

    @Test fun localAliasesAndFloorMatchTheRealUserQuestion() {
        val query = (AssistantRules.parse(question, now) as Intent.Read).query
        assertEquals(listOf(Source.ROOMS), query.sources)
        assertEquals(now.toLocalDate().plusDays(1), query.date)
        assertEquals(1..4, query.periods)
        assertEquals("新校区", query.campus)
        assertEquals("J01西", query.building)
        assertEquals(1, query.floor)
        val rooms = listOf("J01西114", "J01西121", "J01西123", "J01西124", "J01西217", "J01东103").map {
            FreeRoom(it, campus = "新校区", building = if ("西" in it) "第一公共教学楼西" else "第一公共教学楼东")
        }
        val selected = RoomSemantics.filter(rooms, query.building, query.floor, query.keyword)
        assertEquals(listOf("J01西114", "J01西121", "J01西123", "J01西124"), selected.rooms.map { it.name })
        assertEquals(0, selected.unknownFloors)
        assertNull(RoomSemantics.roomFloor(FreeRoom("第一公共教学楼西实验室")))
        val exact = (AssistantRules.parse("明天上午J01西114教室是空着的吗", now) as Intent.Read).query
        assertEquals("J01西114", exact.keyword)
        assertEquals("J01西", exact.building)
    }

    @Test fun roomFollowUpsActuallyReadNewFloorAndPeriodInsteadOfRepeatingEarlierResults() = runBlocking {
        val reads = mutableListOf<Query>()
        val rooms = listOf("J01西114", "J01西217").map { FreeRoom(it, campus = "新校区", building = "第一公共教学楼西") }
        val engine = AssistantEngine(Completion { _, _ -> error("Exact filter needs no model") }) { query, _, _ ->
            reads += query
            val matching = RoomSemantics.filter(rooms, query.building, query.floor, query.keyword).rooms
            listOf(Fact(Source.ROOMS, matching.joinToString { it.name }))
        }
        val model = ModelConfig("https://example.invalid/v1/chat/completions", "unit", "fake")
        val first = engine.ask(question, now, null, model) {}
        val second = engine.ask("那二楼呢", now, Turn(question, first), model) {}
        val third = engine.ask("那下午呢", now, Turn("那二楼呢", second), model) {}
        assertEquals(listOf(1, 2, 2), reads.map { it.floor })
        assertEquals(listOf(1..4, 1..4, 5..8), reads.map { it.periods })
        assertTrue(reads.all { it.campus == "新校区" && it.building == "J01西" && it.date == now.toLocalDate().plusDays(1) })
        assertEquals("J01西114", first.facts.single().body)
        assertEquals("J01西217", second.facts.single().body)
        assertEquals("J01西217", third.facts.single().body)
        assertEquals(0, first.calls + second.calls + third.calls)
    }

    @Test fun roomFollowUpChangesSeveralFiltersWithoutKeepingAnObsoleteExactRoomOrOffset() {
        val prior = Query(listOf(Source.ROOMS), now.toLocalDate().plusDays(1), periods = 1..4, keyword = "J01西114",
            campus = "新校区", building = "J01西", floor = 1, offset = 12, modelSelected = true)
        val changed = (AssistantRules.parse("那后天下午东校区基础一东的二楼呢", now, prior) as Intent.Read).query
        assertEquals(now.toLocalDate().plusDays(2), changed.date)
        assertEquals(5..8, changed.periods)
        assertEquals("东校区", changed.campus)
        assertEquals("J01东", changed.building)
        assertEquals(2, changed.floor)
        assertEquals("", changed.keyword)
        assertEquals(0, changed.offset)
        val exact = (AssistantRules.parse("那J01东305呢", now, prior) as Intent.Read).query
        assertEquals("J01东305", exact.keyword)
        assertEquals("J01东", exact.building)
        assertNull(exact.floor)
        val fresh = (AssistantRules.parse("今天第3-4节有哪些空教室", now, prior) as Intent.Read).query
        assertEquals(3..4, fresh.periods)
        assertEquals("", fresh.campus)
        assertEquals("", fresh.building)
        assertNull(fresh.floor)
        assertEquals(listOf(Source.PROGRESS), (AssistantRules.parse("我的绩点是多少", now, prior) as Intent.Read).query.sources)
    }

    @Test fun localCurrentRoomLookupUsesTodaysClockButNeverAppliesItToAFutureDate() {
        fun room(q: String, previous: Query? = null) = (AssistantRules.parse(q, now, previous) as Intent.Read).query
        val initial = room("现在有哪些空教室")
        assertEquals(listOf(Source.ROOMS), initial.sources)
        assertEquals("now", initial.mode)
        assertEquals(now.toLocalDate(), initial.date)
        assertNull(initial.periods)
        assertEquals("now", room("那二楼呢", initial).mode)
        val future = room("那明天呢", initial)
        assertEquals(now.toLocalDate().plusDays(1), future.date)
        assertNull(future.mode)
        assertNull(future.periods) // Ask for the intended period, not a future day at today's period.
        val ranged = room("那下午呢", initial)
        assertEquals(5..8, ranged.periods)
        assertNull(ranged.mode)
        assertEquals(3..4, room("现在查明天第3-4节的空教室").periods)
    }

    @Test fun modelToolSupportsStructuredRoomFieldsAndLegacyAlias() {
        val query = AssistantTools.parse(ToolCall("room", "lookup_rooms",
            """{"date":"2026-12-23","start":1,"end":4,"campus":"主校区","building":"基础一西","floor":1}"""), now)
        assertEquals("新校区", query.campus)
        assertEquals("J01西", query.building)
        assertEquals(1, query.floor)
        val legacy = AssistantTools.parse(ToolCall("old", "lookup_rooms",
            """{"date":"2026-12-23","start":1,"end":4,"keyword":"基础一西"}"""), now)
        assertEquals("J01西", legacy.building)
        assertEquals("", legacy.keyword)
    }

    @Test fun exactScopedRoomLookupDoesNotSpendModelCallsAndRetainsOnlyRelevantCards() = runBlocking {
        var readCalls = 0
        val rooms = listOf("J01西114", "J01西121", "J01西123", "J01西124")
        val expected = AnswerPresentation("空闲教室 · 4间", "2026-12-23 第1–4节 · 新校区 · J01西 · 1楼",
            rooms.map { AnswerItem(it, "第一公共教学楼西", "80 座") })
        val engine = AssistantEngine(Completion { _, _ -> error("exact filter needs no model") }) { query, _, _ ->
            readCalls++
            assertEquals("J01西", query.building)
            assertEquals(1, query.floor)
            listOf(Fact(Source.ROOMS, "4 条", "缓存 · 学期或周次为估算", presentation = expected))
        }
        val answer = engine.ask(question, now, null, ModelConfig("https://example.invalid/v1/chat/completions", "unit", "fake")) {}
        assertEquals(1, readCalls)
        assertEquals(0, answer.calls)
        assertEquals(rooms, answer.presentation(question).items.map { it.title })
        assertTrue(answer.presentation(question).caution.orEmpty().contains("估算"))
    }

    @Test fun cumulativeGpaReadsOnlyOfficialProgress() = runBlocking {
        val request = "我的平均绩点是多少？"
        assertEquals(listOf(Source.PROGRESS), (AssistantRules.parse(request, now) as Intent.Read).query.sources)
        assertFalse(AssistantRules.officialGpaOnly("这学期绩点是多少？"))
        assertEquals("current", (AssistantRules.parse("这学期绩点是多少？", now) as Intent.Read).query.term)
        var calls = 0
        val engine = AssistantEngine(Completion { _, _ -> error("Official GPA requires no model") }) { query, _, _ ->
            calls++
            assertEquals(listOf(Source.PROGRESS), query.sources)
            listOf(Fact(Source.PROGRESS, "学校官方累计平均绩点 3.77", presentation =
                AnswerPresentation("学校官方累计平均绩点", "3.77")))
        }
        val answer = engine.ask(request, now, null, ModelConfig("https://example.invalid/v1/chat/completions", "unit", "fake")) {}
        assertEquals(1, calls)
        assertEquals(0, answer.calls)
        assertEquals("3.77", answer.presentation(request).summary)
    }

    @Test fun recentExamsIncludeDaySeven() {
        val query = (AssistantRules.parse("最近有哪些考试", now) as Intent.Read).query
        assertEquals(now.toLocalDate(), query.date)
        assertEquals(8, query.days)
        assertEquals(now.toLocalDate().plusDays(7), query.date!!.plusDays(query.days - 1L))
    }

    @Test fun estimatedNoClassesCannotBePresentedAsVerifiedAbsence() {
        val fact = Fact(Source.CLASSES, "2026-12-23 · 第17周\n暂无符合条件的记录。", "学期或周次为估算", recordId = "R1")
        val data = Answer("明天无课。建议：复习数学。", facts = listOf(fact), synthesized = true, evidenceIds = listOf("R1"))
        val result = data.presentation("明天有课吗")
        assertTrue(result.summary.orEmpty().contains("估算"))
        assertFalse(result.summary.orEmpty().contains("建议"))
        assertTrue(result.secondary.any { it.contains("复习") })
        assertTrue(result.caution.orEmpty().contains("估算"))
    }

    @Test fun unrelatedAndNoMatchExampleRecordsDoNotBecomePrimaryCards() {
        val failure = Fact(Source.ROOMS, "未找到包含「基础一西」的记录。\n其他记录示例（仅供选择关键词）：\nC01-203 100座")
        val unrelated = Fact(Source.CALENDAR, "很多学期")
        val result = Answer("原始详情", facts = listOf(failure, unrelated)).presentation(question)
        assertEquals("空闲教室", result.title)
        assertTrue(result.items.isEmpty())
        assertFalse(result.summary.orEmpty().contains("C01"))
    }

    @Test fun suggestionsFromModelAreSeparateAndOlderProtocolStillWorks() {
        val parsed = AssistantTools.conclusion("""{"action":"answer","answer":"共4间","suggestions":["核对调课"],"evidence":["R1"]}""")
        assertEquals(listOf("核对调课"), parsed.suggestions)
        assertTrue(AssistantTools.conclusion("""{"action":"answer","answer":"共4间","evidence":["R1"]}""").suggestions.isEmpty())
        val facts = listOf(Fact(Source.ROOMS, "J01西114 80座"))
        assertTrue(AssistantTools.groundedSuggestion("可考虑到J01西114复习", facts, "空教室"))
        assertFalse(AssistantTools.groundedSuggestion("可考虑到J01西119复习", facts, "空教室"))
        assertFalse(AssistantTools.groundedSuggestion("建议18:00前去", facts, "空教室"))
    }
    @Test fun explicitStudyPlanUsesNamedSourcesAndIndependentNextExamScope() = runBlocking {
        val question = "结合明天的课表和下一场考试，给我安排复习计划"
        val parsed = (AssistantRules.parse(question, now) as Intent.Read).query
        assertEquals(listOf(Source.CLASSES, Source.EXAMS), parsed.sources)
        val reads = mutableListOf<Query>()
        var requests = 0
        val engine = AssistantEngine(Completion { _, _ ->
            when (++requests) {
                1 -> ModelReply(toolCalls = listOf(
                    ToolCall("classes", "lookup_classes", """{"date":"2026-12-23","days":1}"""),
                    ToolCall("exam", "lookup_exams", """{"mode":"upcoming"}"""),
                ))
                else -> ModelReply("""{"action":"answer","answer":"明日按估算课表未检出课程；下一场为复变函数，2026-12-29。建议：先复习知识框架，再做题。","evidence":["R1","R2"]}""")
            }
        }) { query, _, _ ->
            reads += query
            if (query.sources == listOf(Source.CLASSES)) listOf(Fact(Source.CLASSES, "2026-12-23 · 第17周\n暂无符合条件的记录。", "学期或周次为估算"))
            else listOf(Fact(Source.EXAMS, "1 条\n复变函数 2026-12-29 10:30–12:20 J01西102"))
        }
        val config = ModelConfig("https://example.invalid/v1/chat/completions", "unit", "fake")
        val result = engine.ask(question, now, null, config) {}
        assertTrue(result.synthesized)
        assertEquals(2, requests)
        assertEquals(setOf(Source.CLASSES, Source.EXAMS), reads.flatMap { it.sources }.toSet())
        assertNull(reads.single { Source.EXAMS in it.sources }.date)
        assertEquals("upcoming", reads.single { Source.EXAMS in it.sources }.mode)
        assertEquals(now.toLocalDate().plusDays(1), reads.single { Source.CLASSES in it.sources }.date)
        val presentation = result.presentation(question)
        assertTrue(presentation.items.any { it.title.contains("复习建议") && it.detail.orEmpty().contains("知识框架") })
        reads.clear()
        val fallback = engine.ask(question, now, null, null) {}
        assertEquals(0, fallback.calls)
        assertNull(reads.single { Source.EXAMS in it.sources }.date)
        assertEquals("upcoming", reads.single { Source.EXAMS in it.sources }.mode)
    }

    @Test fun exactRecentExamUsesVerifiedEightDayListWithoutOnlineModel() = runBlocking {
        var requests = 0
        val engine = AssistantEngine(Completion { _, _ -> error("exact listing needs no paid call") }) { query, _, _ ->
            requests++
            assertEquals(now.toLocalDate(), query.date)
            assertEquals(8, query.days)
            listOf(Fact(Source.EXAMS, "1 条\n复变函数 2026-12-29 10:30–12:20 J01西102",
                presentation = AnswerPresentation("考试 · 1场", "未来7天", listOf(AnswerItem("复变函数", "2026-12-29 10:30–12:20 J01西102")))))
        }
        val result = engine.ask("最近有哪些考试", now, null, ModelConfig("https://example.invalid/v1/chat/completions", "unit", "fake")) {}
        assertEquals(1, requests)
        assertEquals(0, result.calls)
        assertEquals(listOf("复变函数"), result.presentation("最近有哪些考试").items.map { it.title })
    }

    @Test fun onlineExamAnalysisAcceptsFencedConclusionAndMalformedOptionalSuggestions() = runBlocking {
        var requests = 0
        val engine = AssistantEngine(Completion { _, _ ->
            if (++requests == 1) ModelReply(toolCalls = listOf(ToolCall("exam", "lookup_exams", """{"mode":"upcoming"}""")))
            else ModelReply("```JSON\n{\"action\":\"answer\",\"answer\":\"最近一场考试于2026-12-29 10:30开始。\",\"evidence\":[\"R1\"],\"suggestions\":{\"unexpected\":\"ignored\"}}\n```")
        }) { query, _, _ ->
            assertNull(query.date)
            assertEquals("upcoming", query.mode)
            listOf(Fact(Source.EXAMS, "1 条\n复变函数 2026-12-29 10:30–12:20 J01西102"))
        }
        val result = engine.ask("帮我分析最近考试时间", now, null, ModelConfig("https://example.invalid/v1/chat/completions", "unit", "fake")) {}
        assertTrue(result.synthesized)
        assertEquals(2, requests)
        assertTrue(result.suggestions.isEmpty())
        assertTrue(result.text.contains("2026-12-29"))
    }

    @Test fun requestedStudyAdviceMayProposeDatesButNotInventRooms() {
        val facts = listOf(Fact(Source.EXAMS, "复变函数 2026-12-29 10:30"))
        assertTrue(AssistantTools.groundedSuggestion("建议2026-12-24 09:00复习", facts, "安排复习计划"))
        assertFalse(AssistantTools.groundedSuggestion("建议2026-12-24在J01西111复习", facts, "安排复习计划"))
        assertFalse(AssistantTools.groundedSuggestion("2026-12-24无课，可以复习", facts, "安排复习计划"))
    }

}
