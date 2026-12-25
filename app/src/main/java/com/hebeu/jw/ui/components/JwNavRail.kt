package com.hebeu.jw.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hebeu.jw.ui.adaptive.JwLayout
import kotlinx.collections.immutable.ImmutableList
import com.hebeu.jw.ui.kit.campusReduceMotion
import com.hebeu.jw.ui.kit.CampusTabItem
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusTheme
import com.hebeu.jw.ui.kit.LocalCampusTranslucent

/** 侧栏单项高度与间距固定，滑动指示器才能按固定步长定位。 */
private val RailItemHeight = 64.dp
private val RailItemGap = 6.dp

/**
 * 宽屏（平板 / 折叠屏展开 / 横屏 / 桌面窗口）使用的左侧导航栏。
 *
 * 与底部标签栏保持同样的五项与顺序；每项整块可点、最小 64dp 高，图标 + 文字双编码，
 * 选中态用「滑动指示器 + 实心图标 + 加粗文字」三重强调，避免只靠颜色区分。
 * 系统开启「减弱动态效果」时指示器直接落位，不做滑动。
 */
@Composable
fun JwNavRail(
    layout: JwLayout,
    tabs: ImmutableList<CampusTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = CampusTheme.colorScheme
    val expanded = layout.isExpanded
    val glass = LocalCampusTranslucent.current
    val reduce = campusReduceMotion() || !glass
    Row(modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier
                .width(layout.railWidth)
                .fillMaxHeight()
                .background(cs.surface.copy(alpha = if (glass) .94f else 1f))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Left))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 品牌标记：宽屏下替代手机端顶部的应用识别
            Box(
                Modifier.size(44.dp).clip(CampusTheme.shapes.medium).background(cs.primary),
                contentAlignment = Alignment.Center,
            ) {
                CampusIcon("graduation-cap", tint = cs.onPrimary, size = 24.dp, contentDescription = "HUE助手")
            }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "HUE助手",
                    style = CampusTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(18.dp))

            Box(Modifier.fillMaxWidth()) {
                // 滑动指示器：选中项变化时沿固定步长平滑移动
                val pitch = RailItemHeight + RailItemGap
                val target = pitch * selectedIndex.coerceAtLeast(0)
                val indicatorOffset by animateDpAsState(
                    targetValue = target,
                    animationSpec = if (reduce) {
                        snap()
                    } else {
                        spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy)
                    },
                    label = "rail-indicator",
                )
                Box(
                    Modifier
                        .offset(y = indicatorOffset)
                        .fillMaxWidth()
                        .height(RailItemHeight)
                        .campusGlassCapsule(corner = 18.dp, selected = true),
                )
                Column(Modifier.fillMaxWidth()) {
                    tabs.forEachIndexed { index, item ->
                        val selected = index == selectedIndex
                        val tint = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant
                        val weight by animateFloatAsState(
                            targetValue = if (selected) 1f else 0f,
                            animationSpec = if (reduce) snap() else spring(stiffness = Spring.StiffnessMedium),
                            label = "rail-weight",
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(RailItemHeight)
                                .clip(CampusTheme.shapes.medium)
                                .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(index) })
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                                val selectedGlyph = if (selected) item.selectedIcon else null
                                if (selectedGlyph != null) selectedGlyph.invoke(tint) else item.icon(tint)
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                item.label,
                                style = CampusTheme.textStyles.footnote.copy(
                                    fontWeight = if (weight > 0.5f) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (selected) cs.primary else cs.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        if (index != tabs.lastIndex) Spacer(Modifier.height(RailItemGap))
                    }
                }
            }
        }
        // 细分割线：把导航栏与内容区分开，形成稳定的左右层级
        Box(Modifier.width(1.dp).fillMaxHeight().background(cs.outlineVariant.copy(alpha = 0.55f)))
    }
}
