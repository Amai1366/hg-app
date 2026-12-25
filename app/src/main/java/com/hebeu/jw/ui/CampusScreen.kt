package com.hebeu.jw.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.card.launchYixiaoyuan
import com.hebeu.jw.data.ServiceDirectory
import com.hebeu.jw.parcel.ParcelSummary
import com.hebeu.jw.power.PowerUiState
import com.hebeu.jw.power.formatMilli
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.adaptive.LocalJwLayout
import com.hebeu.jw.ui.components.CampusGlass
import com.hebeu.jw.ui.components.JwBentoCard
import com.hebeu.jw.ui.components.JwCapsuleAction
import com.hebeu.jw.ui.components.JwIconBlock
import com.hebeu.jw.ui.components.JwIconTrack
import com.hebeu.jw.ui.components.JwPrimaryCapsule
import com.hebeu.jw.ui.components.JwRollingText
import com.hebeu.jw.ui.components.JwStatusTag
import com.hebeu.jw.ui.components.JwTagKind
import com.hebeu.jw.ui.components.jwPressable
import com.hebeu.jw.ui.theme.JwText
import com.hebeu.jw.ui.theme.jwSemanticColors
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusLazyCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

/** Bento 双列方卡的统一高度：两列内容行数不同，用固定高度对齐，不依赖 IntrinsicSize。 */
private val BentoHeight = 168.dp

/**
 * 校园：快递、校园资产和自习教室直接进入对应服务，不再把未连接的服务归入「其他」。
 * 有低余量时优先凸显宿舍用电；已连接的资产保留原地余额与显隐。
 * 未连接时以紧凑入口提示绑定，不展示无意义的大数字占位卡。
 */
@Composable
fun CampusScreen(
    vm: MainViewModel,
    onOpenRoute: (String) -> Unit,
    onOpenParcels: () -> Unit,
    onOpenIdentity: () -> Unit,
    onSearch: () -> Unit,
) {
    val summary by vm.parcelSummary.collectAsStateWithLifecycle()
    val power by vm.power.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lowPower = power.hasBinding && !power.estimate.stale && (power.estimate.low ||
        power.data.binding?.unitName == "元" && (power.estimate.remainingMilli ?: Long.MAX_VALUE) <= 5_000L)
    VisibleRefresh {
        vm.refreshParcelSummary()
        vm.refreshPower(force = false)
    }
    val cs = CampusTheme.colorScheme

    CampusLazyCompactTitleScaffold(
        title = "校园",
        subtitle = if (LocalJwLayout.current.widthDp >= 600f) "生活服务与资产" else "生活服务",
        actions = {
            IconButton(onClick = onSearch) {
                CampusIcon("search", contentDescription = "搜索")
            }
        },
        onRefresh = {
            vm.refreshParcelSummary()
            vm.refreshPower(force = true)
        },
    ) {
        if (lowPower) item(key = "urgent-power") {
            PowerBentoTile(power, Modifier.fillMaxWidth()) { onOpenRoute("power") }
        }
        item(key = "pickup") {
            if (summary.hasRecords) {
                ParcelHeroCard(summary, onOpenParcels, onOpenIdentity)
            } else {
                CampusListSection {
                    CampusListRow("取件平台", subtitle = "选择菜鸟、淘宝等平台", chevron = true, onClick = onOpenIdentity)
                    CampusListRow("我的快递", subtitle = parcelCaption(summary), chevron = true, onClick = onOpenParcels)
                }
            }
        }
        item(key = "assets") {
            if (power.hasBinding && !lowPower) {
                PowerBentoTile(power, Modifier.fillMaxWidth()) { onOpenRoute("power") }
            }
            CampusListSection(header = "校园服务") {
                CampusListRow("打开易校园 ↗", subtitle = "校园卡服务 · 将打开官方应用或下载页",
                    chevron = true, onClick = { launchYixiaoyuan(context) })
                if (!power.hasBinding) CampusListRow("宿舍用电", subtitle = power.statusText, chevron = true,
                    onClick = { onOpenRoute("power") })
            }
        }
        item(key = "study") {
            CampusListSection(header = "自习教室") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .jwPressable(onClick = { onOpenRoute("rooms") })
                        .padding(start = 14.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    JwIconBlock("door-open", JwIconTrack.ACCENT)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("空闲教室", style = JwText.cardTitle(), color = cs.onSurface, maxLines = 1)
                        Text("按周次与节次筛选", style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    JwCapsuleAction("查当前节次", onClick = { onOpenRoute("rooms_now") }, tone = JwTagKind.ACCENT)
                }
            }
        }

        item { JwBottomSpacer() }
    }
}

private fun parcelCaption(summary: ParcelSummary): String =
    (if (!summary.localKnown) "本机未核对" else if (summary.hasRecords) "本机已记 ${summary.count} 条" else "本机未收录") + " · " + summary.platformText

/** 全宽主卡：快递摘要与取件平台主入口。 */
@Composable
private fun ParcelHeroCard(summary: ParcelSummary, onOpenParcels: () -> Unit, onOpenIdentity: () -> Unit) {
    val cs = CampusTheme.colorScheme
    CampusGlass {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .jwPressable(onClick = onOpenParcels)
                    .padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                JwIconBlock("package", JwIconTrack.ACCENT, size = 40.dp, iconSize = 20.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("我的快递", style = JwText.cardTitle(), color = cs.onSurface, maxLines = 1)
                    Text(
                        parcelCaption(summary),
                        style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                CampusIcon("chevron-right", size = 16.dp, tint = cs.onSurfaceVariant, contentDescription = null)
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(1.dp).background(cs.outlineVariant.copy(alpha = 0.5f)))
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 10.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "菜鸟 / 淘宝 / 拼多多",
                    style = JwText.meta(),
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                JwPrimaryCapsule("选择取件平台", onClick = onOpenIdentity, icon = "qr-code")
            }
        }
    }
}

/** 宿舍用电方卡：大数字 + 宿舍位置 + 一行结论，算法口径留给详情页。 */
@Composable
private fun PowerBentoTile(power: PowerUiState, modifier: Modifier = Modifier, open: () -> Unit) {
    val cs = CampusTheme.colorScheme
    val semantic = jwSemanticColors()
    val remaining = power.estimate.remainingMilli
    val low = power.estimate.low || (remaining != null && power.data.binding?.unitName == "元" && remaining <= 5_000L)
    JwBentoCard(modifier = modifier, minHeight = BentoHeight, onClick = open) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            JwIconBlock("zap", JwIconTrack.ACCENT, size = 30.dp, iconSize = 16.dp)
            Spacer(Modifier.width(8.dp))
            Text(power.balanceLabel, style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 1, modifier = Modifier.weight(1f))
            CampusIcon("chevron-right", size = 16.dp, tint = cs.onSurfaceVariant, contentDescription = null)
        }
        Spacer(Modifier.height(6.dp))
        if (power.hasBinding && remaining != null) {
            JwRollingText(
                text = "${formatMilli(remaining)} ${power.estimate.unit}",
                style = JwText.metric(),
                color = if (low) semantic.warning else cs.onSurface,
            )
        } else {
            Text("—", style = JwText.metric(), color = cs.onSurfaceVariant, maxLines = 1)
        }
        Spacer(Modifier.height(4.dp))
        power.data.binding?.roomLabel?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            JwStatusTag(
                power.estimateTail,
                when {
                    !power.hasBinding -> JwTagKind.NEUTRAL
                    low -> JwTagKind.WARNING
                    power.estimate.hasPrediction -> JwTagKind.SUCCESS
                    else -> JwTagKind.NEUTRAL
                },
            )
        }
    }
}
