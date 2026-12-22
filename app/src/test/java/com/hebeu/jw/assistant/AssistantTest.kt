package com.hebeu.jw.assistant

import com.hebeu.jw.data.model.*
import com.hebeu.jw.LocalSchool
import com.hebeu.jw.reply
import com.hebeu.jw.card.CardState
import com.hebeu.jw.data.local.CacheStore
import com.hebeu.jw.data.repo.JwRepository
import com.hebeu.jw.parcel.ParcelSummary
import com.hebeu.jw.power.PowerUiState
import com.hebeu.jw.schedule.ScheduleResolver
import com.hebeu.jw.todo.TodoItem
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.math.BigDecimal
import java.util.Collections

class AssistantTest {
    @get:Rule val temporary = TemporaryFolder()
    private val now = LocalDateTime.of(2026, 12, 21, 10, 15)
    private val tomorrow = now.toLocalDate().plusDays(1)
    private val model = ModelConfig("https://unit.invalid/v1/chat/completions", "small", "fake")
    private fun parse(q: String) = AssistantRules.parse(q, now)
    private fun read(q: String) = (parse(q) as Intent.Read).query
    private fun draft(q: String) = (parse(q) as Intent.Add).draft

    @Test fun parsesRelativeTimeAndWeekdayAcrossYear() {
        assertEquals(Draft("组会", tomorrow, LocalTime.of(15, 0)), draft("添加日程 明天下午三点 组会"))
        assertEquals(Draft("实验报告", tomorrow, LocalTime.of(20, 30), true), draft("记作业 明晚八点半 实验报告"))
        assertEquals(Draft("背单词", tomorrow, LocalTime.of(8, 0)), draft("提醒我明天8:00背单词"))
        assertEquals(tomorrow.plusDays(6), draft("新建待办 下周一 取书").date)
        assertEquals(now.toLocalDate().plusDays(11), draft("添加日程 2027-01-01 12:00 聚餐").date)
        assertEquals(Draft("高数", tomorrow, periods = 3..4, room = "A101"), draft("添加补课 明天第3-4节 高数 在A101"))
        assertTrue(draft("添加日程 明天 体测").preview().contains("23:59"))
    }

    @Test fun rejectsAmbiguousAndInvalidWrites() {
        listOf("添加日程 明天25:17 开会", "添加日程 2月30日 组会", "添加补课 明天第3-14节 高数",
            "添加补课 明天第5-2节 高数", "添加日程 昨天 组会", "添加日程 开会", "记作业",
            "新建待办 早上8点读书", "添加日程 每天8点读书", "添加日程 明天和后天8点读书",
            "怎么添加作业", "我的充值记录", "取件记录", "不要添加日程 明天考试").forEach {
            assertFalse(it, parse(it) is Intent.Add)
        }
    }

    @Test fun combinesSourcesAndSupportsFollowUp() {
        val query = read("明天有什么安排")
        assertEquals(listOf(Source.CLASSES, Source.EXAMS, Source.TASKS), query.sources)
        assertEquals(tomorrow, query.date)
        assertEquals(query.copy(date = tomorrow.plusDays(1)), (AssistantRules.parse("那后天呢", now, query) as Intent.Read).query)
        assertEquals(7, read("下周有几节课").days)
        assertEquals(Query(listOf(Source.ROOMS), tomorrow, periods = 3..4), read("明天第3-4节有空教室吗"))
        assertEquals(listOf(Source.POWER, Source.PARCELS, Source.CARD), read("电费、快递和校园卡").sources)
    }

    @Test fun adjustedScheduleAndConflictCheckExcludeCanceledClasses() {
        val term = Term(2026, 1)
        val course = CourseSession("数学", weekday = 2, startPeriod = 1, endPeriod = 2, weeks = setOf(12))
        val schedule = ScheduleData(term, listOf(course))
        val ctx = MakeupContext(schedule, 12, now.toLocalDate())
        val occ = ScheduleResolver.occurrencesOn(schedule, tomorrow, 12, ctx.today, emptyList()).single()
        val edits = listOf(
            ScheduleResolver.cancelEdit(occ, 1, "cancel").copy(termKey = term.key),
            ScheduleResolver.addEdit("物理", "", "A101", tomorrow, 5, 6, 1, "add").copy(termKey = term.key),
        )
        val text = classText(schedule, TermInfo(listOf(term), term, 12), edits, read("明天的课表"), "", now)
        assertFalse(text.contains("数学"))
        assertTrue(text.contains("物理 A101"))
        assertTrue(ctx.conflicts(draft("添加日程 明天15:00 组会"), edits).contains("物理"))
        assertEquals("", ctx.conflicts(draft("添加日程 明天8:00 组会"), edits))
    }

    @Test fun taskFiltersUseSchoolTimeAndIgnoreCompleted() {
        val task = TodoItem("id", "组会", dueAt = draft("添加日程 明天下午三点 组会").dueAt)
        val items = listOf(task, task.copy(title = "已交", done = true))
        val answer = taskText(items, read("明天的待办"), "明天的待办", now)
        assertTrue(answer.contains("2026-12-22 15:00 组会"))
        assertFalse(answer.contains("已交"))
        assertFalse(taskText(items, read("今天的待办"), "今天的待办", now).contains("组会"))
    }

    private fun tool(id: String, name: String, arguments: String = "{}") = ToolCall(id, name, arguments)
    private fun calls(vararg tools: ToolCall) = ModelReply(toolCalls = tools.toList())
    private fun conclusion(text: String, vararg records: String) = ModelReply(buildJsonObject {
        put("action", "answer")
        put("answer", text)
        putJsonArray("evidence") { records.forEach { add(it) } }
    }.toString())

    @Test fun privateQueriesAndConfirmedLocalDraftsNeverCallModel() = runBlocking {
        val engine = AssistantEngine(Completion { _, _ -> error("unexpected request") }) { query, _, _ ->
            query.sources.map { Fact(it, "sample") }
        }
        listOf("还剩多少电费", "校园卡消费记录", "帮我分析快递和作业", "学籍", "验证码",
            "添加日程 明天15:00 组会").forEach {
            assertEquals(it, 0, engine.ask(it, now, null, model) {}.calls)
        }
        assertEquals(0, engine.ask("帮我综合分析成绩和课程安排", now, null, null) {}.calls)
        val privatePrior = engine.ask("校园卡余额", now, null, model) {}
        assertEquals(0, engine.ask("那昨天呢", now, Turn("校园卡余额", privatePrior), model) {}.calls)
    }

    @Test fun semanticQuestionUsesAdaptiveToolsEvenWithoutDomainKeywords() = runBlocking {
        val requests = mutableListOf<ModelRequest>()
        val queries = mutableListOf<Query>()
        val engine = AssistantEngine(Completion { _, request ->
            requests += request
            when (requests.size) {
                1 -> calls(tool("c1", "lookup_classes", """{"date":"2026-12-23","days":1,"mode":"free_periods"}"""))
                2 -> {
                    val messages = request.messages.toString()
                    assertTrue(messages.contains("R1"))
                    assertTrue(messages.contains("第5节"))
                    calls(tool("c2", "lookup_exams", """{"date":"2026-12-23","mode":"all"}"""),
                        tool("c3", "lookup_tasks", """{"date":"2026-12-23","mode":"pending"}"""))
                }
                else -> conclusion("周三第5节可安排见面，仍需留意待办截止时间。", "R1", "R2", "R3")
            }
        }) { query, _, _ ->
            queries += query
            listOf(Fact(query.sources.single(), if (Source.CLASSES in query.sources) "周三第5节可用" else "暂无记录"))
        }
        val answer = engine.ask("周三几点方便见面", now, null, model) {}
        assertTrue(answer.synthesized)
        assertEquals(3, answer.calls)
        assertEquals(listOf(Source.CLASSES, Source.EXAMS, Source.TASKS), queries.flatMap { it.sources })
        assertEquals(listOf("free_periods", "all", "pending"), queries.map { it.mode })
        assertTrue(queries.all { it.date == tomorrow.plusDays(1) && it.modelSelected })
        assertTrue(requests.first().tools.toString().contains("lookup_classes"))
        assertFalse(requests.first().tools.toString().contains("lookup_card"))
    }

    @Test fun directQuestionsCrossCheckExpectedDomainsAndDate() = runBlocking {
        var requestCount = 0
        val reads = mutableListOf<Query>()
        val engine = AssistantEngine(Completion { _, _ ->
            when (++requestCount) {
                1 -> calls(tool("wrong_date", "lookup_classes", """{"date":"2026-12-21","days":1}"""))
                2 -> conclusion("今天有课", "R1")
                else -> conclusion("明天的课程、考试及作业已核对。", "R2", "R3", "R4")
            }
        }) { query, _, _ ->
            reads += query
            listOf(Fact(query.sources.single(), "${query.date} 数据"))
        }
        val answer = engine.ask("明天有什么安排", now, null, model) {}
        assertTrue(answer.synthesized)
        assertEquals(4, reads.size)
        assertEquals(setOf(Source.CLASSES, Source.EXAMS, Source.TASKS), reads.drop(1).flatMap { it.sources }.toSet())
        assertTrue(reads.drop(1).all { it.date == tomorrow })
    }

    @Test fun unsupportedOrInvalidToolsDoNotReachReaderAndUnverifiedClaimsAreDropped() = runBlocking {
        var reads = 0
        var requests = 0
        val engine = AssistantEngine(Completion { _, request ->
            requests++
            if (request.tools != null && requests == 1) calls(
                tool("bad1", "lookup_card"), tool("bad2", "delete_record"), tool("bad3", "lookup_classes", """{"days":999}""")
            ) else conclusion("未经核实的说法", "R99")
        }) { _, _, _ -> reads++; listOf(Fact(Source.GRADES, "sample")) }
        val answer = engine.ask("帮我看看", now, null, model) {}
        assertEquals(0, reads)
        assertFalse(answer.synthesized)
        assertFalse(answer.text.contains("未经核实"))
        assertTrue(requests <= 4)
    }

    @Test fun textProtocolFallbackStillQueriesRealData() = runBlocking {
        val requests = mutableListOf<ModelRequest>()
        val engine = AssistantEngine(Completion { _, request ->
            requests += request
            when (requests.size) {
                1 -> throw ModelFailure("请求不支持 tools", toolsUnsupported = true)
                2 -> ModelReply("""{"action":"read","calls":[{"name":"lookup_grades","arguments":{"term":"previous","mode":"failed"}}]}""")
                else -> {
                    assertTrue(request.messages.toString().contains("未通过"))
                    conclusion("上一学期有一门未通过。", "R1")
                }
            }
        }) { query, _, _ ->
            assertEquals("previous", query.term)
            assertEquals("failed", query.mode)
            listOf(Fact(Source.GRADES, "未通过 1 门"))
        }
        val result = engine.ask("上个学期我有没过的吗", now, null, model) {}
        assertTrue(result.synthesized)
        assertEquals(3, requests.size)
        assertNotNull(requests[0].tools)
        assertNull(requests[1].tools)
        assertNull(requests[2].tools)
    }

    @Test fun unavailableEvidenceCannotSupportConclusionAndErrorsPreserveSuccessfulData() = runBlocking {
        var n = 0
        val engine = AssistantEngine(Completion { _, _ ->
            when (++n) {
                1 -> calls(tool("grades", "lookup_grades"), tool("exams", "lookup_exams"))
                2 -> conclusion("虚构考试时间", "R2")
                else -> throw ModelFailure("服务限流")
            }
        }) { query, _, _ -> listOf(if (Source.GRADES in query.sources) Fact(Source.GRADES, "加权均分 85")
            else Fact(Source.EXAMS, "平台读取失败", "不可用")) }
        val answer = engine.ask("结合成绩与考试", now, null, model) {}
        assertFalse(answer.synthesized)
        assertTrue(answer.text.contains("加权均分 85"))
        assertTrue(answer.text.contains("平台读取失败"))
        assertTrue(answer.text.contains("限流"))
        assertFalse(answer.text.contains("虚构考试"))
    }

    @Test fun sameRecordCitationDoesNotAuthorizeAnInventedExamTime() = runBlocking {
        var requests = 0
        val engine = AssistantEngine(Completion { _, _ ->
            when (++requests) {
                1 -> calls(tool("exam", "lookup_exams"))
                2 -> conclusion("考试在 18:00 开始。", "R1")
                else -> conclusion("考试在 09:00 开始。", "R1")
            }
        }) { query, _, _ -> listOf(Fact(query.sources.single(), "2026-12-23 09:00 数学 教1-101")) }
        val answer = engine.ask("最近考试时间", now, null, model) {}
        assertEquals(3, requests)
        assertTrue(answer.synthesized)
        assertEquals(listOf("R1"), answer.evidenceIds)
        assertFalse(answer.text.contains("18:00"))
        assertTrue(answer.text.contains("09:00"))
    }

    @Test fun aCompleteDirectQuestionCannotBeAnsweredWithUnnecessaryClarificationOnly() = runBlocking {
        var reads = 0
        val engine = AssistantEngine(Completion { _, _ -> ModelReply("""{"action":"clarify","answer":"请告诉我明天是哪一天？"}""") }) { query, _, _ ->
            reads++
            assertEquals(tomorrow, query.date)
            listOf(Fact(Source.CLASSES, "明天有数学课"))
        }
        val answer = engine.ask("明天有什么课", now, null, model) {}
        assertEquals(1, reads)
        assertTrue(answer.text.contains("明天有数学课"))
        assertFalse(answer.text.contains("明天是哪一天"))
    }

    @Test fun accountChangeStopsBeforeReturningToolDataToModel() {
        var active = true
        var requests = 0
        val engine = AssistantEngine(Completion { _, _ ->
            requests++
            calls(tool("grades", "lookup_grades"))
        }) { _, _, _ ->
            active = false
            listOf(Fact(Source.GRADES, "A"))
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { engine.ask("分析一下成绩", now, null, model) { if (!active) throw CancellationException() } }
        }
        assertEquals(1, requests)
    }

    @Test fun boundedPaginationAndCredentialRedactionOnToolResults() = runBlocking {
        var n = 0
        val engine = AssistantEngine(Completion { _, request ->
            when (++n) {
                1 -> calls(tool("notes", "lookup_tasks"))
                else -> {
                    val output = request.messages.last().getValue("content").jsonPrimitive.content
                    assertFalse(output.contains("secret123"))
                    assertFalse(output.contains("13800000000"))
                    assertTrue(output.contains("excerpt"))
                    assertTrue(output.length < 4500)
                    conclusion("已核对本机待办。", "R1")
                }
            }
        }) { _, _, _ -> listOf(Fact(Source.TASKS, "密码：secret123 手机号：13800000000 " + "详情".repeat(3000))) }
        val answer = engine.ask("有什么事情需要处理", now, null, model) {}
        assertTrue(answer.synthesized)
        assertTrue(answer.notice.orEmpty().contains("限制"))
        assertTrue(answer.preview().length < 180)
    }

    @Test fun followUpUsesPreviousPublicScopeButRequeriesData() = runBlocking {
        val previous = Turn("明天上什么", Answer("数学", query = Query(listOf(Source.CLASSES), tomorrow),
            facts = listOf(Fact(Source.CLASSES, "数学 A101"))))
        var requestCount = 0
        val engine = AssistantEngine(Completion { _, request ->
            if (++requestCount == 1) {
                assertTrue(request.messages.toString().contains("上次用户问题"))
                assertTrue(request.messages.toString().contains("A101"))
                calls(tool("nextday", "lookup_classes", """{"date":"2026-12-23","days":1}"""))
            } else conclusion("后天上物理。", "R1")
        }) { query, _, _ ->
            assertEquals(tomorrow.plusDays(1), query.date)
            listOf(Fact(Source.CLASSES, "物理"))
        }
        assertTrue(engine.ask("那后天呢", now, previous, model) {}.synthesized)
    }

    @Test fun toolArgumentsAndEndpointBoundaries() {
        assertTrue(model.valid())
        listOf("http://unit.invalid/chat/completions", "https://user@unit.invalid/chat/completions",
            "https://unit.invalid/chat/completions?key=1", "https://unit.invalid/v1").forEach {
            assertFalse(ModelConfig(it, "small", "key").valid())
        }
        listOf(
            tool("1", "lookup_profile"),
            tool("2", "lookup_classes", """{"days":100}"""),
            tool("3", "lookup_rooms", """{"date":"2026-12-22","start":13}"""),
            tool("4", "lookup_grades", """{"url":"https://example.invalid"}"""),
            tool("5", "lookup_exams", """{"mode":"unapproved"}"""),
            tool("6", "lookup_rooms", """{"date":"2026-12-22","mode":"now"}"""),
        ).forEach { assertThrows(Exception::class.java) { AssistantTools.parse(it, now) } }
        val room = AssistantTools.parse(tool("room", "lookup_rooms",
            """{"date":"2026-12-22","start":3,"end":4,"campus":"新校区","keyword":"第三教学楼","limit":20,"offset":2}"""), now)
        assertEquals(3..4, room.periods)
        assertEquals("新校区", room.campus)
        assertEquals(2, room.offset)
        assertEquals("第三教学楼", room.keyword)
    }

    @Test fun gradeStatisticsUseSelectedSemesterAndCourseScope() {
        val rows = listOf(
            GradeItem("高等数学A(1)", score = "80", scoreValue = 80.0, gpa = 3.0, credit = 4.0, termKey = "2025-1"),
            GradeItem("大学物理", score = "50", scoreValue = 50.0, gpa = 0.0, credit = 3.0, termKey = "2025-1"),
            GradeItem("高等数学A(2)", score = "100", scoreValue = 100.0, gpa = 4.0, credit = 4.0, termKey = "2025-2"),
        )
        val query = Query(listOf(Source.GRADES), keyword = "高等数学A", mode = "all", modelSelected = true)
        val text = gradeText(rows, query, "", Term(2025, 1))
        assertTrue(text.contains("加权均分 80.0"))
        assertTrue(text.contains("1 门"))
        assertFalse(text.contains("100"))
        val missing = gradeText(rows, query.copy(keyword = "高数B"), "", Term(2025, 1))
        assertTrue(missing.contains("未找到"))
        assertTrue(missing.contains("加权均分 未知"))
        val current = Term(2026, 1)
        assertEquals(Term(2025, 2), chooseTerm(TermInfo(listOf(current, Term(2025, 3), Term(2025, 2)), current), "previous"))
        assertEquals("all", AssistantTools.parse(tool("historical", "lookup_exams", """{"term":"previous"}"""), now).mode)
    }

    @Test fun freePeriodCalculationPreservesUnscheduledPracticeWarning() {
        val term = Term(2026, 1)
        val course = CourseSession("数学", weekday = 2, startPeriod = 3, endPeriod = 4, weeks = setOf(12))
        val practice = CourseSession("实习", weekday = 0, startPeriod = 0, endPeriod = 0, weeks = setOf(12))
        val schedule = ScheduleData(term, listOf(course), listOf(practice))
        val query = Query(listOf(Source.CLASSES), tomorrow, periods = 1..6, mode = "free_periods", modelSelected = true)
        val text = classText(schedule, TermInfo(listOf(term), term, 12), emptyList(), query, "", now)
        assertTrue(text.contains("1、2、5、6"))
        assertTrue(text.contains("未排定"))
        assertTrue(text.contains("考试、待办"))
    }

    @Test fun transportUsesNativeToolCallAndRealToolResultMessagesOnly() = runBlocking {
        var requests = 0
        val builder = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests++
            assertEquals(model.endpoint, request.url.toString())
            assertEquals("Bearer fake", request.header("Authorization"))
            assertNull(request.header("Cookie"))
            val buffer = Buffer()
            requireNotNull(request.body).writeTo(buffer)
            val body = buffer.readUtf8()
            val json = Json.parseToJsonElement(body).jsonObject
            assertTrue(body.contains("成绩分析"))
            assertFalse(body.contains(model.key))
            assertTrue(json.getValue("tools").jsonArray.isNotEmpty())
            val raw = if (requests == 1) """{"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"tool_calls":[{"id":"call_1","type":"function","function":{"name":"lookup_grades","arguments":"{}"}}]}}]}""" else {
                val messages = json.getValue("messages").jsonArray
                val output = messages.last().jsonObject
                assertEquals("tool", output.getValue("role").jsonPrimitive.content)
                assertEquals("call_1", output.getValue("tool_call_id").jsonPrimitive.content)
                assertTrue(output.getValue("content").jsonPrimitive.content.contains("均分 83"))
                assertTrue(output.getValue("content").jsonPrimitive.content.contains("R1"))
                buildJsonObject {
                    putJsonArray("choices") {
                        addJsonObject {
                            put("finish_reason", "stop")
                            putJsonObject("message") { put("content", conclusion("分析结果", "R1").content) }
                        }
                    }
                }.toString()
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(raw.toResponseBody()).build()
        }
        val engine = AssistantEngine(AssistantGateway(builder)) { query, _, _ ->
            assertEquals(listOf(Source.GRADES), query.sources)
            listOf(Fact(Source.GRADES, "均分 83"))
        }
        val answer = engine.ask("成绩分析", now, null, model) {}
        assertEquals("分析结果", answer.text)
        assertTrue(answer.synthesized)
        assertEquals(2, requests)
    }

    private fun facts(repo: JwRepository) = CampusFacts(repo, todos = { emptyList() }, edits = { emptyList() },
        card = { _, _ -> CardState(demo = true, balance = BigDecimal("86.50")) },
        power = { PowerUiState() }, parcels = { ParcelSummary(2, 1, listOf("示例驿站")) }, cachedSchedule = { null })

    @Test fun allPublicToolsReachActualDemoRepositoryReaders() = runBlocking {
        LocalSchool().use { school ->
            val auth = school.auth()
            auth.restore()
            auth.loginDemo()
            val reader = facts(JwRepository(CacheStore(temporary.newFolder()), auth))
            val names = AssistantTools.definitions.map { it.jsonObject.getValue("function").jsonObject.getValue("name").jsonPrimitive.content }
            assertEquals(Source.entries.filterNot { it.localOnly }.mapNotNull(AssistantTools::name).toSet(), names.toSet())
            for (name in names) {
                val args = if (name == "lookup_rooms") """{"date":"2026-12-22","start":1,"end":2}""" else "{}"
                val query = AssistantTools.parse(tool(name, name, args), now)
                val fact = reader.read(query, "按工具参数查询", now).single()
                assertEquals(query.sources.single(), fact.source)
                assertTrue("$name: ${fact.render()}", fact.available)
                assertTrue(fact.body.isNotBlank())
            }
        }
    }

    @Test fun semanticToolCallsFetchActualSchoolEndpointsWithAccountSessionAndScopedEvidence() = runBlocking {
        LocalSchool().use { school ->
            val paths = Collections.synchronizedList(mutableListOf<String>())
            school.query = { exchange ->
                paths += exchange.path
                assertTrue(exchange.request.getHeader("Cookie").orEmpty().contains("JSESSIONID=verified"))
                when {
                    exchange.path.contains("cxXskbcxIndex") -> exchange.reply(200,
                        """<select name="xnm"><option value="2026" selected>2026-2027</option></select>
                        <select name="xqm"><option value="3" selected>第一学期</option></select><input id="dqzc" value="12">""")
                    exchange.path.contains("cjcx") -> exchange.reply(200,
                        """{"totalResult":2,"items":[{"kcmc":"微积分","cj":"82","xf":"4","xnm":"2026","xqm":"3"},{"kcmc":"历史成绩","cj":"95","xf":"2","xnm":"2025","xqm":"12"}]}""", "application/json")
                    exchange.path.contains("kscx") -> exchange.reply(200,
                        """{"totalResult":1,"items":[{"kcmc":"物理","kssj":"2026-12-23 09:00-11:00","cdmc":"A101","xnm":"2026","xqm":"3"}]}""", "application/json")
                    else -> exchange.reply(404, "missing")
                }
            }
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, false)
            val reader = facts(JwRepository(CacheStore(temporary.newFolder()), auth))
            var round = 0
            val engine = AssistantEngine(Completion { _, request ->
                when (++round) {
                    1 -> calls(tool("g", "lookup_grades", """{"term":"current"}"""))
                    2 -> {
                        val body = request.messages.last().getValue("content").jsonPrimitive.content
                        assertTrue(body.contains("加权均分 82.0"))
                        assertFalse(body.contains("历史成绩"))
                        assertFalse(body.contains("JSESSIONID"))
                        calls(tool("e", "lookup_exams", """{"date":"2026-12-23","mode":"all"}"""))
                    }
                    else -> {
                        assertTrue(request.messages.last().getValue("content").jsonPrimitive.content.contains("A101"))
                        conclusion("本学期微积分82分；12月23日09:00在A101参加物理考试。", "R1", "R2")
                    }
                }
            }, reader::read)
            val answer = engine.ask("这段时间表现如何，接下来还要参加什么？", now, null, model) {}
            assertTrue(answer.synthesized)
            assertTrue(paths.any { it.contains("cjcx") })
            assertTrue(paths.any { it.contains("kscx") })
            assertTrue(answer.facts.all { it.available })
        }
    }
}
