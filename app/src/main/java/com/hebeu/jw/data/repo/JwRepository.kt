package com.hebeu.jw.data.repo

import com.hebeu.jw.data.demo.DemoData
import com.hebeu.jw.data.local.CacheStore
import com.hebeu.jw.data.model.AcademicProgress
import com.hebeu.jw.data.model.EvaluationItem
import com.hebeu.jw.data.model.ExamItem
import com.hebeu.jw.data.model.FreeRoom
import com.hebeu.jw.data.model.GenericListData
import com.hebeu.jw.data.model.GradeItem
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
import com.hebeu.jw.data.parse.extractSelectOptions
import com.hebeu.jw.data.parse.parseAcademicProgress
import com.hebeu.jw.data.parse.parseEvaluations
import com.hebeu.jw.data.parse.parseExams
import com.hebeu.jw.data.parse.parseGenericRows
import com.hebeu.jw.data.parse.parseGrades
import com.hebeu.jw.data.parse.parseMenu
import com.hebeu.jw.data.parse.parseNotices
import com.hebeu.jw.data.parse.parseProfile
import com.hebeu.jw.data.parse.parseSelectedCourses
import com.hebeu.jw.data.remote.HttpFailure
import com.hebeu.jw.data.remote.JwClient
import com.hebeu.jw.data.remote.ResponseFormatException
import com.hebeu.jw.data.remote.requireBusinessPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

data class DiagItem(val name: String, val ok: Boolean?, val detail: String, val ms: Long? = null)

object RefreshInterval {
    const val TIME_SENSITIVE = 2 * 60_000L
    const val COURSE = 5 * 60_000L
    const val TERMS = 10 * 60_000L
    const val PROFILE = 60 * 60_000L
    const val PROGRESS = 30 * 60_000L
    const val ROOMS = 60_000L
}

/** 保留各页面原有的查询入口。共享调度和写入逻辑由 ResourceQueries 维护。 */
class JwRepository(cache: CacheStore, private val auth: AuthManager,
                   private val demoSchedule: (Term) -> ScheduleData = DemoData::schedule) {
    private val queries = ResourceQueries(cache, auth)
    private fun isDemo() = (auth.state.value as? AuthState.LoggedIn)?.demo == true

    internal suspend fun previewGrades() = queries.preview("grades",checkedList(::parseGrades))
    internal suspend fun previewTerm() = queries.preview("terms",::readTermSnapshot)
    internal suspend fun previewSchedule(term: Term) = queries.preview("schedule:" + term.key) { checkedSchedule(it,term) }
    internal suspend fun previewExams(term: Term) = queries.preview("exams:" + term.key,checkedList(::parseExams))

    suspend fun getTerms(force: Boolean = false): LoadResult<TermInfo> {
        if (isDemo()) return LoadResult.Ok(DemoData.termInfo)
        val result = queries.query("terms", force, RefreshInterval.TERMS, ::readTermSnapshot) { client ->
            firstSupported(TERM_PATHS) { path ->
                val html = client.get(path).requireBusinessPage().body
                ResourceQueries.Response(termSnapshot(html), path)
            }
        }
        return when (result) {
            is LoadResult.Err -> {
                val inferred = Term.heuristic()
                LoadResult.Ok(TermInfo(listOf(inferred), inferred, termEstimated = true),
                    updatedAt = 0, warning = "学期按日期估算。" + result.message)
            }
            is LoadResult.Ok -> {
                val checked = schoolDate(result.updatedAt)
                val today = schoolDate(System.currentTimeMillis())
                val prior = result.data
                val week = com.hebeu.jw.data.model.advanceTeachingWeek(prior.currentWeek, checked, today)
                val info = prior.copy(currentWeek = week, weekAsOf = today,
                    weekEstimated = prior.weekEstimated || checked != today)
                result.copy(data = info, warning = result.warning ?: if (info.termEstimated) "校方当前学期未确认，按日期估算" else null)
            }
        }
    }

    suspend fun getSchedule(term: Term, force: Boolean = false): LoadResult<ScheduleData> {
        if (isDemo()) return LoadResult.Ok(demoSchedule(term), updatedAt=System.currentTimeMillis(), source="demo:schedule")
        return queries.query("schedule:" + term.key, force, RefreshInterval.COURSE, { checkedSchedule(it, term) }) { client ->
            val form = listOf("xnm" to term.xnm, "xqm" to term.xqm, "kzlx" to "ck")
            firstSupported(SCHEDULE_PATHS) { path ->
                val raw = client.postForm(path, form, JwClient.HOME).requireBusinessPage().body
                ResourceQueries.Response(scheduleSnapshot(raw, term), path)
            }
        }
    }

    suspend fun getGrades(force: Boolean = false): LoadResult<List<GradeItem>> {
        if (isDemo()) return LoadResult.Ok(DemoData.grades)
        val params = listOf("xnm" to "", "xqm" to "")
        return queries.query("grades", force, RefreshInterval.COURSE, checkedList(::parseGrades)) { client ->
            firstSupported(GRADE_PATHS) {
                val (items) = client.postJqAll(it, params)
                val response = ResourceQueries.Response(pageSnapshot(items.map { row -> JsonObject(row - "xm") }), it)
                checkedList(::parseGrades)(response.raw)
                response
            }
        }
    }

    suspend fun getExams(term: Term, force: Boolean = false): LoadResult<List<ExamItem>> {
        if (isDemo()) return LoadResult.Ok(DemoData.exams)
        return queries.query("exams:" + term.key, force, RefreshInterval.TIME_SENSITIVE, checkedList(::parseExams)) {
            jqList(it, "/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105", listOf("xnm" to term.xnm, "xqm" to term.xqm), term)
        }
    }

    suspend fun getProfile(force: Boolean = false): LoadResult<List<ProfileField>> {
        if (isDemo()) return LoadResult.Ok(DemoData.profile)
        val identity = (auth.state.value as? AuthState.LoggedIn)?.studentId
        return queries.query("profile", force, RefreshInterval.PROFILE, ::readProfileSnapshot) { client ->
            val fields = parseProfile(client.get(JwClient.PROFILE_PATH).requireBusinessPage().body)
            if (identity == null || fields.none { it.label == "学号" && it.value.trim() == identity } ||
                fields.any { it.label == "学号" && it.value.trim() != identity }
            ) throw ResponseFormatException("学籍页面身份无法核对")
            ResourceQueries.Response(profileSnapshot(fields), JwClient.PROFILE_PATH)
        }
    }

    suspend fun getMenu(force: Boolean = false): LoadResult<List<MenuItem>> {
        if (isDemo()) return LoadResult.Ok(DemoData.menu)
        return queries.query("menu", force, RefreshInterval.PROFILE, ::readMenuSnapshot) { client ->
            firstSupported(listOf("/xtgl/index_cxAreaFive.html?localeKey=zh_CN&gnmkdm=index", JwClient.HOME_PATH)) { path ->
                val items = parseMenu(client.get(path).requireBusinessPage().body)
                if (items.isEmpty()) throw ResponseFormatException("菜单页未解析到功能入口")
                ResourceQueries.Response(menuSnapshot(items), path)
            }
        }
    }

    suspend fun getNotices(force: Boolean = false): LoadResult<List<NoticeItem>> {
        if (isDemo()) return LoadResult.Ok(DemoData.notices)
        val path = "/xtgl/index_cxDbsy.html?doType=query"
        val recent = queries.query("notices:recent100", force, RefreshInterval.TIME_SENSITIVE, checkedList { parseNotices(it, null) }) { client ->
            val params = listOf("sfyy" to "0", "flag" to "1")
            val first = client.postJqPage(path, params, pageSize = 50, sortName = "cjsj", sortOrder = "desc")
            val second = if ((first.total ?: 0) > first.items.size || (first.totalPage ?: 1) > 1 ||
                (first.total == null && first.totalPage == null && first.items.size == 50)
            ) client.postJqPage(path, params, pageSize = 50, page = 2, sortName = "cjsj", sortOrder = "desc") else null
            if (second != null && (second.items.isEmpty() || second.items == first.items ||
                    (first.total != null && second.total != null && second.total != first.total) ||
                    (first.totalPage != null && second.totalPage != null && second.totalPage != first.totalPage))
            ) throw ResponseFormatException("近期通知分页不完整")
            val items = first.items + second?.items.orEmpty()
            if (first.total != null && items.size != minOf(first.total, 100)) {
                throw ResponseFormatException("近期通知条数不完整")
            }
            ResourceQueries.Response(pageSnapshot(items), path)
        }
        if (recent !is LoadResult.Err || !recent.sourceUnsupported) return recent
        val lease = auth.lease() ?: return recent
        return try {
            val summary = withContext(Dispatchers.Default) {
                parseNotices(null, lease.client.get(JwClient.HOME_PATH).requireBusinessPage().body)
            }
            if (!auth.isCurrent(lease)) throw CancellationException("账号已变更")
            if (summary.isEmpty()) recent else LoadResult.Ok(summary, updatedAt = 0,
                warning = "暂时无法核对通知列表，当前显示首页摘要")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            recent
        }
    }

    suspend fun getGenericList(path: String, force: Boolean = false): LoadResult<GenericListData> {
        if (isDemo()) return LoadResult.Ok(DemoData.genericFor(path))
        val key = path.substringBefore('?') + "?" + path.substringAfter('?', "").split('&').sorted().joinToString("&")
        return queries.query("list:" + key, force, RefreshInterval.TERMS, { raw ->
            val items = snapshotRows(raw)
            val rows = parseGenericRows(items)
            if (rows.any { it.fields.isEmpty() && it.raw.isEmpty() }) throw ResponseFormatException("列表行缺少有效内容")
            GenericListData(rows, items.size)
        }) { jqList(it, path) }
    }

    suspend fun getRoomFormOptions(force: Boolean = false): LoadResult<RoomFormOptions> {
        if (isDemo()) return LoadResult.Ok(DemoData.roomOptions)
        val path = "/cdjy/cdjy_cxKxcdlb.html?gnmkdm=N2155"
        return queries.query("room_form", force, RefreshInterval.PROFILE, ::readRoomFormSnapshot) {
            val html = it.get(path).requireBusinessPage().body
            if (listOf("xqh_id", "lh", "cdlb_id").none { field -> extractSelectOptions(html, field).isNotEmpty() }) {
                throw ResponseFormatException("空闲教室页缺少筛选表单")
            }
            ResourceQueries.Response(roomFormSnapshot(html), path)
        }
    }

    suspend fun getFreeRooms(query: RoomQuery, force: Boolean = false): LoadResult<List<FreeRoom>> {
        val periods = query.periods.distinct().sorted()
        if (periods.isEmpty() || periods.any { it !in 1..12 }) return LoadResult.Err("请选择有效节次")
        val pages = mutableListOf<LoadResult<List<FreeRoom>>>()
        for (p in periods) {
            val one = getFreeRoomsForOnePeriod(query.copy(periods = listOf(p)), force)
            if (one is LoadResult.Err) return one.copy(message = "第${p}节未能核对：${one.message}")
            pages += one
        }
        return verifiedPeriodIntersection(periods, pages, query.campusId)
    }

    private suspend fun getFreeRoomsForOnePeriod(query: RoomQuery, force: Boolean): LoadResult<List<FreeRoom>> {
        if (isDemo()) return LoadResult.Ok(DemoData.freeRooms(query), updatedAt = System.currentTimeMillis())
        val key = listOf(query.term.key, query.week, query.weekday, query.periodMask,
            query.campusId, query.buildingId, query.roomTypeId).joinToString(":") { value ->
            val text = value.toString()
            text.length.toString() + "#" + text
        }
        return queries.query("rooms:" + key, force, RefreshInterval.ROOMS, ::checkedRooms) {
            val path = "/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155"
            val params = listOf(
                "fwzt" to "cx", "xnm" to query.term.xnm, "xqm" to query.term.xqm, "xqh_id" to query.campusId,
                "lh" to query.buildingId, "cdlb_id" to query.roomTypeId, "cdejlb_id" to "",
                "qszws" to "", "jszws" to "", "cdmc" to "", "jyfs" to "0", "cdjylx" to "",
                "zcd" to query.weekMask.toString(), "xqj" to query.weekday.toString(),
                "jcd" to query.periodMask.toString(), "zd_fzdm" to "N211205-kxcdlb", "time" to "1",
                "nd" to System.currentTimeMillis().toString(),
            )
            val (items) = it.postJqAll(path, params, pageSize = 5000, maxPages = 2, sortName = "cdbh")
            ResourceQueries.Response(pageSnapshot(items), path)
        }
    }

    suspend fun getAcademicProgress(force: Boolean = false): LoadResult<AcademicProgress> {
        if (isDemo()) return LoadResult.Ok(DemoData.progress)
        // v2 may contain categories and course names decoded with the wrong charset.
        return queries.query("academic_progress_v3", force, RefreshInterval.PROGRESS, ::readProgressSnapshot) {
            ResourceQueries.Response(progressSnapshot(parseAcademicProgress(it.academicProgressHtml())), JwClient.PROGRESS_PATH)
        }
    }

    suspend fun getSelectedCourses(force: Boolean = false): LoadResult<List<SelectedCourse>> {
        if (isDemo()) return LoadResult.Ok(DemoData.selectedCourses)
        val term = (getTerms(force) as? LoadResult.Ok)?.data?.current ?: Term.heuristic()
        return queries.query("selected:" + term.key, force, RefreshInterval.COURSE, checkedList(::parseSelectedCourses)) {
            jqList(it, "/xkcx/xkmdcx_cxXkmdcxIndex.html?doType=query&gnmkdm=N255010")
        }
    }

    suspend fun getEvaluations(force: Boolean = false): LoadResult<List<EvaluationItem>> {
        if (isDemo()) return LoadResult.Ok(DemoData.evaluations)
        val term = (getTerms(force) as? LoadResult.Ok)?.data?.current ?: Term.heuristic()
        return queries.query("evaluations:" + term.key, force, RefreshInterval.COURSE, checkedList(::parseEvaluations)) {
            jqList(it, "/xspjgl/xspj_cxXspjIndex.html?doType=query&gnmkdm=N401605")
        }
    }

    private suspend fun jqList(
        client: JwClient,
        path: String,
        params: List<Pair<String, String>> = emptyList(),
        term: Term? = null,
    ): ResourceQueries.Response {
        val (items) = client.postJqAll(path, params)
        if (term != null) items.forEach { checkTerm(it, term) }
        return ResourceQueries.Response(pageSnapshot(items), path)
    }

    private suspend fun <T> firstSupported(paths: List<String>, fetch: suspend (String) -> T): T {
        var unsupported: HttpFailure? = null
        for (path in paths) {
            try {
                return fetch(path)
            } catch (e: HttpFailure) {
                if (e !is ResponseFormatException && e.status !in listOf(404, 405, 410)) throw e
                unsupported = e
            }
        }
        throw checkNotNull(unsupported)
    }

    private companion object {
        val TERM_PATHS = listOf(
            "/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default",
            "/kbdy/bjkbdy_cxBjkbdyIndex.html?gnmkdm=N214505&layout=default",
        )
        val SCHEDULE_PATHS = listOf(
            "/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151",
            "/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151",
        )
        val GRADE_PATHS = listOf(
            "/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005",
            "/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005",
        )
    }
}
