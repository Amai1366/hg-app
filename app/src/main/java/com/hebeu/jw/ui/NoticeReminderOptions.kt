// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.hebeu.jw.todo.CourseTaskAlarms
import com.hebeu.jw.ui.components.JwTextAction

@Composable
internal fun NoticeReminderOptions(enabled: Boolean, minutes: Int?, select: (Int?) -> Unit) {
    val ctx = LocalContext.current
    var status by remember { mutableStateOf("") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        status = if (granted && CourseTaskAlarms.canNotify(ctx)) "权限已允许，请再选择提前量。"
            else "待办通知未开启，可去提醒中心检查，或仅保存待办。"
    }
    Text(if (minutes == null) "系统提醒 · 关闭" else "系统提醒 · 提前 ${minutes} 分钟（可能受省电影响）")
    if (enabled || minutes != null) {
        FlowRow {
            if (minutes != null) JwTextAction("关闭提醒",{ select(null); status="" })
            if (enabled) listOf(10 to "10分钟", 30 to "半小时", 120 to "2小时", 1440 to "1天").forEach { (lead,label) ->
                JwTextAction(if (minutes == lead) "已选 $label" else "提前 $label", {
                    when {
                        CourseTaskAlarms.canNotify(ctx) -> { select(lead); status="" }
                        Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else -> status="请在提醒中心开启待办通知渠道，或仅保存待办。"
                    }
                })
            }
        }
    } else Text("填写明确的日期和时间后可选提前提醒。")
    if (status.isNotEmpty()) Text(status)
}
