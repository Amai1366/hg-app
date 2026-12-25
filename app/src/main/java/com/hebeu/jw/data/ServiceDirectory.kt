package com.hebeu.jw.data

import com.hebeu.jw.data.model.Dest
import com.hebeu.jw.data.model.MenuItem
import com.hebeu.jw.power.PowerUiState

/** 五个主页面：顺序即底栏 / 侧栏顺序。 */
enum class MainPage(val route: String, val label: String) {
    TODAY("home", "今日"),
    TIMETABLE("timetable", "课表"),
    STUDY("study", "学习"),
    CAMPUS("campus", "校园"),
    MINE("mine", "我的");

    companion object {
        fun ofRoute(route: String?): MainPage? = entries.firstOrNull { it.route == route }
    }
}

enum class ServiceAvailability(val label: String) {
    AVAILABLE("可用"),
    NEEDS_CONFIG("需配置"),
    NEEDS_AUTH("需授权"),
    MANUAL_ONLY("仅手动"),
    UNAVAILABLE("暂不可用"),
}

/**
 * 本地服务目录条目：区分归属页、登录要求、可用性与是否可固定。
 * 动态教务菜单只作为可搜索的服务目录补充，不能覆盖本地路由。
 */
data class ServiceEntry(
    val id: String,
    val page: MainPage,
    val title: String,
    val subtitle: String = "",
    val aliases: List<String> = emptyList(),
    val iconKey: String = "apps",
    val dest: Dest,
    val requiresLogin: Boolean = true,
    val availability: ServiceAvailability = ServiceAvailability.AVAILABLE,
    val pinnable: Boolean = true,
)

enum class SettingsGroup(val id: String, val title: String) {
    APPEARANCE("appearance", "课表外观"),
    THEME("theme", "主题与材质"),
    REMINDERS("reminders", "提醒中心"),
    WIDGET("widget", "桌面组件"),
    PICKUP("pickup", "取件磁贴与快捷方式"),
    ACCOUNT("account", "教务账号"),
    SERVICES("services", "校园服务管理"),
    CACHE("data_migration", "数据与备份"),
    HELP("help", "使用帮助与隐私说明"),
    ABOUT("about", "关于");

    val route get() = "settings/$id"

    fun entry(subtitle: String, icon: String, vararg aliases: String) =
        ServiceEntry(id, MainPage.MINE, title, subtitle, aliases.toList(), icon, Dest.Native(route), requiresLogin = false)
}

object ServiceDirectory {
    const val ID_PARCEL_IDENTITY = "parcel_identity"
    const val ID_ROOMS = "rooms"
    const val ID_CAMPUS_CARD = "campus_card"
    const val ID_NEW_TODO = "new_todo"

    val DEFAULT_QUICK_ACTIONS = listOf(ID_PARCEL_IDENTITY, ID_ROOMS, "exams", ID_NEW_TODO)

    /** 主学习页直接展示的常用条目；其余校方网页仍由服务目录检索。 */
    val STUDY_OFFICE_IDS = listOf("selected_courses", "course_select", "evaluations")
    val STUDY_RESOURCE_IDS = listOf("progress", "plan", "textbook")

    val local: List<ServiceEntry> = listOf(
        ServiceEntry("assistant", MainPage.TODAY, "AI 助手", "查校园信息、添加日程", listOf("AI", "智能助手", "问答", "日程"), "sparkles", Dest.Native("assistant"), pinnable = false),
        ServiceEntry("home", MainPage.TODAY, "今日", "下一节、随手办与今天要做", listOf("首页", "今天"), "house", Dest.Native("home")),
        ServiceEntry("timetable", MainPage.TIMETABLE, "课表", "周视图、调课与校历", listOf("课程表", "周课表", "课表查询"), "calendar-days", Dest.Native("timetable")),
        ServiceEntry("study", MainPage.STUDY, "学习", "作业待办、考试与成绩", emptyList(), "book-open", Dest.Native("study")),
        ServiceEntry("campus", MainPage.CAMPUS, "校园", "取件、校园卡与宿舍用电", emptyList(), "building-2", Dest.Native("campus")),
        ServiceEntry("mine", MainPage.MINE, "我的", "个人资料、偏好与数据", emptyList(), "user-round", Dest.Native("mine")),
        ServiceEntry(
            ID_PARCEL_IDENTITY, MainPage.CAMPUS, "取件平台", "选择平台，直达菜鸟身份码、淘宝待取等入口",
            listOf("身份码", "取件码", "取件身份码", "亮码", "出示取件码", "出示身份码", "代取快递"), "qr-code", Dest.Native("parcel_identity"),
            requiresLogin = false,
        ),
        ServiceEntry(
            "parcels", MainPage.CAMPUS, "我的快递", "本机取件记录与平台包裹",
            listOf("快递", "取件记录", "包裹", "待取件"), "package", Dest.Native("parcels"), requiresLogin = false,
        ),
        ServiceEntry(
            ID_CAMPUS_CARD, MainPage.CAMPUS, "打开易校园 ↗", "校园卡服务 · 离开 HUE，打开官方应用或其下载页",
            listOf("校园卡", "饭卡", "余额", "消费记录", "易校园", "流水"), "credit-card", Dest.Native("campus_card"), requiresLogin = false,
        ),
        ServiceEntry(
            "power", MainPage.CAMPUS, "宿舍用电", "设置宿舍与查看空调余量",
            listOf("电费", "空调", "电量", "空调有电了", "电表", "余电", "宿舍电量", "查电"), "zap", Dest.Native("power"),
            requiresLogin = false,
        ),
        ServiceEntry(
            ID_ROOMS, MainPage.CAMPUS, "空闲教室", "按周次、星期、节次查空教室",
            listOf("空教室", "教室", "自习教室", "查教室"), "door-open", Dest.Native("rooms"),
        ),
        ServiceEntry(
            ID_NEW_TODO, MainPage.STUDY, "记作业", "新建作业或普通待办",
            listOf("新建待办", "添加作业", "记待办", "加作业"), "square-pen", Dest.Native("todo_new"),
            requiresLogin = false,
        ),
        ServiceEntry(
            "todos", MainPage.STUDY, "作业待办", "作业、待办与截止时间",
            listOf("作业", "待办", "任务", "今天要做"), "list-checks", Dest.Native("todos"), requiresLogin = false,
        ),
        ServiceEntry("exams", MainPage.STUDY, "考试安排", "时间、考场和座位", listOf("考试", "考场", "期末"), "calendar-check-2", Dest.Native("exams")),
        ServiceEntry(
            "grades", MainPage.STUDY, "成绩查询", "绩点、均分与课程明细",
            listOf("成绩", "绩点", "分数", "均分"), "chart-no-axes-column-increasing", Dest.Native("grades"),
        ),
        ServiceEntry("notices", MainPage.STUDY, "通知公告", "调课、补课与教务通知", listOf("教务通知", "通知", "公告"), "bell", Dest.Native("notices")),
        ServiceEntry(
            "selected_courses", MainPage.STUDY, "我的选课", "已选课程与选课结果",
            listOf("已选课程", "选课结果"), "clipboard-check", Dest.Native("selected_courses"),
        ),
        ServiceEntry(
            "course_select", MainPage.STUDY, "选退课", "选课、退课与补选在教务网页完成",
            listOf("选课", "退课", "补选", "网上选课"), "clipboard-check",
            Dest.Web("/xsxk/xsxk_index.html?gnmkdm=N253512"),
        ),
        ServiceEntry("evaluations", MainPage.STUDY, "教学评价", "评教任务与完成状态", listOf("评教", "评价"), "star", Dest.Native("evaluations")),
        ServiceEntry("progress", MainPage.STUDY, "学业情况", "绩点、学分要求与完成进度", listOf("学业", "学分", "培养进度"), "trending-up", Dest.Native("progress")),
        ServiceEntry(
            "plan", MainPage.STUDY, "培养方案", "培养方案课程", listOf("培养计划"), "network",
            Dest.ListQuery(
                "/xspyfagl/xspyfaxxwh_cxGrpyfakcxxIndex.html?doType=query&gnmkdm=N1532",
                "培养方案",
                "/xspyfagl/xspyfaxxwh_cxGrpyfakcxxIndex.html?gnmkdm=N1532",
            ),
        ),
        ServiceEntry(
            "textbook", MainPage.STUDY, "教材查询", "学期教材", listOf("教材", "课本"), "book-open",
            Dest.ListQuery(
                "/jcydgl/xsjcyd_cxJcydIndex.html?doType=query&gnmkdm=N253547",
                "教材查询",
                "/jcydgl/xsjcyd_cxJcydIndex.html?gnmkdm=N253547",
            ),
        ),
        ServiceEntry("profile", MainPage.MINE, "学籍信息", "个人基本信息", listOf("学籍", "个人信息", "资料"), "graduation-cap", Dest.Native("profile")),
        ServiceEntry(
            "calendar", MainPage.TIMETABLE, "校历", "估算教学周与开学日",
            listOf("学期日历", "教学周", "开学时间"), "calendar-range", Dest.Native("calendar"), requiresLogin = false,
        ),
        ServiceEntry(
            "layout", MainPage.MINE, "首页布局", "编辑今日卡片与快捷动作",
            listOf("编辑首页", "首页排序", "首页隐藏", "快捷方式"), "layout-grid", Dest.Native("layout"), requiresLogin = false,
        ),
        SettingsGroup.APPEARANCE.entry("周视图与列表切换", "palette", "课表显示"),
        SettingsGroup.THEME.entry("跟随系统、浅色或深色", "sparkles", "主题", "半透明", "玻璃", "外观"),
        SettingsGroup.REMINDERS.entry("课前、考试、待办与通知检测", "bell-ring", "课前提醒", "上课提醒", "通知"),
        SettingsGroup.WIDGET.entry("添加今日课表小组件", "layout-grid", "桌面小组件"),
        SettingsGroup.PICKUP.entry("查看添加与使用方法", "qr-code", "取件磁贴", "桌面快捷方式"),
        SettingsGroup.ACCOUNT.entry("登录方式、保存密码与退出登录", "user-round", "账号", "登出"),
        SettingsGroup.SERVICES.entry("管理快递、校园卡与宿舍用电", "package", "服务管理"),
        SettingsGroup.CACHE.entry("同步状态、加密备份与本地缓存", "database", "缓存管理", "清缓存", "恢复", "导出备份"),
        SettingsGroup.HELP.entry("数据来源、权限与常见问题", "circle-help", "帮助", "说明", "隐私"),
        ServiceEntry("diagnostics", MainPage.MINE, "诊断", "接口连通性与登录记录", listOf("接口诊断", "排障"), "stethoscope", Dest.Native("diagnostics")),
        SettingsGroup.ABOUT.entry("版本与数据来源", "info", "版本", "关于我们"),
    )

    val iconNames = local.mapTo(mutableSetOf()) { it.iconKey }

    // 搜索只匹配静态目录，展示时再补入当前状态，避免用个人读数匹配搜索词。
    fun ServiceEntry.withPowerState(state: PowerUiState): ServiceEntry =
        if (id != "power") this else copy(
            subtitle = state.statusText,
            availability = when {
                !state.autoMode -> ServiceAvailability.MANUAL_ONLY
                !state.hasBinding -> ServiceAvailability.NEEDS_CONFIG
                else -> ServiceAvailability.AVAILABLE
            },
        )

    private val localById = local.associateBy { it.id }

    fun byId(id: String): ServiceEntry? = localById[id]

    fun pinnableIds(): List<String> = local.filter { it.pinnable }.map { it.id }

    /** 动态教务菜单合并进服务目录，不覆盖本地路由。 */
    fun dynamic(menu: List<MenuItem>): List<ServiceEntry> {
        val out = ArrayList<ServiceEntry>()
        val seenPaths = HashSet<String>()
        for (entry in local) {
            val p = when (val d = entry.dest) {
                is Dest.Web -> d.path.substringBefore('?')
                is Dest.ListQuery -> d.path.substringBefore('?')
                else -> ""
            }
            if (p.isNotEmpty()) seenPaths.add(p)
        }
        for (m in menu) {
            val base = m.path.substringBefore('?')
            if (base.isEmpty() || base in seenPaths) continue
            if (FunctionCatalog.destForMenu(m) is Dest.Native) continue
            seenPaths.add(base)
            out.add(
                ServiceEntry(
                    id = "menu_" + base.hashCode(),
                    page = MainPage.STUDY,
                    title = m.title,
                    subtitle = m.group.ifBlank { "校方菜单" },
                    aliases = listOf("教务菜单", "网页"),
                    iconKey = FunctionCatalog.iconKeyFor(m.title, m.path),
                    dest = Dest.Web(m.path),
                    requiresLogin = true,
                    availability = ServiceAvailability.AVAILABLE,
                    pinnable = false,
                ),
            )
        }
        return out
    }

    fun all(menu: List<MenuItem> = emptyList()): List<ServiceEntry> = local + dynamic(menu)

    /** 仅检索功能名称与别名，不检索成绩、取件码、好友等个人内容。 */
    fun search(query: String, menu: List<MenuItem> = emptyList(), page: MainPage? = null): List<ServiceEntry> {
        val q = query.trim().lowercase()
        val base = all(menu).filter { page == null || it.page == page }
        if (q.isEmpty()) return base
        val terms = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return base.filter { e ->
            val hay = buildString {
                append(e.title).append(' ').append(e.subtitle).append(' ').append(e.page.label)
                e.aliases.forEach { append(' ').append(it) }
            }.lowercase()
            terms.all { hay.contains(it) }
        }.sortedWith(
            compareByDescending<ServiceEntry> { it.title.equals(q, ignoreCase = true) || it.aliases.any { a -> a.equals(q, ignoreCase = true) } }
                .thenBy { it.page.ordinal }
                .thenBy { it.title },
        )
    }

    /** 今日快捷槽：未选择过时默认四项；选择过则按保存的 ID 解析，失效项跳过。 */
    fun quickEntries(ids: List<String>): List<ServiceEntry> = ids.mapNotNull { byId(it) }

    /** 今日随手办的短标签：与目录全名区分（「取件码」/「记作业」）。 */
    fun quickLabel(entry: ServiceEntry): String = when (entry.id) {
        ID_PARCEL_IDENTITY -> "取件平台"
        ID_NEW_TODO -> "记作业"
        else -> entry.title
    }
}
