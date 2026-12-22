package com.hebeu.jw.data

import com.hebeu.jw.data.model.Dest
import com.hebeu.jw.data.model.FunctionEntry
import com.hebeu.jw.data.model.MenuItem

/**
 * 内置功能入口（不依赖菜单解析，保证首页永远有可用入口）。
 * 全部入口默认走原生界面；只有确实需要网页办理的动作（选课 / 评教提交等）
 * 才在对应原生页面底部提供「网页版」兜底，不再把网页作为一级入口。
 */
object FunctionCatalog {

    val builtIn: List<FunctionEntry> = listOf(
        FunctionEntry("timetable", "课表", "周视图 · 今日课程", "学习", "calendar", Dest.Native("timetable")),
        FunctionEntry("grades", "成绩", "绩点 · 均分 · 明细", "成绩", "grade", Dest.Native("grades")),
        FunctionEntry("exams", "考试安排", "时间 · 考场 · 座位", "考试", "exam", Dest.Native("exams")),
        FunctionEntry("rooms", "空闲教室", "按周次 · 星期 · 节次查空教室", "教室", "room", Dest.Native("rooms")),
        FunctionEntry("notices", "通知公告", "调课、补课与教务通知", "通知", "notice", Dest.Native("notices")),
        FunctionEntry(
            "selected", "我的选课", "已选课程与选课结果", "选课", "select",
            Dest.Native("selected_courses")
        ),
        FunctionEntry(
            "evaluation", "教学评价", "评教任务与完成状态", "教学评价", "rate",
            Dest.Native("evaluations")
        ),
        FunctionEntry("profile", "学籍信息", "个人基本信息", "学籍信息", "badge", Dest.Native("profile")),
        FunctionEntry(
            "progress", "学业情况", "绩点 · 学分要求 · 完成进度", "学籍信息", "progress",
            Dest.Native("progress")
        ),
        FunctionEntry(
            "plan", "培养方案", "培养方案课程", "培养方案", "plan",
            Dest.ListQuery(
                "/xspyfagl/xspyfaxxwh_cxGrpyfakcxxIndex.html?doType=query&gnmkdm=N1532",
                "培养方案",
                "/xspyfagl/xspyfaxxwh_cxGrpyfakcxxIndex.html?gnmkdm=N1532",
            )
        ),
        FunctionEntry(
            "textbook", "教材查询", "学期教材", "教材", "book",
            Dest.ListQuery(
                "/jcydgl/xsjcyd_cxJcydIndex.html?doType=query&gnmkdm=N253547",
                "教材查询",
                "/jcydgl/xsjcyd_cxJcydIndex.html?gnmkdm=N253547",
            )
        ),
    )

    fun iconKeyFor(title: String, path: String): String {
        val t = "$title $path"
        return when {
            t.contains("课表") || path.startsWith("/kbcx/") || path.startsWith("/kbdy/") -> "calendar"
            t.contains("成绩") || path.startsWith("/cjcx/") -> "grade"
            t.contains("考试") || path.startsWith("/kwgl/") -> "exam"
            t.contains("选课") || path.startsWith("/xsxk/") || path.startsWith("/xkcx/") -> "select"
            t.contains("评教") || t.contains("评价") || path.startsWith("/xspjgl/") -> "rate"
            t.contains("培养方案") || path.startsWith("/xspyfagl/") || path.startsWith("/jxzxjhgl/") -> "plan"
            t.contains("学籍") || path.startsWith("/xsxxxggl/") || path.startsWith("/xjkp/") -> "badge"
            t.contains("教室") || path.startsWith("/cdjy/") -> "room"
            t.contains("教材") || path.startsWith("/jcydgl/") -> "book"
            t.contains("毕业") || t.contains("学位") -> "graduate"
            t.contains("学业") || path.startsWith("/xsxy/") -> "progress"
            t.contains("通知") || path.contains("Dbsy") -> "notice"
            t.contains("实践") || t.contains("实习") -> "practice"
            t.contains("等级") || t.contains("竞赛") -> "trophy"
            else -> "apps"
        }
    }

    /** 菜单项 → 原生页面（能原生的走原生，其余才走 WebView 兜底）。 */
    fun destForMenu(item: MenuItem): Dest {
        val path = item.path
        val gn = item.gn
        return when {
            gn == "N2151" || path.startsWith("/kbcx/") -> Dest.Native("timetable")
            gn == "N305005" || path.startsWith("/cjcx/") -> Dest.Native("grades")
            gn == "N358105" || path.startsWith("/kwgl/") -> Dest.Native("exams")
            gn == "N2155" || path.startsWith("/cdjy/") -> Dest.Native("rooms")
            gn == "N105515" || path.startsWith("/xsxy/") -> Dest.Native("progress")
            gn == "N255010" || path.startsWith("/xkcx/") -> Dest.Native("selected_courses")
            gn == "N401605" || path.startsWith("/xspjgl/") -> Dest.Native("evaluations")
            path.contains("xsgrxxwh_cxXsgrxx") -> Dest.Native("profile")
            else -> Dest.Web(path)
        }
    }

    /** 合并内置入口 + 登录后从教务平台抓到的真实菜单（按路径去重）。 */
    fun allEntries(menu: List<MenuItem>): List<FunctionEntry> {
        val out = ArrayList<FunctionEntry>()
        val seenPaths = HashSet<String>()
        for (f in builtIn) {
            out.add(f)
            val p = when (val d = f.dest) {
                is Dest.Web -> d.path.substringBefore('?')
                is Dest.ListQuery -> d.path.substringBefore('?')
                else -> ""
            }
            if (p.isNotEmpty()) seenPaths.add(p)
        }
        for (m in menu) {
            val base = m.path.substringBefore('?')
            if (base.isEmpty() || base in seenPaths) continue
            if (destForMenu(m) is Dest.Native) continue // 原生入口已覆盖
            seenPaths.add(base)
            out.add(
                FunctionEntry(
                    id = "menu_" + base.hashCode(),
                    title = m.title,
                    subtitle = m.group,
                    group = m.group,
                    iconKey = iconKeyFor(m.title, m.path),
                    dest = destForMenu(m),
                )
            )
        }
        return out
    }
}
