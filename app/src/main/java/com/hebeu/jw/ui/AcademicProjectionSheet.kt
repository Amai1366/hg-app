package com.hebeu.jw.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.hebeu.jw.data.model.GradeItem
import com.hebeu.jw.ui.kit.*
import java.util.Locale

private fun decimal(v: Double) = String.format(Locale.CHINA, "%.2f", v).trimEnd('0').trimEnd('.')

@Composable
private fun NumberEntry(label: String, value: String, set: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= 9) set(it) }, modifier = Modifier.fillMaxWidth(),
        label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}

private fun projectionText(result: Projection, noun: String): String = when (result) {
    Projection.Missing -> "请补全有效数据后再试算。"
    is Projection.Fixed -> if (result.achieved) "没有待计入的部分，按当前条件已达到目标。" else "没有待计入的部分，按当前条件未达到目标。"
    is Projection.Needed -> when {
        result.score > 100.00000001 -> "需超过 100 分，按这些条件无法达到目标。"
        result.score <= 0.0 -> "按这些条件，即使余下部分为 0 分也已达到目标。"
        else -> "${noun}需要约 ${decimal(result.score)} 分。"
    }
}

@Composable
internal fun AcademicProjectionSheet(grades: List<GradeItem>, onDismiss: () -> Unit) {
    val basis = remember(grades) { projectionBasis(grades) }
    val terms = remember(basis) { basis.included.groupBy { it.termKey to it.termLabel }.entries.sortedBy { it.key.first } }
    var records by rememberSaveable { mutableStateOf(false) }
    var count by rememberSaveable { mutableIntStateOf(20) }
    var final by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf("") }
    var remaining by rememberSaveable { mutableStateOf("") }
    var usual by rememberSaveable { mutableStateOf("") }
    var weight by rememberSaveable { mutableStateOf("") }
    var finalTarget by rememberSaveable { mutableStateOf("") }
    CampusSheet(onDismiss) {
        CampusSheetHeader("学期趋势与目标试算")
        CampusSheetContent {
            CampusListSection(header = "全学期 · 百分制加权均分", footer = "本机按成绩和学分计算，不是学校官方绩点。") {
                if (terms.isEmpty()) CampusListRow("暂无可比较的学期")
                terms.forEach { (key, rows) ->
                    val slice = ProjectionBasis(rows, emptyList())
                    CampusListRow(key.second.ifBlank { "未标注学期" }, subtitle = "${rows.size} 门 · ${decimal(slice.credits)} 学分",
                        value = slice.average?.let(::decimal))
                }
                CampusListRow("核对计入范围", subtitle = "已计入 ${basis.included.size} 门 · 排除 ${basis.excluded.size} 门",
                    value = if (records) "收起" else "展开", onClick = { records = !records })
                if (records) {
                    val info = basis.included.map { it to "${decimal(it.credit!!)} 学分 · ${decimal(it.scoreValue!!)} 分" } +
                        basis.excluded.map { (g, why) -> g to "未计入：$why" }
                    info.take(count).forEach { (g, note) -> CampusListRow(g.courseName, subtitle = listOf(g.termLabel, note).filter { it.isNotBlank() }.joinToString(" · ")) }
                    if (count < info.size) CampusListRow("查看更多课程", onClick = { count += 20 })
                }
            }
            CampusListSection(header = "目标试算", footer = "只用于个人学习计划；重修、考核方案及学业资格以学校规定为准。") {
                CampusListRow(if (final) "单科期末需要多少分" else "余下课程需要多少分",
                    subtitle = "点此切换试算方式", value = "切换", onClick = { final = !final })
            }
            if (final) {
                NumberEntry("单科目标总评（0–100）", finalTarget) { finalTarget = it }
                NumberEntry("平时成绩（0–100）", usual) { usual = it }
                NumberEntry("平时成绩占比（%）", weight) { weight = it }
                Text(projectionText(finalExamNeeded(finalTarget.toDoubleOrNull(), usual.toDoubleOrNull(), weight.toDoubleOrNull()), "期末考试"),
                    style = CampusTheme.textStyles.navTitle)
            } else {
                val avg = basis.average
                Text(avg?.let { "已计入 ${decimal(basis.credits)} 学分，当前加权均分 ${decimal(it)}。" } ?: "缺少可计入的成绩，无法试算。",
                    style = CampusTheme.textStyles.footnote)
                NumberEntry("目标百分制均分（0–100）", target) { target = it }
                NumberEntry("剩余计入学分", remaining) { remaining = it }
                Text(projectionText(targetAverage(basis, target.toDoubleOrNull(), remaining.toDoubleOrNull()), "剩余课程加权均分"),
                    style = CampusTheme.textStyles.navTitle)
            }
        }
    }
}