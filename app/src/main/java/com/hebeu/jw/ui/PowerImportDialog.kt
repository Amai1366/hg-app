package com.hebeu.jw.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hebeu.jw.power.*
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.kit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun PowerImportDialog(state: PowerUiState, controller: PowerController, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var paste by remember { mutableStateOf(false) }
    var choices by remember { mutableStateOf(emptyList<PowerResult>()) }
    var selected by remember { mutableStateOf<PowerResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmAuto by remember { mutableStateOf<PowerResult?>(null) }
    val cs = CampusTheme.colorScheme
    fun show(results: List<PowerResult>) {
        choices = results
        selected = results.singleOrNull()
        message = if (results.isEmpty()) "没读到明确的房间和余额。请选包含这两项的结果页，不要选充值页；也可粘贴页面文字。原记录未修改。" else null
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            choices = emptyList(); selected = null; message = null
            try { show(readPowerScreenshot(context.applicationContext, uri)) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "这张图暂时无法在本机读取，请重选或粘贴查询结果。原记录未修改。" }
            finally { busy = false }
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("导入宿舍查询结果") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("在微信「空调有电了」查询自己的宿舍，再选结果页截图。这里只读取你选的内容，不上传图片，也不会自动联网更新。")
                if (state.account == null) Text("当前未登录，可查看识别结果；登录后才能保存到个人首页。", style = CampusTheme.textStyles.footnote)
                if (state.demo) JwTextAction("试用虚构结果", onClick = {
                    show(PowerResultImport.parse("宿舍：演示楼101\n空调余额：12.60元\n宿舍：演示楼102\n空调余额：0元"))
                }) else {
                    JwTextAction("复制小程序入口", onClick = {
                        val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clip.setPrimaryClip(ClipData.newPlainText("空调有电了", POWER_MINI_PROGRAM_LINK))
                        message = "已复制，可粘贴到自己的微信对话中打开。"
                    })
                    CampusButton(onClick = { if (!busy) picker.launch("image/*") }, enabled = !busy) { Text(if (busy) "本机识别中…" else "选择结果页截图") }
                }
                if (!busy) JwTextAction(if (paste) "收起文字输入" else "改用已复制的查询结果", onClick = { paste = !paste })
                if (paste && !busy) {
                    CampusTextField(value = text, onValueChange = { text = it.take(16000); choices = emptyList(); selected = null; message = null }, placeholder = "粘贴含房间、余额的原文", singleLine = false)
                    JwTextAction("识别查询结果", onClick = { show(PowerResultImport.parse(text)) })
                }
                if (choices.isNotEmpty()) {
                    Text("来源：你选择的「空调有电了」结果。请核对房间、数值与单位；保存的是本次导入时间，电表采集时间未知。")
                    choices.forEach { row ->
                        CampusListRow(title = (if (selected == row) "✓ " else "") + row.room,
                            subtitle = formatMilli(row.valueMilli) + " " + row.unit, onClick = { selected = row })
                    }
                }
                message?.let { Text(it, style = CampusTheme.textStyles.footnote) }
            }
        },
        confirmButton = { if (selected != null && !busy) JwTextAction(if (state.account == null) "查看完毕" else "确认保存本人结果", onClick = {
            if (state.account == null) { dismiss(); return@JwTextAction }
            val result = selected ?: return@JwTextAction
            if (!state.demo && PowerResultImport.replacesAutoBinding(state.data.binding)) {
                confirmAuto = result
            } else if (controller.importResult(state.account, result)) dismiss() else message = "账号或结果已变化，请重新打开。"
        }) },
        dismissButton = { JwTextAction("取消", onClick = dismiss) },
    )
    confirmAuto?.let { result ->
        AlertDialog(
            onDismissRequest = { confirmAuto = null },
            containerColor = cs.surface,
            title = { Text("导入将停止自动查询？", style = CampusTheme.textStyles.titleLarge, color = cs.onSurface) },
            text = {
                Text(
                    "当前宿舍「${state.data.binding?.roomLabel.orEmpty()}」正在自动查询。导入后它会改为静态记录，停止自动刷新与后台同步；已有的读数和充值记录会保留在「以前宿舍的本机记录」中，之后可用「切换到自动查询」恢复。",
                    color = cs.onSurfaceVariant,
                )
            },
            confirmButton = { JwTextAction("仍要导入", onClick = {
                confirmAuto = null
                if (controller.importResult(state.account, result)) dismiss() else message = "账号或结果已变化，请重新打开。"
            }) },
            dismissButton = { JwTextAction("取消", onClick = { confirmAuto = null }) },
        )
    }
}
