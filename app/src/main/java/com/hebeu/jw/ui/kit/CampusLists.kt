// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.kit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable fun CampusListCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val cs = CampusTheme.colorScheme
    Surface(
        modifier = modifier,
        color = cs.surface,
        shape = CampusCorners.medium,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = .60f)),
    ) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable fun CampusListSectionHeader(title: String) {
    Text(title, Modifier.padding(horizontal = 4.dp).semantics { heading() },
        style = CampusType.navTitle, color = CampusTheme.colorScheme.onSurface)
}

@Composable fun CampusListSection(header: String? = null, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!header.isNullOrBlank()) CampusListSectionHeader(header)
        CampusListCard(content = content)
        if (!footer.isNullOrBlank()) Text(footer, Modifier.padding(horizontal = 4.dp),
            style = CampusType.footnote, color = CampusTheme.colorScheme.onSurfaceVariant)
    }
}

enum class CampusListLeadingStyle { Plain, Tile }

@Composable fun CampusListRow(
    title: String,
    subtitle: String? = null,
    value: String? = null,
    chevron: Boolean = false,
    destructive: Boolean = false,
    leadingStyle: CampusListLeadingStyle = CampusListLeadingStyle.Plain,
    leadingSize: Dp = if (leadingStyle == CampusListLeadingStyle.Tile) 44.dp else 28.dp,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val cs = CampusTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        leading?.let { Box(Modifier.size(leadingSize), contentAlignment = Alignment.Center) { it() } }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = CampusType.body, color = if (destructive) cs.error else cs.onSurface)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = CampusType.footnote, color = cs.onSurfaceVariant)
        }
        if (!value.isNullOrBlank()) Text(value, Modifier.widthIn(max = 132.dp), style = CampusType.subhead,
            color = if (destructive) cs.error else cs.onSurfaceVariant, textAlign = TextAlign.End)
        trailing?.invoke()
        if (chevron) CampusIcon("chevron-right", size = 16.dp, tint = cs.onSurfaceVariant)
    }
}

@Composable fun CampusListButton(title: String, onClick: () -> Unit, centered: Boolean = false, destructive: Boolean = false) {
    val cs = CampusTheme.colorScheme
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = if (centered) Alignment.Center else Alignment.CenterStart) {
        Text(title, color = if (destructive) cs.error else cs.primary, style = CampusType.body)
    }
}

@Composable fun CampusListIconTile(containerColor: Color, contentColor: Color, size: Dp, content: @Composable () -> Unit) {
    Box(Modifier.size(size).clip(CampusCorners.medium).background(containerColor), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides contentColor, content = content)
    }
}
