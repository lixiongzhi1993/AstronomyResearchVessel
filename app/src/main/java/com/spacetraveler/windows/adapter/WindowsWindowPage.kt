package com.spacetraveler.windows.adapter

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.ViewGroup
import android.view.KeyEvent
import android.view.MotionEvent
import android.webkit.WebMessage
import com.spacetraveler.platform.isControllerMenuDown
import com.spacetraveler.windows.SpatialPad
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.spacetraveler.windows.WindowsProgram
import java.io.ByteArrayInputStream
import java.io.InputStream

/** Separate local storage per installation, including when a deleted program is reinstalled. */
internal fun guestOrigin(program: WindowsProgram) = "https://app-${program.installation}.invalid"

/**
 * Exactly three local resources are addressable. No server, file:// access, Android JS bridge, cookies from
 * the media browser, shared directories, incoming URLs, or privileged Android input are in this execution path.
 */
private class LocalProgramClient(
    private val app: Context,
    private val program: WindowsProgram,
    private val onGone: () -> Unit,
) : WebViewClient() {
    private val origin = guestOrigin(program)

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
        val url = request.url
        if (request.method != "GET" || url.scheme != "https" || url.encodedAuthority != Uri.parse(origin).host) {
            return denied()
        }
        return try {
            when (url.encodedPath) {
                "/index.html" -> if (request.isForMainFrame) local("text/html", app.assets.open("windows/index.html")) else denied()
                "/runner.js" -> local("application/javascript", app.assets.open("windows/runner.js"))
                "/program.exe" -> local("application/octet-stream", program.executable.inputStream())
                else -> denied()
            }
        } catch (_: Exception) {
            denied()
        }
    }

    private fun local(type: String, stream: InputStream) =
        WebResourceResponse(type, if (type == "application/octet-stream") null else "utf-8", 200, "OK",
            mapOf(
                "Cache-Control" to "no-store",
                "X-Content-Type-Options" to "nosniff",
                "Permissions-Policy" to "camera=(), microphone=(), geolocation=(), clipboard-read=(), clipboard-write=()",
            ), stream)

    private fun denied() = WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(),
        ByteArrayInputStream(ByteArray(0)))

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) view.post { onGone() }
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        onGone()
        return true
    }
}

/** Android owns a disposable renderer. The x86 interpreter receives EXE bytes as data in its private origin. */
@SuppressLint("SetJavaScriptEnabled")
private class ProgramView(
    context: Context,
    program: WindowsProgram,
    private val focus: (Boolean) -> Unit,
    private val visible: (Boolean) -> Unit,
    private val menu: (Long) -> Unit,
    private val report: (String) -> Unit,
) : FrameLayout(context) {
    private var web: WebView? = null
    private val origin = Uri.parse(guestOrigin(program))

    fun gamepad(sample: SpatialPad) {
        web?.postWebMessage(WebMessage(sample.message()), origin)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.isControllerMenuDown()) menu(event.downTime)
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) focus(true)
        return super.dispatchTouchEvent(event)
    }

    // Some PSP builds hide the window surface without pausing the surrounding Stage.
    private var seenVisible = false
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (!isAttachedToWindow) return
        val shown = visibility == VISIBLE
        if (shown) seenVisible = true
        if (seenVisible) visible(shown)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        focus(hasWindowFocus)
    }

    init {
        setBackgroundColor(0xff0b1d2f.toInt())
        try {
            val browser = WebView(context)
            web = browser
            browser.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowContentAccess = false
                allowFileAccess = false
                blockNetworkLoads = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_NO_CACHE
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                setGeolocationEnabled(false)
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
            }
            browser.webViewClient = LocalProgramClient(context.applicationContext, program) {
                release()
                post { report("win32/failed") }
            }
            browser.webChromeClient = object : WebChromeClient() {
                override fun onReceivedTitle(view: WebView, title: String?) {
                    if (title?.startsWith("win32/") == true) post { if (web === view) report(title) }
                }
                override fun onPermissionRequest(request: PermissionRequest) = request.deny()
                override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>,
                    params: FileChooserParams): Boolean {
                    callback.onReceiveValue(null)
                    return true
                }
            }
            browser.setDownloadListener { _, _, _, _, _ -> }
            browser.setBackgroundColor(0xff0b1d2f.toInt())
            addView(browser, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            browser.loadUrl(guestOrigin(program) + "/index.html?name=" + Uri.encode(program.fileName))
        } catch (failure: Exception) {
            android.util.Log.w("SpaceTraveler", "WINDOWS: renderer unavailable ${failure.javaClass.simpleName}")
            release()
            post { report("win32/failed") }
        }
    }

    fun release() {
        val browser = web ?: return
        web = null
        (browser.parent as? ViewGroup)?.removeView(browser)
        browser.destroy()
    }
}

/** The SDK Bundle identifies the window across Compose updates, without sharing the guest's UI state. */
@Composable
internal fun WindowsWindowPage(token: String) {
    val nav = LocalSpatialNavigator.current
    val owner = remember(token) { DesktopWindows.owner(token) }
    val program = owner?.running?.find { it.token == token }?.program
    if (owner == null || program == null) {
        LaunchedEffect(token) { runCatching { nav.closeWindowContainer() } }
        return
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val viewKey = remember(token) { Any() }
    var ready by remember(viewKey) { mutableStateOf(false) }
    val holder = remember(viewKey) { arrayOfNulls<ProgramView>(1) }
    DisposableEffect(viewKey) {
        onDispose {
            holder[0]?.release()
            holder[0] = null
        }
    }
    DisposableEffect(viewKey, lifecycle) {
        owner.attached(token, viewKey) { holder[0]?.gamepad(it) }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_DESTROY -> owner.detached(token, viewKey)
                Lifecycle.Event.ON_PAUSE -> owner.windowFocus(token, viewKey, false)
                Lifecycle.Event.ON_STOP -> owner.windowVisibility(token, viewKey, false)
                Lifecycle.Event.ON_START -> owner.windowVisibility(token, viewKey, true)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            owner.detached(token, viewKey)
        }
    }
    Box(Modifier.fillMaxSize().background(Color(0xff0b1d2f)), contentAlignment = Alignment.Center) {
        key(viewKey) {
            AndroidView(
                factory = { context ->
                    ProgramView(context, program, { owner.windowFocus(token, viewKey, it) },
                        { owner.windowVisibility(token, viewKey, it) }, owner::menuPressed) { signal ->
                        if (signal == "win32/ready") ready = true
                        owner.signal(token, viewKey, signal)
                    }.also { holder[0] = it }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (!ready) BasicText("${program.title} …", style = TextStyle(color = Color.White, fontSize = 19.sp))
    }
}
