package com.hebeu.jw.ui

import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hebeu.jw.AppContainer
import com.hebeu.jw.assistant.AssistantController
import com.hebeu.jw.assistant.CampusFacts
import com.hebeu.jw.assistant.Draft
import com.hebeu.jw.assistant.MakeupContext
import com.hebeu.jw.card.CardController
import com.hebeu.jw.data.FunctionCatalog
import com.hebeu.jw.data.HomeLayout
import com.hebeu.jw.data.HomeLayoutStore
import com.hebeu.jw.data.model.AcademicProgress
import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.EvaluationItem
import com.hebeu.jw.data.model.FreeRoom
import com.hebeu.jw.data.model.LoadResult
import com.hebeu.jw.data.model.MenuItem
import com.hebeu.jw.data.model.NoticeItem
import com.hebeu.jw.data.model.ProfileField
import com.hebeu.jw.data.model.RoomFormOptions
import com.hebeu.jw.data.model.RoomQuery
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.SelectedCourse
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.model.TermInfo
import com.hebeu.jw.data.model.estimatedTeachingWeek
import com.hebeu.jw.data.model.advanceTeachingWeek
import com.hebeu.jw.data.model.todayWeekday
import com.hebeu.jw.data.model.weekMonday
import com.hebeu.jw.data.repo.AuthState
import com.hebeu.jw.data.repo.DiagItem
import com.hebeu.jw.data.repo.RefreshInterval
import com.hebeu.jw.data.repo.schoolDate
import com.hebeu.jw.notify.ScheduleSnapshotStore
import com.hebeu.jw.parcel.ParcelSummary
import com.hebeu.jw.power.PowerUiState
import com.hebeu.jw.schedule.Occurrence
import com.hebeu.jw.schedule.ScheduleEdit
import com.hebeu.jw.schedule.ScheduleResolver
import com.hebeu.jw.todo.TodoItem
import com.hebeu.jw.widget.TimetableWidgetProvider
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.repository
    private val auth = container.auth

    val authState: StateFlow<AuthState> = auth.state
    internal val prefs get() = container.prefs
    internal val card = CardController(viewModelScope, container.cardStorage)
    val power: StateFlow<PowerUiState> get() = container.power.state
    internal val powerController get() = container.power

    fun cacheInfoAsync(onResult: (Int, Long) -> Unit) {
        viewModelScope.launch {
            val info = cacheInfo()
            onResult(info.first, info.second)
        }
    }

    // ------------------------------------------------------------------ 个人内容：布局 / 待办 / 调课 / 快递摘要

    private val _layout = MutableStateFlow(HomeLayoutStore.load(container.prefs))
    val layout: StateFlow<HomeLayout> = _layout.asStateFlow()

    fun saveLayout(layout: HomeLayout) {
        val clean = HomeLayoutStore.sanitize(layout)
        HomeLayoutStore.save(container.prefs, clean)
        _layout.value = clean
    }

    fun resetLayout() = saveLayout(HomeLayoutStore.reset())

    private val _todos = MutableStateFlow<List<TodoItem>>(emptyList())
    val todos: StateFlow<List<TodoItem>> = _todos.asStateFlow()
    private val _todoPrefill = MutableStateFlow<String?>(null)
    val todoPrefill: StateFlow<String?> = _todoPrefill.asStateFlow()

    /** 打开「记作业」时带入的课程名；从今日 / 学习页进入时清空。 */
    private val _todoPrefillHomework = MutableStateFlow(false)
    val todoPrefillHomework = _todoPrefillHomework.asStateFlow()
    fun requestNewTodo(courseName: String? = null, homework: Boolean = courseName != null) {
        _todoPrefillHomework.value = homework
        _todoPrefill.value = courseName?.takeIf { it.isNotBlank() }
    }

    fun clearTodoPrefill() {
        _todoPrefillHomework.value = false
        _todoPrefill.value = null
    }
    private val _scheduleEdits = MutableStateFlow<List<ScheduleEdit>>(emptyList())
    val scheduleEdits: StateFlow<List<ScheduleEdit>> = _scheduleEdits.asStateFlow()
    private val _parcelSummary = MutableStateFlow(ParcelSummary())
    val parcelSummary: StateFlow<ParcelSummary> = _parcelSummary.asStateFlow()
    private var boundAccount: String? = null
    private var boundDemo = false
    private var bindingGeneration = 0L

    internal val assistant = AssistantController(
        viewModelScope, container.models,
        CampusFacts(repo, { todos.value }, { scheduleEdits.value },
            card = { day, history ->
                if (!card.state.value.hidden && card.state.value.connected) {
                    if (history) card.history(day) else card.balance()
                    kotlinx.coroutines.withTimeoutOrNull(15_000) {
                        card.state.first { if (history) !it.historyLoading else !it.balanceLoading }
                    }
                }
                card.state.value
            },
            power = {
                container.power.autoRefresh()
                kotlinx.coroutines.withTimeoutOrNull(15_000) { power.first { !it.syncing } }
                power.value
            },
            parcels = { if (boundDemo) container.parcels.demoSummary() else container.parcels.localSummary() },
            cachedSchedule = {
                scheduleSnapshot?.takeIf { it.term == home.value.term }?.let {
                    MakeupContext(it, home.value.currentWeek, schoolDate(System.currentTimeMillis()))
                }
            },
        ),
        isCurrent = { owner, demo ->
            val user = authState.value as? AuthState.LoggedIn
            user?.username == owner && user.demo == demo && owner == boundAccount && boundDemo == demo
        },
        commit = ::commitDraft,
    )

    private fun commitDraft(draft: Draft, context: MakeupContext?): String? {
        val periods = draft.periods
        if (periods == null) {
            if (todos.value.any { !it.done && it.title == draft.title && it.dueAt == draft.dueAt }) return "已有相同待办，未重复添加。"
            val kind = if (draft.homework) TodoItem.KIND_HOMEWORK else TodoItem.KIND_TODO
            return if (addTodo(draft.title, kind = kind, dueAt = draft.dueAt)) null else "保存待办失败。"
        }
        val ctx = context ?: return "未加载当前学期课表。"
        val date = draft.date ?: return "请指定补课日期。"
        val existing = ScheduleResolver.occurrencesOn(ctx.schedule, date, ctx.week, ctx.today, scheduleEdits.value)
        if (existing.any { it.name == draft.title && it.startPeriod == periods.first && it.endPeriod == periods.last }) {
            return "该时段已有同名课程，未重复添加。"
        }
        return saveMakeup(ctx.schedule, ctx.week, ctx.today, draft.title, "", draft.room, date, periods.first, periods.last)
    }

    private fun bindAccount(account: String?, demo: Boolean) {
        if (boundAccount == account && boundDemo == demo) return
        bindingGeneration++
        _parcelSummary.value = ParcelSummary()
        boundAccount = account
        boundDemo = demo
        assistant.attach(account, demo)
        if (account == null) {
            _todos.value = emptyList()
            _scheduleEdits.value = emptyList()
            _parcelSummary.value = ParcelSummary()
            container.power.attach(null)
            recomputeEffective()
            return
        }
        container.todos.seedDemoIfNeeded(account)
        _todos.value = container.todos.load(account)
        _scheduleEdits.value = container.scheduleEdits.load(account)
        container.power.attach(account, demo)
        refreshParcelSummary()
        recomputeEffective()
        updateHomeClock()
    }

    fun refreshParcelSummary() {
        val account = authState.value as? AuthState.LoggedIn ?: return
        if (account.demo) {
            _parcelSummary.value = container.parcels.demoSummary()
            return
        }
        val generation = bindingGeneration
        launchAccount {
            val summary = try { container.parcels.localSummary() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { return@launchAccount }
            if (generation == bindingGeneration && boundAccount == account.username && authState.value == account) {
                _parcelSummary.value = summary
            }
        }
    }

    fun addTodo(
        title: String,
        note: String = "",
        kind: String = TodoItem.KIND_TODO,
        courseName: String = "",
        dueAt: Long? = null,
        remindMinutes: Int? = null,
    ): Boolean {
        boundAccount ?: return false
        val clean = title.trim()
        if (clean.isEmpty()) return false
        val now = System.currentTimeMillis()
        val item = TodoItem(
            id = container.todos.newId(), title = clean.take(80), note = note.trim().take(500), kind = kind,
            courseName = courseName.trim().take(60), dueAt = dueAt, createdAt = now, updatedAt = now, remindMinutes = remindMinutes,
        )
        saveTodos(_todos.value + item)
        return true
    }

    fun updateTodo(item: TodoItem) {
        saveTodos(_todos.value.map { if (it.id == item.id) item.copy(updatedAt = System.currentTimeMillis()) else it })
    }

    fun toggleTodo(id: String) {
        val now = System.currentTimeMillis()
        saveTodos(_todos.value.map {
            if (it.id != id) it else it.copy(done = !it.done, doneAt = if (it.done) null else now, updatedAt = now)
        })
    }

    fun deleteTodo(id: String) {
        saveTodos(_todos.value.filterNot { it.id == id })
    }

    private fun saveTodos(items: List<TodoItem>) {
        val account = boundAccount ?: return
        container.todos.save(account, items)
        _todos.value = items
    }

    // ------------------------------------------------------------------ 课表本地调整

    private fun newEditId(): String = "edit-" + java.util.UUID.randomUUID().toString().take(12)

    fun moveOccurrence(occ: Occurrence, newDate: LocalDate, newStart: Int, newEnd: Int, room: String? = null): String? {
        boundAccount ?: return "未登录"
        val term = _timetable.value.term ?: return "课表未加载"
        val schedule = _timetable.value.schedule ?: return "课表未加载"
        ScheduleResolver.validate(schedule, _timetable.value.currentWeek, _timetable.value.date, newDate, newStart, newEnd)
            ?.let { return it }
        val now = System.currentTimeMillis()
        val existing = _scheduleEdits.value
        val next = if (occ.source == Occurrence.SOURCE_MAKEUP && occ.editId != null) {
            existing.map {
                if (it.id == occ.editId) it.copy(
                    date = newDate.toEpochDay(), startPeriod = newStart, endPeriod = newEnd,
                    room = room ?: it.room, undone = false,
                ) else it
            }
        } else {
            val edit = ScheduleResolver.moveEdit(occ, newDate, newStart, newEnd, room, now, newEditId()).copy(termKey = term.key)
            existing.filterNot {
                !it.undone && it.termKey == term.key && it.op == ScheduleEdit.MOVE && it.sourceKey == occ.key
            } + edit
        }
        saveEdits(next)
        return null
    }

    fun cancelOccurrence(occ: Occurrence) {
        val term = _timetable.value.term ?: return
        val existing = _scheduleEdits.value
        val next = if (occ.source == Occurrence.SOURCE_MAKEUP && occ.editId != null) {
            existing.map { if (it.id == occ.editId) it.copy(undone = true) else it }
        } else {
            existing.filterNot {
                !it.undone && it.termKey == term.key && it.op == ScheduleEdit.CANCEL && it.sourceKey == occ.key
            } + ScheduleResolver.cancelEdit(occ, System.currentTimeMillis(), newEditId()).copy(termKey = term.key)
        }
        saveEdits(next)
    }

    fun addMakeup(name: String, teacher: String, room: String, date: LocalDate, start: Int, end: Int): String? {
        boundAccount ?: return "未登录"
        val state = _timetable.value
        val schedule = state.schedule?.takeIf { it.term == state.term } ?: return "课表未加载"
        return saveMakeup(schedule, state.currentWeek, state.date, name, teacher, room, date, start, end)
    }

    private fun saveMakeup(
        schedule: ScheduleData, week: Int?, today: LocalDate, name: String, teacher: String,
        room: String, date: LocalDate, start: Int, end: Int,
    ): String? {
        if (name.trim().isEmpty()) return "请填写课程名称"
        ScheduleResolver.validate(schedule, week, today, date, start, end)
            ?.let { return it }
        val edit = ScheduleResolver.addEdit(name.trim().take(60), teacher.trim().take(30), room.trim().take(40), date, start, end, System.currentTimeMillis(), newEditId())
            .copy(termKey = schedule.term.key)
        saveEdits(_scheduleEdits.value + edit)
        return null
    }

    fun undoEdit(id: String) {
        saveEdits(_scheduleEdits.value.map { if (it.id == id) it.copy(undone = true) else it })
    }

    fun restoreEdit(id: String) {
        val target = _scheduleEdits.value.firstOrNull { it.id == id } ?: return
        val next = _scheduleEdits.value.map { e ->
            val conflict = e.id != id && !e.undone && e.termKey == target.termKey &&
                ((e.op == ScheduleEdit.MOVE && target.op == ScheduleEdit.MOVE && e.sourceKey == target.sourceKey) ||
                    (e.op == ScheduleEdit.MOVE && target.op == ScheduleEdit.CANCEL && e.sourceKey == target.sourceKey) ||
                    (e.op == ScheduleEdit.CANCEL && target.op == ScheduleEdit.MOVE && e.sourceKey == target.sourceKey))
            when {
                e.id == id -> e.copy(undone = false)
                conflict -> e.copy(undone = true)
                else -> e
            }
        }
        saveEdits(next)
    }

    private fun saveEdits(next: List<ScheduleEdit>) {
        val account = boundAccount ?: return
        container.scheduleEdits.save(account, next)
        _scheduleEdits.value = next
        recomputeEffective()
        updateHomeClock()
        val schedule = scheduleSnapshot
        val state = _home.value
        if (schedule != null && schedule.term == state.term && state.currentWeek != null && (state.updatedAt > 0 || isDemo())) {
            saveCurrentSnapshot(schedule)
        }
    }

    private fun recomputeEffective() {
        _timetable.update { s ->
            val data = s.schedule
            val term = s.term
            if (data == null || term == null) return@update s.copy(effective = null, termEdits = emptyList())
            val monday = weekMonday(term, s.selectedWeek, s.currentWeek, s.date)
            val edits = _scheduleEdits.value.filter { it.termKey == term.key }
            s.copy(
                effective = ScheduleResolver.effectiveSchedule(data, s.selectedWeek, monday, edits),
                termEdits = edits,
            )
        }
    }

    private val _login = MutableStateFlow(LoginUiState())
    val login: StateFlow<LoginUiState> = _login.asStateFlow()
    val loginPhase = auth.phase
    val savedUsername: String get() = auth.savedUsername.orEmpty()
    val rememberDefault: Boolean get() = auth.rememberDefault
    private val _savedPassword = MutableStateFlow(false)
    val savedPassword: StateFlow<Boolean> = _savedPassword.asStateFlow()
    private var loginJob: Job? = null
    private var restoreJob: Job? = null
    private var accountUiJob = SupervisorJob(viewModelScope.coroutineContext[Job])

    fun enterDemo() {
        if (com.hebeu.jw.BuildConfig.BUILD_TYPE == "demo") auth.loginDemo()
    }

    fun login(username: String, password: String, captcha: String, remember: Boolean) = loginOperation {
        if (com.hebeu.jw.BuildConfig.BUILD_TYPE != "demo") {
            auth.login(username.trim(), password, captcha.trim().ifEmpty { null }, remember)
        }
    }

    fun confirmLogin() = loginOperation { auth.confirm() }
    fun switchAccount() = loginOperation { auth.switchAccount() }
    fun refreshCaptcha() = loginOperation { auth.refreshCaptcha() }
    fun cancelLogin() { loginJob?.cancel() }
    fun cancelRestore() {
        restoreJob?.cancel()
        auth.cancelRestore()
    }

    private fun loginOperation(operation: suspend () -> Unit) {
        if (_login.value.loading) return
        _login.value = LoginUiState(loading = true)
        loginJob = viewModelScope.launch {
            try {
                operation()
            } finally {
                _login.value = LoginUiState()
                _savedPassword.value = auth.hasSavedPassword
            }
        }
    }

    private fun launchAccount(block: suspend CoroutineScope.() -> Unit): Job =
        viewModelScope.launch(accountUiJob, block = block)

    private fun resetStates() {
        clearTodoPrefill()
        _home.value = HomeUiState()
        _timetable.value = TimetableUiState()
        _grades.value = GradesUiState()
        _exams.value = ExamsUiState()
        profileLoader.reset()
        progressLoader.reset()
        selectedCoursesLoader.reset()
        evaluationsLoader.reset()
        noticesLoader.reset()
        _rooms.value = RoomsUiState()
        _roomOptions.value = RoomFormOptions()
        roomOptionsLoaded = false
        _pendingNotice.value = null
        _pendingWeb.value = null
        _pendingList.value = null
        scheduleSnapshot = null
        selectedTerm = null
        lastHomePass = 0
        lastHomeDate = null
        termCheckedAt = 0
        menuCheckedAt = 0
        scheduleNeedsRefresh = false
        menuJob = null
        _diag.value = emptyList()
        generic.clear()
        genericJobs.clear()
        weekByTerm.clear()
    }

    // ------------------------------------------------------------------ 首页

    private val _home = MutableStateFlow(HomeUiState())
    val home: StateFlow<HomeUiState> = _home.asStateFlow()
    private var homeJob: Job? = null
    private var homeForced = false
    private var lastHomePass = 0L
    private var lastHomeDate: LocalDate? = null
    private var termCheckedAt = 0L
    private var scheduleSnapshot: ScheduleData? = null
    private var menuJob: Job? = null

    fun refreshVisibleHome(force: Boolean = false) {
        val state = _home.value
        val date = schoolDate(System.currentTimeMillis())
        val dateChanged = lastHomeDate?.let { it != date } == true
        lastHomeDate = date
        updateHomeClock()
        if (force || dateChanged || scheduleNeedsRefresh || !isFresh(lastHomePass, RefreshInterval.TIME_SENSITIVE) || state.loading) {
            refreshHome(force = force || dateChanged)
        }
    }

    fun refreshPower(force: Boolean = false) = container.power.autoRefresh(force)

    fun refreshHome(force: Boolean = false) {
        if (homeJob?.isActive == true && (!force || homeForced)) return
        homeJob?.cancel()
        homeForced = force
        val forceSchedule = force || scheduleNeedsRefresh
        scheduleNeedsRefresh = false
        lastHomePass = System.currentTimeMillis()
        container.power.autoRefresh(force)
        loadNotices(force)
        loadProfile()
        homeJob = launchAccount {
            _home.update { it.copy(refreshing = !it.loading) }
            try {
                val info = loadCurrentTerms(force)
                val term = info.current
                coroutineScope {
                    launch { publishSchedule(term, repo.getSchedule(term, forceSchedule)) }
                    launch { fetchExams(term, force) }
                }
            } finally {
                if (isActive) _home.update { it.copy(loading = false, refreshing = false) }
            }
        }
    }

    private suspend fun loadCurrentTerms(force: Boolean): TermInfo {
        val result = repo.getTerms(force) as? LoadResult.Ok
        val fallback = Term.heuristic()
        val info = result?.data ?: TermInfo(listOf(fallback), fallback, termEstimated = true)
        termCheckedAt = result?.updatedAt ?: 0
        _home.update {
            val same = it.term == info.current
            it.copy(
                term = info.current, termInfo = info, termWarning = result?.warning,
                loading = !same || it.loading,
                courseWarning = it.courseWarning.takeIf { same }, updatedAt = if (same) it.updatedAt else 0,
            )
        }
        updateHomeClock()
        return info
    }

    fun updateHomeClock() {
        val state = _home.value
        val term = state.term ?: return
        val now = System.currentTimeMillis()
        val weekday = todayWeekday()
        val upToDate = termCheckedAt > 0 && schoolDate(termCheckedAt) == schoolDate(now)
        val demo = isDemo()
        val todayDate = schoolDate(now)
        val info = state.termInfo
        val reportedWeek = info?.let {
            advanceTeachingWeek(it.currentWeek, it.weekAsOf ?: todayDate, todayDate)
        }
        val maxKnown = scheduleSnapshot?.takeIf { it.term == term }?.maxWeek ?: 20
        val week = reportedWeek ?: estimatedTeachingWeek(term, todayDate, maxKnown)
        val schedule = scheduleSnapshot?.takeIf { it.term == term }
        val termEdits = _scheduleEdits.value.filter { it.termKey == term.key }
        val today = if (schedule != null && week != null) {
            ScheduleResolver.occurrencesOn(schedule, todayDate, week, todayDate, termEdits).map { it.toSession(week) }
        } else emptyList()
        val tomorrow = if (schedule != null && week != null) {
            ScheduleResolver.occurrencesOn(schedule, todayDate.plusDays(1), week, todayDate, termEdits).map { it.toSession(week) }
        } else emptyList()
        val exams = _exams.value.takeIf { it.term == term }?.exams.orEmpty()
        _home.update {
            it.copy(
                todayCourses = today, tomorrowCourses = tomorrow, todayWeekday = weekday, currentWeek = week, weekEstimated = reportedWeek == null || info?.weekEstimated != false || (!upToDate && !demo),
                courseAvailable = schedule != null,
                courseConfirmed = schedule != null && reportedWeek != null && week != null && info?.termEstimated == false && !info.weekEstimated && (upToDate || demo) &&
                    (demo || state.updatedAt > 0 && schoolDate(state.updatedAt) == schoolDate(now)) &&
                    state.courseWarning == null && state.termWarning == null &&
                    schedule.sessions.none { c -> c.weekday == weekday && c.weeks.isEmpty() } &&
                    schedule.practical.none { c -> (c.weekday == weekday || c.weekday !in 1..7) &&
                        (c.weeks.isEmpty() || week in c.weeks) },
                examCount = exams.size, nextExam = exams.firstOrNull { exam -> !exam.isPast() },
            )
        }
    }

    fun ensureMenuLoaded() {
        if (menuJob?.isActive == true || isFresh(menuCheckedAt, RefreshInterval.PROFILE)) return
        menuJob = launchAccount {
            val result = repo.getMenu()
            if (result is LoadResult.Ok) {
                menuCheckedAt = result.updatedAt
                _home.update { it.copy(functions = FunctionCatalog.allEntries(result.data), menuItems = result.data) }
            }
        }
    }

    private var menuCheckedAt = 0L

    private fun publishSchedule(term: Term, result: LoadResult<ScheduleData>) {
        if (_home.value.term == term) {
            when (result) {
                is LoadResult.Ok -> {
                    scheduleSnapshot = result.data
                    _home.update { it.copy(loading = false, updatedAt = result.updatedAt, fromCache = result.fromCache, courseWarning = result.warning) }
                }
                is LoadResult.Err -> _home.update { it.copy(loading = false, courseWarning = result.message) }
            }
            updateHomeClock()
        }
        if (result is LoadResult.Ok && term == _home.value.term) {
            saveCurrentSnapshot(result.data)
        }
        if (_timetable.value.term != term) return
        _timetable.update {
            when (result) {
                is LoadResult.Ok -> it.copy(
                    loading = false, error = null, schedule = result.data,
                    selectedWeek = it.selectedWeek.coerceIn(1, maxOf(result.data.maxWeek, it.currentWeek ?: 1)),
                    fromCache = result.fromCache, warning = result.warning, updatedAt = result.updatedAt,
                )
                is LoadResult.Err -> if (it.schedule == null) it.copy(loading = false, error = result.message)
                    else it.copy(loading = false, warning = result.message)
            }
        }
        recomputeEffective()
    }

    // ------------------------------------------------------------------ 课表

    private val _timetable = MutableStateFlow(TimetableUiState())
    val timetable: StateFlow<TimetableUiState> = _timetable.asStateFlow()
    private val weekByTerm = HashMap<String, Int>()
    private var timetableJob: Job? = null

    private var selectedTerm: Term? = null

    fun ensureTimetableLoaded(force: Boolean = false) {
        val state = _timetable.value
        val dateChanged = state.date != schoolDate(System.currentTimeMillis())
        val changedTerm = selectedTerm == null && _home.value.term?.let { it != state.term } == true
        if (force || (timetableJob?.isActive != true &&
            (changedTerm || dateChanged || !isFresh(state.updatedAt, RefreshInterval.COURSE)))) {
            loadTimetable(force || dateChanged || scheduleNeedsRefresh)
        }
    }

    fun loadTimetable(force: Boolean = false, termOverride: Term? = null) {
        if (termOverride != null) selectedTerm = termOverride
        timetableJob?.cancel()
        if (termOverride != null && _timetable.value.term != termOverride) {
            _timetable.update { it.copy(term = termOverride, schedule = null, effective = null, termEdits = emptyList(), loading = true,
                error = null, warning = null, updatedAt = 0, currentWeek = null,
                selectedWeek = weekByTerm[termOverride.key] ?: 1) }
        }
        timetableJob = launchAccount {
            val info = loadCurrentTerms(force)
            val term = selectedTerm ?: info.current
            val currentWeek = if (term == info.current) info.currentWeek ?: estimatedTeachingWeek(term, schoolDate(System.currentTimeMillis()), scheduleSnapshot?.takeIf { it.term == term }?.maxWeek ?: 20) else null
            val defaultWeek = currentWeek ?: 1
            _timetable.update {
                val same = it.term == term && it.schedule?.term == term
                val shared = scheduleSnapshot?.takeIf { shared -> shared.term == term }
                it.copy(
                    date = schoolDate(System.currentTimeMillis()), term = term, termInfo = info, schedule = if (same) it.schedule else shared,
                    loading = !same && shared == null, error = null, currentWeek = currentWeek,
                    weekEstimated = term == info.current && (info.currentWeek == null || info.weekEstimated), selectedWeek = weekByTerm[term.key] ?: defaultWeek,
                    updatedAt = if (same) it.updatedAt else if (shared != null) _home.value.updatedAt else 0,
                    warning = if (same) it.warning else null, demo = isDemo(),
                )
            }
            publishSchedule(term, repo.getSchedule(term, force))
        }
    }

    fun selectTimetableTerm(term: Term) = loadTimetable(false, term)

    fun selectWeek(week: Int) {
        val s = _timetable.value
        val maxW = s.maxWeek
        val w = week.coerceIn(1, maxW)
        s.term?.let { if (w == s.currentWeek) weekByTerm.remove(it.key) else weekByTerm[it.key] = w }
        _timetable.update { it.copy(selectedWeek = w) }
        recomputeEffective()
    }

    fun goCurrentWeek() {
        val s = _timetable.value
        val current = s.termInfo?.current ?: return
        weekByTerm.remove(current.key)
        if (s.term != current) loadTimetable(termOverride = current) else s.currentWeek?.let(::selectWeek)
    }

    // ------------------------------------------------------------------ 成绩

    private val _grades = MutableStateFlow(GradesUiState())
    val grades: StateFlow<GradesUiState> = _grades.asStateFlow()
    private var gradesJob: Job? = null

    private var gradesForced = false

    fun ensureGradesLoaded(force: Boolean = false) {
        if (force || !isFresh(_grades.value.updatedAt, RefreshInterval.COURSE)) loadGrades(force)
    }

    fun loadGrades(force: Boolean = false) {
        if (gradesJob?.isActive == true && (!force || gradesForced)) return
        gradesJob?.cancel()
        gradesForced = force
        gradesJob = launchAccount {
            _grades.update {
                it.copy(loading = it.grades.isEmpty(), refreshing = it.grades.isNotEmpty(), error = if (it.grades.isEmpty()) null else it.error)
            }
            when (val res = repo.getGrades(force)) {
                is LoadResult.Ok -> _grades.update {
                    it.copy(
                        loading = false, refreshing = false, grades = res.data, error = null,
                        selectedTerm = it.selectedTerm?.takeIf { key -> res.data.any { grade -> grade.termKey == key } },
                        fromCache = res.fromCache, warning = res.warning, updatedAt = res.updatedAt,
                    )
                }
                is LoadResult.Err -> _grades.update {
                    if (it.grades.isEmpty()) it.copy(loading = false, refreshing = false, error = res.message)
                    else it.copy(loading = false, refreshing = false, warning = "刷新失败：${res.message}")
                }
            }
        }
    }

    fun selectGradeTerm(key: String?) {
        _grades.update { it.copy(selectedTerm = key) }
    }

    // ------------------------------------------------------------------ 考试

    private val _exams = MutableStateFlow(ExamsUiState())
    val exams: StateFlow<ExamsUiState> = _exams.asStateFlow()
    private var examsJob: Job? = null

    private var examsForced = false

    fun ensureExamsLoaded(force: Boolean = false) {
        if (force || !isFresh(_exams.value.updatedAt, RefreshInterval.TIME_SENSITIVE)) loadExams(force)
    }

    fun loadExams(force: Boolean = false) {
        if (examsJob?.isActive == true && (!force || examsForced)) return
        examsJob?.cancel()
        examsForced = force
        examsJob = launchAccount {
            val info = loadCurrentTerms(force)
            fetchExams(info.current, force)
        }
    }

    private suspend fun fetchExams(term: Term, force: Boolean) {
        _exams.update {
            if (it.term == term) it.copy(refreshing = true) else ExamsUiState(term = term)
        }
        val result = repo.getExams(term, force)
        _exams.update {
            if (it.term != term) it else when (result) {
                is LoadResult.Ok -> it.copy(loading = false, refreshing = false, exams = result.data,
                    fromCache = result.fromCache, warning = result.warning, updatedAt = result.updatedAt, error = null)
                is LoadResult.Err -> it.copy(loading = false, refreshing = false,
                    error = result.message.takeIf { _ -> it.updatedAt == 0L },
                    warning = result.message.takeIf { _ -> it.updatedAt != 0L })
            }
        }
        updateHomeClock()
    }

    private val profileLoader = ResourceLoader<List<ProfileField>>(
        emptyList(), RefreshInterval.PROFILE, ::launchAccount, repo::getProfile,
    )
    val profile = profileLoader.state
    fun loadProfile(force: Boolean = false) = profileLoader.load(force)

    private val selectedCoursesLoader = ResourceLoader<List<SelectedCourse>>(
        emptyList(), RefreshInterval.COURSE, ::launchAccount, repo::getSelectedCourses,
    )
    val selectedCourses = selectedCoursesLoader.state
    fun loadSelectedCourses(force: Boolean = false) = selectedCoursesLoader.load(force)

    private val evaluationsLoader = ResourceLoader<List<EvaluationItem>>(
        emptyList(), RefreshInterval.COURSE, ::launchAccount, repo::getEvaluations,
    )
    val evaluations = evaluationsLoader.state
    fun loadEvaluations(force: Boolean = false) = evaluationsLoader.load(force)

    private val noticesLoader = ResourceLoader<List<NoticeItem>>(
        emptyList(), RefreshInterval.TIME_SENSITIVE, ::launchAccount, repo::getNotices,
    )
    val notices = noticesLoader.state
    fun loadNotices(force: Boolean = false) = noticesLoader.load(force)

    private val progressLoader = ResourceLoader<AcademicProgress?>(
        null, RefreshInterval.PROGRESS, ::launchAccount, repo::getAcademicProgress,
    )
    val progress = progressLoader.state
    fun loadProgress(force: Boolean = false) = progressLoader.load(force)

    // ------------------------------------------------------------------ 通用列表

    val generic = androidx.compose.runtime.mutableStateMapOf<String, GenericUiState>()
    private val genericJobs = HashMap<String, Job>()

    fun ensureGenericLoaded(path: String, force: Boolean) {
        if (path.isNotEmpty() && (force || !isFresh(generic[path]?.updatedAt ?: 0L, RefreshInterval.TERMS))) {
            loadGeneric(path, force)
        }
    }

    fun loadGeneric(path: String, force: Boolean = false) {
        val cur = generic[path]
        if (cur != null && genericJobs[path]?.isActive == true && !force) return
        generic[path] = (cur ?: GenericUiState()).copy(
            loading = cur?.data == null,
            refreshing = cur?.data != null,
            error = if (cur?.data == null) null else cur.error,
        )
        genericJobs[path]?.cancel()
        genericJobs[path] = launchAccount {
            when (val res = repo.getGenericList(path, force)) {
                is LoadResult.Ok -> generic[path] = GenericUiState(
                    loading = false, refreshing = false, data = res.data, error = null,
                    fromCache = res.fromCache, warning = res.warning, updatedAt = res.updatedAt,
                )
                is LoadResult.Err -> {
                    val now = generic[path]
                    generic[path] = if (now?.data == null) {
                        GenericUiState(loading = false, refreshing = false, error = res.message)
                    } else {
                        now.copy(loading = false, refreshing = false, warning = "刷新失败：${res.message}")
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ 空闲教室

    private val _rooms = MutableStateFlow(RoomsUiState())
    val rooms: StateFlow<RoomsUiState> = _rooms.asStateFlow()
    private val _roomOptions = MutableStateFlow(RoomFormOptions())
    val roomOptions: StateFlow<RoomFormOptions> = _roomOptions.asStateFlow()
    private var roomsJob: Job? = null
    private var roomOptionsLoaded = false
    private var roomOptionsJob: Job? = null

    private fun ensureRoomOptionsLoaded(force: Boolean) {
        if (roomOptionsJob?.isActive == true || !force && roomOptionsLoaded) return
        roomOptionsJob = launchAccount {
            when (val r = repo.getRoomFormOptions(force)) {
                is LoadResult.Ok -> {
                    _roomOptions.value = r.data
                    roomOptionsLoaded = true
                }
                is LoadResult.Err -> roomOptionsLoaded = false
            }
        }
    }

    fun loadRooms(query: RoomQuery, force: Boolean = false) {
        roomsJob?.cancel()
        _rooms.update {
            it.copy(
                loading = true,
                error = null,
                query = query,
                rooms = if (it.query == query) it.rooms else emptyList(),
                warning = if (it.query == query) it.warning else null,
                updatedAt = if (it.query == query) it.updatedAt else 0,
            )
        }
        roomsJob = launchAccount {
            if (!force) delay(300)
            // 校区为空时分校区并发查询再合并（正方接口对空 xqh_id 可能只返回默认校区）
            val campuses = _roomOptions.value.campuses
            val results: List<LoadResult<List<FreeRoom>>> = if (query.campusId.isEmpty() && campuses.isNotEmpty()) {
                campuses.map { campus ->
                    async { repo.getFreeRooms(query.copy(campusId = campus.value), force) }
                }.awaitAll()
            } else {
                listOf(repo.getFreeRooms(query, force))
            }
            val updated = withContext(Dispatchers.Default) {
                mergeRoomResults(query, campuses, results, _rooms.value)
            }
            if (_rooms.value.query == query) _rooms.value = updated
        }
    }

    // ------------------------------------------------------------------ 通知详情（原生阅读）

    private val _pendingNotice = MutableStateFlow<String?>(null)
    val pendingNotice: StateFlow<String?> = _pendingNotice.asStateFlow()
    fun requestNotice(item: NoticeItem) {
        _pendingNotice.value = item.id
    }

    // ------------------------------------------------------------------ 诊断

    private val _diag = MutableStateFlow<List<DiagItem>>(emptyList())
    val diag: StateFlow<List<DiagItem>> = _diag.asStateFlow()

    private val _probing = MutableStateFlow(false)
    val probing: StateFlow<Boolean> = _probing.asStateFlow()

    fun probeDiagnostics() {
        if (isDemo()) {
            _diag.value = listOf(DiagItem("离线演示", null, "演示版不连接教务平台"))
            return
        }
        if (_probing.value) return
        _probing.value = true
        launchAccount {
            try {
                val checks = auth.probeConnection()
                _diag.value = auth.diagnostics() + checks
            } finally {
                _probing.value = false
            }
        }
    }

    fun authDiagnostics() = auth.diagnostics()

    fun runDiagnostics() {
        _diag.value = auth.diagnostics().ifEmpty { listOf(DiagItem("登录记录", null, "本次运行暂无登录事件")) }
    }

    // ------------------------------------------------------------------ 页面跳转参数

    private val _pendingWeb = MutableStateFlow<Pair<String, String>?>(null)
    val pendingWeb: StateFlow<Pair<String, String>?> = _pendingWeb.asStateFlow()
    fun requestWeb(path: String, title: String) {
        _pendingWeb.value = path to title
    }

    data class ListRequest(val path: String, val title: String, val webPath: String = "")

    private val _pendingList = MutableStateFlow<ListRequest?>(null)
    val pendingList: StateFlow<ListRequest?> = _pendingList.asStateFlow()
    fun requestList(path: String, title: String, webPath: String = "") {
        _pendingList.value = ListRequest(path, title, webPath)
    }

    // WebView 共享会话用
    fun webLease() = auth.lease()
    fun canUseWeb(lease: com.hebeu.jw.data.repo.AuthManager.Lease) = auth.isCurrent(lease)

    fun reauthForWeb(lease: com.hebeu.jw.data.repo.AuthManager.Lease, onResult: (Boolean) -> Unit) {
        launchAccount { onResult(auth.reauthenticate(lease, confirmExisting = true)) }
    }

    fun webReturned(path: String) {
        if (authState.value !is AuthState.LoggedIn) return
        when {
            path.contains("xspj", true) || path.contains("N401605") -> loadEvaluations(true)
            isCourseSelectionWebPath(path) -> {
                loadSelectedCourses(true)
                lastHomePass = 0
                _timetable.update { it.copy(updatedAt = 0) }
                _home.update { it.copy(updatedAt = 0) }
                scheduleNeedsRefresh = true
            }
        }
    }

    private var scheduleNeedsRefresh = false

    fun prepareRooms(force: Boolean = false) {
        ensureRoomOptionsLoaded(force)
        if (roomTermsJob?.isActive == true) return
        roomTermsJob = launchAccount { loadCurrentTerms(force) }
    }

    private var roomTermsJob: Job? = null

    // ------------------------------------------------------------------ 设置 / 账号

    fun logout() {
        container.power.attach(null)
        card.attach(null)
        // 退出后重新登录默认从「今日」开始，不沿用上一个账号停留的主页面
        prefs.edit {
            putString(com.hebeu.jw.data.KEY_MAIN_ROUTE, "home")
            remove(com.hebeu.jw.data.KEY_LEGACY_TAB_INDEX)
        }
        viewModelScope.launch {
            auth.logout()
            _savedPassword.value = false
        }
    }

    fun clearSavedPassword(onDone: () -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { auth.clearSavedPassword() }
            _savedPassword.value = false
            onDone()
        }
    }

    fun clearCache(onDone: (Int, Pair<Int, Long>) -> Unit) {
        viewModelScope.launch {
            val n = withContext(Dispatchers.IO) { container.cache.clear() }
            resetAccountUi()
            onDone(n, cacheInfo())
        }
    }

    private fun resetAccountUi() {
        accountUiJob.cancel()
        accountUiJob = SupervisorJob(viewModelScope.coroutineContext[Job])
        resetStates()
    }

    init {
        viewModelScope.launch {
            var hadAccount = false
            auth.state.collect { state ->
                val loggedIn = state is AuthState.LoggedIn
                val account = state as? AuthState.LoggedIn
                card.attach(account?.username, account?.demo == true)
                if (state is AuthState.LoggedOut && state.offlineOwner == null) container.power.attach(null)
                bindAccount(account?.username, account?.demo == true)
                if (hadAccount && !loggedIn) {
                    // 仅退出登录 / 会话失效时清除提醒与小组件快照；清除缓存不应影响已设置的提醒
                    resetAccountUi()
                    prefs.edit {
                        putString(com.hebeu.jw.data.KEY_MAIN_ROUTE, "home")
                        remove(com.hebeu.jw.data.KEY_LEGACY_TAB_INDEX)
                    }
                    if (state !is AuthState.Exiting) container.reminders.clearAccount()
                }
                hadAccount = loggedIn
                _savedPassword.value = auth.hasSavedPassword
            }
        }
        if (com.hebeu.jw.BuildConfig.BUILD_TYPE == "demo") {
            viewModelScope.launch {
                container.parcels.repositories.values.forEach { repository ->
                    launch { repository.state.collect { refreshParcelSummary() } }
                }
            }
        }
        restoreJob = viewModelScope.launch {
            auth.restore()
            enterDemo()
        }
    }

    fun classReminderEnabled(): Boolean = container.reminders.enabled
    fun classReminderLeadMinutes(): Int = container.reminders.leadMinutes
    fun classReminderLastSync(): Long = container.reminders.lastSyncAt
    fun hasClassReminderSnapshot(): Boolean = container.reminders.hasSnapshot()
    fun canScheduleExactReminders(): Boolean = container.reminders.canScheduleExactAlarms()
    fun classNotificationsAvailable(): Boolean = container.reminders.notificationsAvailable()

    private fun saveCurrentSnapshot(schedule: ScheduleData) {
        val state = _home.value
        if (schedule.term != state.term || (state.updatedAt <= 0 && !isDemo())) return
        val week = state.currentWeek ?: return
        container.reminders.saveSnapshot(schedule, schedule.term, week,
            state.updatedAt, state.weekEstimated || state.termInfo?.termEstimated != false, _scheduleEdits.value)
    }

    fun hasCurrentWidgetSnapshot(): Boolean = ScheduleSnapshotStore.load(prefs)?.let {
        ScheduleSnapshotStore.inTerm(it, schoolDate(System.currentTimeMillis()))
    } == true

    /** Do not rely on the user visiting Home/Timetable first, or on enabling reminder notifications. */
    fun syncWidgetTimetable(force: Boolean, onResult: (String) -> Unit) = launchAccount {
        if (auth.state.value !is AuthState.LoggedIn) {
            onResult("请先登录，再同步课表。")
            return@launchAccount
        }
        try {
            val term = loadCurrentTerms(force).current
            val result = repo.getSchedule(term, force)
            publishSchedule(term, result)
            val snapshot = ScheduleSnapshotStore.load(prefs)
            val today = schoolDate(System.currentTimeMillis())
            if (force && result is LoadResult.Ok) {
                // Re-send even if the saved snapshot was identical (e.g. recovering from a host failure).
                TimetableWidgetProvider.updateAll(container.appContext)
            }
            onResult(when {
                result is LoadResult.Err -> "课表同步失败，请检查网络后重试。"
                _home.value.term != term || _home.value.currentWeek == null -> "暂时无法确认本学期的教学周，请打开课表核对。"
                snapshot == null || snapshot.termKey != term.key || !ScheduleSnapshotStore.inTerm(snapshot, today) -> "暂时没有本学期有效的课表数据，请打开课表核对。"
                result is LoadResult.Ok && result.fromCache -> "已使用本机缓存的课表。"
                else -> "已同步本学期课表。"
            })
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            onResult("课表同步失败，请检查网络后重试。")
        }
    }

    fun setClassReminderEnabled(enabled: Boolean) {
        if (enabled) scheduleSnapshot?.let(::saveCurrentSnapshot)
        container.reminders.setEnabled(enabled)
    }

    fun setClassReminderLeadMinutes(minutes: Int) {
        container.reminders.setLeadMinutes(minutes)
    }

    fun rescheduleClassReminders() {
        container.reminders.reschedule()
    }

    fun exactAlarmSettingsIntent(): android.content.Intent? = container.reminders.exactAlarmSettingsIntent()

    suspend fun cacheInfo(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        container.cache.count() to container.cache.sizeBytes()
    }

    fun isDemo(): Boolean = (authState.value as? AuthState.LoggedIn)?.demo == true

    companion object {
        fun formatCacheSize(bytes: Long): String = when {
            bytes >= 1024 * 1024 -> String.format(Locale.CHINA, "%.1f MB", bytes / 1024.0 / 1024.0)
            bytes >= 1024 -> String.format(Locale.CHINA, "%.1f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }
}
