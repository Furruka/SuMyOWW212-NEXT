package com.sumy.oww212.ui.component.markdown

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.text.Html
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewAssetLoader
import com.sumy.oww212.R
import com.sumy.oww212.sumyApp
import com.sumy.oww212.ui.LocalUiMode
import com.sumy.oww212.ui.UiMode
import com.sumy.oww212.ui.theme.isInDarkTheme
import com.sumy.oww212.ui.util.adjustLightnessArgb
import com.sumy.oww212.ui.util.cssColorFromArgb
import com.sumy.oww212.ui.util.ensureVisibleByMix
import com.sumy.oww212.ui.util.relativeLuminance
import okhttp3.Headers.Companion.toHeaders
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.IOException
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.abs

private val SEMICOLON_SPLIT = ";\\s*".toRegex()
private val EQUALS_SPLIT = "=\\s*".toRegex()
private val MARKDOWN_RESOURCE_HOSTS = setOf(
    "github.com",
    "raw.githubusercontent.com",
    "user-images.githubusercontent.com",
    "objects.githubusercontent.com",
    "github.githubassets.com",
)
private const val MAX_MARKDOWN_RESOURCE_BYTES = 4 * 1024 * 1024

@Composable
fun GithubMarkdown(
    content: String,
    isMarkdown: Boolean = false,
    onLoadingChange: (Boolean) -> Unit = {},
    containerColor: androidx.compose.ui.graphics.Color? = null,
) {
    val density = LocalDensity.current
    val systemDensity = LocalResources.current.displayMetrics.density
    val fontScale = density.fontScale
    val pageScale = density.density / systemDensity
    val newTextZoom = (90 * pageScale * fontScale).toInt()

    val isDark = isInDarkTheme()
    val dir = if (LocalLayoutDirection.current == LayoutDirection.Rtl) "rtl" else "ltr"

    val colors = getMarkdownColors(containerColor)
    val bgCode = colors.bgCode
    val bgRowAlt = colors.bgRowAlt
    val fgDefault = colors.fgDefault
    val fgLink = colors.fgLink

    val template = remember(isDark) {
        val name = if (isDark) "webview/template_dark.html" else "webview/template.html"
        sumyApp.assets.open(name).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    }
    val extensions = remember {
        listOf(
            TablesExtension.create(),
            StrikethroughExtension.builder().requireTwoTildes(true).build(),
            AutolinkExtension.create(),
            TaskListItemsExtension.create(),
        )
    }
    val parser = remember(extensions) { Parser.builder().extensions(extensions).build() }
    val renderer = remember(extensions) {
        HtmlRenderer.builder()
            .extensions(extensions)
            // Release notes are remote input. Keep raw HTML and javascript URLs
            // out of the local WebView document.
            .escapeHtml(true)
            .sanitizeUrls(true)
            .build()
    }
    val rendered = remember(content, isMarkdown) {
        if (isMarkdown) renderer.render(parser.parse(content)) else Html.escapeHtml(content)
    }
    val body = """
        <style>
         :root {
             --background: ${Color.TRANSPARENT};
             --pre-background: $bgCode;
             --code-background: $bgCode;
             --tr-alt-background: $bgRowAlt;
             --thead-background: $bgRowAlt;
             --textPrimary: $fgDefault;
             --link: $fgLink;
         }
          html, body { margin: 0; padding: 0 }
          img, video { max-width: 100%; height: auto; }
          .markdown-body { padding: 16px; }
        </style>
        $rendered
    """.trimIndent()
    val html = template
        .replace("@dir@", dir)
        .replace("@commit_label@", Html.escapeHtml(stringResource(R.string.markdown_commit_suggestion)))
        .replace("@body@", body)

    var rendererGeneration by remember { mutableIntStateOf(0) }
    var rendererFailures by remember(content, isMarkdown) { mutableIntStateOf(0) }
    var pendingRecovery by remember { mutableStateOf(false) }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()

    LaunchedEffect(pendingRecovery, lifecycleState) {
        if (pendingRecovery && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) {
            rendererGeneration++
            pendingRecovery = false
        }
    }

    // Bound retries per document, including across theme changes and background/resume.
    if (rendererFailures >= 3) {
        val message = stringResource(R.string.markdown_load_failed)
        val modifier = Modifier.fillMaxWidth().padding(16.dp)
        when (LocalUiMode.current) {
            UiMode.Material -> Text(message, modifier = modifier)
            UiMode.Miuix -> MiuixText(message, modifier = modifier)
        }
    } else {
        key(rendererGeneration) {
            MarkdownWebView(
                html = html,
                newTextZoom = newTextZoom,
                onLoadingChange = onLoadingChange,
                onRendererGone = {
                    rendererFailures++
                    pendingRecovery = rendererFailures < 3
                    onLoadingChange(pendingRecovery)
                },
            )
        }
    }
}

@SuppressLint("JavascriptInterface", "SetJavaScriptEnabled", "WrongConstant")
@Composable
private fun MarkdownWebView(
    html: String,
    newTextZoom: Int,
    onLoadingChange: (Boolean) -> Unit,
    onRendererGone: () -> Unit,
) {
    val scrollInterface = remember { MarkdownScrollInterface() }
    val currentOnLoadingChange by rememberUpdatedState(onLoadingChange)
    val currentOnRendererGone by rememberUpdatedState(onRendererGone)

    AndroidView(
        factory = { context ->
            val frameLayout = FrameLayout(context)
            val webView = WebView(context).apply {
                try {
                    setBackgroundColor(Color.TRANSPARENT)
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false

                    settings.apply {
                        offscreenPreRaster = true
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        allowContentAccess = false
                        allowFileAccess = false
                        cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                        textZoom = newTextZoom
                        setSupportZoom(false)
                        setGeolocationEnabled(false)
                    }
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT
                    )
                    addJavascriptInterface(scrollInterface, "AndroidScroll")
                    class MarkdownWebViewClient : WebViewClient() {
                        private val assetLoader = WebViewAssetLoader.Builder()
                            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
                            .build()

                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                            Log.w("GithubMarkdown", "Renderer terminated; crashed=${detail.didCrash()}")
                            // A terminated renderer's WebView must never be reused, even in onRelease.
                            frameLayout.removeView(view)
                            view.destroy()
                            currentOnRendererGone()
                            return true
                        }

                        override fun onPageFinished(view: WebView, url: String) {
                            if (view.parent !== frameLayout) return
                            super.onPageFinished(view, url)

                            val js = """
                                (function() {
                                    if (window.androidScrollInjected) return;
                                    window.androidScrollInjected = true;
                                
                                    function checkScroll(target) {
                                        if (!target || target === document.body || target === document.documentElement) return {l: false, r: false};
                                        var style = window.getComputedStyle(target);
                                        if (style.overflowX !== 'auto' && style.overflowX !== 'scroll') return {l: false, r: false};
                                        if (target.scrollWidth <= target.clientWidth) return {l: false, r: false};
                                        
                                        var atLeft = target.scrollLeft <= 0;
                                        var atRight = Math.ceil(target.scrollLeft + target.clientWidth) >= target.scrollWidth;
                                        
                                        return {l: !atLeft, r: !atRight};
                                    }
                                
                                    var lastTarget = null;
                                    var lastState = {l: false, r: false};
                                    
                                    function update(l, r) {
                                        if (lastState.l !== l || lastState.r !== r) {
                                            lastState = {l: l, r: r};
                                            AndroidScroll.updateScrollState(l, r);
                                        }
                                    }
                                
                                    document.addEventListener('touchstart', function(e) {
                                        var t = e.target;
                                        var found = false;
                                        while(t && t !== document.body) {
                                            var s = checkScroll(t);
                                            if (s.l || s.r) { 
                                                 lastTarget = t;
                                                 update(s.l, s.r);
                                                 found = true;
                                                 break;
                                            }
                                            t = t.parentElement;
                                        }
                                        if (!found) {
                                            lastTarget = null;
                                            update(false, false);
                                        }
                                    }, {passive: true});
                                
                                    document.addEventListener('touchmove', function(e) {
                                        if (lastTarget) {
                                             var s = checkScroll(lastTarget);
                                             update(s.l, s.r);
                                        }
                                    }, {passive: true});
                                    
                                    document.addEventListener('scroll', function(e) {
                                        if (lastTarget && (e.target === lastTarget || e.target.contains(lastTarget))) {
                                              var s = checkScroll(lastTarget);
                                              update(s.l, s.r);
                                        }
                                    }, {passive: true, capture: true});
                                })();
                            """.trimIndent()
                            view.evaluateJavascript(js, null)
                            // A transparent loading layer can delay the visual-commit callback.
                            currentOnLoadingChange(false)
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView, request: WebResourceRequest
                        ): Boolean {
                            val scheme = request.url.scheme?.lowercase(Locale.ROOT)
                            if (scheme != "https" && scheme != "http") return true
                            try {
                                val intent = Intent(Intent.ACTION_VIEW, request.url)
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            } catch (_: ActivityNotFoundException) {
                                Log.w("GithubMarkdown", "No activity to handle: ${request.url}")
                            }
                            return true
                        }

                        override fun onPageCommitVisible(view: WebView?, url: String?) {
                            if (view?.parent === frameLayout) currentOnLoadingChange(false)
                        }

                        override fun shouldInterceptRequest(
                            view: WebView, request: WebResourceRequest
                        ): WebResourceResponse? {
                            assetLoader.shouldInterceptRequest(request.url)?.let { return it }
                            val scheme = request.url.scheme ?: return null
                            if (scheme != "https" || request.method != "GET") return null
                            val host = request.url.host?.lowercase(Locale.ROOT) ?: return null
                            if (host !in MARKDOWN_RESOURCE_HOSTS) return null
                            val client: OkHttpClient = sumyApp.okhttpClient
                            val call = client.newCall(
                                Request.Builder()
                                    .url(request.url.toString())
                                    .method(request.method, null)
                                    .headers(request.requestHeaders.toHeaders())
                                    .build()
                            )
                            return try {
                                call.execute().use { reply ->
                                    if (!reply.isSuccessful) return@use null
                                    val body = reply.body?.bytes() ?: return@use null
                                    if (body.size > MAX_MARKDOWN_RESOURCE_BYTES) return@use null
                                    val header = reply.header("content-type", "text/plain; charset=utf-8")
                                    val contentTypes = header?.split(SEMICOLON_SPLIT) ?: emptyList()
                                    val mimeType = contentTypes.firstOrNull() ?: "application/octet-stream"
                                    val charset = contentTypes.getOrNull(1)?.split(EQUALS_SPLIT)?.getOrNull(1) ?: "utf-8"
                                    WebResourceResponse(mimeType, charset, ByteArrayInputStream(body))
                                }
                            } catch (e: IOException) {
                                Log.w("GithubMarkdown", "Resource load failed: ${e.javaClass.simpleName}")
                                WebResourceResponse(
                                    "text/plain", "utf-8",
                                    ByteArrayInputStream(ByteArray(0))
                                )
                            }
                        }
                    }
                    webViewClient = MarkdownWebViewClient()
                    setOnTouchListener(object : View.OnTouchListener {
                        private var isHorizontalScrollLocked = false
                        private var initialDownX = 0f
                        private var initialDownY = 0f

                        @SuppressLint("ClickableViewAccessibility")
                        override fun onTouch(v: View, event: MotionEvent): Boolean {
                            when (event.action) {
                                MotionEvent.ACTION_DOWN -> {
                                    initialDownX = event.x
                                    initialDownY = event.y
                                    isHorizontalScrollLocked = false
                                    v.parent.requestDisallowInterceptTouchEvent(true)
                                }

                                MotionEvent.ACTION_MOVE -> {
                                    if (isHorizontalScrollLocked) {
                                        v.parent.requestDisallowInterceptTouchEvent(true)
                                    } else {
                                        val dx = event.x - initialDownX
                                        val dy = event.y - initialDownY
                                        if (abs(dx) > abs(dy)) {
                                            val canScroll = if (dx < 0) scrollInterface.canScrollRight else scrollInterface.canScrollLeft
                                            if (canScroll) {
                                                isHorizontalScrollLocked = true
                                                v.parent.requestDisallowInterceptTouchEvent(true)
                                            } else {
                                                v.parent.requestDisallowInterceptTouchEvent(false)
                                            }
                                        } else {
                                            v.parent.requestDisallowInterceptTouchEvent(false)
                                            return true
                                        }
                                    }
                                }

                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                    v.parent.requestDisallowInterceptTouchEvent(false)
                                    isHorizontalScrollLocked = false
                                }
                            }
                            return false
                        }
                    })
                } catch (e: Throwable) {
                    Log.e("GithubMarkdown", "WebView setup failed", e)
                }
            }
            frameLayout.addView(webView)
            frameLayout
        },
        update = { frameLayout ->
            val webView = frameLayout.getChildAt(0) as? WebView ?: return@AndroidView
            webView.settings.textZoom = newTextZoom
            if (webView.tag != html) {
                webView.tag = html
                currentOnLoadingChange(true)
                webView.loadDataWithBaseURL(
                    "https://appassets.androidplatform.net", html,
                    "text/html", StandardCharsets.UTF_8.name(), null
                )
            }
        },
        onRelease = { frameLayout ->
            val webView = frameLayout.getChildAt(0) as? WebView
            frameLayout.removeAllViews()
            webView?.apply {
                stopLoading()
                destroy()
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .clipToBounds(),
    )
}

class MarkdownScrollInterface {
    @Volatile
    var canScrollLeft = false

    @Volatile
    var canScrollRight = false

    @JavascriptInterface
    fun updateScrollState(left: Boolean, right: Boolean) {
        canScrollLeft = left
        canScrollRight = right
    }
}

private data class MarkdownColors(
    val bgCode: String,
    val bgRowAlt: String,
    val fgDefault: String,
    val fgLink: String
)

@Composable
private fun getMarkdownColors(containerColor: androidx.compose.ui.graphics.Color?): MarkdownColors {
    val uiMode = LocalUiMode.current

    return when (uiMode) {
        UiMode.Material -> {
            MarkdownColors(
                bgCode = cssColorFromArgb(MaterialTheme.colorScheme.surfaceContainerHigh.toArgb()),
                bgRowAlt = cssColorFromArgb(MaterialTheme.colorScheme.surfaceContainerLow.toArgb()),
                fgDefault = cssColorFromArgb(MaterialTheme.colorScheme.onSurface.toArgb()),
                fgLink = cssColorFromArgb(MaterialTheme.colorScheme.primary.toArgb())
            )
        }

        UiMode.Miuix -> {
            val bgArgb = containerColor?.toArgb() ?: MiuixTheme.colorScheme.surfaceContainer.toArgb()
            val bgLuminance = relativeLuminance(bgArgb)

            fun makeVariant(delta: Float, ratio: Double): Int {
                val candidate = adjustLightnessArgb(bgArgb, delta)
                val madeLighter = delta > 0f
                return ensureVisibleByMix(bgArgb, candidate, ratio, madeLighter)
            }

            val codeDelta = if (bgLuminance > 0.6) -0.05f else 0.05f
            val rowAltDelta = if (bgLuminance > 0.6) -0.02f else 0.02f

            MarkdownColors(
                bgCode = cssColorFromArgb(makeVariant(codeDelta, 1.1)),
                bgRowAlt = cssColorFromArgb(makeVariant(rowAltDelta, 1.05)),
                fgDefault = cssColorFromArgb(MiuixTheme.colorScheme.onSurface.toArgb()),
                fgLink = cssColorFromArgb(MiuixTheme.colorScheme.primary.toArgb())
            )
        }
    }
}
