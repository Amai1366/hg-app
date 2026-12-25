// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.pet

import android.content.SharedPreferences
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hebeu.jw.BuildConfig
import com.hebeu.jw.assistant.Turn
import com.hebeu.jw.ui.kit.CampusTheme
import kotlinx.coroutines.delay

/** Shared preference listener keeps the current animal coherent across independent destinations. */
@Composable
internal fun rememberCampusPetState(prefs: SharedPreferences): State<CampusPetState> {
    val state = remember(prefs) { mutableStateOf(CampusPetStore.load(prefs)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (CampusPetStore.isPetKey(key)) state.value = CampusPetStore.load(prefs)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        // Recheck after registration in case a destination modified preferences while entering.
        state.value = CampusPetStore.load(prefs)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return state
}

/** A transparent character living on the existing timetable card, not another card. */
@Composable
internal fun CampusPetOnHero(
    prefs: SharedPreferences,
    pet: CampusPetState,
    artSize: Dp,
    onOpenAssistant: () -> Unit,
    dragGesture: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    var actionId by remember(pet.kind) { mutableIntStateOf(0) }
    var action by remember(pet.kind) { mutableStateOf(CampusPetMotion.IDLE) }
    val profile = LocalPetProfile.current
    var manage by remember(profile, pet.kind) { mutableStateOf(false) }
    if (manage && profile != null) PetDetailsDialog(pet.kind, profile) { manage = false }
    fun interact() {
        val next = CampusPetStore.update(prefs) { it.interact() }
        action = if (next.interactions % 2 == 0) CampusPetMotion.GREET else CampusPetMotion.PET
        actionId++
    }
    LaunchedEffect(actionId) {
        if (actionId > 0) {
            delay(if (BuildConfig.PRIVATE_PET_ART) 6500L else 1800L)
            action = CampusPetMotion.IDLE
        }
    }
    PetTouch(
        pet = pet,
        motion = action,
        actionId = actionId,
        size = artSize,
        onTouch = ::interact,
        onManage = if (profile != null) ({ manage = true }) else null,
        dragGesture = dragGesture,
        onOpenAssistant = onOpenAssistant,
        modifier = modifier,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PetTouch(
    pet: CampusPetState,
    motion: CampusPetMotion,
    actionId: Int,
    size: Dp,
    onTouch: () -> Unit,
    onOpenAssistant: (() -> Unit)? = null,
    onManage: (() -> Unit)? = null,
    dragGesture: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val name = LocalPetProfile.current?.display(pet.kind) ?: pet.kind.partnerName
    val description = if (onOpenAssistant != null) {
        "校园搭子 $name · 单击互动，双击打开 AI 助手，可拖动，长按管理"
    } else {
        "校园搭子 $name · 点击互动"
    }
    val gesture = if (onOpenAssistant != null) {
        // Compose's recognized combinedClickable distinguishes tap and double tap; no card event
        // is forwarded because this sibling owns its measured hit area.
        Modifier.combinedClickable(
            role = Role.Button,
            onClickLabel = "摸摸$name",
            onLongClickLabel = "管理校园搭子",
            onLongClick = onManage,
            onDoubleClick = { dispatchCampusPetGesture(CampusPetGesture.DOUBLE_TAP, onTouch, onOpenAssistant) },
            onClick = { dispatchCampusPetGesture(CampusPetGesture.TAP, onTouch, onOpenAssistant) },
        ).semantics {
            customActions = listOf(CustomAccessibilityAction("打开 AI 助手") {
                onOpenAssistant()
                true
            })
        }
    } else {
        Modifier.clickable(role = Role.Button, onClickLabel = "摸摸$name", onClick = onTouch)
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        CampusPet3D(kind = pet.kind, motion = motion, actionId = actionId, modifier = Modifier.matchParentSize())
        // The renderer is only a drawing surface. A later, full-size Compose sibling owns
        // hit testing and accessibility, so the renderer cannot swallow single or double taps.
        Box(Modifier.matchParentSize().then(dragGesture).then(gesture).semantics { contentDescription = description })
    }
}

/** Fixed companion in the AI destination. One model, not an animated copy for each history item. */
@Composable
internal fun AssistantPetCompanion(
    prefs: SharedPreferences,
    pet: CampusPetState,
    busy: Boolean,
    latestTurn: Turn?,
    modifier: Modifier = Modifier,
) {
    val profile = LocalPetProfile.current
    var chooser by remember(profile) { mutableStateOf(false) }
    var editing by remember(profile, pet.kind) { mutableStateOf(false) }
    if (editing && profile != null) PetDetailsDialog(pet.kind, profile) { editing = false }
    var actionId by remember(pet.kind) { mutableIntStateOf(0) }
    var manualMotion by remember(pet.kind) { mutableStateOf<CampusPetMotion?>(null) }
    var lastSeenTurn by remember { mutableStateOf(latestTurn, referentialEqualityPolicy()) }
    var completedMotion by remember { mutableStateOf<CampusPetMotion?>(null) }
    var completedId by remember { mutableIntStateOf(0) }
    val cs = CampusTheme.colorScheme

    LaunchedEffect(busy, latestTurn, pet.hidden) {
        // Only a newly produced turn can trigger the response animation. Re-entering old chat,
        // clearing history and cancelling do not generate a synthetic success signal.
        if (!pet.hidden && !busy && latestTurn != null && latestTurn !== lastSeenTurn) {
            // A result or draft warrants a happy pose; an error/unsupported answer is merely acknowledged.
            completedMotion = if (latestTurn.answer.query != null || latestTurn.answer.draft != null || latestTurn.answer.synthesized)
                CampusPetMotion.HAPPY else CampusPetMotion.GREET
            completedId++
        } else if (busy || pet.hidden) {
            completedMotion = null
        }
        if (!busy || pet.hidden) lastSeenTurn = latestTurn
    }
    LaunchedEffect(completedId) {
        if (completedId > 0) {
            delay(if (BuildConfig.PRIVATE_PET_ART) 6500L else 1800L)
            completedMotion = null
        }
    }
    LaunchedEffect(actionId) {
        if (actionId > 0) {
            delay(if (BuildConfig.PRIVATE_PET_ART) 6500L else 1800L)
            manualMotion = null
        }
    }
    if (pet.hidden) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            TextButton(onClick = { chooser = true }) { Text("选择校园搭子") }
        }
    } else {
        Row(
            modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 1.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val motion = manualMotion ?: if (busy) CampusPetMotion.THINK
                else completedMotion ?: CampusPetMotion.IDLE
            PetTouch(
                pet = pet, motion = motion, actionId = actionId + completedId,
                size = 68.dp,
                onTouch = {
                    val next = CampusPetStore.update(prefs) { it.interact() }
                    manualMotion = if (next.interactions % 2 == 0) CampusPetMotion.GREET else CampusPetMotion.PET
                    actionId++
                },
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(profile?.display(pet.kind) ?: pet.kind.partnerName, style = CampusTheme.textStyles.navTitle, color = cs.onSurface)
                Text(if (busy) "陪你等查询结果" else "今天也一起学习",
                    style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
            }
            TextButton(onClick = { chooser = true }) { Text("换伙伴") }
        }
    }
    if (chooser) {
        AlertDialog(
            onDismissRequest = { chooser = false },
            title = { Text("选择校园搭子") },
            text = {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    campusPetChoices(BuildConfig.PRIVATE_PET_ART).forEach { kind ->
                        val chosen = !pet.hidden && pet.kind == kind
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .selectable(
                                    selected = chosen,
                                    role = Role.RadioButton,
                                    onClick = {
                                        CampusPetStore.update(prefs) { it.select(kind) }
                                        chooser = false
                                    },
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = chosen, onClick = null)
                            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                                Text("${profile?.display(kind) ?: kind.partnerName} · ${kind.speciesName}", color = cs.onSurface)
                            }
                        }
                    }
                    if (profile != null && !pet.hidden) {
                        TextButton(onClick = { chooser = false; editing = true }) { Text("改名与首页位置") }
                    }
                    if (!pet.hidden) {
                        TextButton(onClick = {
                            CampusPetStore.update(prefs) { it.hide() }
                            chooser = false
                        }) { Text("隐藏校园搭子", color = cs.onSurfaceVariant) }
                    }
                    if (BuildConfig.PRIVATE_PET_ART) {
                        Text("© Live2D Inc. · 本地预览素材", style = CampusTheme.textStyles.footnote,
                            color = cs.onSurfaceVariant)
                    }
                    Text("只保存在本机 · 相伴 ${pet.interactions} 次",
                        style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { chooser = false }) { Text("关闭") } },
        )
    }
}

/** Reachable by long press (also an accessibility action) or via the companion chooser. */
@Composable
private fun PetDetailsDialog(kind: CampusPetKind, profile: PetProfile, onClose: () -> Unit) {
    val original = profile.display(kind)
    var name by androidx.compose.runtime.saveable.rememberSaveable(profile.scope, kind.name, original) {
        mutableStateOf(original)
    }
    val error = petNicknameError(name)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("管理校园搭子") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(64) },
                    label = { Text("伙伴昵称") }, singleLine = true, isError = error != null,
                    trailingIcon = {
                        if (name.isNotEmpty()) TextButton(onClick = { name = "" }) { Text("清空昵称") }
                    },
                    supportingText = { Text(error ?: "最多 12 个字 · 仅在当前账号的这台设备保存") },
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { name = kind.partnerName }) { Text("使用默认名字：" + kind.partnerName) }
                Text("首页位置", style = CampusTheme.textStyles.navTitle)
                Text("直接拖动小猫，或点下面的位置。单击互动，双击打开助手。",
                    style = CampusTheme.textStyles.footnote)
                Row {
                    TextButton(onClick = { profile.position(profile.perch.copy(x = -1f)) }) { Text("靠左") }
                    TextButton(onClick = { profile.position(profile.perch.copy(x = 1f)) }) { Text("靠右") }
                    TextButton(onClick = { profile.position(PetPerch()) }) { Text("复位") }
                }
                Row {
                    TextButton(onClick = { profile.position(profile.perch.copy(y = 0f)) }) { Text("靠上") }
                    TextButton(onClick = { profile.position(profile.perch.copy(y = 1f)) }) { Text("靠下") }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = error == null, onClick = {
                if (name.trim() == kind.partnerName) profile.resetName(kind) else profile.rename(kind, name)
                onClose()
            }) { Text("保存昵称") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("关闭") } },
    )
}
