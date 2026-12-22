// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.kit

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

enum class CampusButtonStyle { Tonal, Prominent }

@Composable
fun CampusButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: CampusButtonStyle = CampusButtonStyle.Tonal,
    content: @Composable RowScope.() -> Unit,
) {
    if (style == CampusButtonStyle.Prominent) Button(onClick, modifier, enabled = enabled, content = content)
    else FilledTonalButton(onClick, modifier, enabled = enabled, content = content)
}

@Composable
fun CampusIconButton(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    TextButton(onClick = onClick, content = content)
}

@Composable
fun CampusTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    secure: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    leading: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = singleLine || secure,
        shape = CampusCorners.medium,
        placeholder = if (placeholder.isEmpty()) null else ({ Text(placeholder) }),
        leadingIcon = leading,
        visualTransformation = if (secure) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
    )
}

@Composable
fun CampusSearchBar(query: String, onQueryChange: (String) -> Unit, placeholder: String) {
    CampusTextField(query, onQueryChange, Modifier.fillMaxWidth(), placeholder = placeholder,
        leading = { CampusIcon("search", size = 20.dp) })
}

@Composable
fun CampusSegmentedControl(items: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val cs = CampusTheme.colorScheme
    Row(modifier.clip(CampusCorners.medium).background(CampusDefaults.fill()).padding(3.dp).selectableGroup()) {
        items.forEachIndexed { index, label ->
            val current = index == selectedIndex
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(CampusCorners.medium)
                    .then(if (current) Modifier.background(cs.surface) else Modifier)
                    .selectable(selected = current, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = CampusType.subhead, color = if (current) cs.primary else cs.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = CampusDefaults.groupedBackground(),
        content = content,
    )
}

@Composable fun CampusSheetHeader(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = CampusType.titleLarge)
        actions()
    }
}

@Composable fun CampusSheetContent(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}
