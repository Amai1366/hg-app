package com.hebeu.jw.update

import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import com.hebeu.jw.ui.components.JwTextAction
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusTheme

/** Demo deliberately contains no network updater, installer, lifecycle checks or install permissions. */
@Composable
fun AppUpdateHost(content: @Composable () -> Unit) = content()

@Composable
fun CheckUpdateAction() {
    var open by remember { mutableStateOf(false) }
    CampusListRow("检查更新", subtitle = "演示版离线 · 更新服务未配置", chevron = true, onClick = { open = true })
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        containerColor = CampusTheme.colorScheme.surface,
        title = { Text("更新服务未配置", style = CampusTheme.textStyles.navTitle) },
        text = { Text("演示版不联网，也不会下载或安装更新。", style = CampusTheme.textStyles.body) },
        confirmButton = { JwTextAction("知道了", { open = false }) },
    )
}
