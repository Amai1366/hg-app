package com.hebeu.jw.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusTheme

internal enum class AccountAction(val label: String, val message: String) {
    Logout("退出登录", "本机登录信息、教务缓存、桌面课表、校园卡会话和本机快递取件记录会被清除；课前提醒、用电同步和自动收取快递通知会停止。作业、调课和宿舍绑定仍按账号保留。"),
    Cache("清除缓存", "下次查看时需要重新联网获取数据。登录状态、上课提醒和桌面课表会保留。"),
    Password("清除已保存的密码", "登录过期后，需要重新输入密码。"),
}

@Composable
internal fun rememberConfirmation(onConfirm: (AccountAction) -> Unit): (AccountAction) -> Unit {
    var pending by remember { mutableStateOf<AccountAction?>(null) }
    val cs = CampusTheme.colorScheme
    pending?.let { action ->
        AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = cs.surface,
            title = { Text(action.label + "？", style = CampusTheme.textStyles.titleLarge, color = cs.onSurface) },
            text = { Text(action.message, color = cs.onSurfaceVariant) },
            confirmButton = {
                TextButton(onClick = { pending = null; onConfirm(action) }) { Text(action.label, color = cs.error) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text("取消", color = cs.primary) }
            },
        )
    }
    return { pending = it }
}
