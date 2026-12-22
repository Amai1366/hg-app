package com.hebeu.jw.assistant

import com.hebeu.jw.data.model.SCHOOL_ZONE
import java.time.LocalDateTime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class Turn(val question: String, val answer: Answer)
internal data class AssistantState(
    val turns: List<Turn> = emptyList(),
    val busy: Boolean = false,
    val activity: String? = null,
    val demo: Boolean = false,
    val endpoint: String = "",
    val model: String = "",
    val settingsMessage: String? = null,
    val pending: Draft? = null,
)

/** Main-thread, in-memory conversation. Account changes invalidate requests and confirmations. */
internal class AssistantController(
    private val scope: CoroutineScope,
    private val store: ModelStore,
    private val facts: CampusFacts,
    private val isCurrent: (String, Boolean) -> Boolean,
    private val commit: (Draft, MakeupContext?) -> String?,
) {
    private val engine = AssistantEngine(AssistantGateway(), facts::read)
    private val mutable = MutableStateFlow(AssistantState())
    val state = mutable.asStateFlow()
    private var account: String? = null
    private var config: ModelConfig? = null
    private var context: MakeupContext? = null
    private var job: Job? = null

    fun attach(owner: String?, demo: Boolean) {
        job?.cancel()
        account = owner
        config = null
        context = null
        mutable.value = AssistantState(demo = demo)
        if (owner != null && !demo) operate { publishConfig(withContext(Dispatchers.IO) { store.load(owner) }) }
    }

    private fun valid() = account?.let { isCurrent(it, state.value.demo) } == true
    private fun publishConfig(next: ModelConfig?) {
        config = next
        mutable.value = state.value.copy(endpoint = next?.endpoint.orEmpty(), model = next?.model.orEmpty())
    }

    fun configure(next: ModelConfig?) {
        val owner = account ?: return
        if (state.value.demo || state.value.pending != null) return
        operate {
            val saved = withContext(Dispatchers.IO) { store.save(owner, next) }
            if (saved) publishConfig(next)
            mutable.value = state.value.copy(settingsMessage = when {
                !saved -> "安全存储失败，请检查设备后重试。"
                next == null -> "已删除配置，仅使用本机查询。"
                else -> "已启用模型，可主动查询教务数据并核对回答。"
            })
        }
    }

    private fun operate(block: suspend () -> Unit) {
        if (!valid() || state.value.busy) return
        mutable.value = state.value.copy(busy = true, activity = null, settingsMessage = null)
        job = scope.launch {
            try {
                block()
            } finally {
                if (isActive) mutable.value = state.value.copy(busy = false, activity = null)
            }
        }
    }

    fun ask(raw: String) {
        val question = raw.trim().take(500)
        if (question.isBlank() || state.value.pending != null) return
        operate {
            val now = LocalDateTime.now(SCHOOL_ZONE)
            val previous = state.value.turns.lastOrNull()
            val answer = try {
                val result = engine.ask(question, now, previous, config, onProgress = { phase ->
                    if (valid()) mutable.value = state.value.copy(activity = phase)
                }) {
                    if (!valid()) throw CancellationException("账号已变更")
                }
                val draft = result.draft
                context = if (draft?.periods != null) facts.makeup(draft, now.toLocalDate()) else null
                when {
                    draft == null -> result
                    draft.periods != null && context == null -> Answer("无法核对本学期课表，暂未添加。")
                    else -> result.copy(text = result.text + facts.conflicts(draft, context))
                }
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                Answer("查询已中止，请重新提问。")
            } catch (_: IllegalArgumentException) {
                Answer("请检查日期、节次和当前学期范围。")
            } catch (_: Exception) {
                Answer("暂时无法读取，请稍后重试。")
            }
            currentCoroutineContext().ensureActive()
            if (valid()) mutable.value = state.value.copy(
                turns = (state.value.turns + Turn(question, answer)).takeLast(10),
                pending = answer.draft,
            )
        }
    }

    fun confirm(draft: Draft, save: Boolean) {
        if (draft !== state.value.pending || !valid() || state.value.busy) return
        val turns = state.value.turns
        val ctx = context
        context = null
        mutable.value = state.value.copy(pending = null)
        val now = LocalDateTime.now(SCHOOL_ZONE)
        val error = when {
            !save -> "已取消，未写入。"
            draft.periods != null && (ctx == null || ctx.today != now.toLocalDate()) -> "日期已变化，请重新添加。"
            else -> draft.validate(now) ?: commit(draft, ctx)
        }
        val answer = turns.last().answer.copy(
            text = error ?: "已添加到${draft.destination.label} · ${draft.title}",
            draft = null,
            query = if (error == null) Query(listOf(draft.destination), draft.date) else null,
            queries = if (error == null) listOf(Query(listOf(draft.destination), draft.date)) else emptyList(),
        )
        mutable.value = state.value.copy(turns = turns.dropLast(1) + turns.last().copy(answer = answer))
    }

    fun clear() {
        if (state.value.busy) return
        context = null
        mutable.value = state.value.copy(turns = emptyList(), pending = null)
    }

    fun cancelQuery() {
        if (!state.value.busy || state.value.activity == null) return
        job?.cancel()
        mutable.value = state.value.copy(busy = false, activity = null)
    }
}
