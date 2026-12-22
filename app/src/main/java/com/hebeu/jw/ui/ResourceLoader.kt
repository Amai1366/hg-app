package com.hebeu.jw.ui

import com.hebeu.jw.data.model.LoadResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ResourceState<T>(
    val data: T,
    val loading: Boolean = true,
    val error: String? = null,
    val fromCache: Boolean = false,
    val warning: String? = null,
    val updatedAt: Long = 0,
)

/** 在界面线程调用。任务挂在当前账号下，保留成功的空结果，刷新失败时仅追加提示。 */
internal class ResourceLoader<T>(
    private val initial: T,
    private val interval: Long,
    private val launch: (suspend CoroutineScope.() -> Unit) -> Job,
    private val fetch: suspend (Boolean) -> LoadResult<T>,
) {
    private val mutable = MutableStateFlow(ResourceState(initial))
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var forced = false
    private var loaded = false

    fun reset() {
        job?.cancel()
        job = null
        loaded = false
        mutable.value = ResourceState(initial)
    }

    fun load(force: Boolean = false) {
        if (!force && isFresh(state.value.updatedAt, interval)) return
        if (job?.isActive == true && (!force || forced)) return
        job?.cancel()
        forced = force
        mutable.value = state.value.copy(loading = !loaded, error = null)
        job = launch {
            val result = fetch(force)
            ensureActive()
            mutable.value = when (result) {
                is LoadResult.Ok -> {
                    loaded = true
                    ResourceState(result.data, loading = false, fromCache = result.fromCache,
                        warning = result.warning, updatedAt = result.updatedAt)
                }
                is LoadResult.Err -> if (loaded) {
                    state.value.copy(loading = false, warning = "刷新失败：${result.message}")
                } else ResourceState(initial, loading = false, error = result.message)
            }
        }
    }
}
