package com.hebeu.jw

import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.parse.WeekParser
import com.hebeu.jw.data.parse.computeStats
import com.hebeu.jw.data.parse.extractSelectOptions
import com.hebeu.jw.data.parse.isInternalKey
import com.hebeu.jw.data.parse.parseCurrentWeek
import com.hebeu.jw.data.parse.parseExams
import com.hebeu.jw.data.parse.parseGenericRows
import com.hebeu.jw.data.parse.parseGrades
import com.hebeu.jw.data.parse.parseMenu
import com.hebeu.jw.data.parse.parseNotices
import com.hebeu.jw.data.parse.parseProfile
import com.hebeu.jw.data.parse.parseSchedule
import com.hebeu.jw.data.parse.parseTermInfo
import com.hebeu.jw.data.parse.prettyTermLabel
import com.hebeu.jw.data.parse.scheduleLooksValid
import com.hebeu.jw.data.parse.termSortKey
import com.hebeu.jw.data.remote.RsaCrypto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.Calendar
import javax.crypto.Cipher

class ParserTest {

    // ------------------------------------------------------------ 周次 / 节次

    @Test
    fun weekParser_handlesRangesAndParity() {
        assertEquals((1..16).toSet(), WeekParser.parse("1-16周"))
        assertEquals((1..16).filter { it % 2 == 1 }.toSet(), WeekParser.parse("1-16周(单)"))
        assertEquals((2..16).filter { it % 2 == 0 }.toSet(), WeekParser.parse("2-16周（双）"))
        assertEquals((1..8).toSet() + (10..16).toSet(), WeekParser.parse("1-8周,10-16周"))
        assertEquals(setOf(1, 3, 5), WeekParser.parse("1,3,5周"))
        assertEquals(setOf(3), WeekParser.parse("第3周"))
        assertEquals(emptySet<Int>(), WeekParser.parse(""))
        assertEquals(emptySet<Int>(), WeekParser.parse(null))
    }

    @Test
    fun periodParser_handlesFormats() {
        assertEquals(1 to 2, WeekParser.parsePeriods("1-2"))
        assertEquals(3 to 4, WeekParser.parsePeriods("3-4节"))
        assertEquals(5 to 5, WeekParser.parsePeriods("5"))
        assertEquals(1 to 4, WeekParser.parsePeriods("第1-4节"))
        assertNull(WeekParser.parsePeriods(""))
        assertNull(WeekParser.parsePeriods("abc"))
    }

    // ------------------------------------------------------------ 课表

    @Test
    fun scheduleParser_parsesKbListAndPractical() {
        val json = """
        {
          "kbList": [
            {"kcmc":"高等数学A(1)","xm":"样例授课人1","xqj":"1","jcs":"1-2","zcd":"1-16周","cdmc":"演示教室1","xqmc":"示例校区1","kch":"MATH101","xf":"5.0","jxbmc":"示例班1"},
            {"kcmc":"大学物理(上)","xm":"样例授课人2","xqj":"3","jcs":"5-6节","zcd":"1-16周(双)","cdmc":"演示教室2"},
            {"kcmc":"大学生心理健康","xm":"样例授课人3","xqjmc":"星期三","jcs":"7-8","zcd":"1-8周","cdmc":"演示教室3"},
            {"kcmc":"缺少星期","xm":"某老师","jcs":"1-2","zcd":"1-16周"}
          ],
          "sjkList": [
            {"kcmc":"金工实习","xm":"样例授课人5","zcd":"10-13周","cdmc":"演示教室4"}
          ]
        }
        """.trimIndent()
        assertTrue(scheduleLooksValid(json))
        val data = parseSchedule(json, Term(2026, 1))
        assertEquals(3, data.sessions.size)
        val math = data.sessions[0]
        assertEquals("高等数学A(1)", math.name)
        assertEquals(1, math.weekday)
        assertEquals(1, math.startPeriod)
        assertEquals(2, math.endPeriod)
        assertEquals((1..16).toSet(), math.weeks)
        assertEquals("演示教室1", math.room)
        assertEquals("样例授课人1", math.teacher)
        val physics = data.sessions[1]
        assertEquals(3, physics.weekday)
        assertEquals(5, physics.startPeriod)
        assertEquals(6, physics.endPeriod)
        assertEquals((2..16).filter { it % 2 == 0 }.toSet(), physics.weeks)
        // xqjmc 兜底解析星期
        assertEquals(3, data.sessions[2].weekday)
        assertEquals(1, data.practical.size)
        assertEquals("金工实习", data.practical[0].name)
        assertEquals(20, data.maxWeek)
        assertFalse(scheduleLooksValid("""{"error":"session"}"""))
    }

    // ------------------------------------------------------------ 成绩 / 统计

    @Test
    fun gradeParser_andStats() {
        val json = """
        {
          "items": [
            {"kcmc":"高等数学A(1)","kch":"MATH101","cj":"90","jd":"4.0","xf":"2.0","kksj":"2026-2027-1","kcxz":"必修","kcgs":"学科基础","xm":"样例授课人1"},
            {"kcmc":"大学英语(1)","cj":"80","jd":"3.0","xf":"3.0","kksj":"2026-2027-1","kcxz":"必修"},
            {"kcmc":"大学生心理健康","cj":"优秀","jd":"4.5","xf":"1.0","kksj":"2026-2027-1","kcxz":"必修"},
            {"kcmc":"大学物理实验","cj":"55","jd":"0.0","xf":"1.0","kksj":"2025-2026-2","kcxz":"必修"},
            {"kcmc":"","cj":"60"}
          ],
          "totalResult": 5
        }
        """.trimIndent()
        val grades = parseGrades(json)
        assertEquals(4, grades.size)
        val math = grades[0]
        assertEquals("2026-2027 学年第一学期", math.termLabel)
        assertEquals("2026-1", math.termKey)
        assertEquals(90.0, math.scoreValue!!, 1e-9)
        assertEquals(4.0, math.gpa!!, 1e-9)
        assertEquals(2.0, math.credit!!, 1e-9)
        assertEquals("必修", math.nature)
        assertFalse(math.failed)
        val mental = grades[2]
        assertNull(mental.scoreValue)
        assertTrue(mental.passed)
        val failed = grades[3]
        assertTrue(failed.failed)
        assertEquals("2025-2", failed.termKey)

        val stats = computeStats(grades)
        // 数值成绩：90*2 + 80*3 + 55*1 = 475 / 6 学分
        assertEquals(475.0 / 6.0, stats.weightedAvg!!, 1e-6)
        // 绩点：(4*2 + 3*3 + 4.5*1 + 0*1) / 7
        assertEquals(21.5 / 7.0, stats.avgGpa!!, 1e-6)
        assertEquals(7.0, stats.totalCredits, 1e-9)
        assertEquals(6.0, stats.passedCredits, 1e-9)
        assertEquals(1, stats.failCount)
        assertEquals(4, stats.courseCount)
    }

    @Test
    fun termLabelHelpers() {
        assertEquals("2024-2025 学年第二学期", prettyTermLabel("2024-2025-2"))
        assertEquals("2024-2025 学年第一学期", prettyTermLabel("2024-2025学年第一学期"))
        assertEquals("2024-2", termSortKey("2024-2025-2"))
        assertEquals("2024-1", termSortKey("2024-2025学年第一学期"))
        assertEquals(Term(2024, 2), Term.fromLabel("2024-2025-2"))
        assertEquals(Term(2024, 3), Term.fromLabel("2024-2025学年第三学期"))
        assertNull(Term.fromLabel("乱写的"))
        assertEquals(Term(2026, 1), Term.from("2026", "3"))
        assertEquals(Term(2026, 2), Term.from("2026", "12"))
        assertEquals("3", Term(2026, 1).xqm)
        assertEquals("12", Term(2026, 2).xqm)
    }

    @Test
    fun heuristicTerm() {
        fun cal(y: Int, m: Int): Calendar = Calendar.getInstance().apply {
            set(Calendar.YEAR, y); set(Calendar.MONTH, m - 1); set(Calendar.DAY_OF_MONTH, 15)
        }
        assertEquals(Term(2026, 1), Term.heuristic(cal(2026, 10)))
        assertEquals(Term(2025, 2), Term.heuristic(cal(2026, 3)))
        assertEquals(Term(2025, 1), Term.heuristic(cal(2026, 1)))
    }

    // ------------------------------------------------------------ 考试

    @Test
    fun examParser_extractsDateAndTime() {
        val json = """
        {"items":[
          {"kcmc":"大学英语(1)","kssj":"2040-04-02 14:30-16:30","cdmc":"演示教室5","zwh":"8","ksmc":"期末考试","xqmc":"示例校区1"},
          {"kcmc":"高等数学A(1)","ksrq":"2040-04-01","kssj":"09:00-11:00","cdmc":"演示教室1","zwh":"12"},
          {"kcmc":"程序设计基础","kssj":"2040-04-03 14:30~16:30","jxlmc":"计算机中心","cdmc":"401","zwh":"5"}
        ]}
        """.trimIndent()
        val exams = parseExams(json)
        assertEquals(3, exams.size)
        assertEquals("高等数学A(1)", exams[0].courseName)
        assertEquals("2040-04-01", exams[0].date)
        assertEquals("09:00", exams[0].startTime)
        assertEquals("演示教室1", exams[0].room)
        assertEquals("2040-04-02", exams[1].date)
        assertEquals("14:30", exams[1].startTime)
        assertEquals("8", exams[1].seat)
        assertEquals("计算机中心 401", exams[2].room)
    }

    // ------------------------------------------------------------ 学籍信息

    @Test
    fun profileParser_bootstrapLayout() {
        val html = """
        <form>
          <div class="form-group col-sm-6"><label class="col-sm-4 control-label">姓名：</label>
            <div class="col-sm-8"><p class="form-control-static">测试甲</p></div></div>
          <div class="form-group col-sm-6"><label>学号：</label>
            <div class="col-sm-8"><p class="form-control-static">FIXTURE-STUDENT-1</p></div></div>
          <div class="form-group"><label>学院</label><div><p class="form-control-static">示例学院</p></div></div>
        </form>
        """.trimIndent()
        val fields = parseProfile(html).associate { it.label to it.value }
        assertEquals("测试甲", fields["姓名"])
        assertEquals("FIXTURE-STUDENT-1", fields["学号"])
        assertEquals("示例学院", fields["学院"])
    }

    @Test
    fun profileParser_tableFallback() {
        val html = """
        <table>
          <tr><th>姓名</th><td>测试乙</td><th>学号</th><td>FIXTURE-STUDENT-2</td></tr>
          <tr><th>专业</th><td>示例专业</td><th>班级</th><td>示例班乙</td></tr>
        </table>
        """.trimIndent()
        val fields = parseProfile(html).associate { it.label to it.value }
        assertEquals("测试乙", fields["姓名"])
        assertEquals("FIXTURE-STUDENT-2", fields["学号"])
        assertEquals("示例专业", fields["专业"])
        assertEquals("示例班乙", fields["班级"])
    }

    // ------------------------------------------------------------ 菜单

    @Test
    fun menuParser_extractsEntriesAndGroups() {
        val html = """
        <ul>
          <li><a href="javascript:void(0);" onclick="openMenu('N2151','课表查询','/kbcx/xskbcx_cxXskbIndex.html?gnmkdm=N2151')">课表查询</a></li>
          <li><a onclick="openMenu('N305005','成绩查询','/cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005')">成绩查询</a></li>
          <li><a href="/xsxk/xsxk_index.html?gnmkdm=N253512">学生选课</a></li>
          <li><a href="/xtgl/index_initMenu.html">首页</a></li>
          <li><a href="/xtgl/login_slogin.html">登录</a></li>
          <li><a href="javascript:void(0);">没有路径</a></li>
        </ul>
        """.trimIndent()
        val items = parseMenu(html)
        assertEquals(3, items.size)
        assertEquals("课表查询", items[0].title)
        assertEquals("/kbcx/xskbcx_cxXskbIndex.html?gnmkdm=N2151", items[0].path)
        assertEquals("N2151", items[0].gn)
        assertEquals("学习", items[0].group)
        assertEquals("成绩", items[1].group)
        assertEquals("选课", items[2].group)
        assertEquals("N253512", items[2].gn)
    }

    // ------------------------------------------------------------ 学期 / 当前周

    @Test
    fun termInfo_parsesSelectsAndCurrentWeek() {
        val html = """
        <select name="xnm" id="xnm">
          <option value="2024">2024-2025</option>
          <option value="2025" selected>2025-2026</option>
          <option value="2026">2026-2027</option>
        </select>
        <select name="xqm" id="xqm">
          <option value="3">1</option>
          <option value="12" selected>2</option>
          <option value="16">3</option>
        </select>
        <input type="hidden" id="dqzc" value="12"/>
        """.trimIndent()
        assertEquals(3, extractSelectOptions(html, "xnm").size)
        assertEquals(12, parseCurrentWeek(html))
        val info = parseTermInfo(html)
        assertNotNull(info)
        assertEquals(Term(2025, 2), info!!.current)
        assertEquals(12, info.currentWeek)
        assertFalse(info.weekEstimated)
        assertTrue(info.terms.contains(Term(2024, 1)))
        assertTrue(info.terms.contains(Term(2026, 3)))
        // 默认降序：2026 在前
        assertEquals(2026, info.terms.first().year)
        // 没有选中的 option 时兜底取第一个
        val noSelected = """<select name="xnm"><option value="2026">2026-2027</option></select>
            <select name="xqm"><option value="3">1</option></select>"""
        val info2 = parseTermInfo(noSelected)
        assertEquals(Term(2026, 1), info2!!.current)
        assertTrue(info2.weekEstimated)
        assertNull(info2.currentWeek)
    }

    // ------------------------------------------------------------ 通知 / 通用列表

    @Test
    fun noticeParser_jsonAndHtmlFallback() {
        val json = """{"items":[{"bt":"关于期末考试安排的通知","fbsj":"2026-12-10 09:00:00","xwid":"abc123"},{"bt":"第二条通知标题","fbsj":"2026-12-08"}]}"""
        val fromJson = parseNotices(json, null)
        assertEquals(2, fromJson.size)
        assertEquals("关于期末考试安排的通知", fromJson[0].title)
        assertEquals("abc123", fromJson[0].id)
        assertEquals("2026-12-10 09:00:00", fromJson[0].date)

        val html = """<a href="index_cxDbsyView.html?xwid=xyz789">教务处关于元旦放假期间调课安排的通知</a><a href="/foo">太短</a>"""
        val fromHtml = parseNotices(null, html)
        assertEquals(1, fromHtml.size)
        assertEquals("xyz789", fromHtml[0].id)
        assertEquals("/xtgl/index_cxDbsyView.html?xwid=xyz789", fromHtml[0].url)
    }

    @Test
    fun genericRows_filterInternalFieldsAndMapLabels() {
        assertTrue(isInternalKey("jx0404id"))
        assertTrue(isInternalKey("kcid"))
        assertTrue(isInternalKey("queryModel.showCount"))
        assertFalse(isInternalKey("kcmc"))
        val items = listOf(
            Json.parseToJsonElement(
                """{"kcmc":"高等数学A(1)","kch":"MATH101","xf":"5.0","kcxz":"必修","jx0404id":"ABC123","kch_id":"MATH101","kcid":"X1","jxb_id":"J1"}"""
            ) as JsonObject,
            Json.parseToJsonElement("""{"kcmc":"","mc":"某条目","bz":"备注"}""") as JsonObject,
        )
        val rows = parseGenericRows(items)
        assertEquals(2, rows.size)
        assertEquals("高等数学A(1)", rows[0].title)
        val fields = rows[0].fields.toMap()
        assertEquals("MATH101", fields["课程代码"])
        assertEquals("5.0", fields["学分"])
        assertEquals("必修", fields["课程性质"])
        assertFalse(rows[0].raw.containsKey("jx0404id"))
        assertFalse(rows[0].raw.containsKey("kcid"))
        assertEquals("某条目", rows[1].title)
    }

    // ------------------------------------------------------------ RSA 加密

    @Test
    fun rsaEncrypt_canBeDecryptedByStandardPkcs1Cipher() {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(1024)
        val kp = gen.generateKeyPair()
        val pub = kp.public as RSAPublicKey
        val k = (pub.modulus.bitLength() + 7) / 8
        val nBytes = pub.modulus.toByteArray().let { if (it.size > k) it.copyOfRange(it.size - k, it.size) else it.copyOfRange(0, it.size) }
        // 与正方返回格式一致：Base64（不补前导零）
        val modulusB64 = Base64.getEncoder().encodeToString(nBytes)
        val exponentB64 = Base64.getEncoder().encodeToString(pub.publicExponent.toByteArray())

        val password = "Hebeu@2026-测试"
        val encrypted = RsaCrypto.encrypt(password, modulusB64, exponentB64)
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, kp.private)
        val plain = String(cipher.doFinal(Base64.getDecoder().decode(encrypted)), Charsets.UTF_8)
        assertEquals(password, plain)
        assertEquals(1024, RsaCrypto.modulusBits(modulusB64))
    }
}
