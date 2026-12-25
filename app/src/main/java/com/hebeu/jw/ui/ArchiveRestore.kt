// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui

import kotlinx.coroutines.CancellationException

/** Each action returns only after its category has been durably written. */
internal class ArchiveWrite(val label: String, val commit: suspend () -> Unit)

internal data class ArchiveReceipt(
    val confirmed: List<String>, val unconfirmed: String? = null, val notStarted: List<String> = emptyList(),
) {
    val message: String get() = if (unconfirmed == null) {
        "已写入本机：" + confirmed.joinToString("、") +
            if ("待办" in confirmed) "。已恢复的待办默认不发系统通知。" else "。"
    } else buildString {
        append("恢复未完成。")
        if (confirmed.isNotEmpty()) append("已写入：" + confirmed.joinToString("、") + "。")
        append("未确认写入：" + unconfirmed + "。")
        if (notStarted.isNotEmpty()) append("未开始：" + notStarted.joinToString("、") + "。")
        append("请先核对，不要删除备份。")
    }
}

internal suspend fun restoreParts(
    writes: List<ArchiveWrite>, current: () -> Boolean,
): ArchiveReceipt {
    require(writes.isNotEmpty())
    val confirmed = mutableListOf<String>()
    for ((index, part) in writes.withIndex()) {
        try {
            check(current())
            part.commit()
            confirmed += part.label
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            return ArchiveReceipt(confirmed.toList(), part.label, writes.drop(index + 1).map { it.label })
        }
    }
    return ArchiveReceipt(confirmed)
}
