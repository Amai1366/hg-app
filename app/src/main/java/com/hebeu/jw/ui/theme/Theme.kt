package com.hebeu.jw.ui.theme

import com.hebeu.jw.ui.kit.isDark
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.ColorScheme
import com.hebeu.jw.ui.kit.CampusTheme

/** HUE 的静湖蓝绿，取图书馆窗边树影的色调，保留清晰的交互识别。 */
val SchoolKeyColor = Color(0xFF326C65)

/**
 * 课程块配色：浅底深字 / 深底浅字各一套，保证「文字压色块」对比度 ≥ 4.5:1。
 * 索引由课程名哈希稳定映射，同一门课跨周颜色不变。
 */
data class CourseColors(val bg: Color, val fg: Color)

private val CoursePaletteLight = listOf(
    CourseColors(Color(0xFFE8F0FF), Color(0xFF1E48B4)),
    CourseColors(Color(0xFFE0F4F2), Color(0xFF0A6E6C)),
    CourseColors(Color(0xFFFFF0DE), Color(0xFF9A4708)),
    CourseColors(Color(0xFFF1E8FF), Color(0xFF5F2FBE)),
    CourseColors(Color(0xFFE3F6E8), Color(0xFF156B3B)),
    CourseColors(Color(0xFFFFE8F0), Color(0xFFA32551)),
    CourseColors(Color(0xFFDFF1FE), Color(0xFF025F92)),
    CourseColors(Color(0xFFFBF0CC), Color(0xFF6E560F)),
)

private val CoursePaletteDark = listOf(
    CourseColors(Color(0xFF1E3A6B), Color(0xFFA9C6FF)),
    CourseColors(Color(0xFF14413F), Color(0xFF78DCD4)),
    CourseColors(Color(0xFF4A3418), Color(0xFFF2C27E)),
    CourseColors(Color(0xFF35204F), Color(0xFFCEB0FF)),
    CourseColors(Color(0xFF1B4430), Color(0xFF8FE4AB)),
    CourseColors(Color(0xFF4A1F31), Color(0xFFFFAFCB)),
    CourseColors(Color(0xFF123A52), Color(0xFF8FD2F5)),
    CourseColors(Color(0xFF423618), Color(0xFFE8D387)),
)

/** 按课程名稳定取色，并随 校园 主题明暗自动切换深浅两套。 */
@Composable
fun courseColors(name: String): CourseColors {
    val index = Math.floorMod(name.hashCode(), CoursePaletteLight.size)
    return if (CampusTheme.colorScheme.isDark) CoursePaletteDark[index] else CoursePaletteLight[index]
}

/**
 * 语义色：只给「逾期作业 / 低电量 / 挂科数」与「已完成 / 电量充足 / 已核对」用。
 * 不参与品牌色与灰度体系，避免又出现第三套色相。
 */
@Immutable
data class JwSemanticColors(
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val onDangerContainer: Color,
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
)

private val SemanticLight = JwSemanticColors(
    warning = Color(0xFFB25E09),
    warningContainer = Color(0xFFFFF0DE),
    onWarningContainer = Color(0xFF8A4707),
    danger = Color(0xFFC92A2A),
    dangerContainer = Color(0xFFFFEBEB),
    onDangerContainer = Color(0xFFA51F1F),
    success = Color(0xFF156B3B),
    successContainer = Color(0xFFE3F6E8),
    onSuccessContainer = Color(0xFF115430),
)

private val SemanticDark = JwSemanticColors(
    warning = Color(0xFFF5B971),
    warningContainer = Color(0xFF3A2A12),
    onWarningContainer = Color(0xFFF5B971),
    danger = Color(0xFFFF8787),
    dangerContainer = Color(0xFF3D1A1A),
    onDangerContainer = Color(0xFFFF8787),
    success = Color(0xFF69DB7C),
    successContainer = Color(0xFF14301E),
    onSuccessContainer = Color(0xFF69DB7C),
)

@Composable
fun jwSemanticColors(): JwSemanticColors =
    if (CampusTheme.colorScheme.isDark) SemanticDark else SemanticLight

/**
 * 图书馆窗边的手账：象牙纸、微绿的窗光、安静的蓝绿墨水与褪色书签。
 * 深色保留同一组色相而不是简单反转；课程与语义色仍由独立色板表达。
 * outlineVariant 仅用于分隔；输入框的 outline 与正文色各自保留足够对比度。
 */
internal fun ColorScheme.campusColors(): ColorScheme {
    val dark = isDark
    val paper = if (dark) Color(0xFF1C2925) else Color(0xFFFFFEFB)
    val canvas = if (dark) Color(0xFF101C18) else Color(0xFFF1F5F1)
    val ink = if (dark) Color(0xFFE4EEE7) else Color(0xFF263631)
    val muted = if (dark) Color(0xFFACC2B6) else Color(0xFF54645C)
    val accent = if (dark) Color(0xFFA2D8C9) else SchoolKeyColor
    return copy(
        primary = accent,
        onPrimary = if (dark) Color(0xFF16382F) else Color.White,
        primaryContainer = if (dark) Color(0xFF274A42) else Color(0xFFDEEEE8),
        onPrimaryContainer = accent,
        // Tonal buttons and controls should not fall back to Material's default purple.
        secondary = if (dark) Color(0xFFBED4CA) else Color(0xFF45645E),
        onSecondary = if (dark) Color(0xFF253D35) else Color.White,
        secondaryContainer = if (dark) Color(0xFF31453E) else Color(0xFFDEE9E5),
        onSecondaryContainer = if (dark) Color(0xFFBED4CA) else Color(0xFF45645E),
        tertiary = if (dark) Color(0xFFE4C19F) else Color(0xFF805B44),
        onTertiary = if (dark) Color(0xFF422A19) else Color.White,
        tertiaryContainer = if (dark) Color(0xFF49392D) else Color(0xFFF5E9DB),
        onTertiaryContainer = if (dark) Color(0xFFE4C19F) else Color(0xFF805B44),
        background = canvas,
        onBackground = ink,
        surface = paper,
        onSurface = ink,
        surfaceVariant = if (dark) Color(0xFF293B34) else Color(0xFFE7EEE8),
        surfaceContainerLowest = if (dark) canvas else paper,
        surfaceContainerLow = if (dark) paper else canvas,
        surfaceContainer = if (dark) Color(0xFF23332D) else Color(0xFFEDF2ED),
        surfaceContainerHigh = if (dark) Color(0xFF293B34) else Color(0xFFE7EEE8),
        surfaceContainerHighest = if (dark) Color(0xFF35453E) else Color(0xFFDDE8E0),
        surfaceDim = if (dark) canvas else Color(0xFFDEE7DF),
        surfaceBright = if (dark) Color(0xFF35453E) else paper,
        surfaceTint = accent,
        onSurfaceVariant = muted,
        outline = if (dark) Color(0xFF89A397) else Color(0xFF677A70),
        outlineVariant = if (dark) Color(0xFF3B4F45) else Color(0xFFD4E0D7),
        inverseSurface = if (dark) Color(0xFFE4EEE7) else Color(0xFF263631),
        inverseOnSurface = if (dark) Color(0xFF263631) else Color(0xFFE4EEE7),
        inversePrimary = if (dark) SchoolKeyColor else Color(0xFFA2D8C9),
    )
}

/** 等宽数字：余额、电费、绩点、倒计时刷新时不左右抖动。 */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/**
 * 五级字阶。全部从 校园 字阶派生，只改字号 / 字重 / 字距，字体族与主题保持一致。
 *
 * 1. Hero 大数字与展示标题　28–34sp SemiBold，字距 -0.5sp
 * 2. 页面标题　　　　　　　由标题栏 scaffold 负责（22sp → 折叠后 17sp）
 * 3. 卡片主标题　　　　　　16sp SemiBold，最多 1 行
 * 4. 正文与列表主文案　　　15sp Regular / Medium，行高 1.4
 * 5. 次级标注与元数据　　　12–13sp Regular，最多 1 行
 */
object JwText {
    /** Hero 大数字：课名、饭卡余额、平均绩点。 */
    @Composable
    fun hero(): TextStyle = CampusTheme.textStyles.largeTitle.copy(
        fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp,
    ).tabular()

    /** 指标卡大数字：三列数据微卡、Bento 余额。 */
    @Composable
    fun metric(): TextStyle = CampusTheme.textStyles.titleLarge.copy(
        fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp,
    ).tabular()

    /** 卡片主标题：最多 1 行。 */
    @Composable
    fun cardTitle(): TextStyle = CampusTheme.textStyles.body.copy(
        fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
    )

    /** 正文与列表主文案。 */
    @Composable
    fun body(): TextStyle = CampusTheme.textStyles.body.copy(fontSize = 15.sp, lineHeight = 21.sp)

    /** 正文强调（列表主文案 Medium）。 */
    @Composable
    fun bodyStrong(): TextStyle = body().copy(fontWeight = FontWeight.Medium)

    /** 次级标注与元数据：最多 1 行，禁止塞规则说明与算法公式。 */
    @Composable
    fun meta(): TextStyle = CampusTheme.textStyles.footnote.copy(fontSize = 12.sp, lineHeight = 16.sp)
}
