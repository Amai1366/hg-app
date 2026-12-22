package com.hebeu.jw.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal fun isFresh(time: Long, interval: Long) =
    time > 0 && System.currentTimeMillis() - time in 0 until interval

@Composable
internal fun VisibleRefresh(key: Any? = Unit, interval: Long = 30_000, refresh: (Boolean) -> Unit) {
    val current = rememberUpdatedState(refresh)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val network = LocalContext.current.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    LaunchedEffect(lifecycle, key, interval, network) {
        var pausedAt: Long? = null
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            current.value(pausedAt?.let { SystemClock.elapsedRealtime() - it >= 60_000 } == true)
            launch {
                var last = network.activeNetwork
                callbackFlow {
                    val callback = object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) { trySend(network) }
                        override fun onLost(network: Network) { trySend(null) }
                    }
                    try {
                        network.registerDefaultNetworkCallback(callback)
                    } catch (_: RuntimeException) {
                        // 权限受限或系统回调配额耗尽时，仍保留生命周期恢复和定时刷新。
                        close()
                        return@callbackFlow
                    }
                    awaitClose { runCatching { network.unregisterNetworkCallback(callback) } }
                }.conflate().distinctUntilChanged().collect { active ->
                    if (active != null && active != last) {
                        delay(750)
                        if (network.activeNetwork != null) current.value(true)
                    }
                    last = active
                }
            }
            try {
                while (true) {
                    delay(interval)
                    current.value(false)
                }
            } finally {
                pausedAt = SystemClock.elapsedRealtime()
            }
        }
    }
}
