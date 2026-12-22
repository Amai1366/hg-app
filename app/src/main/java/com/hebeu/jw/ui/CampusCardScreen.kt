package com.hebeu.jw.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.card.CardController
import com.hebeu.jw.card.CardEntry
import com.hebeu.jw.card.CardState
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.theme.tabular
import com.hebeu.jw.ui.components.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListCard
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusLazyCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

private fun CardState.amountLabel() = when {
    hidden -> "••••"
    balance != null -> "¥ " + balance.toPlainString()
    balanceLoading -> "查询中…"
    else -> "暂无余额数据"
}

@Composable
internal fun CampusCardScreen(card: CardController, onBack: () -> Unit) {
    val state by card.state.collectAsStateWithLifecycle()
    val tick = rememberJwTick()
    LaunchedEffect(card, state.connected) {
        if (state.connected && !state.historyLoading) card.refresh()
    }
    CampusLazyCompactTitleScaffold(
        title = "校园卡",
        subtitle = if (state.demo) "离线演示 · 虚构示例" else "公开版 · 未接入真实校园卡",
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            if (state.connected) IconButton(onClick = card::refresh) {
                CampusIcon("rotate-cw", contentDescription = "刷新校园卡")
            }
        },
    ) {
        state.notice?.let { item { Banner(it, BannerKind.WARNING) } }
        if (!state.connected) {
            item { EmptyView("公开版不连接校园卡，也不收取手机号、密码或验证码。查看真实余额或流水，请使用校园卡官方应用。") }
        } else {
            item {
                CampusGlass {
                    Column(Modifier.fillMaxWidth().padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("饭卡余额", style = CampusTheme.textStyles.subhead)
                            Spacer(Modifier.weight(1f))
                            IconButton(enabled = !state.visibilityPending, onClick = { tick(); card.toggleHidden() }) {
                                CampusIcon(
                                    if (state.hidden) "eye-off" else "eye",
                                    contentDescription = state.visibilityActionLabel,
                                )
                            }
                        }
                        JwRollingText(
                            text = state.amountLabel(),
                            style = CampusTheme.textStyles.largeTitle.copy(fontWeight = FontWeight.Bold).tabular(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            when {
                                state.balanceLoading -> "正在更新"
                                state.updatedAt == 0L -> "尚未获取余额"
                                else -> formatUpdated(state.updatedAt, false)
                            },
                            style = CampusTheme.textStyles.footnote,
                            color = CampusTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            state.balanceError?.let { item { ErrorView(it, onRetry = card::balance, title = "余额未更新") } }
            item { DaySelector(state.day, card::history) }
            val entries = state.entries
            when {
                state.historyError != null -> item {
                    ErrorView(state.historyError.orEmpty(), { card.history(state.day) }, title = "消费记录未更新")
                }
                entries == null -> item { LoadingView("正在查询消费记录…") }
                entries.isEmpty() -> item { EmptyView("当天没有交易记录") }
                else -> items(entries, key = { it.serial }) { TransactionRow(it, state.hidden) }
            }
        }
        item { JwBottomSpacer() }
    }
}

@Composable
private fun DaySelector(day: LocalDate, select: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val today = LocalDate.now(SCHOOL_ZONE)
    val cs = CampusTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("消费记录", style = CampusTheme.textStyles.titleLarge, modifier = Modifier.weight(1f))
            if (day != today) TextButton(onClick = { select(today) }) { Text("回到今天", color = cs.primary) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { select(day.minusDays(1)) }) {
                CampusIcon("chevron-left", contentDescription = "前一天")
            }
            TextButton(onClick = {
                DatePickerDialog(context, { _, year, month, date -> select(LocalDate.of(year, month + 1, date)) },
                    day.year, day.monthValue - 1, day.dayOfMonth).apply {
                    datePicker.maxDate = today.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                }.show()
            }) {
                val pattern = if (day.year == today.year) "M月d日" else "uuuu年M月d日"
                Text((if (day == today) "今天 · " else "") + day.format(DateTimeFormatter.ofPattern(pattern)),
                    color = cs.primary)
            }
            // 右侧始终保留同尺寸箭头位：已经是今天时置灰不可点，保证日期文字始终居中
            IconButton(onClick = { select(day.plusDays(1)) }, enabled = day < today) {
                CampusIcon(
                    "chevron-right",
                    contentDescription = if (day < today) "后一天" else "已是今天，没有后一天",
                )
            }
        }
    }
}

@Composable
private fun TransactionRow(row: CardEntry, hidden: Boolean) {
    val cs = CampusTheme.colorScheme
    val stamp = DateTimeFormatter.ofPattern("HH:mm:ss")
    CampusListCard {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(row.place, style = CampusTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold))
                val crossDay = row.posted.toLocalDate() != row.occurred.toLocalDate()
                val displayTime = if (crossDay) DateTimeFormatter.ofPattern("M月d日 HH:mm:ss") else stamp
                Text("${row.occurred.format(displayTime)} · ${row.kind}", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                if (crossDay) {
                    Text("到账 ${row.posted.format(displayTime)}", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                }
            }
            val positive = row.amount.signum() > 0
            val amount = if (hidden) "••••" else (if (positive) "+¥ " else if (row.amount.signum() < 0) "−¥ " else "¥ ") +
                row.amount.abs().toPlainString()
            Text(amount, style = CampusTheme.textStyles.subhead.copy(fontWeight = FontWeight.Bold),
                color = if (positive) cs.primary else cs.onSurface)
        }
    }
}
