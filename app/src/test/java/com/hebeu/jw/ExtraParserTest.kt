package com.hebeu.jw

import com.hebeu.jw.data.model.RoomQuery
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.parse.parseAcademicProgress
import com.hebeu.jw.data.parse.parseEvaluations
import com.hebeu.jw.data.parse.parseFreeRooms
import com.hebeu.jw.data.parse.parseNotices
import com.hebeu.jw.data.parse.parseRoomFormOptions
import com.hebeu.jw.data.parse.parseSelectedCourses
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtraParserTest {

    // ------------------------------------------------------------ 通知正文

    @Test
    fun noticeParser_readsXxnrContent() {
        val json = """
        {"items":[{
          "id":"fixture-notice-alpha",
          "xxbt":"补课提醒：这是一条虚构的课堂通知。",
          "xxnr":"补课提醒：这是一条虚构的课堂通知。",
          "cjsj":"2040-02-01 09:00:00",
          "w_id":"fixture-writer-alpha"
        }]}
        """.trimIndent()
        val list = parseNotices(json, null)
        assertEquals(1, list.size)
        val n = list[0]
        assertTrue(n.title.startsWith("补课提醒"))
        assertEquals("2040-02-01 09:00:00", n.date)
        assertEquals(n.title, n.content)
        assertTrue(n.summary.isNotEmpty())
    }

    // ------------------------------------------------------------ 空闲教室

    @Test
    fun freeRooms_parseFieldsAndDedupe() {
        val items = listOf(
            Json.parseToJsonElement("""{"cdbh":"J01西204","cdmc":"J01西204","xqmc":"示例校区","lhmc":"第一教学楼","cdlbmc":"多媒体教室","zws":"60","cd_id":"ABC","jx0404id":"X"}""") as JsonObject,
            Json.parseToJsonElement("""{"cdbh":"J01西204","cdmc":"J01西204","xqmc":"示例校区","lhmc":"第一教学楼","cdlbmc":"多媒体教室","zws":"60"}""") as JsonObject,
            Json.parseToJsonElement("""{"cdmc":"J02南301","cdbh":"J02南301","xqmc":"示例校区","lhmc":"第二教学楼","cdlbmc":"普通教室","zws":"48"}""") as JsonObject,
        )
        val rooms = parseFreeRooms(items)
        assertEquals(2, rooms.size)
        assertEquals("J01西204", rooms[0].name)
        assertEquals("示例校区", rooms[0].campus)
        assertEquals("第一教学楼", rooms[0].building)
        assertEquals("多媒体教室", rooms[0].type)
        assertEquals("60", rooms[0].seats)
        assertFalse(rooms[0].raw.containsKey("cd_id"))
        assertFalse(rooms[0].raw.containsKey("jx0404id"))
    }

    @Test
    fun roomFormOptions_parseSelects() {
        val html = """
        <select name="xqh_id"><option value="">全部</option><option value="108" selected>示例校区</option><option value="109">老校区</option></select>
        <select name="lh"><option value="">全部</option><option value="J01">第一教学楼</option><option value="J02">第二教学楼</option></select>
        <select name="cdlb_id"><option value="">全部</option><option value="01">多媒体教室</option></select>
        """.trimIndent()
        val opts = parseRoomFormOptions(html)
        assertEquals(2, opts.campuses.size)
        assertEquals("示例校区", opts.campuses[0].label)
        assertEquals("108", opts.campuses[0].value)
        assertEquals(2, opts.buildings.size)
        assertEquals(1, opts.roomTypes.size)
    }

    @Test
    fun roomQuery_buildsBitmasks() {
        val q = RoomQuery(Term(2026, 1), week = 3, weekday = 2, periods = listOf(3, 4))
        assertEquals(1 shl 2, q.weekMask)
        assertEquals((1 shl 2) or (1 shl 3), q.periodMask)
    }

    // ------------------------------------------------------------ 我的选课

    @Test
    fun selectedCourses_parseFieldsAndFilterSensitive() {
        val json = """
        {"items":[
          {"kcmc":"示例课程1","jxbmc":"演示班1","jsmc":"示例教师1","xf":"3.0","kcxzmc":"必修","kclbmc":"专业教育","kklxmc":"主修课程","kkztmc":"开课","sfjf":"未缴","xksj":"2040-01-01 09:00:00","xnm":"2026","xqm":"3","xqhmc":"示例校区","kkxymc":"示例学院","kch":"DEMO-COURSE-1","zjhm":"fixture-document1","sjhm":"fixture-phone1","xkcx_id":"X"},
          {"kcmc":"","jxbmc":"无效行"}
        ]}
        """.trimIndent()
        val list = parseSelectedCourses(json)
        assertEquals(1, list.size)
        val c = list[0]
        assertEquals("示例课程1", c.name)
        assertEquals("示例教师1", c.teacher)
        assertEquals("3.0", c.credit)
        assertEquals("必修", c.nature)
        assertEquals("2026-2027 学年第一学期", c.termLabel)
        assertEquals("2026-1", c.termKey)
        assertEquals("示例校区", c.campus)
        assertFalse(c.raw.containsKey("zjhm"))
        assertFalse(c.raw.containsKey("sjhm"))
        assertFalse(c.raw.containsKey("xkcx_id"))
    }

    // ------------------------------------------------------------ 教学评价

    @Test
    fun evaluations_parseStatus() {
        val json = """
        {"items":[
          {"kcmc":"示例课程1","jxbmc":"演示班1","jzgmc":"示例教师1","zcmc":"教授","jgmc":"示例学院","tjzt":"-1","tjztmc":"未评","xnm":"2026","xqm":"3"},
          {"kcmc":"示例课程2","jxbmc":"演示班3","jzgmc":"示例教师2","tjzt":"1","tjztmc":"已评","xnm":"2026","xqm":"3"}
        ]}
        """.trimIndent()
        val list = parseEvaluations(json)
        assertEquals(2, list.size)
        assertEquals("未评", list[0].status)
        assertFalse(list[0].done)
        assertEquals("教授", list[0].teacherTitle)
        assertEquals("已评", list[1].status)
        assertTrue(list[1].done)
        assertEquals("2026-2027 学年第一学期", list[1].termLabel)
    }

    // ------------------------------------------------------------ 学业情况

    @Test
    fun academicProgress_parsesGpaCountsCategoriesAndCourses() {
        val html = """
        <html><body>
          <div id="alertBox">计划总课程 82 门，通过 46 门，未通过 1 门，未修 30 门，在读 5 门；计划外课程：通过 3 门，未通过 0 门</div>
          <div>平均学分绩点：<a name="showGpa" href="#">查看</a> 3.56</div>
          <ul class="treeview">
            <li xfyqjd_id="root">
              <div class="title" xfyqjd_id="c1">
                <p class="title1" id="cat1" yqzdxf="38" yxxf="24">通识教育必修课程 <span>要求学分：38</span></p>
              </div>
              <div class="more_con">
                <table><tbody>
                  <tr>
                    <td>1</td><td>2026-2027</td><td>1</td><td>MATH101</td><td>x</td><td>高等数学A(1)</td>
                    <td>80</td><td>必修</td><td>5.0</td><td>通识教育</td><td>92</td><td>4.2</td><td>92</td>
                    <td></td><td></td><td>2026</td><td>1</td>
                  </tr>
                  <tr>
                    <td>2</td><td>2025-2026</td><td>2</td><td>PHY101</td><td>x</td><td>大学物理(上)</td>
                    <td>64</td><td>必修</td><td>4.0</td><td>通识教育</td><td>83</td><td>3.3</td><td>83</td>
                    <td></td><td></td><td>2025</td><td>2</td>
                  </tr>
                </tbody></table>
              </div>
            </li>
            <li xfyqjd_id="root">
              <div class="title" xfyqjd_id="c2">
                <p class="title1" id="cat2" yqzdxf="44" yxxf="9">专业教育课程<span>要求学分：44</span></p>
              </div>
            </li>
          </ul>
        </body></html>
        """.trimIndent()
        val p = parseAcademicProgress(html)
        assertNotNull(p.gpa)
        assertEquals(3.56, p.gpa!!, 1e-9)
        assertNotNull(p.counts)
        val c = p.counts!!
        assertEquals(82, c.plannedTotal)
        assertEquals(46, c.passed)
        assertEquals(1, c.failed)
        assertEquals(30, c.notTaken)
        assertEquals(5, c.studying)
        assertEquals(3, c.outsidePassed)
        assertEquals(0, c.outsideFailed)
        assertEquals(2, p.categories.size)
        val cat1 = p.categories[0]
        assertEquals("通识教育必修课程", cat1.title)
        assertEquals(38.0, cat1.required, 1e-9)
        assertEquals(24.0, cat1.earned!!, 1e-9)
        assertEquals(14.0, cat1.remaining!!, 1e-9)
        assertEquals(2, cat1.courses.size)
        assertEquals("高等数学A(1)", cat1.courses[0].title)
        assertEquals("MATH101", cat1.courses[0].code)
        assertEquals("92", cat1.courses[0].score)
        assertEquals("4.2", cat1.courses[0].point)
        assertEquals("5.0", cat1.courses[0].credits)
        assertEquals("专业教育课程", p.categories[1].title)
        assertTrue(p.categories[1].courses.isEmpty())
        assertFalse(p.isEmpty)
    }

    @Test
    fun officialGpaFallbackAcceptsFiveAndRejectsOutOfRange() {
        assertEquals(5.0, parseAcademicProgress("<html>平均学分绩点：5.0</html>").gpa!!, 1e-9)
        assertTrue(parseAcademicProgress("<html>平均学分绩点：50.0</html>").gpa == null)
        assertEquals(2.375, parseAcademicProgress("<html>总平均绩点：2.375</html>").gpa!!, 1e-9)
        assertEquals(3.4567, parseAcademicProgress("<div>当前所有课程<a name='showGpa'>平均学分绩点</a><span>（GPA）：</span><span>3.4567</span>计划总课程119门</div>").gpa!!, 1e-9)
        assertEquals(0.0, parseAcademicProgress("<html>平均绩点：0</html>").gpa!!, 1e-9)
    }

    @Test
    fun academicProgress_blankHtmlIsEmpty() {
        assertTrue(parseAcademicProgress("").isEmpty)
        assertTrue(parseAcademicProgress("<html><body>登录已过期</body></html>").isEmpty)
    }
}
