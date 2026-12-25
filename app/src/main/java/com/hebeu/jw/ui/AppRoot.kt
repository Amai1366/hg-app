package com.hebeu.jw.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.hebeu.jw.AppContainer
import com.hebeu.jw.update.AppUpdateHost
import com.hebeu.jw.data.MainPage
import com.hebeu.jw.data.ServiceDirectory
import com.hebeu.jw.data.KEY_LEGACY_TAB_INDEX
import com.hebeu.jw.data.KEY_MAIN_ROUTE
import com.hebeu.jw.data.LegacyNavTarget
import com.hebeu.jw.data.SettingsGroup
import com.hebeu.jw.data.ServiceEntry
import com.hebeu.jw.data.migrateLegacyTabIndex
import com.hebeu.jw.data.tabIndexOf
import com.hebeu.jw.data.model.Dest
import com.hebeu.jw.data.model.NoticeItem
import com.hebeu.jw.data.repo.AuthState
import com.hebeu.jw.parcel.PickupDestination
import com.hebeu.jw.parcel.ui.openPickupDestination
import com.hebeu.jw.parcel.ui.ParcelActivity
import com.hebeu.jw.ui.adaptive.JwPageFrame
import com.hebeu.jw.ui.adaptive.LocalJwBottomInset
import com.hebeu.jw.ui.adaptive.LocalJwLayout
import com.hebeu.jw.ui.adaptive.jwSystemBottomInset
import com.hebeu.jw.ui.adaptive.rememberJwLayout
import com.hebeu.jw.ui.components.JwNavRail
import com.hebeu.jw.ui.components.JwBottomScrim
import com.hebeu.jw.ui.components.JwTextAction
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.hebeu.jw.ui.kit.CampusTabItem
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIconStyle
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusNavHost
import com.hebeu.jw.ui.kit.CampusTabScaffold
import com.hebeu.jw.ui.kit.CampusTabScaffoldDefaults
import com.hebeu.jw.ui.kit.rememberCampusNavigator
import com.hebeu.jw.ui.kit.rememberCampusTabScaffoldState
import com.hebeu.jw.ui.kit.CampusSchemeMode
import com.hebeu.jw.ui.kit.CampusDefaults
import com.hebeu.jw.ui.kit.CampusTheme

/** 外观主题偏好：system / light / dark（默认跟随系统，可显式切到浅色或深色）。 */
const val KEY_THEME_MODE = "theme_mode"
const val KEY_GLASS = "glass_on"

/** 五栏导航的稳定路由与旧版索引迁移键。 */
val MAIN_ROUTES: Set<String> = MainPage.entries.map { it.route }.toSet()

fun themeModeToScheme(mode: String): CampusSchemeMode = when (mode) {
    "light" -> CampusSchemeMode.Light
    "dark" -> CampusSchemeMode.Dark
    else -> CampusSchemeMode.System
}

@Composable
fun AppRoot(
    container: AppContainer,
    openTab: StateFlow<Pair<String, Long>?>? = null,
) {
    val vm: MainViewModel = viewModel(
        factory = viewModelFactory { initializer { MainViewModel(container) } },
    )
    val auth by vm.authState.collectAsStateWithLifecycle()
    val archiveBusy by vm.archiveBusy.collectAsStateWithLifecycle()
    var hideArchiveNotice by remember(archiveBusy, (auth as? AuthState.LoggedIn)?.username) { mutableStateOf(false) }
    val prefs = container.prefs
    val context = LocalContext.current
    val onOpenParcels = remember(context) {
        { context.startActivity(Intent(context, ParcelActivity::class.java)) }
    }

    // 外观：主题（跟随系统 / 浅色 / 深色）与半透明材质开关都持久化
    var themeMode by remember { mutableStateOf(prefs.getString(KEY_THEME_MODE, "system") ?: "system") }
    var glassOn by remember { mutableStateOf(prefs.getBoolean(KEY_GLASS, true)) }

    // 应用内入口每次都显示平台，系统磁贴仍使用用户最近选择。
    var identityChooser by remember { mutableStateOf(false) }

    CampusTheme(mode = themeModeToScheme(themeMode), translucent = glassOn) {
        AppUpdateHost {
            when (val a = auth) {
                AuthState.Loading -> SplashScreen("正在恢复登录状态…", vm::cancelRestore)
                AuthState.Exiting -> SplashScreen("正在退出登录…")
                is AuthState.LoggedIn -> MainScaffold(
                    vm = vm,
                    petOwner = a,
                    openTab = openTab,
                    onOpenParcels = onOpenParcels,
                    onOpenIdentity = { identityChooser = true },
                    glassOn = glassOn,
                    onGlassChange = {
                        glassOn = it
                        prefs.edit { putBoolean(KEY_GLASS, it) }
                    },
                    themeMode = themeMode,
                    onThemeChange = {
                        themeMode = it
                        prefs.edit { putString(KEY_THEME_MODE, it) }
                    },
                )
                is AuthState.LoggedOut -> {
                    // 登录页在平板 / 桌面窗口上居中收窄，避免输入框横跨整屏
                    val layout = rememberJwLayout()
                    CompositionLocalProvider(LocalJwLayout provides layout) {
                        JwPageFrame(maxWidth = layout.formMaxWidth) {
                            LoggedOutAccess(vm, container, a, onOpenParcels, onOpenIdentity = { identityChooser = true })
                        }
                    }
                }
            }

            if (archiveBusy && auth is AuthState.LoggedIn && !hideArchiveNotice) {
                AlertDialog(
                    onDismissRequest = { hideArchiveNotice = true },
                    title = { Text("正在恢复备份") },
                    text = { Text("恢复结束前，暂不可修改待办、课表、首页布局、伙伴或学习资料。可关闭提示继续查看；若退出账号，将停止后续类别，已经开始的写入可能完成。") },
                    confirmButton = {
                        androidx.compose.material3.TextButton({ hideArchiveNotice = true }) { Text("继续查看") }
                    },
                )
            }

            if (identityChooser) {
                val cs = CampusTheme.colorScheme
                AlertDialog(
                    onDismissRequest = { identityChooser = false },
                    containerColor = cs.surface,
                    title = { Text("选择取件平台", style = CampusTheme.textStyles.titleLarge, color = cs.onSurface) },
                    text = {
                        Column {
                            PickupDestination.entries.forEach { destination ->
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable {
                                        if (openPickupDestination(context, destination)) {
                                            destination.platform?.let(container.parcelIdentity::setPreferred)
                                            identityChooser = false
                                        } else {
                                            Toast.makeText(context, "无法打开${destination.label}，请检查对应应用或浏览器。", Toast.LENGTH_LONG).show()
                                        }
                                    }.padding(horizontal = 4.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(destination.label, Modifier.weight(1f), style = CampusTheme.textStyles.body, color = cs.primary)
                                    CampusIcon("chevron-right", size = 16.dp, tint = cs.primary, contentDescription = null)
                                }
                            }
                        }
                    },
                    confirmButton = { JwTextAction("取消", onClick = { identityChooser = false }) },
                )
            }
        }
    }
}

@Composable
private fun SplashScreen(message: String, onCancel: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize().background(CampusDefaults.groupedBackground()), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(72.dp).clip(CampusTheme.shapes.extraLarge).background(CampusTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                CampusIcon("graduation-cap", tint = CampusTheme.colorScheme.onPrimary, size = 40.dp, contentDescription = null)
            }
            Spacer(Modifier.height(16.dp))
            Text("HUE助手", style = CampusTheme.textStyles.titleLarge, color = CampusTheme.colorScheme.onBackground)
            Spacer(Modifier.height(6.dp))
            Text(message, style = CampusTheme.textStyles.footnote, color = CampusTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            if (onCancel != null) {
                Text(
                    "暂停恢复",
                    modifier = Modifier
                        .clip(CampusTheme.shapes.full)
                        .clickable { onCancel() }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    color = CampusTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun MainScaffold(
    vm: MainViewModel,
    petOwner: AuthState.LoggedIn,
    openTab: StateFlow<Pair<String, Long>?>? = null,
    onOpenParcels: (() -> Unit)? = null,
    onOpenIdentity: () -> Unit,
    glassOn: Boolean,
    onGlassChange: (Boolean) -> Unit,
    themeMode: String,
    onThemeChange: (String) -> Unit,
) {
    val layout = rememberJwLayout()
    val nav = rememberCampusNavigator("home")
    val tabState = rememberCampusTabScaffoldState()
    val tabRequests = openTab ?: remember { MutableStateFlow<Pair<String, Long>?>(null) }
    val tabRequest by tabRequests.collectAsStateWithLifecycle()
    val tabStateHolder = rememberSaveableStateHolder()
    val petSeen = remember(vm, petOwner.username, petOwner.demo) {
        vm.foregroundPetCues(petOwner.username, petOwner.demo)
    }
    val activity = androidx.activity.compose.LocalActivity.current
    androidx.lifecycle.compose.LifecycleStartEffect(vm, activity) {
        onStopOrDispose { if (activity?.isChangingConfigurations != true) petSeen.clear() }
    }
    val context = LocalContext.current
    val prefs = vm.prefs
    var listMode by remember { mutableStateOf(prefs.getBoolean("timetable_list_mode", false)) }
    fun setTimetableMode(list: Boolean) {
        listMode = list
        prefs.edit { putBoolean("timetable_list_mode", list) }
    }
    var searchPage by remember { mutableStateOf<MainPage?>(null) }

    fun persistRoute(route: String) {
        prefs.edit {
            putString(KEY_MAIN_ROUTE, route)
            remove(KEY_LEGACY_TAB_INDEX)
        }
    }

    // 切到主标签时同时清空导航栈，保证一次点击到达、按返回不会露出旧目录（P0-3）
    fun goTab(route: String) {
        while (nav.canPop) {
            if (!nav.pop()) break
        }
        tabState.select(tabIndexOf(route))
        persistRoute(route)
    }

    fun openEntry(entry: ServiceEntry) {
        when (val d = entry.dest) {
            is Dest.Native -> when (d.route) {
                "home", "timetable", "study", "campus", "mine" -> goTab(d.route)
                "parcels" -> onOpenParcels?.invoke()
                "parcel_identity" -> onOpenIdentity()
                ServiceDirectory.ID_CAMPUS_CARD -> com.hebeu.jw.card.launchYixiaoyuan(context)
                "todo_new" -> {
                    vm.requestNewTodo(homework = true)
                    nav.push("todo_new")
                }
                "search" -> {
                    searchPage = null
                    nav.push("search")
                }
                else -> nav.push(d.route)
            }
            is Dest.ListQuery -> {
                vm.requestList(d.path, d.title, d.webPath)
                nav.push("list")
            }
            is Dest.Web -> {
                vm.requestWeb(d.path, entry.title)
                nav.push("web")
            }
        }
    }

    fun openWeb(path: String, title: String) {
        vm.requestWeb(path, title)
        nav.push("web")
    }

    fun openNotice(n: NoticeItem) {
        vm.requestNotice(n)
        nav.push("notice")
    }

    // 恢复上次主页面；只对能识别的旧版索引执行迁移
    LaunchedEffect(Unit) {
        val savedRoute = prefs.getString(KEY_MAIN_ROUTE, null)
        val target = if (savedRoute != null && savedRoute in MAIN_ROUTES) {
            LegacyNavTarget(savedRoute)
        } else if (prefs.contains(KEY_LEGACY_TAB_INDEX)) {
            migrateLegacyTabIndex(prefs.getInt(KEY_LEGACY_TAB_INDEX, -1))
        } else {
            LegacyNavTarget("home")
        }
        tabState.select(tabIndexOf(target.route))
        persistRoute(target.route)
        if (target.openGrades) nav.push("grades")
    }

    LaunchedEffect(tabRequest) {
        val req = tabRequest ?: return@LaunchedEffect
        val route = req.first
        when {
            route.startsWith("todo-alert/") -> vm.taskFromAlert(route)?.let { id ->
                goTab("study"); vm.openTodo(id); nav.push("todos")
            }
            route.startsWith("power-alert/") -> {
                val username = (vm.authState.value as? AuthState.LoggedIn)?.username
                if (username != null && vm.powerController.acceptsAlert(username, route.substringAfter('/'))) {
                    goTab("campus")
                    nav.push("power")
                }
            }
            route in MAIN_ROUTES -> goTab(route)
            route == "grades" -> {
                goTab("study")
                nav.push("grades")
            }
            route == "all_functions" -> {
                searchPage = null
                goTab("home")
                nav.push("search")
            }
            route == "settings" -> {
                goTab("mine")
                nav.push("settings")
            }
            route == ServiceDirectory.ID_CAMPUS_CARD -> goTab("campus") // Legacy external intents must not launch another app on their own.
            route == "parcels" -> onOpenParcels?.invoke()
            else -> nav.push(route)
        }
        (tabRequests as? MutableStateFlow<Pair<String, Long>?>)?.value = null
    }

    // 从快递页等外部页面返回时刷新摘要
    LifecycleResumeEffect(Unit) {
        vm.refreshParcelSummary()
        onPauseOrDispose { }
    }

    val tabs = remember {
        persistentListOf(
            CampusTabItem(
                label = "今日",
                selectedIcon = { tint -> CampusIcon("house", tint = tint, style = CampusIconStyle.Filled) },
            ) { tint -> CampusIcon("house", tint = tint) },
            CampusTabItem(
                label = "课表",
                selectedIcon = { tint -> CampusIcon("calendar-days", tint = tint, style = CampusIconStyle.Filled) },
            ) { tint -> CampusIcon("calendar-days", tint = tint) },
            CampusTabItem(
                label = "学习",
                selectedIcon = { tint -> CampusIcon("book-open", tint = tint, style = CampusIconStyle.Filled) },
            ) { tint -> CampusIcon("book-open", tint = tint) },
            CampusTabItem(
                label = "校园",
                selectedIcon = { tint -> CampusIcon("building-2", tint = tint, style = CampusIconStyle.Filled) },
            ) { tint -> CampusIcon("building-2", tint = tint) },
            CampusTabItem(
                label = "我的",
                selectedIcon = { tint -> CampusIcon("user-round", tint = tint, style = CampusIconStyle.Filled) },
            ) { tint -> CampusIcon("user-round", tint = tint) },
        )
    }

    val selectedRoute: String = MainPage.entries.getOrElse(tabState.selectedIndex) { MainPage.TODAY }.route

    // 主页面非「今日」且无二级页时，系统返回回到今日；今日根页遵循系统退出行为
    BackHandler(enabled = selectedRoute != "home" && !nav.canPop) {
        goTab("home")
    }

    fun openSearch(page: MainPage?) {
        searchPage = page
        nav.push("search")
    }

    // 五个主页面：底部栏模式由 CampusTabScaffold 分页保活，宽屏模式由 SaveableStateHolder 保留各自滚动位置
    val tabPage: @Composable (String) -> Unit = { route ->
        tabStateHolder.SaveableStateProvider(route) {
            when (route) {
                "timetable" -> TimetableScreen(
                    vm = vm,
                    listMode = listMode,
                    onListModeChange = ::setTimetableMode,
                    onOpenSettings = { nav.push(SettingsGroup.APPEARANCE.route) },
                    onOpenCalendar = { nav.push("calendar") },
                    onSharedTime = { nav.push("free_time") },
                    onNewTodo = { course ->
                        vm.requestNewTodo(course)
                        nav.push("todo_new")
                    },
                )
                "study" -> StudyScreen(
                    vm = vm,
                    onOpenRoute = { if (it in MAIN_ROUTES) goTab(it) else nav.push(it) },
                    onOpenNotice = { openNotice(it) },
                    onOpenEntry = ::openEntry,
                    onNewTodo = {
                        vm.requestNewTodo(homework = true)
                        nav.push("todo_new")
                    },
                    onSearch = { openSearch(MainPage.STUDY) },
                )
                "campus" -> CampusScreen(
                    vm = vm,
                    onOpenRoute = { if (it in MAIN_ROUTES) goTab(it) else nav.push(it) },
                    onOpenParcels = { onOpenParcels?.invoke() },
                    onOpenIdentity = onOpenIdentity,
                    onSearch = { openSearch(MainPage.CAMPUS) },
                )
                "mine" -> MineScreen(
                    vm = vm,
                    onOpenRoute = { if (it in MAIN_ROUTES) goTab(it) else nav.push(it) },
                    listMode = listMode,
                    themeMode = themeMode,
                    glassOn = glassOn,
                )
                else -> HomeScreen(
                    vm = vm,
                    petSeen = petSeen,
                    onOpenRoute = { if (it in MAIN_ROUTES) goTab(it) else nav.push(it) },
                    onOpenNotice = { openNotice(it) },
                    onOpenEntry = ::openEntry,
                    onEditLayout = { nav.push("layout") },
                    onSearch = { openSearch(null) },
                    onOpenParcels = { onOpenParcels?.invoke() },
                )
            }
        }
    }

    val secondaryRoute: @Composable (String) -> Unit = { route ->
        val group = SettingsGroup.entries.firstOrNull { it.route == route }
        when (route) {
            "assistant" -> AssistantScreen(vm.assistant, vm, prefs = vm.prefs, onBack = { nav.pop() }, onOpen = ::openEntry,
                onLocalRoute = { r -> if (r in setOf("todos", "changes", "rooms", "rooms_gap", "study_review")) nav.push(r) })
            "grades" -> GradesScreen(vm, onBack = { nav.pop() })
            "exams" -> ExamsScreen(vm, onBack = { nav.pop() })
            "changes" -> ChangesScreen(vm, onBack = { nav.pop() })
            "free_time" -> SharedFreeTimeScreen(vm, onBack = { nav.pop() })
            "rooms_gap" -> RoomsScreen(vm, onBack = { nav.pop() }, onOpenWeb = { p, t -> openWeb(p, t) }, presetStudyGap = true,
                onOpenTask = { id -> if (vm.todos.value.any { it.id == id && !it.done }) { vm.openTodo(id); nav.push("todos") } })
            "study_review" -> StudyReviewScreen(vm, onBack = { nav.pop() }, onTasks = { nav.push("todos") })
            "campus_card" -> LaunchedEffect(Unit) { goTab("campus") } // Old restored navigation stack.
            "profile" -> ProfileScreen(vm, onBack = { nav.pop() })
            "progress" -> ProgressScreen(vm, onBack = { nav.pop() }, onOpenWeb = { p, t -> openWeb(p, t) })
            "rooms" -> RoomsScreen(vm, onBack = { nav.pop() }, onOpenWeb = { p, t -> openWeb(p, t) })
            "rooms_now" -> RoomsScreen(vm, onBack = { nav.pop() }, onOpenWeb = { p, t -> openWeb(p, t) }, presetCurrentPeriod = true)
            "selected_courses" -> SelectedCoursesScreen(vm, onBack = { nav.pop() }, onOpenWeb = { p, t -> openWeb(p, t) })
            "evaluations" -> EvaluationsScreen(vm, onBack = { nav.pop() }, onOpenWeb = { p, t -> openWeb(p, t) })
            "notices" -> NoticeListScreen(vm, onBack = { nav.pop() }, onOpenNotice = { openNotice(it) })
            "notice" -> NoticeDetailScreen(vm, onBack = { nav.pop() }, onOpenWeb = { p, t -> openWeb(p, t) })
            "settings", group?.route -> SettingsScreen(
                group = group,
                listMode = listMode,
                onListModeChange = ::setTimetableMode,
                onOpenEntry = ::openEntry,
                vm = vm,
                onBack = { nav.pop() },
                onOpenDiagnostics = { nav.push("diagnostics") },
                onOpenChanges = { nav.push("changes") },
                glassOn = glassOn,
                onGlassChange = onGlassChange,
                themeMode = themeMode,
                onThemeChange = onThemeChange,
            )
            "diagnostics" -> DiagnosticsScreen(vm, onBack = { nav.pop() })
            "list" -> GenericListScreen(vm, onBack = { nav.pop() }, onOpenWeb = { p, t -> openWeb(p, t) })
            "layout" -> HomeLayoutScreen(vm, onBack = { nav.pop() })
            "todos" -> TodosScreen(vm, onBack = { nav.pop() })
            "todo_new" -> TodosScreen(vm, startNew = true, closeAfterSave = true, onBack = { nav.pop() })
            "power" -> PowerScreen(vm, onBack = { nav.pop() })
            "calendar" -> CalendarScreen(vm, onBack = { nav.pop() })
            "weather" -> WeatherInfoScreen(onBack = { nav.pop() })
            "search" -> AllFunctionsScreen(
                vm = vm,
                initialPage = searchPage,
                onBack = { nav.pop() },
                onOpen = ::openEntry,
            )
            "web" -> CompositionLocalProvider(com.hebeu.jw.ui.kit.LocalCampusTranslucent provides false) {
                WebScreen(vm, onBack = { nav.pop() })
            }
        }
    }

    val petProfile = com.hebeu.jw.ui.pet.rememberPetProfile(prefs, petOwner.username, petOwner.demo, vm::allowLocalWrite)
    CompositionLocalProvider(LocalJwLayout provides layout, com.hebeu.jw.ui.pet.LocalPetProfile provides petProfile) {
        CampusNavHost(nav) { route ->
            val isMain = route in MAIN_ROUTES
            when {
                // 宽屏：左侧导航栏 + 限宽内容区（平板横竖屏、折叠屏展开、桌面自由窗口）
                layout.useRail -> {
                    Row(Modifier.fillMaxSize().background(CampusDefaults.groupedBackground())) {
                        JwNavRail(
                            layout = layout,
                            tabs = tabs,
                            selectedIndex = tabState.selectedIndex,
                            onSelect = { goTab(MainPage.entries[it].route) },
                        )
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            val systemBottom = jwSystemBottomInset()
                            CompositionLocalProvider(LocalJwBottomInset provides systemBottom + 16.dp) {
                                if (isMain) {
                                    val maxWidth = if (selectedRoute == "timetable") layout.timetableMaxWidth else layout.contentMaxWidth
                                    JwPageFrame(maxWidth = maxWidth) { tabPage(selectedRoute) }
                                } else {
                                    JwPageFrame(maxWidth = layout.contentMaxWidth) { secondaryRoute(route) }
                                }
                            }
                        }
                    }
                }
                // 手机竖屏：保留 校园 底部标签栏，固定不折叠、横滑不切页（P0-1 / P0-2）
                isMain -> {
                    CampusTabScaffold(
                        items = tabs,
                        state = tabState,
                        onSelect = { goTab(MainPage.entries[it].route) },
                    ) { index ->
                        // 底栏上沿高度 + 8dp 余量：最后一行能完整滚到悬浮底栏之上
                        val bottomInset = CampusTabScaffoldDefaults.contentBottomPadding() + 8.dp
                        CompositionLocalProvider(LocalJwBottomInset provides bottomInset) {
                            val route = MainPage.entries.getOrElse(index) { MainPage.TODAY }.route
                            val maxWidth = if (route == "timetable") layout.timetableMaxWidth else layout.contentMaxWidth
                            Box(Modifier.fillMaxSize()) {
                                JwPageFrame(maxWidth = maxWidth) { tabPage(route) }
                                // 渐隐遮罩画在内容之上、底栏之下：滚动内容平滑隐入玻璃胶囊背后
                                JwBottomScrim(
                                    modifier = Modifier.align(Alignment.BottomCenter),
                                    height = bottomInset + 20.dp,
                                )
                            }
                        }
                    }
                }
                else -> JwPageFrame(maxWidth = layout.contentMaxWidth) { secondaryRoute(route) }
            }
        }
    }
}
