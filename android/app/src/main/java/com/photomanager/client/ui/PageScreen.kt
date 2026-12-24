package com.photomanager.client.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.data.Link
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Said at the end of the browser's name, so that the page knows it is inside the app and leaves out what is only for a
 * browser: its bar along the bottom, Sign out, and the cross that stops the server. `data-inapp` in the page's own style.
 */
internal const val IN_APP = "GalleryManagerApp"

/** The same for a server from before 4.6, which does not look for the name. The bar's "More" was its only way to the
 *  menu, so the menu's own key is shown. */
internal const val NO_BAR = """(function(){
  if (document.documentElement.hasAttribute('data-inapp') || document.getElementById('pm-inapp')) return;
  var s = document.createElement('style'); s.id = 'pm-inapp';
  s.textContent = '#bottom,#signout,#quit{display:none!important}body{padding-bottom:0!important}' +
    '@media(max-width:860px){#menu{display:inline-flex!important}}';
  document.head.appendChild(s);
})()"""

/** The app's own look on the page: it opened dark inside a light app. `setTheme` is the page's, and remembers it. */
internal fun lookOf(dark: Boolean) = if (dark) "window.setTheme && setTheme('dark')" else "window.setTheme && setTheme('light')"

/**
 * The library's own page, for what the app does not draw: a flow's steps,
 * charts of a tool. Signed in on the way, and kept to that one server -
 * a link that leads anywhere else opens in the phone's browser, without the
 * cookie.
 */
@SuppressLint("SetJavaScriptEnabled")               // it is this app's own page
@Composable
fun PageScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val at by model.page.collectAsStateWithLifecycle()
    var ready by remember { mutableStateOf<Pair<String, String>?>(null) }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var view by remember { mutableStateOf<WebView?>(null) }

    BackHandler { val v = view; if (v != null && v.canGoBack()) v.goBack() else model.back() }

    LaunchedEffect(at) {
        val got = model.signIn() ?: run { model.back(); return@LaunchedEffect }
        val (base, cookie, origin) = got
        try {
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                if (cookie.isNotBlank()) setCookie(origin, cookie)
            }
        } catch (e: RuntimeException) {
            // Android's web page component is an app of its own, which can be
            // switched off, missing, or half way through an update.
            model.say("This phone's Android System WebView is not available, so the page cannot open here.")
            model.back(); return@LaunchedEffect
        }
        ready = origin to base.trimEnd('/') + "/" + if (at.isBlank()) "" else "#$at"
    }
    Box(modifier.fillMaxSize()) {
        val r = ready
        if (r == null) FilmProgress(Modifier.fillMaxWidth())
        else AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
            WebView(c).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.userAgentString = "${settings.userAgentString} $IN_APP"
                webViewClient = object : WebViewClient() {
                    override fun onPageCommitVisible(v: WebView, url: String) = v.evaluateJavascript(NO_BAR + ";" + lookOf(dark), null)
                    override fun onPageFinished(v: WebView, url: String) = v.evaluateJavascript(NO_BAR + ";" + lookOf(dark), null)

                    override fun shouldOverrideUrlLoading(v: WebView, q: WebResourceRequest): Boolean {
                        val here = q.url.toString().toHttpUrlOrNull()?.let { Link.origin(it) }
                        if (here == r.first) return false
                        if (q.url.scheme == "https" || q.url.scheme == "http")
                            try { c.startActivity(Intent(Intent.ACTION_VIEW, q.url)) } catch (e: Exception) { }
                        return true
                    }
                }
                loadUrl(r.second)
                view = this
            }
        }, onRelease = { it.destroy() })
    }
}
