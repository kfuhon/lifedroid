package org.lifedroid.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.util.Log
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream
import java.time.ZoneId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.lifedroid.BuildConfig
import org.lifedroid.core.viewer.HistoryLocation

@Composable
fun HistoryMap(points: List<HistoryLocation>, zone: ZoneId, modifier: Modifier = Modifier) {
    val payload = remember(points, zone) {
        JsonArray(points.map { point -> buildJsonObject {
            put("lat", point.lat); put("lon", point.lon)
            put("acc", point.accuracy?.let(::JsonPrimitive) ?: JsonNull)
            put("time", point.time.atZone(zone).toOffsetDateTime().toString())
            put("day", point.time.atZone(zone).toLocalDate().toString())
            put("segment", point.segment)
        } }).toString()
    }
    AndroidView(
        // MATCH_PARENT: with Compose's default WRAP_CONTENT the WebView sizes its viewport to the
        // content, so the full-height map collapses to nothing.
        factory = { LocalHistoryMap(it).apply { layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) } },
        modifier = modifier,
        update = { it.render(payload) },
        onRelease = { it.stopLoading(); it.destroy() },
    )
}

/** Serves bundled map code locally. Only OpenStreetMap tile images may use the network. */
@SuppressLint("SetJavaScriptEnabled")
private class LocalHistoryMap(context: Context) : WebView(context) {
    private var ready = false
    private var payload = "[]"
    init {
        if (BuildConfig.DEBUG) setWebContentsDebuggingEnabled(true)
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                Log.w("HistoryMap", "${message.message()} (${message.sourceId()}:${message.lineNumber()})")
                return true
            }
        }
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.domStorageEnabled = false
        settings.setGeolocationEnabled(false)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.userAgentString = "LifeDroid/${BuildConfig.VERSION_NAME} (+https://github.com/kfuhon/lifedroid)"
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val uri = request.url
                val local = setOf("/viewer-map.html", "/viewer-map.js", "/leaflet/leaflet.js", "/leaflet/leaflet.css")
                if (uri.scheme == "https" && uri.host == "appassets.androidplatform.net" && uri.path in local) {
                    val path = uri.path!!.removePrefix("/")
                    val mime = when { path.endsWith(".js") -> "application/javascript"; path.endsWith(".css") -> "text/css"; else -> "text/html" }
                    return WebResourceResponse(mime, "UTF-8", context.assets.open(path))
                }
                if (request.method == "GET" && uri.scheme == "https" && uri.host == "tile.openstreetmap.org" &&
                    uri.path?.matches(Regex("/\\d+/\\d+/\\d+\\.png")) == true) return null
                return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }
            override fun onPageFinished(view: WebView, url: String) { ready = true; render(payload) }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (request.isForMainFrame && uri.scheme == "https" && uri.host in setOf("www.openstreetmap.org", "leafletjs.com")) {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                }
                return true
            }
        }
        loadUrl("https://appassets.androidplatform.net/viewer-map.html")
    }
    fun render(data: String) {
        payload = data
        if (ready) evaluateJavascript("window.setHistory($payload,true)", null)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(event.actionMasked !in setOf(MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL))
        if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
        return super.onTouchEvent(event)
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
