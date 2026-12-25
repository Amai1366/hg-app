package com.hebeu.jw.changes

import com.hebeu.jw.data.model.*
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Only normalized business fields are persisted, never upstream HTML, raw fields, credentials or personal edits. */
@Serializable data class ChangeEvent(
    val id: String, val kind: String, val subject: String, val title: String,
    val before: String, val after: String, val dates: List<String>,
    val detectedAt: Long, val term: String, val read: Boolean = false,
    val start: Int = 0, val end: Int = 0,
    val sourceGroup: String = "",
)
data class ChangeFeed(val events: List<ChangeEvent> = emptyList(), val checked: Map<String,Long> = emptyMap(),
                      val demo: Boolean = false, val warning: String? = null) {
    val unreadCount get() = events.count { !it.read }
}
@Serializable internal data class Fact(
    val group: String, val name: String, val term: String, val date: String = "", val week: Int = 0,
    val weekday: Int = 0, val start: Int = 0, val end: Int = 0, val location: String = "",
    val timing: String = "", val score: String = "", val strong: Boolean = false,
) {
    fun key(source: String) = if (source == "课程") listOf(group,date,start,end).joinToString("|") else group
    fun period() = "周" + "一二三四五六日"[weekday-1] + " 第" + start + "–" + end + "节"
}
@Serializable internal data class ChangeSnapshot(val source: String, val scope: String, val coverage: String, val rows: List<Fact>, val counted: Boolean = false)
@Serializable internal data class Baseline(val checked: Long, val snapshot: ChangeSnapshot)
@Serializable internal data class AcademicJournal(val baseline: Map<String,Baseline> = emptyMap(), val events: List<ChangeEvent> = emptyList()) {
    fun markRead(id: String) = copy(events=events.map { if (it.id == id) it.copy(read=true) else it })
    fun feed(now: Long, demo: Boolean) = ChangeFeed(events.filter { now-it.detectedAt <= ChangeDiff.RETENTION },
        baseline.values.groupBy { it.snapshot.source }.mapValues { (_,v) -> v.maxOf { it.checked } }, demo)
}
internal object JournalCodec {
    private val json = Json { ignoreUnknownKeys=true }
    fun encode(x: AcademicJournal): String = json.encodeToString(x)
    fun decode(raw: String): AcademicJournal = json.decodeFromString(raw)
}
internal fun reliableObservation(r: LoadResult<*>, demo: Boolean): Boolean =
    r is LoadResult.Ok && !r.fromCache && r.warning==null && (demo || (r.updatedAt>0L && !r.source.isNullOrBlank()))

internal object ChangeSnapshots {
    private val spaces = Regex("[\\s\\p{Z}]+")
    private fun n(v: String) = v.trim().replace(spaces,"")
    private fun identity(vararg v: String) = v.joinToString("") { n(it).let { x -> "${x.length}:$x" } }
    fun examGroup(e: ExamItem) = identity(e.courseCode.ifBlank { e.courseName },e.examName)
    fun courseGroup(code: String, name: String, teacher: String, clazz: String, group: String) =
        if(code.isNotBlank()) identity("code",code,clazz,group) else identity("label",name,teacher,clazz,group)
    fun schedule(s: ScheduleData, firstMonday: LocalDate): ChangeSnapshot? {
        // Ordinary timetable endpoint is requested term-wide. Practical undated courses are a different coverage.
        if (s.partialForChanges || s.sessions.isEmpty() || s.sessions.size>1200 || firstMonday.dayOfWeek.value != 1) return null
        val rows = ArrayList<Fact>()
        for (c in s.sessions) {
            if (c.name.isBlank() || c.weekday !in 1..7 || c.startPeriod !in 1..30 ||
                c.endPeriod !in c.startPeriod..30 || c.weeks.isEmpty() || c.weeks.any { it !in 1..30 }) return null
            val group = courseGroup(c.courseCode,c.name,c.teacher,c.className,c.groupName)
            for (w in c.weeks.sorted()) {
                rows += Fact(group,c.name.trim(),s.term.key, firstMonday.plusWeeks(w-1L).plusDays(c.weekday-1L).toString(),
                    w,c.weekday,c.startPeriod,c.endPeriod, c.room.trim().replace(spaces," "),
                    strong=c.courseCode.isNotBlank() && (c.className.isNotBlank() || c.groupName.isNotBlank()))
            }
        }
        return ChangeSnapshot("课程",s.term.key,"term/ordinary/$firstMonday",rows,s.officialRowCountChecked)
    }
    fun exams(term: Term, items: List<ExamItem>): ChangeSnapshot? {
        if(items.any { it.courseName.isBlank() }) return null
        return ChangeSnapshot("考试",term.key,"all",items.map { e ->
            // Never use the mutable room or date to identify an exam; duplicate course+exam matches are skipped.
            Fact(examGroup(e),e.courseName,term.key,
                date=e.date, location=e.room.trim(), timing=if(e.date.isNotBlank() && e.startTime.isNotBlank())
                    listOf(e.date,listOf(e.startTime,e.endTime).filter(String::isNotBlank).joinToString("–")).joinToString(" ")
                else e.time.ifBlank { e.date })
        })
    }
    fun notices(items: List<NoticeItem>, demo: Boolean = false): ChangeSnapshot? {
        val reliable=items.filter { (it.serverId || demo) && it.id.isNotBlank() && it.title.isNotBlank() }
        if(items.isNotEmpty() && reliable.isEmpty()) return null
        return ChangeSnapshot("公告","recent100","recent-100-stable-id",reliable.map {
            Fact(identity(it.id),it.title.trim(),"",date=it.date.take(10).takeIf { d -> runCatching { LocalDate.parse(d) }.isSuccess }.orEmpty())
        })
    }
    fun grades(items: List<GradeItem>): ChangeSnapshot? {
        if(items.any { it.courseName.isBlank() || (it.termKey.isBlank() && Term.fromLabel(it.termLabel)==null) }) return null
        return ChangeSnapshot("成绩","all-terms","all-pages",items.map { g ->
            val t=g.termKey.ifBlank { Term.fromLabel(g.termLabel)!!.key }
            Fact(identity(t,g.courseCode.ifBlank { g.courseName },g.examType,g.raw["jxb_id"].orEmpty()),
                g.courseName,t,score=g.score.trim())
        })
    }
}
internal object ChangeDiff {
    const val RETENTION = 30L*24*60*60*1000
    private data class Delta(val kind: String, val row: Fact, val before: String, val after: String, val summary: String)
    private fun equivalent(a: String, b: String) = a.filterNot(Char::isWhitespace)==b.filterNot(Char::isWhitespace)
    fun apply(old: AcademicJournal, new: ChangeSnapshot, now: Long): AcademicJournal {
        val domain = new.source + ":" + new.scope
        val prev=old.baseline[domain]
        if(now <= (prev?.checked ?: -1L)) return old
        // A recent-notices window may rotate. Keep a bounded set of identifiers, never report an
        // old notice again merely because it appeared on page one after temporarily leaving it.
        val stored = if (new.source=="公告" && prev!=null && now-prev.checked<=RETENTION) {
            new.copy(rows=(new.rows+prev.snapshot.rows).distinctBy { it.group }.take(1000))
        } else new
        val baseline=old.baseline.filterValues { now-it.checked<=RETENTION } + (domain to Baseline(now,stored))
        val keep=old.events.filter { now-it.detectedAt<=RETENTION }
        if(prev==null || now-prev.checked>RETENTION || prev.snapshot.coverage!=new.coverage) return AcademicJournal(baseline,keep)
        val aa=prev.snapshot.rows.groupBy { it.key(new.source) }; val bb=new.rows.groupBy { it.key(new.source) }
        // An outright subset from a reportedly complete endpoint cannot confirm deletion (server may truncate).
        if (aa.isNotEmpty() && bb.size < aa.size && bb.keys.all { it in aa } && !new.counted && new.source!="公告") return old
        val d=ArrayList<Delta>()
        for ((k, values) in bb) {
            val b=values.singleOrNull() ?: continue
            val a=aa[k]?.singleOrNull()
            if(a==null && k in aa) continue
            when(new.source) {
                "课程" -> if(a!=null && !equivalent(a.location,b.location)) {
                    val msg= when { b.location.isBlank() -> "教室待核对"; a.location.isBlank() -> "地点已公布"; else -> "教室变更" }
                    val title=when { b.location.isBlank() -> "${b.name}教室待核对"
                        a.location.isBlank() -> "${b.name}地点已公布：${b.location}"
                        else -> "周${"一二三四五六日"[b.weekday-1]}${b.name}换到${b.location}" }
                    d+=Delta(msg,b,a.location,b.location,title)
                }
                "考试" -> {
                    if(a==null) d+=Delta("考试公布",b,"",listOf(b.timing,b.location).filter(String::isNotBlank).joinToString(" · "),"${b.name}考试已公布")
                    else {
                        if(!equivalent(a.timing,b.timing)) d+=Delta("考试时间",b,a.timing,b.timing,"${b.name}考试时间更新")
                        if(!equivalent(a.location,b.location)) d+=Delta("考场",b,a.location,b.location,"${b.name}考场更新")
                    }
                }
                "公告" -> if (a==null) d+=Delta("新公告",b,"",b.name,"新公告：" + b.name)
                "成绩" -> if(b.score.isNotBlank() && (a==null || !equivalent(a.score,b.score))) {
                    val first=a==null || a.score.isBlank()
                    d+=Delta(if(first) "成绩公布" else "成绩更正",b,a?.score.orEmpty(),b.score,
                        if(first) "${b.name}成绩已公布" else "${b.name}成绩有更新")
                }
            }
        }
        if(new.source=="课程") {
            val lost=aa.filterKeys { it !in bb }.values.mapNotNull { it.singleOrNull() }.filter { it.strong }.groupBy { it.group to it.week }
            val gained=bb.filterKeys { it !in aa }.values.mapNotNull { it.singleOrNull() }.filter { it.strong }.groupBy { it.group to it.week }
            lost.forEach { (k,v) ->
                val a=v.singleOrNull() ?: return@forEach
                val b=gained[k]?.singleOrNull()
                if (b==null) {
                    if(new.counted && gained[k].isNullOrEmpty()) d+=Delta("课次待核对",a,a.period()+" · "+a.location,"本次未列出，请核对教务原表",a.name+"课次待核对")
                    return@forEach
                }
                d+=Delta("课程时间",b,a.period() + a.location.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty(),
                    b.period() + b.location.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty(),"${b.name}上课时间有调整")
            }
        }
        // Collapse identical changes across teaching weeks, not across distinct classes or slots.
        val events=d.groupBy { listOf(it.kind,it.row.group,it.row.weekday,it.row.start,it.row.end,it.before,it.after) }
            .values.sortedBy { it.first().row.group + it.first().kind + it.first().row.date }.mapIndexed { i,v ->
                val h=v.first()
                ChangeEvent("$domain:$now:$i",h.kind,h.row.name,h.summary,h.before,h.after,
                    v.map { it.row.date }.filter(String::isNotBlank).distinct().sorted(),now,h.row.term,start=h.row.start,end=h.row.end,sourceGroup=if(new.source in setOf("考试","课程")) h.row.group else "")
            }
        return AcademicJournal(baseline, (events + keep).sortedByDescending { it.detectedAt }.take(500))
    }
}
