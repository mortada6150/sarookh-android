package com.sarookh.app

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume

/**
 * For pages the video tool can't read (Threads, small sites): opens the page
 * like a browser would, signed out, and notes the video it plays.
 */
object PageSniffer {
    data class Hit(val url: String, val title: String, val stream: Boolean)

    private const val JS = "(function(){var v=[].slice.call(document.querySelectorAll('video'));v.forEach(function(x){try{x.muted=true;x.play()}catch(e){}});" +
        "var s=[];v.forEach(function(x){if(x.currentSrc)s.push(x.currentSrc);[].forEach.call(x.querySelectorAll('source'),function(y){s.push(y.src)})});" +
        "var m=document.querySelector('meta[property=\"og:video\"],meta[property=\"og:video:url\"]');if(m)s.push(m.content);" +
        "var t=document.querySelector('meta[property=\"og:title\"]');return JSON.stringify([(t&&t.content)||document.title||''].concat(s))})()"

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun find(page: String): Hit? = withContext(Dispatchers.Main) {
        val seen = CopyOnWriteArrayList<String>()
        val web = try { WebView(App.app) } catch (e: Exception) { return@withContext null }
        try {
            web.settings.apply {
                javaScriptEnabled = true; domStorageEnabled = true; mediaPlaybackRequiresUserGesture = false
                allowFileAccess = false; allowContentAccess = false; userAgentString = UA
            }
            web.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                    val u = r.url.toString()
                    if (isMedia(u)) seen.add(u)
                    return null
                }
                // Pages may not push the person into other apps from here.
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme !in listOf("http", "https")
                override fun onPageStarted(v: WebView, u: String, i: Bitmap?) = Unit
            }
            web.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY))
            web.layout(0, 0, 1080, 2000)
            web.loadUrl(page)
            val end = SystemClock.elapsedRealtime() + 25_000
            var title = ""
            while (SystemClock.elapsedRealtime() < end) {
                delay(900)
                val a = suspendCancellableCoroutine { k -> web.evaluateJavascript(JS) { k.resume(it) } }
                // evaluateJavascript wraps the returned string in one more layer of JSON.
                val l = runCatching { JSONArray(JSONArray("[$a]").getString(0)).let { j -> List(j.length()) { j.getString(it) } } }.getOrDefault(emptyList())
                l.firstOrNull()?.takeIf { it.isNotBlank() }?.let { title = it }
                val name = title.ifBlank { siteName(page) }
                l.drop(1).firstOrNull { it.startsWith("http") && !isStream(it) }?.let { return@withContext Hit(it, name, false) }
                (l.drop(1) + seen).firstOrNull { it.startsWith("http") && isStream(it) }?.let { return@withContext Hit(it, name, true) }
                seen.firstOrNull()?.let { return@withContext Hit(it, name, isStream(it)) }
            }
            null
        } finally {
            web.stopLoading()
            web.destroy()
        }
    }

    private fun path(u: String) = u.substringBefore('?').substringBefore('#').lowercase()
    private fun isStream(u: String) = path(u).let { it.endsWith(".m3u8") || it.endsWith(".mpd") }
    fun isMedia(u: String) = u.startsWith("http") && (isStream(u) || path(u).let { it.endsWith(".mp4") || it.endsWith(".webm") || it.endsWith(".mov") })
}
