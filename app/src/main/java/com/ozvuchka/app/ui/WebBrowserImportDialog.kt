package com.ozvuchka.app.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ozvuchka.app.importer.ImportResult
import com.ozvuchka.app.importer.WebChapter
import com.ozvuchka.app.importer.WebChapterImporter
import com.ozvuchka.app.importer.siteLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Embedded HTTPS-only WebView for sites behind Cloudflare, JS rendering, or user login
 * (Author.Today, Ficbook, Litnet, RanobeLib). The user signs in or opens the chapter normally
 * and taps «Забрать главу», which routes the rendered DOM through [WebChapterImporter.extractFromHtml].
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun WebBrowserImportDialog(
    initialUrl: String,
    onExtracted: (WebChapter) -> Unit,
    onDismiss: () -> Unit,
) {
    val safeInitial = remember(initialUrl) { normalizeHttpsUrl(initialUrl) }
    var currentUrl by remember(safeInitial) { mutableStateOf(safeInitial) }
    var pageTitle by remember { mutableStateOf(siteLabel(safeInitial).orEmpty()) }
    var progress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var pageLoading by remember { mutableStateOf(true) }
    var navigationSeq by remember { mutableIntStateOf(0) }
    var extracting by remember { mutableStateOf(false) }
    var statusError by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Закрыть браузер")
                    }
                    IconButton(
                        onClick = { webViewRef?.goBack() },
                        enabled = canGoBack,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                        Text(
                            pageTitle.ifBlank { "Встроенный браузер" },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            siteLabel(currentUrl) ?: currentUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Обновить")
                    }
                }
                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                    )
                } else {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        progress = newProgress
                                    }

                                    override fun onReceivedTitle(view: WebView?, title: String?) {
                                        if (!title.isNullOrBlank()) pageTitle = title
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                        val target = request?.url ?: return true
                                        val scheme = target.scheme?.lowercase()
                                        // Only HTTPS pages are allowed inside the reader's browser.
                                        if (scheme != "https") {
                                            if (scheme == "http") {
                                                val upgraded = target.buildUpon().scheme("https").build().toString()
                                                view?.loadUrl(upgraded)
                                            }
                                            return true
                                        }
                                        return false
                                    }

                                    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                        pageLoading = true
                                        navigationSeq += 1
                                        if (!url.isNullOrBlank() && url.startsWith("https://")) {
                                            currentUrl = url
                                        }
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        pageLoading = false
                                        if (!url.isNullOrBlank() && url.startsWith("https://")) {
                                            currentUrl = url
                                            statusError = null
                                        }
                                        canGoBack = view?.canGoBack() == true
                                    }
                                }
                                webViewRef = this
                                loadUrl(safeInitial)
                            }
                        },
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val hint = statusError
                            ?: "Если сайт попросил вход или проверку — пройдите её, откройте текст главы и нажмите кнопку ниже."
                        Text(
                            hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (statusError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = {
                                val view = webViewRef ?: return@Button
                                if (extracting || pageLoading) return@Button
                                extracting = true
                                statusError = null
                                val expectedSeq = navigationSeq
                                val script = "(function(){" +
                                    "var raw = document.documentElement ? document.documentElement.outerHTML : '';" +
                                    "var max = 4000000;" +
                                    "return JSON.stringify({url: location.href, truncated: raw.length > max, html: raw.length > max ? '' : raw});" +
                                    "})()"
                                view.evaluateJavascript(script) { raw ->
                                    scope.launch {
                                        if (navigationSeq != expectedSeq) {
                                            extracting = false
                                            return@launch
                                        }
                                        val payload = decodeJsString(raw)?.let { runCatching { JSONObject(it) }.getOrNull() }
                                        val snapshotUrl = payload?.optString("url").orEmpty()
                                        val truncated = payload?.optBoolean("truncated", false) == true
                                        val html = payload?.optString("html").orEmpty()
                                        if (truncated) {
                                            statusError = "Страница слишком большая для импорта (больше 4 МБ)."
                                            extracting = false
                                            return@launch
                                        }
                                        if (html.isBlank() || !snapshotUrl.startsWith("https://")) {
                                            statusError = "Не удалось прочитать страницу. Дождитесь загрузки и попробуйте ещё раз."
                                            extracting = false
                                            return@launch
                                        }
                                        val result = withContext(Dispatchers.Default) {
                                            WebChapterImporter.extractFromHtml(html, snapshotUrl)
                                        }
                                        extracting = false
                                        if (navigationSeq != expectedSeq) return@launch
                                        when (result) {
                                            is ImportResult.Success -> onExtracted(result.chapter)
                                            is ImportResult.StructuralEmpty -> {
                                                statusError = "Это разделитель части. Перейдите к следующей странице и заберите главу."
                                                view.loadUrl(result.nextUrl)
                                            }
                                            is ImportResult.Failure -> {
                                                statusError = result.error.hint
                                            }
                                        }
                                    }
                                }
                            },
                            enabled = !extracting && !pageLoading && currentUrl.startsWith("https://"),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                        ) {
                            if (extracting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text("Извлекаем текст главы…")
                            } else {
                                Icon(Icons.Filled.DownloadDone, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Забрать главу")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun normalizeHttpsUrl(url: String): String {
    val trimmed = url.trim()
    val parsed = runCatching { Uri.parse(trimmed) }.getOrNull()
    return when (parsed?.scheme?.lowercase()) {
        "https" -> trimmed
        "http" -> parsed.buildUpon().scheme("https").build().toString()
        else -> if (trimmed.isNotBlank() && '.' in trimmed) "https://$trimmed" else "https://author.today/"
    }
}

internal fun decodeJsString(raw: String?): String? {
    if (raw.isNullOrBlank() || raw == "null") return null
    return runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
}
