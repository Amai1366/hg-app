package com.hebeu.jw.data.repo

import com.hebeu.jw.data.local.CacheStore
import com.hebeu.jw.data.model.CourseSession

internal data class OfflinePreview(
    val term: String? = null,
    val asOf: Long? = null,
    val courses: List<CourseSession> = emptyList(),
    val pendingTitles: List<String> = emptyList(),
)

/** Disk-only allowlist. No profile, credentials, parcel data, network client, write method, or session lease. */
internal fun readOfflinePreview(cache: CacheStore, owner: String, titles: List<String>): OfflinePreview {
    val empty = OfflinePreview(pendingTitles = titles)
    if (owner.isBlank()) return OfflinePreview()
    val generation = cache.generation()
    fun read(resource: String) = cache.read("${owner.length}:$owner:$resource", generation)
    val info = read("terms")?.let { runCatching { readTermSnapshot(it.raw) }.getOrNull() } ?: return empty
    if (info.termEstimated) return empty
    val term = info.current
    val entry = read("schedule:" + term.key) ?: return empty
    val schedule = runCatching { checkedSchedule(entry.raw, term) }.getOrNull() ?: return empty
    return OfflinePreview(term.shortTitle, entry.ts,
        (schedule.sessions + schedule.practical).sortedWith(compareBy<CourseSession> { it.weekday }.thenBy { it.startPeriod }), titles)
}
