/* Firmware services in an in-app WebView, downloads go to the importer. 2026-12-23. GPL-3.0. */
package app.aemu.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import app.aemu.R
import app.aemu.firmwareweb.FirmwareDownload

/**
 * One firmware service (forum / SamFW / SamSony / NeedROM) in the app's own WebView.
 * Cookies persist, back walks the WebView history first, and a download started on the
 * page is handed to the library's importer (with its progress card) instead of being
 * left as a browser download. Nothing here bypasses a service's sign-in or checks —
 * the page is the real site, in the user's own session.
 */
class FirmwareWebActivity : ComponentActivity() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(app.aemu.AppPrefs.wrap(base))
    }

    @SuppressLint("SetJavaScriptEnabled")
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val service = FirmwareService.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_SERVICE) }
            ?: FirmwareService.FORUM

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)

        var webView: WebView? = null
        setContent {
            AemuTheme {
                var title by remember { mutableStateOf<String?>(null) }
                var progress by remember { mutableIntStateOf(0) }
                Scaffold(
                    topBar = {
                        Column {
                            TopAppBar(
                                title = {
                                    Column {
                                        Text(stringResource(service.titleRes), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        title?.takeIf { it.isNotBlank() }?.let {
                                            Text(it, style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                },
                                navigationIcon = {
                                    IconButton(onClick = {
                                        val wv = webView; if (wv != null && wv.canGoBack()) wv.goBack() else finish()
                                    }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                                },
                                actions = {
                                    IconButton(onClick = { webView?.reload() }) {
                                        Icon(Icons.Rounded.Refresh, stringResource(R.string.web_reload))
                                    }
                                    IconButton(onClick = { finish() }) {
                                        Icon(Icons.Rounded.Close, stringResource(R.string.close))
                                    }
                                },
                            )
                            if (progress in 1..99) {
                                LinearProgressIndicator(
                                    progress = { progress / 100f },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    },
                ) { pad ->
                    Box(Modifier.fillMaxSize().padding(pad)) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).also { wv ->
                                    webView = wv
                                    cookies.setAcceptThirdPartyCookies(wv, true)
                                    wv.settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        // downloads and sign-ins on these services rely on both
                                        javaScriptCanOpenWindowsAutomatically = true
                                        setSupportMultipleWindows(false)
                                        builtInZoomControls = true
                                        displayZoomControls = false
                                        loadWithOverviewMode = true
                                        useWideViewPort = true
                                        allowFileAccess = false
                                        allowContentAccess = false
                                    }
                                    wv.webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                            val url = request.url
                                            return when (url.scheme?.lowercase()) {
                                                "http", "https" -> false // stay in the in-app WebView
                                                else -> {
                                                    // tel:, mailto:, market: … belong to other apps
                                                    runCatching {
                                                        startActivity(Intent(Intent.ACTION_VIEW, url))
                                                    }
                                                    true
                                                }
                                            }
                                        }
                                    }
                                    wv.webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView, newProgress: Int) {
                                            progress = newProgress
                                        }
                                        override fun onReceivedTitle(view: WebView, t: String?) {
                                            title = t
                                        }
                                    }
                                    wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
                                        if (url.startsWith("blob:", true) || url.startsWith("data:", true)) {
                                            // Generated in-page; there is no file URL to hand the importer.
                                            Toast.makeText(this@FirmwareWebActivity,
                                                R.string.web_download_unsupported, Toast.LENGTH_LONG).show()
                                            return@setDownloadListener
                                        }
                                        val name = FirmwareDownload.fileName(url, contentDisposition, null, mimeType)
                                        Toast.makeText(this@FirmwareWebActivity,
                                            R.string.import_downloading, Toast.LENGTH_SHORT).show()
                                        // Back to the library: the transfer runs as the first stage
                                        // of the normal import, in its existing progress card.
                                        startActivity(Intent(this@FirmwareWebActivity, MainActivity::class.java).apply {
                                            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                            putExtra(EXTRA_DOWNLOAD_URL, url)
                                            putExtra(EXTRA_DOWNLOAD_NAME, name)
                                            putExtra(EXTRA_DOWNLOAD_MIME, mimeType)
                                            putExtra(EXTRA_DOWNLOAD_LENGTH, contentLength)
                                            putExtra(EXTRA_DOWNLOAD_UA, userAgent)
                                            putExtra(EXTRA_DOWNLOAD_COOKIE, cookies.getCookie(url))
                                            putExtra(EXTRA_DOWNLOAD_REFERER, wv.url)
                                        })
                                        finish()
                                    }
                                    if (savedInstanceState == null) wv.loadUrl(service.url)
                                    else wv.restoreState(savedInstanceState)
                                }
                            },
                        )
                    }
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val wv = webView; if (wv != null && wv.canGoBack()) wv.goBack() else finish()
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // WebView state is saved through the view hierarchy by the platform when possible;
        // cookies live in CookieManager and persist on their own.
        CookieManager.getInstance().flush()
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    companion object {
        const val EXTRA_SERVICE = "firmware_service"
        const val EXTRA_DOWNLOAD_URL = "download_url"
        const val EXTRA_DOWNLOAD_NAME = "download_name"
        const val EXTRA_DOWNLOAD_MIME = "download_mime"
        const val EXTRA_DOWNLOAD_LENGTH = "download_length"
        const val EXTRA_DOWNLOAD_UA = "download_ua"
        const val EXTRA_DOWNLOAD_COOKIE = "download_cookie"
        const val EXTRA_DOWNLOAD_REFERER = "download_referer"
    }
}
