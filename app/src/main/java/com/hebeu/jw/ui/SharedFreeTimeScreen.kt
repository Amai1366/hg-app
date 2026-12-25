package com.hebeu.jw.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.repo.AuthState
import com.hebeu.jw.freetime.*
import com.hebeu.jw.ui.kit.*
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SharedFreeTimeScreen(vm: MainViewModel, onBack: () -> Unit) {
    val auth by vm.authState.collectAsStateWithLifecycle()
    val user = auth as? AuthState.LoggedIn
    if (user == null) {
        CampusCompactTitleScaffold("一起有空", navigationIcon = { CampusBackButton(onBack) }) {
            Text("当前账号尚未就绪，无法分享课表忙闲。")
        }
        return
    }
    key(user.username, user.demo) { FreeTimeBody(vm, onBack) }
}

private val weeklyDate = DateTimeFormatter.ofPattern("M月d日")
private val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")
private fun timeText(m: Int) = String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60)
private fun slotText(x: MinuteSpan) = timeText(x.start % 1440) + "–" + timeText(x.end - (x.start / 1440) * 1440)
private fun messageFor(e: Exception) = (e.message?.takeIf { it.length < 80 && it.any { c -> c in '一'..'龥' } }
    ?: "无法读取有效的忙闲码，请确认周次、有效期并重试。")

@Composable
private fun FreeTimeBody(vm: MainViewModel, onBack: () -> Unit) {
    val state by vm.timetable.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    VisibleRefresh(interval = 15_000) {
        now = System.currentTimeMillis() / 1000
        vm.ensureTimetableLoaded(it)
    }
    var nextWeek by rememberSaveable { mutableStateOf(false) }
    var startHour by rememberSaveable { mutableIntStateOf(8) }
    var endHour by rememberSaveable { mutableIntStateOf(22) }
    var minimum by rememberSaveable { mutableIntStateOf(60) }
    val monday = FreeTime.weekOf(now).plusWeeks(if (nextWeek) 1 else 0)
    val members = remember(monday) { mutableStateListOf<FreeWeek>() }
    val own = remember(state, monday, startHour, endHour, now) { runCatching {
        timetableAvailability(state, monday, startHour * 60, endHour * 60, now)
    } }
    val mine = own.getOrNull()
    // Session-only derived data: changing week, school data, account or chosen coverage revokes the displayed code.
    var pendingPreview by remember(monday, startHour, endHour, state.schedule, state.termEdits, state.updatedAt) { mutableStateOf(false) }
    var displayed by remember(monday, startHour, endHour, state.schedule, state.termEdits, state.updatedAt) { mutableStateOf<FreeWeek?>(null) }
    var message by remember(monday) { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    var cameraName by rememberSaveable { mutableStateOf<String?>(null) }
    val captureDir = remember(context) { File(context.cacheDir, "exports/hue-free-camera") }
    val currentWeek by rememberUpdatedState(monday)
    val currentMembers by rememberUpdatedState(members)
    val currentMessage by rememberUpdatedState<(String) -> Unit>({ message = it })
    fun importImage(uri: android.net.Uri, onFinally: () -> Unit = {}) {
        if (importing) { onFinally(); return }
        importing = true
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) { FreeQr.readImage(context.contentResolver, uri) }
                val checkedAt = System.currentTimeMillis() / 1000
                val candidate = FreeTime.decode(text, currentWeek, checkedAt)
                now = checkedAt
                if (candidate in currentMembers) currentMessage("这张忙闲码已经导入。")
                else if (currentMembers.size >= 15) currentMessage("一次最多比较 16 人（包括自己）。")
                else { currentMembers += candidate; currentMessage("已加入一份忙闲范围，仅用于本次比较。") }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { currentMessage(messageFor(e)) }
            finally { importing = false; onFinally() }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) importImage(uri)
    }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val name = cameraName
        cameraName = null
        val file = name?.takeIf { it.matches(Regex("scan-[A-Za-z0-9_-]{1,80}\\.jpg")) }?.let { File(captureDir, it) }
        if (file != null && file.isFile && ok) {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
            importImage(uri) { file.delete() }
        } else file?.delete()
    }
    LaunchedEffect(captureDir) {
        withContext(Dispatchers.IO) {
            // If Android killed the capture activity, don't keep the private temporary photograph indefinitely.
            captureDir.listFiles()?.filter { it.name != cameraName && it.name.matches(Regex("scan-[A-Za-z0-9_-]{1,80}\\.jpg")) &&
                    it.lastModified() < System.currentTimeMillis() - 600_000 }?.forEach { it.delete() }
        }
    }
    LaunchedEffect(now, mine == null) {
        val stale = members.removeAll { it.expires <= now }
        if (stale) message = "已有忙闲码过期，已从本次比较移除。"
        if (displayed?.expires?.let { it <= now } == true || mine == null) { displayed = null; pendingPreview = false }
    }
    val active = members.filter { it.expires > now && it.issued <= now + 120L && it.monday == monday }
    val slots = if (mine == null || active.isEmpty()) emptyList() else
        FreeTime.common(listOf(mine) + active, monday, now, minimum)
    CampusCompactTitleScaffold("一起有空", subtitle = "课表工具 · 本地比较",
        navigationIcon = { CampusBackButton(onBack) }, onRefresh = { vm.loadTimetable(force = true) }) {
        CampusListCard { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("选一周，找共同空档", style = CampusTheme.textStyles.navTitle)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!nextWeek, { nextWeek = false }, { Text("本周") })
                FilterChip(nextWeek, { nextWeek = true }, { Text("下周") })
            }
            Text("${monday.format(weeklyDate)}至${monday.plusDays(6).format(weeklyDate)} · 学校时区", style = CampusTheme.textStyles.footnote)
            Picker("每日开始", startHour, 0 until endHour, { timeText(it * 60) }) { startHour = it }
            Picker("每日结束", endHour, (startHour + 1)..24, { timeText(it * 60) }) { endHour = it }
            Picker("至少连续", minimum, listOf(30, 45, 60, 90, 120), { "${it} 分钟" }) { minimum = it }
        } }
        CampusListCard { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("分享与导入", style = CampusTheme.textStyles.navTitle)
            Text("二维码只含选定范围内的忙碌和未知时段，不含姓名、课程名或地点。不上传服务器。", style = CampusTheme.textStyles.footnote)
            if (mine != null) Text(com.hebeu.jw.ui.components.formatUpdated(state.updatedAt, state.fromCache), style = CampusTheme.textStyles.footnote)
            if (mine == null) Text(own.exceptionOrNull()?.message ?: "课表尚未就绪。", color = CampusTheme.colorScheme.onSurfaceVariant)
            Button({ pendingPreview = true }, enabled = mine != null) { Text("预览我的忙闲码") }
            OutlinedButton({
                try {
                    captureDir.mkdirs()
                    val f = File.createTempFile("scan-", ".jpg", captureDir)
                    cameraName = f.name
                    take.launch(FileProvider.getUriForFile(context, context.packageName + ".files", f))
                } catch (e: Exception) {
                    cameraName?.let { File(captureDir, it).delete() }; cameraName = null
                    message = "相机不可用，可从本地图片导入。"
                }
            }, enabled = !importing && cameraName == null) { Text("用系统相机拍码") }
            TextButton({ try { pick.launch("image/*") } catch (_: ActivityNotFoundException) { message = "当前没有可用的图片选择器。" } },
                enabled = !importing) { Text(if (importing) "识别中…" else "从本地图片导入") }
            message?.let { Text(it, style = CampusTheme.textStyles.footnote) }
        } }
        CampusListCard { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("共同空档", style = CampusTheme.textStyles.navTitle)
            Text("仅根据已分享课表计算，不代表本人一定有空；未知时段不算空闲。", style = CampusTheme.textStyles.footnote)
            if (active.isEmpty()) Text("还没有加入同学的忙闲码。")
            else {
                Text("已加入 ${active.size} 人，加上自己共 ${active.size + 1} 人。")
                TextButton({ members.clear(); message = null }) { Text("清空本次导入") }
                if (mine == null) Text("需先取得本人的可靠课表。")
                else if (slots.isEmpty()) Text("当前范围没有满足条件的共同空档。")
                else for ((day, xs) in slots.groupBy { it.start / 1440 }) {
                    Text("周${dayNames[day]}  ${monday.plusDays(day.toLong()).format(weeklyDate)}", style = CampusTheme.textStyles.navTitle)
                    Text(xs.joinToString("  ·  ", transform = ::slotText))
                }
            }
        } }
    }
    if (pendingPreview && mine != null) AlertDialog(
        onDismissRequest = { pendingPreview = false },
        title = { Text("确认分享范围") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${monday.format(weeklyDate)}起七天，每日 ${timeText(mine.dayStart)}–${timeText(mine.dayEnd)}。会暴露作息，课表更新后请重新分享。")
            for (day in 0..6) {
                val busy = mine.busy.filter { it.start / 1440 == day }
                val unknown = mine.unknown.filter { it.start / 1440 == day }
                Text("周${dayNames[day]}：" + listOfNotNull(
                    busy.takeIf { it.isNotEmpty() }?.joinToString("、", prefix = "忙 ", transform = ::slotText),
                    unknown.takeIf { it.isNotEmpty() }?.joinToString("、", prefix = "未知 ", transform = ::slotText)
                ).joinToString("；").ifEmpty { "无已知占用" }, style = CampusTheme.textStyles.footnote)
            }
            Text("仅含上述范围和生成/到期时间；有效期最长24小时。", style = CampusTheme.textStyles.footnote)
        } },
        confirmButton = { TextButton({
            pendingPreview = false
            if (runCatching { FreeTime.encode(mine) }.isSuccess) displayed = mine else message = "本次区间过多，请缩小每日分享范围。"
        }) { Text("生成二维码") } },
        dismissButton = { TextButton({ pendingPreview = false }) { Text("取消") } }
    )
    displayed?.takeIf { it.expires > now && mine != null }?.let { packet ->
        val image = remember(packet) { FreeQr.render(FreeTime.encode(packet)).asImageBitmap() }
        AlertDialog(onDismissRequest = { displayed = null }, title = { Text("我的忙闲码") },
            text = { Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(image, "所选周的忙闲二维码", Modifier.fillMaxWidth().aspectRatio(1f))
                Text("让同学在「一起有空」拍码，或将二维码截图发给对方。", style = CampusTheme.textStyles.footnote)
            } }, confirmButton = { TextButton({ displayed = null }) { Text("收起") } })
    }
}

@Composable
private fun Picker(label: String, current: Int, options: Iterable<Int>, format: (Int) -> String, select: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        Box {
            TextButton({ open = true }) { Text(format(current) + " ▾") }
            DropdownMenu(open, { open = false }) { options.forEach { n ->
                DropdownMenuItem(text = { Text(format(n)) }, onClick = { select(n); open = false })
            } }
        }
    }
}
