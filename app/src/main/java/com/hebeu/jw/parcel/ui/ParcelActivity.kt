package com.hebeu.jw.parcel.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.hebeu.jw.JwApp
import com.hebeu.jw.parcel.ParcelDeviceLock
import com.hebeu.jw.ui.KEY_GLASS
import com.hebeu.jw.ui.KEY_THEME_MODE
import com.hebeu.jw.ui.adaptive.JwPageFrame
import com.hebeu.jw.ui.adaptive.LocalJwLayout
import com.hebeu.jw.ui.adaptive.rememberJwLayout
import com.hebeu.jw.ui.themeModeToScheme
import com.hebeu.jw.ui.kit.CampusTheme
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 「我的快递」独立页面。非导出 Activity，只能由宿主页面通过同一个 onOpenParcels 回调打开；
 * 返回后回到原页面，与教务页面的导航栈互不影响。
 */
class ParcelActivity : ComponentActivity() {
    private var viewModels: List<ParcelViewModel> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as JwApp).container
        val graph = container.parcels
        if (!graph.isDemo) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val deviceLock: ParcelDeviceLock = if (graph.isDemo) ParcelDeviceLock { true } else DeviceLockVerifier(this)
        val lock = Mutex()
        var verified = false
        val sharedLock = ParcelDeviceLock {
            lock.withLock {
                if (!verified) verified = deviceLock.verify()
                verified
            }
        }
        viewModels = graph.repositories.map { (id, repository) ->
            ViewModelProvider(
                this,
                viewModelFactory { initializer { ParcelViewModel(repository, sharedLock) } },
            )["parcel_$id", ParcelViewModel::class.java]
        }

        setContent {
            val prefs = container.prefs
            val themeMode = remember { prefs.getString(KEY_THEME_MODE, "system") ?: "system" }
            val glassOn = remember { prefs.getBoolean(KEY_GLASS, true) }
            CampusTheme(mode = themeModeToScheme(themeMode), translucent = glassOn) {
                val layout = rememberJwLayout()
                CompositionLocalProvider(LocalJwLayout provides layout) {
                    JwPageFrame(maxWidth = layout.contentMaxWidth) {
                        ParcelPage(graph, viewModels, onBack = { finish() })
                    }
                }
                // 教务退出或换人时关闭快递页。
                LaunchedEffect(Unit) {
                    graph.hostChanges.collect { finish() }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModels.forEach { it.onForeground() }
    }

    override fun onStop() {
        viewModels.forEach { it.onBackground() }
        super.onStop()
    }
}
