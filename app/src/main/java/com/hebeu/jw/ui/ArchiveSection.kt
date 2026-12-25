package com.hebeu.jw.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.ui.kit.CampusListButton
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusTheme
import com.hebeu.jw.ui.pet.*
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

@Composable
internal fun ArchiveSection(vm: MainViewModel, owner: String, demo: Boolean) {
    val scope = rememberCoroutineScope()
    val profile = LocalPetProfile.current
    val resolver = LocalContext.current.contentResolver
    val ai by vm.assistant.state.collectAsStateWithLifecycle()
    val restoring by vm.archiveBusy.collectAsStateWithLifecycle()
    val restoreStatus by vm.archiveStatus.collectAsStateWithLifecycle()
    var mode by remember(owner, demo) { mutableStateOf("") }
    var password by remember(owner, demo) { mutableStateOf("") }
    var repeat by remember(owner, demo) { mutableStateOf("") }
    var message by remember(owner, demo) { mutableStateOf("") }
    var busy by remember(owner, demo) { mutableStateOf(false) }
    var preview by remember(owner, demo) { mutableStateOf<PersonalArchive?>(null) }
    val labels = listOf("待办与完成记录","本地调课与补课","首页布局","伙伴昵称与位置","课程资料","AI 记忆与偏好")
    var selected by remember { mutableStateOf(labels.toSet()) }
    fun close() {
        password = ""; repeat = ""; mode = ""; preview = null
    }
    fun transfer(uri: Uri?, exporting: Boolean) {
        if (uri == null) { close(); return }
        if (!vm.archiveOwnerMatches(owner, demo)) {
            close()
            message = "账号或资料状态已变化，请重新操作。"
            return
        }
        val pass = password
        val desk = ai.desk
        val data = PersonalArchive(owner,demo,
            vm.todos.value.takeIf { labels[0] in selected }, vm.scheduleEdits.value.takeIf { labels[1] in selected },
            vm.layout.value.takeIf { labels[2] in selected }, profile?.names?.mapKeys { it.key.name }?.takeIf { labels[3] in selected },
            if (labels[3] in selected) profile?.perch?.x ?: 0f else 0f,
            if (labels[3] in selected) profile?.perch?.y ?: 1f else 1f,
            desk.notes.takeIf { labels[4] in selected }, desk.memory.takeIf { labels[5] in selected },if (labels[5] in selected) desk.tone else "温柔",if (labels[5] in selected) desk.pace else "正常")
        close()
        busy = true
        message = if (exporting) "正在加密…" else "正在验证备份…"
        scope.launch {
            try {
                if (exporting) {
                    withContext(Dispatchers.IO) {
                        val bytes = ArchiveCodec.seal(data,pass)
                        requireNotNull(resolver.openOutputStream(uri,"wt")).use { it.write(bytes) }
                    }
                    message = "加密备份已保存，请妥善保管密码。"
                } else {
                    preview = withContext(Dispatchers.IO) {
                        val out = ByteArrayOutputStream()
                        requireNotNull(resolver.openInputStream(uri)).use {
                            val buf = ByteArray(8192)
                            while (true) {
                                val n = it.read(buf)
                                if (n < 0) break
                                require(n > 0 && out.size()+n <= ArchiveCodec.LIMIT)
                                out.write(buf,0,n)
                            }
                        }
                        ArchiveCodec.open(out.toByteArray(),pass,owner,demo)
                    }
                    message = ""
                    mode = "确认恢复"
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = if (exporting) "写入失败，请检查空间和资料大小。" else "请检查密码、账号和文件完整性。未修改本机数据。" }
            finally { busy = false }
        }
    }
    val create = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { transfer(it,true) }
    val open = rememberLauncherForActivityResult(OpenDocument()) { transfer(it,false) }
    CampusListSection(header = "个人备份", footer = "仅同账号可恢复。文件上限 8 MiB，不含登录信息、模型密钥、对话历史或教务缓存。密码遗失无法找回。") {
        if (!busy && !restoring && !ai.busy) {
            CampusListButton("创建加密备份", { vm.clearArchiveStatus(); message = ""; mode = "创建备份" })
            CampusListButton("从文件恢复", { vm.clearArchiveStatus(); message = ""; mode = "读取备份" })
        } else if (!busy && !restoring) CampusListRow("请等待助手加载完成")
        if (restoreStatus.isNotEmpty()) CampusListRow(restoreStatus)
        if (message.isNotEmpty()) CampusListRow(message)
        ai.deskError?.let { CampusListRow(it) }
    }
    if (mode.isEmpty()) return
    val file = preview
    val exporting = mode == "创建备份"
    AlertDialog(onDismissRequest = ::close, containerColor = CampusTheme.colorScheme.surface,
        title = { Text(mode) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (file == null) {
                    if (exporting) labels.forEach { title ->
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(title in selected,{ selected = if (it) selected + title else selected - title })
                            Text(title)
                        }
                    }
                    OutlinedTextField(password,{ password = it.take(128) },label = { Text("备份密码 · 至少 10 位") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation())
                    if (exporting) OutlinedTextField(repeat,{ repeat = it.take(128) },label = { Text("再次输入密码") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation())
                } else {
                    Text("将替换下列本机数据，其他类别保留。恢复的待办需重新开启系统提醒。")
                    Spacer(Modifier.height(12.dp))
                    file.tasks?.let { Text("待办 · ${it.size} 项") }
                    file.edits?.let { Text("课表调整 · ${it.size} 条") }
                    if (file.layout != null) Text(labels[2])
                    if (file.names != null) Text(labels[3])
                    file.notes?.let { Text("课程资料 · ${it.size} 份") }
                    if (file.memory != null) Text(labels[5])
                }
            }
        }, confirmButton = {
            TextButton(enabled = !ai.busy && (file != null || password.length >= 10 && (!exporting || password == repeat && selected.isNotEmpty())),
                onClick = {
                    if (file == null) {
                        if (exporting) create.launch("HUE-backup.hue") else open.launch(arrayOf("*/*"))
                    } else {
                        vm.restoreArchive(file)
                        close()
                    }
                }) { Text(if (file != null) "确认替换" else "选择文件") }
        }, dismissButton = { TextButton(onClick = ::close) { Text("取消") } })
}

@Composable
internal fun SyncOverview(vm: MainViewModel) {
    val home by vm.home.collectAsStateWithLifecycle()
    val grades by vm.grades.collectAsStateWithLifecycle()
    val exams by vm.exams.collectAsStateWithLifecycle()
    val notices by vm.notices.collectAsStateWithLifecycle()
    val auth by vm.authState.collectAsStateWithLifecycle()
    val demo = (auth as? com.hebeu.jw.data.repo.AuthState.LoggedIn)?.demo == true
    CampusListSection(header = "本次使用 · 同步状态", footer = "离线副本显示上次成功读取的时间。刷新失败时保留原数据。") {
        @Composable fun status(name: String, time: Long, cached: Boolean, warning: String?, running: Boolean) {
            val stamp = if (!demo && time > 0) com.hebeu.jw.todo.formatTodoDateTime(time) else ""
            val state = when {
                demo -> "演示数据"
                running -> "正在刷新"
                warning != null && time > 0 -> "上次记录"
                cached -> "本机副本"
                time > 0 -> "已读取"
                else -> "尚未读取"
            }
            CampusListRow(name, subtitle = warning, value = "$state $stamp")
        }
        status("课表", home.updatedAt, home.fromCache, home.courseWarning ?: home.termWarning, home.refreshing)
        status("成绩",grades.updatedAt,grades.fromCache,grades.error ?: grades.warning,grades.refreshing)
        status("考试",exams.updatedAt,exams.fromCache,exams.error ?: exams.warning,exams.refreshing)
        status("通知",notices.updatedAt,notices.fromCache,notices.error ?: notices.warning,false)
        CampusListButton("重新同步以上数据", { vm.refreshHome(true); vm.loadGrades(true) })
    }
}
