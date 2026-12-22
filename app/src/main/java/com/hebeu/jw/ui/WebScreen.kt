package com.hebeu.jw.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import com.hebeu.jw.data.remote.JwClient
import com.hebeu.jw.data.repo.AuthManager
import com.hebeu.jw.ui.components.ErrorView
import androidx.compose.material3.IconButton
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusTitleBar
import com.hebeu.jw.ui.kit.CampusDefaults
import com.hebeu.jw.ui.kit.CampusTheme

/**
 * 网页版兜底页：只用于必须在教务平台网页里完成的交互（选课 / 评教提交 / 原文查看）。
 * 普通信息查询均已改为原生页面，不再经过这里。
 */
@Composable
fun WebScreen(vm: MainViewModel, onBack: () -> Unit) {
    if (vm.isDemo()) {
        Column(Modifier.fillMaxSize().background(CampusDefaults.groupedBackground())) {
            CampusTitleBar(title = "离线演示", navigationIcon = { CampusBackButton(onClick = onBack) })
            com.hebeu.jw.ui.components.EmptyView("演示版不连接教务网页")
        }
        return
    }
    val target = remember { vm.pendingWeb.value }
    val initialLease = remember { vm.webLease() }
    var attemptedRenewal by remember { mutableStateOf(false) }
    var activeView by remember { mutableStateOf(true) }
    val path = target?.first.orEmpty()
    val title = target?.second?.ifBlank { "网页版" } ?: "网页版"
    val initialTarget = remember(path) { schoolWebTarget(path) }
    val context = LocalContext.current
    var external by remember { mutableStateOf<SchoolWebTarget.External?>(null) }
    val cs = CampusTheme.colorScheme

    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var progress by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    val goBack: () -> Unit = {
        val wv = webView
        if (wv != null && wv.canGoBack()) wv.goBack() else onBack()
    }
    BackHandler { goBack() }

    external?.let { link ->
        fun closePrompt() {
            external = null
            if (initialTarget !is SchoolWebTarget.School) onBack()
        }
        AlertDialog(
            onDismissRequest = ::closePrompt,
            title = { Text("离开教务网页？") },
            text = { Text("目标网站：${link.authority}。将交给系统打开，不会附带应用内的教务 Cookie。") },
            confirmButton = { TextButton(onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, link.url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
                    closePrompt()
                } catch (_: ActivityNotFoundException) {
                    external = null
                    error = "本机没有可以打开此链接的应用"
                } catch (_: SecurityException) {
                    external = null
                    error = "系统未允许打开此链接"
                }
            }) { Text("使用系统打开") } },
            dismissButton = { TextButton(onClick = ::closePrompt) { Text("取消") } },
        )
    }

    Column(Modifier.fillMaxSize().background(CampusDefaults.groupedBackground())) {
        CampusTitleBar(
            title = title,
            navigationIcon = { CampusBackButton(onClick = goBack) },
            actions = {
                IconButton(onClick = { reloadKey++ }) {
                    CampusIcon("rotate-cw", contentDescription = "刷新网页")
                }
            },
        )

        if (loading) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0, 100) / 100f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = cs.primary,
                trackColor = cs.primaryContainer,
            )
        }
        Box(Modifier.fillMaxSize().weight(1f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        @SuppressLint("SetJavaScriptEnabled")
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            allowFileAccess = false
                            allowContentAccess = false
                            loadsImagesAutomatically = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            builtInZoomControls = false
                            displayZoomControls = false
                            cacheMode = WebSettings.LOAD_DEFAULT
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            userAgentString = JwClient.UA
                        }
                        webViewClient = object : WebViewClient() {
                            // Subresources can be hosted by school-selected CDNs. Do not give
                            // other origins a top-level document inside this authenticated UI.
                            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                if (request?.isForMainFrame == true && schoolWebTarget(request.url.toString()) !is SchoolWebTarget.School) {
                                    return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(),
                                        java.io.ByteArrayInputStream(ByteArray(0)))
                                }
                                return null
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                // Defence in depth for navigations not offered to shouldOverrideUrlLoading.
                                if (url != null && schoolWebTarget(url) !is SchoolWebTarget.School) {
                                    view?.stopLoading()
                                    loading = false
                                    error = "已停止加载非教务网站"
                                    return
                                }
                                loading = true
                                error = null
                                progress = 5
                            }
                            override fun onPageFinished(view: WebView?, url: String?) {
                                loading = false
                                progress = 100
                                view?.evaluateJavascript(
                                    "(function(){try{var s=document.createElement('style');s.innerHTML='*{animation:none!important;transition:none!important}';document.head&&document.head.appendChild(s);}catch(e){}})();",
                                    null,
                                )
                            }
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val uri = request?.url ?: return false
                                if (!request.isForMainFrame) return false
                                when (val destination = schoolWebTarget(uri.toString())) {
                                    is SchoolWebTarget.External -> {
                                        loading = false
                                        external = destination
                                        return true
                                    }
                                    SchoolWebTarget.Blocked -> {
                                        loading = false
                                        error = "只允许打开有效的 HTTPS 网页"
                                        return true
                                    }
                                    is SchoolWebTarget.School -> Unit
                                }
                                if (uri.path != "/xtgl/login_slogin.html") return false
                                val lease = initialLease
                                if (lease == null || attemptedRenewal || !vm.canUseWeb(lease)) {
                                    loading = false
                                    error = "暂时无法恢复网页会话，请重试或重新登录"
                                    return true
                                }
                                attemptedRenewal = true
                                vm.reauthForWeb(lease) { ok ->
                                    if (activeView && vm.canUseWeb(lease)) {
                                        if (ok && view != null) {
                                            vm.webLease()?.let(::syncCookies)
                                            (initialTarget as? SchoolWebTarget.School)?.let { view.loadUrl(it.url) }
                                        } else {
                                            loading = false
                                            error = "暂时无法恢复网页会话"
                                        }
                                    }
                                }
                                return true
                            }
                            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, err: WebResourceError?) {
                                if (request?.isForMainFrame == true) {
                                    loading = false
                                    error = "网页加载失败：${err?.description ?: "网络错误"}"
                                }
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) { progress = newProgress }
                        }
                        webView = this
                    }
                },
            )
            error?.let { msg ->
                Column(
                    Modifier.fillMaxSize().background(CampusDefaults.groupedBackground()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) { ErrorView(msg, onRetry = { reloadKey++ }) }
            }
        }
    }

    LaunchedEffect(initialTarget, reloadKey, webView) {
        val wv = webView ?: return@LaunchedEffect
        val schoolUrl = when (initialTarget) {
            is SchoolWebTarget.External -> {
                loading = false
                external = initialTarget
                return@LaunchedEffect
            }
            SchoolWebTarget.Blocked -> {
                loading = false
                error = "地址无效，或不是受支持的 HTTPS 网页"
                return@LaunchedEffect
            }
            is SchoolWebTarget.School -> initialTarget.url
        }
        attemptedRenewal = false // Each explicit retry gets one fresh renewal, never a redirect loop.
        if (initialLease != null && vm.canUseWeb(initialLease)) vm.webLease()?.let(::syncCookies)
        error = null
        loading = true
        progress = 5
        wv.loadUrl(schoolUrl)
    }

    DisposableEffect(Unit) {
        onDispose {
            activeView = false
            val wv = webView
            (wv?.parent as? ViewGroup)?.removeView(wv)
            wv?.stopLoading()
            wv?.destroy()
            webView = null
            if (initialLease != null && vm.canUseWeb(initialLease)) vm.webReturned(path)
        }
    }
}

/** Both the school's selection portal and results page can change local course data. */
internal fun isCourseSelectionWebPath(path: String): Boolean {
    val p = runCatching { java.net.URI(path).path }.getOrNull().orEmpty().trimStart('/')
    return listOf("xsxk/", "xkgl/", "xkcx/").any { p.startsWith(it, ignoreCase = true) }
}

private fun syncCookies(lease: AuthManager.Lease) {
    val cm = CookieManager.getInstance()
    cm.setAcceptCookie(true)
    val host = JwClient.BASE.toUri().host
    lease.client.cookieJar.all().filter { it.domain == host }.forEach {
        cm.setCookie(JwClient.BASE, it.toString())
    }
    cm.flush()
}
