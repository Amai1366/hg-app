package com.hebeu.jw.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.data.model.termEstimatedStart
import com.hebeu.jw.data.model.weekdayName
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.CampusGlass
import com.hebeu.jw.ui.components.JwTextAction
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

/** 校历：校方结构化校历未核准前，只展示已知教学周、估算开学日与月视图。 */
@Composable
fun CalendarScreen(vm: MainViewModel, onBack: () -> Unit) {
    val home by vm.home.collectAsStateWithLifecycle()
    val today = remember { LocalDate.now(SCHOOL_ZONE) }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    val cs = CampusTheme.colorScheme
    val term = home.term
    val week = home.currentWeek
    val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val termStart = term?.let { termEstimatedStart(it) }

    CampusCompactTitleScaffold(
        title = "校历",
        subtitle = term?.shortTitle ?: "教学周与月视图",
        navigationIcon = { CampusBackButton(onClick = onBack) },
    ) {
        Banner(
            "尚未内置经核验的校方校历：以下仅展示已知教学周与估算开学日，放假、调休与考试周以学校发布为准。",
            BannerKind.INFO,
        )
        CampusGlass {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    week?.let { "第 $it 周" + if (home.weekEstimated) "（估算）" else "（教务周次）" } ?: "周次待核对",
                    style = CampusTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = cs.onSurface,
                )
                Text("${weekdayName(today.dayOfWeek.value)} · ${today.monthValue}月${today.dayOfMonth}日", style = CampusTheme.textStyles.subhead, color = cs.onSurface)
                if (term != null && termStart != null) {
                    Text(
                        if (home.weekEstimated) "按估算开学日 ${termStart.monthValue}月${termStart.dayOfMonth}日 推算，待核对"
                        else "本周一 ${weekStart.monthValue}月${weekStart.dayOfMonth}日（由教务周次反推）",
                        style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant,
                    )
                }
            }
        }

        CampusListSection(header = "月视图") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { month = month.minusMonths(1) }) {
                    CampusIcon("chevron-left", contentDescription = "上个月")
                }
                Text(
                    "${month.year}年${month.monthValue}月",
                    style = CampusTheme.textStyles.navTitle.copy(textAlign = TextAlign.Center),
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { month = month.plusMonths(1) }) {
                    CampusIcon("chevron-right", contentDescription = "下个月")
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                listOf("一", "二", "三", "四", "五", "六", "日").forEach { d ->
                    Text(d, style = CampusTheme.textStyles.footnote.copy(textAlign = TextAlign.Center), color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                }
            }
            MonthGrid(month, today)
        }
        CampusListSection(header = "说明") {
            Text(
                "· 学期默认最大周数不沿用课表网格兜底值作为已核实学期长度。\n" +
                    "· 学期外不强行显示第 1 周；法定补班不等同于学校补课。\n" +
                    "· 修改校历或作息前会展示影响范围，更新后重新生成提醒与导出预览。",
                style = CampusTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        JwBottomSpacer()
    }
}

@Composable
private fun MonthGrid(month: YearMonth, today: LocalDate) {
    val cs = CampusTheme.colorScheme
    val first = month.atDay(1)
    val leading = first.dayOfWeek.value - 1
    val days = month.lengthOfMonth()
    var selected by remember(month) { mutableStateOf<LocalDate?>(null) }
    val cells = leading + days
    val rows = (cells + 6) / 7
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        for (row in 0 until rows) {
            Row(Modifier.fillMaxWidth()) {
                for (col in 0..6) {
                    val index = row * 7 + col
                    val dayNumber = index - leading + 1
                    Box(Modifier.weight(1f).height(46.dp), contentAlignment = Alignment.Center) {
                        if (dayNumber in 1..days) {
                            val date = month.atDay(dayNumber)
                            val isToday = date == today
                            val isSelected = date == selected
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .clip(CampusTheme.shapes.full)
                                    .background(
                                        when {
                                            isSelected -> cs.primary
                                            isToday -> cs.primaryContainer
                                            else -> androidx.compose.ui.graphics.Color.Transparent
                                        },
                                    )
                                    .clickable { selected = if (isSelected) null else date },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$dayNumber",
                                    style = CampusTheme.textStyles.footnote.copy(
                                        fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
                                    ),
                                    color = when {
                                        isSelected -> cs.onPrimary
                                        isToday -> cs.onPrimaryContainer
                                        else -> cs.onSurface
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
        selected?.let { date ->
            Text(
                "${date.monthValue}月${date.dayOfMonth}日 ${weekdayName(date.dayOfWeek.value)}",
                style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** 校园天气：校区固定坐标与来源尚未核验，不展示推测数据。 */
@Composable
fun WeatherInfoScreen(onBack: () -> Unit) {
    val cs = CampusTheme.colorScheme
    CampusCompactTitleScaffold(
        title = "校园天气",
        subtitle = "暂未开通",
        navigationIcon = { CampusBackButton(onClick = onBack) },
    ) {
        Banner("暂未开通：校区固定坐标、数据来源与使用额度尚未核验，未接入天气服务，不展示推测天气或降雨建议。", BannerKind.INFO)
        CampusListSection(header = "上线前需要确认") {
            Text(
                "· 经核验的校区固定坐标（不申请定位、不上传设备位置）\n" +
                    "· 天气服务使用条款、署名要求与额度\n" +
                    "· 校内网络可用性；按校区和时区缓存，超时不影响首页、课表与登录",
                style = CampusTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        JwBottomSpacer()
    }
}
