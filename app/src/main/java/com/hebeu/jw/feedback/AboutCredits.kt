package com.hebeu.jw.feedback

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hebeu.jw.R
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusTheme
import com.hebeu.jw.ui.theme.JwText

private data class LegalDocument(val name: String, val raw: Int = 0, val asset: String = "")

/** A single, offline legal entry. Individual notices are shown only on request. */
@Composable
internal fun LegalNotices() {
    val context = LocalContext.current
    val cs = CampusTheme.colorScheme
    var opened by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<LegalDocument?>(null) }
    CampusListRow("软件许可", chevron = true, onClick = { opened = true })
    if (!opened) return

    val documents = remember(context) {
        listOf(
            LegalDocument("应用许可证（GPL-3.0-only）", raw = R.raw.gpl_3_0),
            LegalDocument("版权声明", raw = R.raw.project_copyright),
            LegalDocument("第三方软件与素材声明", raw = R.raw.third_party_notices),
        ) + context.assets.list("ocr/licenses").orEmpty().sorted().map { name ->
            LegalDocument("OCR · $name", asset = "ocr/licenses/$name")
        }
    }
    val doc = selected
    val close = { selected = null; opened = false }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(doc?.name ?: "软件许可", style = JwText.cardTitle(), color = cs.onSurface) },
        text = {
            if (doc == null) {
                Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                    Text("HUE助手 · Copyright © 2026 Amai", style = JwText.body(), color = cs.onSurface)
                    documents.forEach { item -> JwTextAction(item.name, { selected = item }) }
                }
            } else {
                val body = remember(context, doc) {
                    runCatching {
                        val input = if (doc.raw != 0) context.resources.openRawResource(doc.raw)
                                    else context.assets.open(doc.asset)
                        input.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    }.getOrElse { "无法读取随应用附带的许可文件。" }
                }
                Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                    Text(body, style = JwText.meta(), color = cs.onSurface)
                }
            }
        },
        confirmButton = { JwTextAction("关闭", close) },
        dismissButton = { if (doc != null) JwTextAction("返回目录", { selected = null }) },
        containerColor = cs.surface,
    )
}
