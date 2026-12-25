package com.hebeu.jw.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.HomeLayout
import com.hebeu.jw.data.HomeLayoutStore
import com.hebeu.jw.data.ServiceDirectory
import com.hebeu.jw.data.ServiceDirectory.withPowerState
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.components.JwTextAction
import androidx.compose.material3.IconButton
import com.hebeu.jw.ui.kit.CampusButton
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListButton
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

/** 编辑首页：上移/下移替代拖拽，隐藏或找回卡片，调整四个快捷槽；保存前可预览，取消不生效。 */
@Composable
fun HomeLayoutScreen(vm: MainViewModel, onBack: () -> Unit) {
    val saved by vm.layout.collectAsStateWithLifecycle()
    var working by remember { mutableStateOf(saved) }
    var pickingSlot by remember { mutableStateOf<Int?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    val cs = CampusTheme.colorScheme
    val savedSpeech = remember(vm) { vm.prefs.getBoolean(PET_SPEECH_KEY, true) }
    var speech by remember { mutableStateOf(savedSpeech) }
    val dirty = working != saved || speech != savedSpeech

    fun save() {
        if (!vm.allowLocalWrite()) return
        if (working != saved) vm.saveLayout(working)
        if (speech != savedSpeech) vm.prefs.edit().putBoolean(PET_SPEECH_KEY, speech).apply()
        onBack()
    }

    CampusCompactTitleScaffold(
        title = "编辑首页",
        subtitle = if (dirty) "有未保存的修改" else "与当前首页一致",
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = { JwTextAction("保存", onClick = ::save, enabled = dirty) },
    ) {
        CampusListSection(header = "今日偏好", footer = "优先显示临近的考试和待办。关闭智能排序后始终按下方顺序展示。") {
            CampusListRow("智能排序", trailing = { androidx.compose.material3.Switch(working.smartOrder, { working = working.copy(smartOrder = it) }) })
            CampusListRow("收起空快递和未绑定宿舍", trailing = { androidx.compose.material3.Switch(working.collapseEmpty, { working = working.copy(collapseEmpty = it) }) })
        }
        CampusListSection(
            header = "首页预览",
            footer = "用 ↑ ↓ 调整卡片位置，点隐藏可收起卡片。点击快捷槽可更换入口，最后点击保存布局。",
        ) {
            val visible = working.orderedModules().filter { it.id !in working.hidden }
            Text(
                visible.mapIndexed { index, module -> "${index + 1}. ${module.title}" }.joinToString("\n").ifEmpty { "全部隐藏" },
                style = CampusTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
            Text(
                "随手办：" + ServiceDirectory.quickEntries(working.quickActions).joinToString(" / ") { ServiceDirectory.quickLabel(it) },
                style = CampusTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }

        CampusListSection(header = "校园搭子") {
            CampusListRow(title = "猫咪气泡", subtitle = "关闭后仍可在学习页查看变化和待办，也可双击猫咪打开助手。",
                value = if (speech) "开启" else "关闭", onClick = { speech = !speech })
        }

        CampusListSection(header = "模块顺序与显示") {
            working.orderedModules().forEachIndexed { index, module ->
                val hidden = module.id in working.hidden
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(start = 6.dp)) {
                        Text(
                            module.title + if (hidden) "（已隐藏）" else "",
                            style = CampusTheme.textStyles.body.copy(fontWeight = FontWeight.Medium),
                            color = if (hidden) cs.onSurfaceVariant else cs.onSurface,
                        )
                        Text(module.description, style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    }
                    IconButton(
                        onClick = { working = HomeLayoutStore.move(working, module.id, -1) },
                        enabled = index > 0,
                    ) {
                        CampusIcon("chevron-up", contentDescription = "上移${module.title}")
                    }
                    IconButton(
                        onClick = { working = HomeLayoutStore.move(working, module.id, 1) },
                        enabled = index < working.modules.lastIndex,
                    ) {
                        CampusIcon("chevron-down", contentDescription = "下移${module.title}")
                    }
                    JwTextAction(if (hidden) "显示" else "隐藏", onClick = {
                        working = HomeLayoutStore.toggleHidden(working, module.id)
                    })
                }
            }
        }

        CampusListSection(
            header = "随手办快捷槽",
            footer = "四个动作可替换；已选动作不会随推荐或点击次数自动变化。",
        ) {
            for (slot in 0..3) {
                val entry = ServiceDirectory.byId(working.quickActions.getOrElse(slot) { "" })
                CampusListRow(
                    title = entry?.let { ServiceDirectory.quickLabel(it) } ?: "未选择",
                    subtitle = "快捷位 ${slot + 1}",
                    value = "更换",
                    chevron = true,
                    onClick = { pickingSlot = slot },
                )
            }
        }

        CampusListSection {
            CampusButton(
                onClick = ::save,
                enabled = dirty,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("保存布局") }
            CampusListButton("恢复默认", onClick = { confirmReset = true }, centered = true)
            CampusListButton("取消", onClick = onBack, centered = true)
        }
        JwBottomSpacer()
    }

    pickingSlot?.let { slot ->
        val power by vm.power.collectAsStateWithLifecycle()
        val options = ServiceDirectory.local.filter { it.pinnable }.map { it.withPowerState(power) }
        AlertDialog(
            onDismissRequest = { pickingSlot = null },
            containerColor = cs.surface,
            title = { Text("选择快捷动作（槽位 ${slot + 1}）", style = CampusTheme.textStyles.titleLarge, color = cs.onSurface) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    options.forEach { entry ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                                working = HomeLayoutStore.setQuickAction(working, slot, entry.id)
                                pickingSlot = null
                            }.padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(entry.title, style = CampusTheme.textStyles.body, color = cs.onSurface)
                                Text(entry.subtitle, style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                            }
                            if (entry.id == working.quickActions.getOrNull(slot)) {
                                Spacer(Modifier.width(6.dp))
                                Text("当前", style = CampusTheme.textStyles.footnote, color = cs.primary)
                            }
                        }
                    }
                }
            },
            confirmButton = { JwTextAction("关闭", onClick = { pickingSlot = null }) },
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = cs.surface,
            title = { Text("恢复默认布局？", style = CampusTheme.textStyles.titleLarge, color = cs.onSurface) },
            text = { Text("模块顺序、显示状态与四个快捷动作都会回到默认值；保存后生效。", color = cs.onSurfaceVariant) },
            confirmButton = {
                JwTextAction("恢复默认", onClick = {
                    confirmReset = false
                    working = HomeLayoutStore.reset()
                })
            },
            dismissButton = { JwTextAction("取消", onClick = { confirmReset = false }) },
        )
    }
}
