package com.hebeu.jw.ui

import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import android.content.ClipData
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.repo.DiagItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListButton
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

@Composable
fun DiagnosticsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val items by vm.diag.collectAsStateWithLifecycle()
    val probing by vm.probing.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        if (items.isEmpty()) vm.runDiagnostics()
    }

    CampusCompactTitleScaffold(
        title = "接口诊断",
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            IconButton(onClick = { vm.runDiagnostics() }) {
                CampusIcon("rotate-cw", contentDescription = "更新记录")
            }
        },
    ) {
        Text(
            "显示本次运行的登录、核对与续期记录。可手动检查教务平台连通性。",
            style = CampusTheme.textStyles.footnote,
            color = CampusTheme.colorScheme.onSurfaceVariant,
        )

        CampusListSection(header = "检测结果 · ${items.size} 项") {
            items.forEach { d ->
                val (label, value) = when (d.ok) {
                    true -> "正常" to (d.ms?.let { "${it}ms" } ?: "")
                    false -> "异常" to (d.ms?.let { "${it}ms" } ?: "")
                    null -> "" to (d.ms?.let { "${it}ms" } ?: "")
                }
                CampusListRow(
                    title = d.name,
                    subtitle = d.detail,
                    value = listOf(label, value).filter { it.isNotEmpty() }.joinToString(" · "),
                    destructive = d.ok == false,
                )
            }
        }

        CampusListSection {
            CampusListButton(if (probing) "正在检查连通性…" else "检查连通性", onClick = { vm.probeDiagnostics() })
            CampusListButton("更新记录", onClick = { vm.runDiagnostics() })
            CampusListButton("复制诊断报告", onClick = {
                scope.launch {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("诊断报告", buildReport(items))))
                    Toast.makeText(context, "诊断报告已复制到剪贴板", Toast.LENGTH_SHORT).show()
                }
            })
        }
        JwBottomSpacer()
    }
}

private fun buildReport(items: List<DiagItem>): String {
    val sb = StringBuilder()
    sb.appendLine("HUE助手 · 接口诊断报告")
    sb.appendLine("时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())}")
    sb.appendLine("结果：")
    items.forEach { i ->
        val status = when (i.ok) {
            true -> "正常"
            false -> "异常"
            null -> "记录"
        }
        sb.appendLine("- ${i.name}：$status｜${i.detail}" + (i.ms?.let { "（${it}ms）" } ?: ""))
    }
    return sb.toString().trimEnd()
}
