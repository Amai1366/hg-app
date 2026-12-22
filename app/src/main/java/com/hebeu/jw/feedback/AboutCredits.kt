package com.hebeu.jw.feedback

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hebeu.jw.BuildConfig
import com.hebeu.jw.R
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.theme.JwText
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusTheme

private data class ProjectCredit(
    val name: String,
    val url: String,
    val contribution: String,
    val license: String? = null,
    val licenseRes: Int? = null,
)

// The project owner is the author; third-party components keep their distinct licenses.
private val credits = listOf(
    ProjectCredit(
        "Amai · 河工教务",
        "https://www.gnu.org/licenses/gpl-3.0.html",
        "学生独立开发的非官方校园应用。原创源码遵循 GPL-3.0-only。",
        "GPL-3.0-only", R.raw.gpl_3_0,
    ),
    ProjectCredit("AndroidX / Jetpack Compose", "https://developer.android.com/jetpack/androidx",
        "界面、系统能力与组件支持。", "Apache-2.0"),
    ProjectCredit("Kotlin", "https://kotlinlang.org/", "开发语言及协程、序列化支持。", "Apache-2.0"),
    ProjectCredit("OkHttp", "https://github.com/square/okhttp", "网络请求；其中公共后缀数据保留其 MPL-2.0 许可。", "Apache-2.0"),
)
@Composable
internal fun AboutCredits(demo: Boolean = false) {
    val cs = CampusTheme.colorScheme
    val context = LocalContext.current
    val offline = demo || BuildConfig.BUILD_TYPE == "demo"
    var selected by remember { mutableStateOf<ProjectCredit?>(null) }
    CampusListSection(
        header = "开源致谢",
        footer = "感谢开源组件维护者和参与内测的同学。学校及服务商不代表本应用官方授权或背书。",
    ) {
        credits.forEach { credit ->
            CampusListRow(
                title = credit.name + (credit.license?.let { " · $it" } ?: ""),
                subtitle = credit.contribution,
                chevron = true,
                onClick = { selected = credit },
            )
        }
    }
    CampusListSection(header = "技术依赖") {
        CampusListRow("Kotlin · Jetpack Compose", subtitle = "Android 应用与声明式界面")
        CampusListRow("Compose Material 3 · Material Icons", subtitle = "应用内自建组件、开源界面与图标")
        CampusListRow("OkHttp", subtitle = "网络请求")
        CampusListRow("Kotlinx Coroutines · Serialization", subtitle = "协程和 JSON 处理")
        if (!offline) {
            CampusListRow("快递截图文字识别", subtitle = "仅在设备本地处理；依赖与模型许可见源码说明")
        }
    }

    selected?.let { credit ->
        val licenseText = remember(credit) {
            credit.licenseRes?.let { res ->
                runCatching { context.resources.openRawResource(res).bufferedReader(Charsets.UTF_8).use { it.readText() } }
                    .getOrElse { "无法读取随应用打包的许可证文本，请核对项目主页。" }
            }
        }
        AlertDialog(
            title = { Text(credit.name, style = JwText.cardTitle(), color = cs.onSurface) },
            containerColor = cs.surface,
            onDismissRequest = { selected = null },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState())
                        .padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(credit.contribution, style = JwText.body(), color = cs.onSurface)
                    Text(credit.url, style = JwText.meta(), color = cs.onSurfaceVariant)
                    credit.license?.let { Text("项目许可：$it", style = JwText.meta(), color = cs.onSurfaceVariant) }
                    licenseText?.let {
                        Text("随应用打包的许可证", style = JwText.cardTitle(), color = cs.onSurface)
                        Text(it, style = JwText.meta(), color = cs.onSurfaceVariant)
                    }
                }
            },
            confirmButton = { JwTextAction("关闭", { selected = null }) },
            dismissButton = {
                if (!offline) JwTextAction("打开项目主页", {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(credit.url))) }
                        .onFailure { Toast.makeText(context, "无法打开项目主页", Toast.LENGTH_SHORT).show() }
                })
            },
        )
    }
}
