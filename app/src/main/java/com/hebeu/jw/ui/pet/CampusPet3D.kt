// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.pet

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hebeu.jw.BuildConfig
import com.hebeu.jw.ui.kit.campusReduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

private const val PET_ASSET_DIR = "kurocat-pet"
private const val PET_INDEX = "file:///android_asset/kurocat-pet/index.html"
private const val MAX_READY_CHECKS = 64

private fun petDebug(event: String) {
    if (BuildConfig.DEBUG) Log.d("HuePet3D", event)
}

/** The trusted, packaged Three.js scene receives only fixed enums and primitive visual state. */
private data class PetRenderState(
    val kind: CampusPetKind,
    val motion: CampusPetMotion,
    val actionId: Int,
    val reducedMotion: Boolean,
    val active: Boolean,
) {
    fun script(): String =
        "window.huePet && typeof window.huePet.setState === 'function' && " +
            "window.huePet.setState('${kind.name}','${motion.name}',$actionId,$reducedMotion,$active)"
}

/** Transparent, offline WebGL figurine. The sibling Compose target owns all gestures and semantics. */
@Composable
internal fun CampusPet3D(
    kind: CampusPetKind,
    motion: CampusPetMotion,
    actionId: Int,
    modifier: Modifier = Modifier,
) {
    if (BuildConfig.PRIVATE_PET_ART) {
        CampusPetSprite(kind, motion, actionId, modifier)
        return
    }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val reduce = campusReduceMotion()
    val host = remember { PetWebHost() }
    val fallback by produceState<ImageBitmap?>(initialValue = null, kind, context.applicationContext) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.applicationContext.assets.open("$PET_ASSET_DIR/fallback-${kind.name.lowercase(java.util.Locale.ROOT)}.png")
                    .use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }.getOrNull()
        }
    }

    DisposableEffect(lifecycle, host) {
        val observer = LifecycleEventObserver { _, _ ->
            host.setResumed(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }
        lifecycle.addObserver(observer)
        host.setResumed(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose {
            lifecycle.removeObserver(observer)
            host.setResumed(false)
        }
    }
    SideEffect { host.setState(kind, motion, actionId, reduce) }

    Box(modifier) {
        if (!host.ready.value && fallback != null) {
            Image(bitmap = fallback!!, contentDescription = null,
                modifier = Modifier.matchParentSize(), contentScale = ContentScale.Fit)
        }
        if (!host.failed.value) {
            AndroidView(
                factory = { ctx -> host.create(ctx) },
                modifier = Modifier.matchParentSize(),
                onRelease = { container -> host.release(container) },
                update = { host.refreshVisibility() },
            )
        }
    }
}

/** WebView is a drawing surface only: no focus, accessibility nodes, keyboard, or touch handling. */
private class PetDrawingWebView(context: Context) : WebView(context) {
    var visibilityListener: (() -> Unit)? = null

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean = false
    override fun onTouchEvent(event: MotionEvent?): Boolean = false
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        visibilityListener?.invoke()
    }
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        visibilityListener?.invoke()
    }
}

/**
 * No WebView is shared across destinations. Only the visible, resumed scene can animate. Never
 * pauseTimers(): that would interfere with the app's unrelated, authenticated school WebViews.
 */
private class PetWebHost {
    val ready = mutableStateOf(false)
    val failed = mutableStateOf(false)
    private val handler = Handler(Looper.getMainLooper())
    private val visibleRect = Rect()
    private var container: FrameLayout? = null
    private var browser: PetDrawingWebView? = null
    private var resumed = false
    private var active = false
    private var loaded = false
    private var paused = true
    private var attempts = 0
    private var lastSent: PetRenderState? = null
    private var desired = PetRenderState(CampusPetKind.CAT, CampusPetMotion.IDLE, 0, false, false)
    private var observer: ViewTreeObserver? = null
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        refreshVisibility()
        true
    }
    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            detachObserver()
            observer = v.viewTreeObserver
            observer?.addOnPreDrawListener(preDraw)
            refreshVisibility()
        }
        override fun onViewDetachedFromWindow(v: View) {
            detachObserver()
            setActive(false)
        }
    }
    private val probe = object : Runnable {
        override fun run() {
            val web = browser ?: return
            if (!loaded || !active || ready.value || failed.value) return
            if (attempts++ >= MAX_READY_CHECKS) {
                fail(web, reason = "ready-timeout")
                return
            }
            web.evaluateJavascript("window.huePet && window.huePet.ready === true ? (window.huePet.mode === 'webgl' ? 'webgl' : window.huePet.mode === 'fallback' ? 'fallback' : 'ready') : 'pending'") { result ->
                if (browser !== web || !active || failed.value) return@evaluateJavascript
                val readyMode = when (result?.trim('"')) {
                    "webgl" -> "webgl"
                    "fallback" -> "fallback"
                    "ready" -> "ready-mode-unspecified"
                    else -> null
                }
                if (readyMode != null) {
                    // Re-send the latest desired state after the API is actually ready, even if
                    // the page-finished evaluateJavascript ran before its asynchronous setup.
                    val stateAtReady = desired
                    lastSent = stateAtReady
                    web.evaluateJavascript(stateAtReady.script()) {
                        if (browser === web && active && !failed.value && !ready.value) {
                            ready.value = true
                            petDebug("ready synced: $readyMode")
                        }
                    }
                } else handler.postDelayed(this, 250L)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    fun create(context: Context): FrameLayout {
        val frame = FrameLayout(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            isFocusable = false
            isClickable = false
            setBackgroundColor(Color.TRANSPARENT)
        }
        container = frame
        if (failed.value) return frame
        val web = try {
            PetDrawingWebView(context)
        } catch (_: RuntimeException) {
            petDebug("native fallback: view-init")
            failed.value = true
            return frame
        }
        browser = web
        web.setBackgroundColor(Color.TRANSPARENT)
        web.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        web.isFocusable = false
        web.isFocusableInTouchMode = false
        web.isClickable = false
        web.isLongClickable = false
        web.isHorizontalScrollBarEnabled = false
        web.isVerticalScrollBarEnabled = false
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.settings.apply {
            javaScriptEnabled = true // The only code is the trusted APK's bundled 3D renderer.
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            domStorageEnabled = false
            databaseEnabled = false
            allowFileAccess = false // Android's read-only APK asset URLs remain available.
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            blockNetworkLoads = true
            blockNetworkImage = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_NO_CACHE
            mediaPlaybackRequiresUserGesture = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
                callback?.invoke(origin, false, false)
            }
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?,
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                return true
            }
        }
        web.setDownloadListener { _, _, _, _, _ -> /* No downloads from this decorative view. */ }
        web.webViewClient = object : WebViewClient() {
            // Never delegate to an external activity or permit another page/redirect.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.url.toString() != PET_INDEX
            @Deprecated("Compatibility with the legacy WebView overload")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = url != PET_INDEX

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (allowedPetResource(request.url.toString(), request.isForMainFrame)) null
                else WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden",
                    mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0)))

            override fun onPageFinished(view: WebView, url: String) {
                if (browser !== view) return
                if (url != PET_INDEX) return
                loaded = true
                lastSent = null
                pushState(force = true)
                scheduleProbe()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && browser === view) fail(web, reason = "page-error")
            }

            // A WebGL renderer failure must not terminate the campus app.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (browser === view) fail(web, rendererGone = true, reason = "renderer-gone")
                return true
            }
        }
        web.visibilityListener = ::refreshVisibility
        web.addOnAttachStateChangeListener(attachListener)
        frame.addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        web.onPause()
        paused = true
        web.loadUrl(PET_INDEX)
        return frame
    }

    fun setResumed(value: Boolean) {
        if (resumed != value) {
            resumed = value
            refreshVisibility()
        }
    }

    fun setState(kind: CampusPetKind, motion: CampusPetMotion, actionId: Int, reduced: Boolean) {
        val next = PetRenderState(kind, motion, actionId, reduced, active)
        if (desired != next) {
            desired = next
            if (active) pushState()
        }
    }

    fun refreshVisibility() {
        val view = browser ?: return
        val visible = resumed && view.isAttachedToWindow && view.isShown &&
            view.windowVisibility == View.VISIBLE && view.getGlobalVisibleRect(visibleRect) &&
            visibleRect.width() > 0 && visibleRect.height() > 0
        setActive(visible)
    }

    private fun setActive(value: Boolean) {
        val web = browser ?: return
        if (active == value) return
        active = value
        desired = desired.copy(active = value)
        if (value) {
            if (paused) {
                web.onResume()
                paused = false
            }
            pushState(force = true)
            scheduleProbe()
        } else {
            petDebug("paused invisible or background")
            handler.removeCallbacks(probe)
            pushState(force = true)
            if (!paused) {
                web.onPause()
                paused = true
            }
        }
    }

    private fun pushState(force: Boolean = false) {
        val web = browser ?: return
        if (!loaded || failed.value || (!force && lastSent == desired)) return
        lastSent = desired
        // Static, trusted script only. No user input, school data, Javascript interface or bridge.
        web.evaluateJavascript(desired.script(), null)
    }

    private fun scheduleProbe() {
        handler.removeCallbacks(probe)
        if (loaded && active && !ready.value && !failed.value) handler.post(probe)
    }

    private fun detachObserver() {
        observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(preDraw)
        observer = null
    }

    fun release(frame: FrameLayout) {
        if (container !== frame) return
        if (browser != null) petDebug("released")
        disposeBrowser(rendererGone = false)
        container = null
    }

    private fun fail(web: PetDrawingWebView, rendererGone: Boolean = false, reason: String = "unknown") {
        if (browser !== web) return
        petDebug("native fallback: $reason")
        failed.value = true
        ready.value = false
        disposeBrowser(rendererGone)
    }

    private fun disposeBrowser(rendererGone: Boolean) {
        handler.removeCallbacks(probe)
        detachObserver()
        val web = browser ?: return
        browser = null
        web.visibilityListener = null
        web.removeOnAttachStateChangeListener(attachListener)
        if (!rendererGone) {
            if (loaded) web.evaluateJavascript(desired.copy(active = false).script(), null)
            web.onPause()
            web.stopLoading()
        }
        container?.removeView(web)
        web.destroy()
        loaded = false
        active = false
        paused = true
        desired = desired.copy(active = false)
        lastSent = null
        attempts = 0
        ready.value = false
    }
}

/** APK resource paths only, plus tightly scoped data/blob subresources from this trusted renderer. */
internal fun allowedPetResource(url: String, mainFrame: Boolean): Boolean {
    if (mainFrame) return url == PET_INDEX
    if (url.startsWith("data:") || url.startsWith("blob:")) return true
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
    if (uri.scheme != "file" || !uri.rawAuthority.isNullOrEmpty() || uri.rawQuery != null || uri.rawFragment != null) return false
    val parts = uri.rawPath?.removePrefix("/")?.split("/") ?: return false
    return parts.size >= 3 && parts[0] == "android_asset" && parts[1] == PET_ASSET_DIR &&
        parts.drop(2).all { it.isNotBlank() && it != "." && it != ".." && it.matches(Regex("[A-Za-z0-9._-]+")) }
}
