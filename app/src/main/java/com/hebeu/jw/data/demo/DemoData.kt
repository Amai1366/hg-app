package com.hebeu.jw.data.demo

import com.hebeu.jw.data.model.AcademicProgress
import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.EvaluationItem
import com.hebeu.jw.data.model.ExamItem
import com.hebeu.jw.data.model.FreeRoom
import com.hebeu.jw.data.model.GenericListData
import com.hebeu.jw.data.model.GenericRow
import com.hebeu.jw.data.model.GradeItem
import com.hebeu.jw.data.model.MenuItem
import com.hebeu.jw.data.model.NoticeItem
import com.hebeu.jw.data.model.ProfileField
import com.hebeu.jw.data.model.ProgressCategory
import com.hebeu.jw.data.model.ProgressCounts
import com.hebeu.jw.data.model.ProgressCourse
import com.hebeu.jw.data.model.RoomFormOptions
import com.hebeu.jw.data.model.RoomOption
import com.hebeu.jw.data.model.RoomQuery
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.SelectedCourse
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.model.TermInfo

/**
 * 演示模式数据：不连接教务平台，仅用于在登录前预览界面与离线演示。
 * 所有页面都会标注“演示数据”，不会与真实数据混淆。
 */
object DemoData {
    val currentTerm = Term(2026, 1)
    private val term2 = Term(2025, 2)
    private val term3 = Term(2025, 1)

    val termInfo = TermInfo(
        terms = listOf(currentTerm, term2, term3),
        current = currentTerm,
        currentWeek = 12,
        weekEstimated = false,
    )

    val menu: List<MenuItem> = emptyList()

    const val STUDENT_ID = "DEMO-0001"
    val profile = listOf(
        ProfileField("姓名", "演示同学"), ProfileField("学号", STUDENT_ID),
        ProfileField("学院", "示例学院"), ProfileField("专业", "示例专业"),
        ProfileField("班级", "演示班"), ProfileField("校区", "示例校区"),
    )

    // Entirely invented. The same course metadata drives all corresponding screens.
    private data class Sample(val name: String, val credit: Double, val gpa: Double)
    private val courses = listOf(
        Sample("高等数学A(1)", 5.0, 3.8), Sample("设计入门", 4.0, 3.4),
        Sample("数据表达", 3.0, 4.0), Sample("创意写作", 2.0, 3.2), Sample("实验实践", 1.0, 2.4),
    )
    private val credits = courses.associate { it.name to it.credit }
    private fun sampleTeacher(i: Int) = "示例教师${i + 1}"
    private fun sampleRoom(i: Int) = "示例教室${i + 1}"
    private val sessions = courses.mapIndexed { i, c ->
        CourseSession(c.name, teacher = sampleTeacher(i), weekday = i + 1,
            startPeriod = 1 + i % 3 * 2, endPeriod = 2 + i % 3 * 2, weeks = (1..16).toSet(),
            weeksRaw = "1-16周", room = sampleRoom(i), campus = "示例校区", className = "演示班",
            courseCode = "DEMO-$i", credit = c.credit.toString())
    }

    fun schedule(term: Term) = ScheduleData(term = term,
        sessions = if (term == currentTerm) sessions else emptyList(), practical = emptyList())

    private var seq = 0
    private fun grade(term: Term, name: String, score: String, gpa: Double?, nature: String): GradeItem {
        val label = "${term.year}-${term.year + 1} 学年第${Term.cn(term.number)}学期"
        val i = seq++
        val credit = credits.getValue(name)
        return GradeItem(
            courseName = name,
            courseCode = "DEMO${100 + i}",
            score = score,
            scoreValue = score.toDoubleOrNull(),
            gpa = gpa,
            credit = credit,
            termLabel = label,
            termKey = "${term.year}-${term.number}",
            nature = nature,
            category = "演示数据",
            examType = "闭卷",
            raw = linkedMapOf(
                "课程名称" to name,
                "成绩" to score,
                "学分" to credit.toString(),
                "绩点" to (gpa?.toString() ?: "—"),
                "课程性质" to nature,
                "开课学期" to label,
                "备注" to "演示数据",
            ),
            order = i,
        )
    }

    val grades: List<GradeItem> = buildList {
        courses.forEach { add(grade(currentTerm, it.name, (50 + Math.round(it.gpa * 10)).toString(), it.gpa, "必修")) }
        add(grade(term2, courses[1].name, "85", 3.5, "选修"))
        add(grade(term2, courses[4].name, "88", 3.8, "选修"))
        add(grade(term3, courses[1].name, "86", 3.6, "选修"))
        add(grade(term3, courses[4].name, "84", 3.4, "选修"))
    }

    val exams = courses.take(3).mapIndexed { i, c ->
        val date = "2027-01-${10 + i}"
        ExamItem(c.name, courseCode = "DEMO-$i", date = date, startTime = "09:00",
            time = "$date 09:00-10:00", endTime = "10:00", room = sampleRoom(i),
            seat = (i + 1).toString(), examName = "示例考试", campus = "示例校区", order = i)
    }

    val notices = listOf(
        NoticeItem("demo-notice-a", "示例通知：查看课程安排", "2026-09-01 09:00:00", content = "这是离线演示通知，请在课表页查看虚构的课程安排。"),
        NoticeItem("demo-notice-b", "示例通知：作业练习", "2026-09-02 09:00:00", content = "你可以在待办页创建一项练习任务。"),
    )

    val roomOptions = RoomFormOptions(
        campuses = listOf(RoomOption("demo-campus", "示例校区")),
        buildings = listOf(RoomOption("demo-building", "示例教学楼")),
        roomTypes = listOf(RoomOption("demo-classroom", "普通教室")),
    )

    fun freeRooms(query: RoomQuery): List<FreeRoom> {
        if (query.campusId !in listOf("", "demo-campus") || query.buildingId !in listOf("", "demo-building")) return emptyList()
        return (0..2).map { i -> FreeRoom(sampleRoom(i), "DEMO-$i", "示例校区", "示例教学楼", "普通教室", (20 + 10 * i).toString()) }
    }

    val progress = AcademicProgress(
        // Sample a two-decimal transcript: do not expose binary floating-point noise as an official value.
        gpa = com.hebeu.jw.data.parse.computeStats(grades).avgGpa?.let { kotlin.math.round(it * 100) / 100 },
        counts = ProgressCounts(plannedTotal = 12, passed = 9, notTaken = 3),
        categories = listOf(ProgressCategory("demo-core", "演示课程", required = 30.0, earned = 25.0,
            courses = grades.map { g -> ProgressCourse(g.courseName, g.courseCode, g.credit.toString(),
                g.score, g.gpa.toString(), g.nature, g.termLabel) })),
    )

    val selectedCourses = courses.mapIndexed { i, c ->
        SelectedCourse(c.name, "演示班", sampleTeacher(i), c.credit.toString(), nature = "必修", status = "开课",
            termKey = currentTerm.key, termLabel = currentTerm.title, campus = "示例校区", college = "示例学院", code = "DEMO-$i", order = i)
    }
    val evaluations = courses.take(2).mapIndexed { i, c ->
        EvaluationItem(c.name, className = "演示班", teacher = sampleTeacher(i), status = if (i == 0) "未评" else "已评",
            termLabel = currentTerm.title, order = i)
    }

    fun genericFor(path: String): GenericListData {
        val title = when {
            path.contains("xspyfagl") -> "培养方案"
            path.contains("xspjgl") -> "教学评价"
            path.contains("xkmdcx") -> "选课查询"
            path.contains("jcydgl") -> "教材查询"
            else -> "数据列表"
        }
        val rows = courses.map { c ->
            val fields = listOf("课程名称" to c.name, "学分" to c.credit.toString(), "说明" to "虚构演示数据")
            GenericRow("$title · ${c.name}", fields, fields.toMap())
        }
        return GenericListData(rows, rows.size)
    }
}
