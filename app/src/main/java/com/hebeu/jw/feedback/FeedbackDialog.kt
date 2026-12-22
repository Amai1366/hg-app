package com.hebeu.jw.feedback

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.hebeu.jw.BuildConfig
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.theme.JwText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.hebeu.jw.ui.kit.CampusButton
import com.hebeu.jw.ui.kit.CampusTextField
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusDefaults
import com.hebeu.jw.ui.kit.CampusTheme

private const val FEEDBACK_PRIVACY = "仅发送类别、你填写的问题描述和可选联系方式、应用版本及 Android API。不会自动收集学号、用户名、密码、Cookie、日志、设备唯一标识或截图。请不要在正文中填写这些信息。"

/** Form stays in memory only; a validated payload is shown again before any network submission. */
@Composable
internal fun FeedbackDialog(demo: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val cs = CampusTheme.colorScheme
    val scope = rememberCoroutineScope()
    val offline = demo || BuildConfig.BUILD_TYPE == "demo"
    val client = remember(offline) { FeedbackClient(BuildConfig.SERVICE_BASE_URL, offline) }
    var category by remember { mutableStateOf(FeedbackCategory.BUG) }
    var description by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var review by remember { mutableStateOf<FeedbackDraft?>(null) }
    var submitting by remember { mutableStateOf(false) }
    var receipt by remember { mutableStateOf<String?>(null) }

    fun form(): FeedbackDraft = FeedbackDraft(
        category, description, contact, BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT,
    ).normalized()

    fun checkedForm(): FeedbackDraft? {
        val draft = form()
        error = draft.error()
        status = null
        return if (error == null) draft else null
    }

    fun copyFeedback() {
        val draft = checkedForm() ?: return
        focus.clearFocus()
        val copied = runCatching {
            val clipboard = requireNotNull(context.getSystemService(ClipboardManager::class.java))
            val clip = ClipData.newPlainText("HUE助手问题反馈", draft.copyText())
            if (Build.VERSION.SDK_INT >= 33) {
                clip.description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
            clipboard.setPrimaryClip(clip)
        }.isSuccess
        if (copied) status = "已复制到剪贴板，尚未发送反馈。请谨慎选择分享对象。" else error = "无法复制反馈，请检查系统剪贴板。"
    }

    val pending = review
    AlertDialog(
        onDismissRequest = { if (!submitting) { if (review != null) review = null else onDismiss() } },
        properties = DialogProperties(dismissOnBackPress = !submitting, dismissOnClickOutside = !submitting),
        containerColor = cs.surface,
        title = {
            Text(
                when {
                    receipt != null -> "反馈已提交"
                    pending != null -> "核对提交内容"
                    else -> "问题反馈"
                },
                style = JwText.cardTitle(), color = cs.onSurface,
            )
        },
        text = {
            // A fresh review or receipt starts at the top, even when the editor was scrolled down.
            val scroll = key(pending != null, receipt != null) { rememberScrollState() }
            Column(
                Modifier.heightIn(max = 500.dp).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (receipt != null) {
                    Text("服务端已确认收到你的反馈。", style = JwText.body(), color = cs.onSurface)
                    Text("反馈编号：${receipt}", style = JwText.meta(), color = cs.onSurfaceVariant)
                    Text("这不是问题已解决的通知。感谢你的反馈。", style = JwText.meta(), color = cs.onSurfaceVariant)
                } else if (pending != null) {
                    Text("确认后会将下列内容发送至本应用的反馈服务。", style = JwText.body(), color = cs.onSurface)
                    Text("类别：${pending.category.label}", style = JwText.cardTitle(), color = cs.onSurface)
                    Text(pending.description, style = JwText.body(), color = cs.onSurface)
                    Text("联系方式：${pending.contact ?: "未填写"}", style = JwText.meta(), color = cs.onSurfaceVariant)
                    Text("版本：${pending.appVersion} · Android API ${pending.androidApi}", style = JwText.meta(), color = cs.onSurfaceVariant)
                    Text(FEEDBACK_PRIVACY, style = JwText.meta(), color = cs.onSurfaceVariant)
                    if (submitting) Text("正在提交，请稍候…", style = JwText.meta(), color = cs.primary)
                } else {
                    Text(
                        when {
                            offline -> "演示模式不联网，可复制反馈内容供后续使用。"
                            !client.canSubmit -> "暂未配置反馈服务，可复制反馈内容供后续使用。"
                            else -> "遇到问题或有改进建议？请填写下方信息。"
                        },
                        style = JwText.body(), color = cs.onSurface,
                    )
                    Text("问题类别", style = JwText.cardTitle(), color = cs.onSurface)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FeedbackCategory.entries.forEach { item ->
                            val selected = category == item
                            Box(
                                Modifier.heightIn(min = 48.dp)
                                    .selectable(selected = selected, role = Role.RadioButton) {
                                        category = item; error = null; status = null
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    item.label,
                                    modifier = Modifier.clip(CampusTheme.shapes.full)
                                        .background(if (selected) cs.primary else CampusDefaults.fill())
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    style = JwText.meta(),
                                    color = if (selected) cs.onPrimary else cs.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Text("问题描述（必填）", style = JwText.cardTitle(), color = cs.onSurface)
                    CampusTextField(
                        value = description,
                        onValueChange = { description = it.take(FEEDBACK_DESCRIPTION_LIMIT); error = null; status = null },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 164.dp),
                        placeholder = "发生了什么？你希望如何改进？",
                        singleLine = false,
                    )
                    Text("${description.length} / $FEEDBACK_DESCRIPTION_LIMIT", style = JwText.meta(), color = cs.onSurfaceVariant)
                    Text("联系方式（选填）", style = JwText.cardTitle(), color = cs.onSurface)
                    CampusTextField(
                        value = contact,
                        onValueChange = { contact = it.take(FEEDBACK_CONTACT_LIMIT); error = null; status = null },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = "例如回信邮箱，不填也可以",
                        singleLine = true,
                    )
                    Text("版本：${BuildConfig.VERSION_NAME} · Android API ${Build.VERSION.SDK_INT}", style = JwText.meta(), color = cs.onSurfaceVariant)
                    Text(FEEDBACK_PRIVACY, style = JwText.meta(), color = cs.onSurfaceVariant)
                    error?.let {
                        Text(it, style = JwText.meta(), color = cs.error)
                        if (client.canSubmit) JwTextAction("复制反馈内容", ::copyFeedback)
                    }
                    status?.let { Text(it, style = JwText.meta(), color = cs.primary) }
                }
            }
        },
        confirmButton = {
            when {
                receipt != null -> JwTextAction("完成", onDismiss)
                pending != null -> CampusButton(
                    enabled = !submitting,
                    onClick = {
                        if (!submitting) {
                            submitting = true
                            scope.launch {
                                try {
                                    when (val result = client.submit(pending)) {
                                        is FeedbackResult.Accepted -> {
                                            receipt = result.id
                                            review = null
                                        }
                                        is FeedbackResult.Failed -> {
                                            error = result.message
                                            review = null
                                        }
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    error = "未收到提交确认，请稍后重试。"
                                    review = null
                                } finally {
                                    submitting = false
                                }
                            }
                        }
                    },
                ) { Text(if (submitting) "提交中…" else "确认提交", style = JwText.body()) }
                client.canSubmit -> CampusButton(
                    onClick = {
                        val draft = checkedForm()
                        if (draft != null) {
                            focus.clearFocus()
                            review = draft
                        }
                    },
                ) { Text("核对并提交", style = JwText.body()) }
                else -> CampusButton(onClick = ::copyFeedback) { Text("复制反馈内容", style = JwText.body()) }
            }
        },
        dismissButton = {
            if (receipt == null) {
                JwTextAction(
                    if (pending != null) "返回修改" else "取消",
                    { if (pending != null) review = null else onDismiss() },
                    enabled = !submitting,
                    color = cs.onSurfaceVariant,
                )
            }
        },
    )
}
