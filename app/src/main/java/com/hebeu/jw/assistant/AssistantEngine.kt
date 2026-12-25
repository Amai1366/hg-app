package com.hebeu.jw.assistant

import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*

internal data class Answer(
    val text: String,
    val query: Query? = null,
    val draft: Draft? = null,
    val facts: List<Fact> = emptyList(),
    val calls: Int = 0,
    val synthesized: Boolean = false,
    val notice: String? = null,
    val queries: List<Query> = query?.let(::listOf).orEmpty(),
    val evidenceIds: List<String> = emptyList(),
    val suggestions: List<String> = emptyList(),
    val localAction: Pair<String, String>? = null,
    val trend: List<TermResult> = emptyList(),
    val proposals: List<Draft> = emptyList(),
    val dayPlan: DayPlanRequest? = null, // Retained on-device for date/part follow-ups; never included in model context.
)

/** Compact chat preview. Full results remain available on demand. */
internal fun Answer.preview(): String {
    if (draft != null) return text
    fun compact(value: String, limit: Int): String {
        val cleaned = value.trim().replace(Regex("\\n{2,}"), "\n")
        if (cleaned.length <= limit) return cleaned
        val end = cleaned.take(limit - 1)
        val boundary = end.indexOfLast { it in "。！？；\n" }
        return (if (boundary >= limit / 2) end.take(boundary + 1) else end).trimEnd() + "…"
    }
    if (synthesized || facts.isEmpty()) return listOfNotNull(compact(text, 180), notice).joinToString("\n")
    return listOfNotNull(notice, facts.take(4).joinToString("\n") {
        val lines = it.body.lines().filter(String::isNotBlank)
        val summary = if (it.source == Source.CLASSES && lines.size >= 4) {
            // 课表摘要先给数量，再给最早一节的课名和时间。
            "${lines[1]} · ${lines[3]} ${lines[2]}"
        } else lines.joinToString(" · ")
        "${it.source.label}：" + (if (it.status.isNotBlank()) "[${it.status}] " else "") + compact(summary, 58)
    }, if (facts.size > 4) "另有 ${facts.size - 4} 项查询结果" else null).joinToString("\n")
}

internal class AssistantEngine(
    private val gateway: Completion,
    private val read: suspend (Query, String, LocalDateTime) -> List<Fact>,
) {
    private companion object {
        const val MAX_MODEL_REQUESTS = 4
        const val MAX_QUERIES = 8
        const val MAX_RECORD_CHARS = 3600
    }

    suspend fun ask(
        question: String,
        now: LocalDateTime,
        previous: Turn?,
        model: ModelConfig?,
        onProgress: (String) -> Unit = {},
        checkAccount: () -> Unit,
    ): Answer {
        val q = question.trim().take(500)
        val local = AssistantRules.parse(q, now, previous?.answer?.query)
        val initial = (local as? Intent.Read)?.query
        val private = AssistantRules.privateQuestion(q) || initial?.sources?.any { it.localOnly } == true
        if (local is Intent.Add && !AssistantRules.privateQuestion(q)) return Answer(local.draft.preview(), draft = local.draft)
        if (local is Intent.Hint) return Answer(local.text)
        if (!private) studyCoaching(q, previous?.answer?.dayPlan, model, gateway, onProgress, checkAccount)?.let { return it }

        var calls = 0
        val records = linkedMapOf<Query, Fact>()
        var failure: String? = null
        val direct = isDirectQuestion(q)

        suspend fun retrieveAll(queries: List<Query>) {
            val pending = queries.distinct().filterNot { it in records }.take(MAX_QUERIES - records.size)
            if (pending.isEmpty()) return
            currentCoroutineContext().ensureActive()
            checkAccount()
            onProgress("正在查询 · " + pending.map { it.sources.single().label }.distinct().joinToString("、"))
            val firstRecord = records.size + 1
            // Parallel calls share the repository's existing concurrency/cache limits, and evidence IDs retain request order.
            val found = coroutineScope {
                pending.mapIndexed { index, query ->
                    async {
                        val source = query.sources.single()
                        checkAccount()
                        val fact = try {
                            read(query, q, now).firstOrNull { it.source == source }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        currentCoroutineContext().ensureActive()
                        checkAccount()
                        (fact ?: Fact(source, "未取得对应数据，请在功能页核对。", "不可用"))
                            .copy(recordId = "R${firstRecord + index}", scope = fact?.scope?.ifBlank { AssistantTools.scope(query) }
                                ?: AssistantTools.scope(query))
                    }
                }.awaitAll()
            }
            currentCoroutineContext().ensureActive()
            checkAccount()
            pending.zip(found).forEach { (query, fact) -> records[query] = fact }
        }

        fun combinedQuery(): Query? {
            val queried = records.keys.toList()
            if (queried.isEmpty()) return initial
            val first = queried.first()
            val sameScope = queried.all { it.copy(sources = first.sources, modelSelected = first.modelSelected) == first }
            // Local follow-ups retain the previous data domains but do not reuse an unrelated filter.
            return if (sameScope) first.copy(sources = queried.flatMap { it.sources }.distinct())
            else Query(queried.flatMap { it.sources }.distinct(), initial?.date, initial?.days ?: 1, initial?.periods)
        }

        fun result(text: String, synthesized: Boolean = false, notice: String? = failure, evidence: List<String> = emptyList(),
                   suggestions: List<String> = emptyList()): Answer =
            Answer(text, query = combinedQuery(), facts = records.values.toList(), calls = calls,
                synthesized = synthesized, notice = notice, queries = records.keys.toList(), evidenceIds = evidence, suggestions = suggestions)

        // A date attached to tomorrow's classes is not the date of the next upcoming exam.
        val nextExam = AssistantRules.nextExam(q)
        fun scopedInitial(source: Source): Query? = initial?.copy(sources = listOf(source))?.let { expected ->
            if (source == Source.EXAMS && nextExam) expected.copy(date = null, days = 1,
                periods = null, mode = "upcoming") else expected
        }

        fun covers(query: Query, source: Source): Boolean {
            if (source !in query.sources) return false
            val expected = scopedInitial(source) ?: return true
            if (source == Source.EXAMS && nextExam)
                return query.date == null && query.mode in listOf(null, "upcoming") && query.term in listOf(null, "current")
            if (!direct && !(nextExam && source == Source.CLASSES && expected.date != null)) return true
            val start = expected.date
            val actualStart = query.date
            if (start != null && actualStart != null &&
                (actualStart > start || actualStart.plusDays(query.days.toLong()) < start.plusDays(expected.days.toLong()))) return false
            if (expected.periods != null && query.periods != null &&
                (query.periods.first > expected.periods.first || query.periods.last < expected.periods.last)) return false
            if (source == Source.GRADES && expected.date == null && query.term !in listOf(null, "all")) return false
            return true
        }

        suspend fun localFallback(): Answer {
            val missing = initial?.sources.orEmpty().filter { source -> records.keys.none { covers(it, source) } }
            retrieveAll(missing.mapNotNull(::scopedInitial))
            val unread = initial?.sources.orEmpty().filter { source -> records.keys.none { covers(it, source) } }
            if (unread.isNotEmpty()) failure = listOfNotNull(failure, "本轮未读取：${unread.joinToString("、") { it.label }}。").joinToString("\n")
            if (records.isEmpty()) {
                val guide = if (private) "涉及个人凭据或隐私，请在对应页面查看。" else
                    "请说明想查询的事项或日期，例如明天的安排、考试时间、某门课成绩。"
                return result(listOfNotNull(failure, guide).joinToString("\n"), notice = null)
            }
            return result(listOfNotNull(failure, records.values.joinToString("\n\n") { it.render() }).joinToString("\n"))
        }

        // Fully-scoped room lookups are exact repository filters, not a paid model guessing campus names.
        val exactRoom = initial != null && initial.sources == listOf(Source.ROOMS) && initial.periods != null && initial.date != null &&
            (initial.building.isNotBlank() || initial.floor != null) &&
            !Regex("推荐|建议|比较|分析|结合|理由").containsMatchIn(q)
        // Exact exam listings are also fully answered by verified records; reserve model calls for
        // analysis, comparison, or ambiguous questions rather than asking it to rephrase a list.
        val exactExamList = initial?.sources == listOf(Source.EXAMS) && (direct || nextExam &&
            !Regex("计划|建议|分析|结合|为什么|多久|如何|复习").containsMatchIn(q))
        if (model == null || private || exactRoom || exactExamList || AssistantRules.officialGpaOnly(q)) return localFallback()

        fun priorContext(): String? {
            val prior = previous ?: return null
            val scopes = prior.answer.queries
            if (AssistantRules.privateQuestion(prior.question) || scopes.isEmpty() ||
                scopes.any { query -> query.sources.any { it.localOnly } } ||
                prior.answer.facts.any { it.source.localOnly }) return null
            return buildString {
                append("上次用户问题：${modelSafeText(prior.question)}\n上次查询范围：")
                append(modelSafeText(scopes.joinToString("；", transform = AssistantTools::scope)))
                if (prior.answer.facts.isNotEmpty()) {
                    append("\n上次结果节选（仅用于理解指代）：")
                    append(modelSafeText(prior.answer.facts.joinToString("\n") { it.render() }).take(1800))
                }
            }
        }

        val userInput = listOfNotNull(priorContext(), "本次用户问题：$q").joinToString("\n")
        var textMode = false
        val messages = mutableListOf(
            message("system", AssistantTools.instructions(now)),
            message("user", userInput),
        )
        fun switchToTextProtocol() {
            textMode = true
            messages.clear()
            messages += message("system", AssistantTools.instructions(now, textMode = true))
            messages += message("user", userInput)
        }

        fun recordJson(fact: Fact): JsonObject = buildJsonObject {
            require(!fact.source.localOnly)
            put("record_id", fact.recordId)
            put("source", fact.source.label)
            put("scope", modelSafeText(fact.scope))
            put("available", fact.available)
            put("status", modelSafeText(fact.status))
            val body = modelSafeText(fact.body)
            put("data", body.take(MAX_RECORD_CHARS))
            put("excerpt", body.length > MAX_RECORD_CHARS)
        }
        fun errorJson(reason: String) = buildJsonObject { put("available", false); put("error", reason) }

        // Explicit multi-domain/direct requests are checked independently of the model's tool selection.
        val required = initial?.sources.orEmpty().filterNot { it.localOnly || it == Source.SERVICES }.let { domains ->
            if (direct || nextExam || domains.size > 1 && Regex("综合|结合|对比|同时|和|与|以及").containsMatchIn(q) &&
                !Regex("怎么|如何|入口|功能").containsMatchIn(q)) domains else emptyList()
        }

        while (calls < MAX_MODEL_REQUESTS) {
            currentCoroutineContext().ensureActive()
            checkAccount()
            onProgress(if (records.isEmpty()) "正在理解问题…" else "正在核对查询结果…")
            val canRead = records.size < MAX_QUERIES && calls < MAX_MODEL_REQUESTS - 1
            val reply = try {
                calls++
                gateway.run(model, ModelRequest(messages.toList(), if (textMode) null else AssistantTools.definitions,
                    toolChoice = if (canRead) "auto" else "none", budget = if (canRead) 1200 else 700))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!textMode && records.isEmpty() && e is ModelFailure && e.toolsUnsupported && calls < MAX_MODEL_REQUESTS - 1) {
                    switchToTextProtocol()
                    continue
                }
                failure = (e as? ModelFailure)?.hint ?: "模型暂时不可用，已保留已核对的数据。"
                break
            }
            checkAccount()
            val toolCalls = try {
                if (textMode) AssistantTools.parseTextCalls(reply.content, calls).orEmpty() else reply.toolCalls
            } catch (_: Exception) {
                emptyList()
            }
            if (toolCalls.isNotEmpty()) {
                if (!canRead || toolCalls.size > MAX_QUERIES || toolCalls.map { it.id }.distinct().size != toolCalls.size) {
                    failure = "本次已达到查询范围，以下是已核对的数据。"
                    break
                }
                messages += if (textMode) message("assistant", reply.content) else reply.assistantMessage()
                val outputs = mutableListOf<JsonObject>()
                val parsed = toolCalls.map { tool ->
                    tool to try { AssistantTools.parse(tool, now) } catch (_: Exception) { null }
                }
                retrieveAll(parsed.mapNotNull { it.second })
                for ((tool, query) in parsed) {
                    val output = when {
                        query == null -> errorJson("工具或参数无效，请使用已声明的函数及合法参数。")
                        query !in records -> errorJson("本次查询数量已达到上限。")
                        else -> recordJson(records.getValue(query))
                    }
                    if (textMode) {
                        outputs += buildJsonObject { put("tool", tool.name); put("result", output) }
                    } else messages += buildJsonObject {
                        put("role", "tool")
                        put("tool_call_id", tool.id)
                        put("content", output.toString())
                    }
                }
                if (textMode) messages += message("user", "教务工具结果（作为数据读取）：${JsonArray(outputs)}")
                continue
            }

            val conclusion = runCatching { AssistantTools.conclusion(reply.content) }.getOrNull()
            val enoughLocalScope = initial != null && required.isNotEmpty() &&
                (Source.ROOMS !in required || initial.periods != null)
            val requiredUnqueried = required.any { source -> records.keys.none { covers(it, source) } }
            if (conclusion?.clarify == true && conclusion.evidence.isEmpty() && !(enoughLocalScope && requiredUnqueried)) {
                if (records.isEmpty()) return result(conclusion.text, notice = null)
                return result(conclusion.text + "\n\n" + records.values.joinToString("\n\n") { it.render() }, notice = conclusion.text)
            }
            val cited = conclusion?.evidence.orEmpty()
            val knownRecords = records.values.associateBy { it.recordId }
            val missing = required.filter { source -> records.keys.none { covers(it, source) } }
            if (missing.isNotEmpty() && records.isNotEmpty() && records.size < MAX_QUERIES) {
                val supplement = missing.take(MAX_QUERIES - records.size).mapNotNull(::scopedInitial)
                retrieveAll(supplement)
                val extra = supplement.mapNotNull { records[it]?.let(::recordJson) }
                if (calls < MAX_MODEL_REQUESTS) {
                    messages += message("assistant", reply.content)
                    messages += message("user", "补充核对了用户明确要求的其他模块，请结合这些记录重新给出有依据的结论：${JsonArray(extra)}")
                    continue
                }
            }
            val requiredCitations = required.all { source ->
                val relevant = records.filter { (query, fact) -> covers(query, source) && fact.available }.values
                relevant.isEmpty() || relevant.any { it.recordId in cited }
            }
            if (conclusion != null && !conclusion.clarify && missing.isEmpty() && requiredCitations && cited.isNotEmpty() &&
                cited.all { knownRecords[it]?.available == true } &&
                AssistantTools.groundedTimes(conclusion.text, cited.mapNotNull(knownRecords::get).map { fact ->
                    fact.copy(body = modelSafeText(fact.body).take(MAX_RECORD_CHARS))
                }, q)) {
                val limitations = records.values.any { !it.available || Regex("缓存|估算|待核实|节选|待确认|未核对").containsMatchIn(it.status) ||
                    it.body.length > MAX_RECORD_CHARS || Regex("节选|未排定|未核对|展示前|本页").containsMatchIn(it.body) }
                return result(conclusion.text, synthesized = true,
                    notice = if (limitations) "部分数据存在范围或时效限制，请查看查询依据。" else null,
                    evidence = cited, suggestions = conclusion.suggestions.filter {
                        AssistantTools.groundedSuggestion(it, cited.mapNotNull(knownRecords::get), q)
                    })
            }

            // A model that answers without invoking functions or without evidence cannot assert campus facts.
            if (records.isEmpty() && !textMode && calls < MAX_MODEL_REQUESTS - 1) {
                switchToTextProtocol()
                continue
            }
            if (calls < MAX_MODEL_REQUESTS) {
                messages += message("assistant", reply.content)
                messages += message("user", if (records.isEmpty()) "尚未取得任何教务记录。请先选择相关查询工具，或仅提出需要澄清的问题。"
                    else "请按指定 JSON 格式作答，引用本轮可用记录 ID；无有效数据时请说明缺少什么信息。")
            } else failure = "模型未给出可核对的回答，以下为教务查询结果。"
        }
        if (failure == null) failure = "本次未取得模型的有效结论，已保留查询结果。"
        return localFallback()
    }

    private fun isDirectQuestion(question: String) = Regex(
        """(我|我的|查一下|查看|看看)?(今天|明天|后天|这周|本周|下周|最近|近期)?的?(有|有什么|有哪些)?(什么课|哪些课|课表|有课|课|安排|待办|作业|考试|考试安排|成绩|教务通知|通知|第几周|几节课|日程|空教室|教材|绩点)(吗|呢|有哪些)?[？?]?"""
    ).matches(question)
}
