package com.hebeu.jw.assistant

import com.hebeu.jw.data.model.SCHOOL_ZONE
import java.time.LocalDateTime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class Turn(val question: String, val answer: Answer)
internal data class AssistantState(
    val desk: StudyDesk = StudyDesk(),
    val thread: String = java.util.UUID.randomUUID().toString(),
    val deskError: String? = null,
    val turns: List<Turn> = emptyList(),
    val busy: Boolean = false,
    val activity: String? = null,
    val demo: Boolean = false,
    val endpoint: String = "",
    val model: String = "",
    val settingsMessage: String? = null,
    val modelCheck: ModelCheck? = null,
    val checkingModel: Boolean = false,
    val pending: Draft? = null,
)

/** Main-thread, in-memory conversation. Account changes invalidate requests and confirmations. */
internal class AssistantController(
    private val scope: CoroutineScope,
    private val store: ModelStore,
    private val facts: CampusFacts,
    private val isCurrent: (String, Boolean) -> Boolean,
    private val commit: (Draft, MakeupContext?) -> String?,
    private val allowLocalWrite: () -> Boolean = { true },
) {
    private val gateway = AssistantGateway()
    private val engine = AssistantEngine(gateway, facts::read)
    private val mutable = MutableStateFlow(AssistantState())
    val state = mutable.asStateFlow()
    private var account: String? = null
    private var config: ModelConfig? = null
    private var context: MakeupContext? = null
    private var job: Job? = null

    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val deskWrites = Mutex()
    private var deskGeneration = 0L
    private fun slot(owner: String, demo: Boolean) = "$demo:$owner"

    fun updateDesk(next: StudyDesk) {
        if (!allowLocalWrite()) return
        val owner = account ?: return
        if (!valid() || state.value.busy) return
        persist(next,owner)
    }

    private fun persist(next: StudyDesk, owner: String) {
        if (next == state.value.desk) return
        val key = slot(owner,state.value.demo)
        mutable.value = state.value.copy(desk=next,deskError=null)
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val ok = deskWrites.withLock { withContext(disk) { runCatching { store.saveDesk(key,next) }.getOrDefault(false) } }
            if (!ok && valid() && owner==account && state.value.desk === next)
                mutable.value = state.value.copy(deskError="加密保存失败，本次更改仅在内存中生效。")
        }
    }

    /** Restore is disk-first, and must not overtake an earlier ordinary desk save. */
    suspend fun restoreDesk(owner: String, demo: Boolean, merge: (StudyDesk) -> StudyDesk) {
        val generation = deskGeneration
        fun current() = generation == deskGeneration && account == owner && state.value.demo == demo && valid()
        check(current() && !state.value.busy)
        val next = merge(state.value.desk)
        mutable.value = state.value.copy(busy = true, activity = null)
        try {
            deskWrites.withLock {
                check(current())
                val saved = withContext(disk) { store.commitDeskRestore(slot(owner, demo), next) }
                check(saved && current())
                mutable.value = state.value.copy(desk = next, deskError = null)
            }
        } finally {
            if (current()) mutable.value = state.value.copy(busy = false)
        }
    }

    fun switchThread(log: ThreadLog? = null) {
        if (!valid() || state.value.busy || state.value.pending != null) return
        if (log != null && log !in state.value.desk.history) return
        context = null
        mutable.value = state.value.copy(thread=log?.id ?: java.util.UUID.randomUUID().toString(),
            turns=log?.lines.orEmpty().map { it.restore() })
    }

    private fun rememberTurns() {
        val current = state.value
        persist(current.desk.record(current.thread,current.turns),account ?: return)
    }

    fun batch(drafts: List<Draft>): String {
        if (!allowLocalWrite()) return "正在恢复备份，请稍后再修改。"
        if (!valid() || state.value.busy || state.value.pending != null || drafts.size !in 1..12) return "请返回当前会话重试。"
        val now = LocalDateTime.now(SCHOOL_ZONE)
        for (draft in drafts) {
            if (draft.periods != null) return "此处仅支持待办。"
            draft.validate(now)?.let { return it }
        }
        val errors = drafts.mapNotNull { draft -> commit(draft,null)?.let { "${draft.title} · $it" } }
        return "已保存 ${drafts.size-errors.size} 项" + if (errors.isEmpty()) "，可在作业待办中查看。" else "\n"+errors.joinToString("\n")
    }

    fun conflicts(draft: Draft) = facts.conflicts(draft,null)

    fun attach(owner: String?, demo: Boolean) {
        job?.cancel()
        deskGeneration++
        account = owner
        config = null
        context = null
        mutable.value = AssistantState(demo = demo)
        if (owner != null) operate {
            val loaded = deskWrites.withLock { withContext(disk) { runCatching { store.desk(slot(owner,demo)) } } }
            if (valid()) mutable.value = state.value.copy(desk=loaded.getOrDefault(StudyDesk()),
                deskError=if (loaded.isFailure) "本机学习数据读取失败。" else null)
            if (!demo) publishConfig(withContext(Dispatchers.IO) { store.load(owner) })
        }
    }

    private fun valid() = account?.let { isCurrent(it, state.value.demo) } == true
    private fun publishConfig(record: StoredModel?) {
        config = record?.config
        mutable.value = state.value.copy(endpoint = config?.endpoint.orEmpty(), model = config?.model.orEmpty(),
            modelCheck = record?.check, checkingModel = false)
    }

    /** Never reuse a saved credential for a different URL. UI never receives the saved key. */
    fun saveModel(endpoint: String, model: String, inputKey: String) {
        val saved = config
        val key = inputKey.ifBlank { saved?.takeIf { it.endpoint == endpoint }?.key.orEmpty() }
        val next = ModelConfig(endpoint, model, key)
        if (!next.valid()) {
            mutable.value = state.value.copy(settingsMessage = "请检查完整 HTTPS 聊天接口、模型 ID 和密钥；更换地址时必须重新输入密钥。")
            return
        }
        if (saved != null && saved.endpoint == endpoint && saved.model == model && saved.key == key) {
            mutable.value = state.value.copy(settingsMessage = "配置没有变化。")
            return
        }
        configure(next)
    }

    /** This path is only called by the settings confirmation dialog, never on save, attach or resume. */
    fun checkSavedModel() {
        val owner = account ?: return
        val target = config ?: return
        if (state.value.demo || state.value.pending != null) return
        operate {
            mutable.value = state.value.copy(checkingModel = true)
            try {
                val check = ModelCheck(gateway.checkModel(target), System.currentTimeMillis())
                currentCoroutineContext().ensureActive()
                if (owner != account || !valid() || config !== target) return@operate
                val persisted = withContext(Dispatchers.IO) { store.recordCheck(owner, target, check) }
                if (owner == account && valid() && config === target) {
                    mutable.value = state.value.copy(modelCheck = check,
                        settingsMessage = if (persisted) null else "本次结果仅在当前会话显示，未能安全保存。")
                }
            } finally {
                if (owner == account && config === target) mutable.value = state.value.copy(checkingModel = false)
            }
        }
    }

    fun configure(next: ModelConfig?) {
        val owner = account ?: return
        if (state.value.demo || state.value.pending != null) return
        operate {
            val saved = withContext(Dispatchers.IO) { store.save(owner, next) }
            if (saved) publishConfig(next?.let { StoredModel(it) })
            mutable.value = state.value.copy(settingsMessage = when {
                !saved -> "安全存储失败，请检查设备后重试。"
                next == null -> "已删除配置，仅使用本机查询。"
                else -> "配置已保存。保存不会测试连接，请点「测试连接」核对模型是否可用。"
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

    fun ask(raw: String, online: Boolean = false) {
        if (!allowLocalWrite()) return
        val question = raw.trim().take(500)
        if (question.isBlank() || state.value.pending != null) return
        operate {
            val now = LocalDateTime.now(SCHOOL_ZONE)
            val previous = state.value.turns.lastOrNull()
            val answer = try {
                val desk = state.value.desk
                val memory = question.removePrefix("请").removePrefix("帮我").removePrefix("记住").trimStart('：',' ',':')
                val result = when {
                    Regex("^(请)?(帮我)?记住").containsMatchIn(question) -> {
                        val next = listOf(desk.memory,memory).filter(String::isNotBlank).distinct().joinToString("\n")
                        if (memory.isBlank() || next.length>500 || AssistantRules.privateQuestion(memory))
                            Answer("请填写不含敏感信息的学习偏好，记忆总计最多 500 字。")
                        else {
                            persist(desk.copy(memory=next),account ?: return@operate)
                            Answer("已加入本机学习记忆，可在「工具 → 记忆与伙伴」修改或删除。")
                        }
                    }
                    question in listOf("我的记忆","你记住了什么","我的偏好") -> Answer(desk.memory.ifBlank { "还没有学习记忆。" })
                    question.startsWith("查课件") -> {
                        val keyword = question.removePrefix("查课件").trim()
                        val text = desk.notes.mapNotNull { note ->
                            val hit = note.sentences().firstOrNull { keyword in it || keyword in note.title ||
                                note.binding?.course?.name?.contains(keyword) == true }
                            hit?.let { "${note.title} · ${it.take(250)}" }
                        }.joinToString("\n")
                        Answer(text.ifBlank { "本机课件没有匹配段落，可在工具中导入笔记。" })
                    }
                    else -> facts.localAnswer(question, now, previous?.answer?.dayPlan, desk.memory) { phase ->
                        if (valid()) mutable.value = state.value.copy(activity = phase)
                    } ?: engine.ask(question, now, previous, config.takeIf { online }, onProgress = { phase ->
                        if (valid()) mutable.value = state.value.copy(activity = phase)
                    }) {
                        if (!valid()) throw CancellationException("账号已变更")
                    }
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
            if (valid() && answer.draft == null) rememberTurns()
        }
    }

    fun confirm(draft: Draft, save: Boolean) {
        if (save && !allowLocalWrite()) return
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
        rememberTurns()
    }

    fun clear() {
        if (state.value.busy) return
        context = null
        updateDesk(state.value.desk.copy(history=state.value.desk.history.filterNot { it.id==state.value.thread }))
        mutable.value = state.value.copy(turns = emptyList(), pending = null,thread=java.util.UUID.randomUUID().toString())
    }

    fun cancelQuery() {
        if (!state.value.busy || state.value.activity == null) return
        job?.cancel()
        mutable.value = state.value.copy(busy = false, activity = null)
    }
}
