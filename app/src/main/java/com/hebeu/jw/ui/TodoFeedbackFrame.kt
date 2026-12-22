package com.hebeu.jw.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hebeu.jw.todo.TodoItem
import com.hebeu.jw.ui.adaptive.LocalJwBottomInset
import com.hebeu.jw.ui.components.JwTextAction
import kotlinx.coroutines.delay
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusTheme

/** Anchored above navigation, not a lazy-list item that can disappear below the fold. */
@Composable
internal fun TodoFeedbackFrame(done: TodoItem?, dismiss: () -> Unit, undo: (TodoItem) -> Unit, content: @Composable () -> Unit) {
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(done) {
        if (done != null) {
            delay(accessibility?.calculateRecommendedTimeoutMillis(8_000L, containsText = true, containsControls = true) ?: 8_000L)
            dismiss()
        }
    }
    Box(Modifier.fillMaxSize()) {
        content()
        if (done != null) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = maxOf(LocalJwBottomInset.current, 20.dp) + 6.dp)
                    .clip(CampusTheme.shapes.medium).background(CampusTheme.colorScheme.surface)
                    .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("已完成「${done.title}」", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                JwTextAction("撤销", onClick = { undo(done); dismiss() })
            }
        }
    }
}
