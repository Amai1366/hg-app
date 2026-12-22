package com.hebeu.jw.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.MainPage
import com.hebeu.jw.data.ServiceDirectory
import com.hebeu.jw.data.ServiceDirectory.withPowerState
import com.hebeu.jw.data.ServiceEntry
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.components.EmptyView
import com.hebeu.jw.ui.components.SelectChip
import com.hebeu.jw.ui.kit.CampusTextField
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusLazyCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

/** 服务目录与搜索：未输入时按归属页分组浏览全部可用功能；只检索功能名称与别名。 */
@Composable
fun AllFunctionsScreen(
    vm: MainViewModel,
    initialPage: MainPage?,
    onBack: () -> Unit,
    onOpen: (ServiceEntry) -> Unit,
) {
    val power by vm.power.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var pageRoute by rememberSaveable { mutableStateOf(initialPage?.route ?: "") }
    val page = MainPage.ofRoute(pageRoute)
    val all = remember(home.menuItems) { ServiceDirectory.all(home.menuItems) }
    val results = remember(query, page, home.menuItems) { ServiceDirectory.search(query, home.menuItems, page) }
        .map { it.withPowerState(power) }
    val cs = CampusTheme.colorScheme
    VisibleRefresh { vm.ensureMenuLoaded() }

    CampusLazyCompactTitleScaffold(
        title = "服务目录",
        subtitle = if (query.isBlank()) "共 ${all.size} 个功能" else "找到 ${results.size} 个功能",
        navigationIcon = { CampusBackButton(onClick = onBack) },
    ) {
        item {
            CampusTextField(
                value = query,
                onValueChange = { query = it.take(40) },
                placeholder = "搜索功能，如 电费、空调、空教室",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelectChip("全部", page == null, onClick = { pageRoute = "" })
                MainPage.entries.forEach { p ->
                    Spacer(Modifier.width(6.dp))
                    SelectChip(p.label, page == p, onClick = { pageRoute = p.route })
                }
            }
        }
        item {
            Text(
                "只检索功能名称与别名，不检索成绩、取件码、好友或交易内容。",
                style = CampusTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (results.isEmpty()) {
            item { EmptyView("没有找到「${query.trim()}」，试试「电费」「空教室」「记作业」") }
        } else if (query.isNotBlank()) {
            item {
                CampusListSection(header = "搜索结果") {
                    results.forEach { entry -> EntryRow(entry, onOpen, showPage = true) }
                }
            }
        } else {
            MainPage.entries.filter { page == null || page == it }.forEach { p ->
                val list = results.filter { it.page == p }
                if (list.isNotEmpty()) {
                    item(key = "page-${p.route}") {
                        CampusListSection(header = p.label) {
                            list.forEach { entry -> EntryRow(entry, onOpen) }
                        }
                    }
                }
            }
        }
        item { JwBottomSpacer() }
    }
}
