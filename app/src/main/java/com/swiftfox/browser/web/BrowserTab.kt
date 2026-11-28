package com.swiftfox.browser.web

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Message
import android.util.Base64
import android.view.View
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.GeolocationPermissions
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.swiftfox.browser.R
import com.swiftfox.browser.Settings
import com.swiftfox.browser.security.Risk
import java.net.URLEncoder
import java.util.Locale

class BrowserTab(
    val id: Long,
    private val context: Context,
    private val host: BrowserHost
) {
    val webView: WebView = WebView(context)
    private val defaultUa: String = webView.settings.userAgentString ?: ""
    private var bridgeReady = false
    private var pageReady = false

    var title: String = ""
    var url: String = ""
    var isNewTab: Boolean = false
    var translated: Boolean = false
    var pageMeta: PageMeta? = null
    var pendingRisk: Risk? = null
    var autofillPrompted: Boolean = false
    var desktopApplied: Boolean = Settings.desktopMode

    fun applyRuntimeSettings() {
        val s = webView.settings
        try {
            s.javaScriptEnabled = Settings.javascript
            s.domStorageEnabled = true
            s.databaseEnabled = true
            s.loadsImagesAutomatically = Settings.loadImages
            s.blockNetworkImage = !Settings.loadImages
            s.textZoom = Settings.zoom
            s.mediaPlaybackRequiresUserGesture = !Settings.autoplay
            s.javaScriptCanOpenWindowsAutomatically = Settings.popups
            s.setSupportMultipleWindows(true)
            s.setSupportZoom(true)
            s.builtInZoomControls = true
            s.displayZoomControls = false
            s.useWideViewPort = true
            s.loadWithOverviewMode = true
            s.mixedContentMode = if (Settings.compatMode) {
                WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            } else {
                WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            s.cacheMode = WebSettings.LOAD_DEFAULT
            s.allowFileAccess = true
            s.allowContentAccess = true
            s.allowFileAccessFromFileURLs = false
            s.allowUniversalAccessFromFileURLs = false
            s.setGeolocationEnabled(true)
            s.userAgentString = if (Settings.desktopMode) DESKTOP_UA else defaultUa
            s.setSupportZoom(true)
            s.minimumFontSize = if (Settings.compatMode) 12 else 0
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, !Settings.blockThirdPartyCookies)
        } catch (_: Exception) {
        }
        applyDarkMode()
    }

    private fun applyDarkMode() {
        val dark = Settings.forceDark && Settings.isDark(context)
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, dark)
            } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
                WebSettingsCompat.setForceDark(
                    webView.settings,
                    if (dark) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF
                )
            }
        } catch (_: Throwable) {
        }
    }

    fun loadInitial(target: String) {
        if (target.isBlank()) {
            loadNewTab()
        } else {
            navigate(target)
        }
    }

    fun loadNewTab() {
        isNewTab = true
        url = ""
        title = context.getString(R.string.tab_new_page)
        translated = false
        pageMeta = null
        webView.loadUrl(newTabUrl(context))
    }

    fun navigate(input: String) {
        val q = input.trim()
        if (q.isEmpty()) return
        val target = when {
            q.startsWith("http://") || q.startsWith("https://") ||
                q.startsWith("file:///android_asset/") || q.startsWith("about:") -> q
            q.matches(Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")) -> q
            q.contains(" ") -> Settings.searchUrl(q)
            q.contains(".") && !q.startsWith(".") && !q.endsWith(".") -> "https://$q"
            else -> Settings.searchUrl(q)
        }
        loadUrlWithHeaders(target)
    }

    fun loadUrlWithHeaders(target: String) {
        val headers = HashMap<String, String>()
        if (Settings.dnt) {
            headers["DNT"] = "1"
            headers["Sec-GPC"] = "1"
        }
        try {
            webView.loadUrl(target, headers)
        } catch (_: Exception) {
            webView.loadUrl(target)
        }
    }

    fun reload() {
        if (isNewTab && webView.url == null) {
            loadNewTab()
        } else {
            webView.reload()
        }
    }

    fun freeze() {
        try {
            webView.onPause()
            webView.evaluateJavascript(
                "(function(){try{var m=document.querySelectorAll('video,audio');for(var i=0;i<m.length;i++){try{m[i].pause()}catch(e){}}}catch(e){}})()",
                null
            )
        } catch (_: Exception) {
        }
    }

    fun thaw() {
        try {
            webView.onResume()
        } catch (_: Exception) {
        }
    }

    fun applyZoom() {
        try {
            webView.settings.textZoom = Settings.zoom
        } catch (_: Exception) {
        }
    }

    fun setDesktopMode(enabled: Boolean) {
        Settings.desktopMode = enabled
        try {
            webView.settings.userAgentString = if (enabled) DESKTOP_UA else defaultUa
        } catch (_: Exception) {
        }
        desktopApplied = enabled
        webView.reload()
    }

    fun evaluate(script: String, callback: ((String?) -> Unit)? = null) {
        try {
            webView.evaluateJavascript(script, callback)
        } catch (_: Exception) {
            callback?.invoke(null)
        }
    }

    fun injectPageScripts() {
        if (!Settings.javascript) return
        if (!bridgeReady) {
            readAsset("bridge.js")?.let {
                webView.evaluateJavascript(it, null)
                bridgeReady = true
            }
        }
    }

    fun injectPageExtensions() {
        if (!Settings.javascript) return
        readAsset("page.js")?.let {
            webView.evaluateJavascript(it, null)
            pageReady = true
        }
    }

    fun startTranslation(onStarted: (Int) -> Unit) {
        evaluate("(function(){try{return window.__swiftfoxTranslate?window.__swiftfoxTranslate():'missing'}catch(e){return 'error'}})()") { r ->
            val value = r?.trim()?.trim('"')
            val count = value?.toIntOrNull() ?: -1
            onStarted(count)
        }
    }

    fun applyTranslations(translations: List<String>) {
        val json = org.json.JSONArray(translations).toString()
        val escaped = org.json.JSONObject.quote(json)
        evaluate("(function(){try{return window.__swiftfoxApply?window.__swiftfoxApply($escaped):false}catch(e){return false}})()") {
            translated = it == "true"
        }
    }

    fun restoreOriginal() {
        evaluate("(function(){try{return window.__swiftfoxRestore?window.__swiftfoxRestore():false}catch(e){return false}})()") {
            translated = false
        }
    }

    fun hasLoginForm(callback: (Boolean) -> Unit) {
        evaluate("(function(){try{return window.__swiftfoxHasLoginForm?window.__swiftfoxHasLoginForm():false}catch(e){return false}})()") {
            callback(it == "true")
        }
    }

    fun autofill(username: String, password: String, callback: (Boolean) -> Unit) {
        val u = org.json.JSONObject.quote(username)
        val p = org.json.JSONObject.quote(password)
        evaluate("(function(){try{return window.__swiftfoxFill?window.__swiftfoxFill($u,$p):false}catch(e){return false}})()") {
            callback(it == "true")
        }
    }

    fun injectEruda(callback: (Boolean) -> Unit) {
        val script = readAsset("eruda.min.js")
        if (script == null) {
            callback(false)
            return
        }
        val init = "\n;(function(){try{eruda.init({useShadowDom:true});eruda.show();return true}catch(e){return false}})()"
        webView.evaluateJavascript(script + init) { r ->
            callback(r == "true")
        }
    }

    fun runJs(code: String, callback: (String?) -> Unit) {
        webView.evaluateJavascript("(function(){try{return String(eval(${org.json.JSONObject.quote(code)}))}catch(e){return 'Error: '+e.message}})()", callback)
    }

    fun destroy() {
        try {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.clearHistory()
            webView.removeAllViews()
            webView.destroy()
        } catch (_: Exception) {
        }
    }

    private fun readAsset(name: String): String? = try {
        context.assets.open(name).bufferedReader().use { it.readText() }
    } catch (_: Exception) {
        null
    }

    private fun isNewTabUrl(u: String?): Boolean = u != null && u.contains("/newtab.html")

    private fun handleUrl(u: String): Boolean {
        if (u.startsWith("http://") || u.startsWith("https://")) return false
        if (u.startsWith("file:///android_asset/newtab.html")) return false
        if (u.startsWith("about:")) return false
        if (u.startsWith("blob:") || u.startsWith("data:")) return true
        if (u.startsWith("intent:")) {
            try {
                val intent = Intent.parseUri(u, Intent.URI_INTENT_SCHEME)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (_: Exception) {
            }
            return true
        }
        val scheme = try {
            Uri.parse(u).scheme?.lowercase(Locale.ROOT)
        } catch (_: Exception) {
            null
        }
        if (scheme != null && scheme != "javascript") {
            try {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                return true
            } catch (_: ActivityNotFoundException) {
                return true
            } catch (_: Exception) {
                return true
            }
        }
        return true
    }

    private val client = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            return handleUrl(request.url.toString())
        }

        @Deprecated("Deprecated in Java")
        override fun shouldOverrideUrlLoading(view: WebView, u: String): Boolean {
            return handleUrl(u)
        }

        override fun onPageStarted(view: WebView, u: String, favicon: Bitmap?) {
            bridgeReady = false
            pageReady = false
            pageMeta = null
            pendingRisk = null
            autofillPrompted = false
            translated = false
            url = u
            isNewTab = isNewTabUrl(u)
            if (!isNewTab) {
                host.onPageStarted(this@BrowserTab, u)
                injectPageScripts()
            }
        }

        override fun onPageFinished(view: WebView, u: String) {
            url = u
            if (!isNewTab) {
                injectPageScripts()
                injectPageExtensions()
                host.onPageFinished(this@BrowserTab, u)
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, u: String, isReload: Boolean) {
            if (!u.startsWith("data:")) {
                url = u
                isNewTab = isNewTabUrl(u)
                host.onUrl(this@BrowserTab, u)
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                host.onPageError(this@BrowserTab, error.description?.toString() ?: "", false)
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: android.net.http.SslError) {
            handler.cancel()
            host.onPageError(this@BrowserTab, "SSL", true)
        }

        override fun onReceivedHttpAuthRequest(
            view: WebView?,
            handler: android.webkit.HttpAuthHandler?,
            hostName: String?,
            realm: String?
        ) {
            handler ?: return
            val density = context.resources.displayMetrics.density
            val pad = (18 * density).toInt()
            val box = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(pad, pad / 2, pad, 0)
            }
            val user = android.widget.EditText(context).apply {
                hint = context.getString(R.string.password_username)
                setSingleLine()
            }
            val pass = android.widget.EditText(context).apply {
                hint = context.getString(R.string.password_password)
                setSingleLine()
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            box.addView(user)
            box.addView(pass)
            MaterialAlertDialogBuilder(context)
                .setTitle(hostName ?: realm ?: "Sign in")
                .setView(box)
                .setNegativeButton(R.string.common_cancel) { _, _ -> handler.cancel() }
                .setPositiveButton(R.string.common_ok) { _, _ ->
                    handler.proceed(user.text.toString(), pass.text.toString())
                }
                .setOnCancelListener { handler.cancel() }
                .show()
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val u = request.url.toString()
            if (u.startsWith("http")) host.onNetwork(this@BrowserTab, u)
            return null
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            host.onRendererGone(this@BrowserTab)
            return true
        }
    }

    private val chrome = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            host.onProgress(this@BrowserTab, newProgress)
        }

        override fun onReceivedTitle(view: WebView, t: String?) {
            if (isNewTab) {
                title = context.getString(R.string.tab_new_page)
                return
            }
            if (!t.isNullOrBlank()) {
                title = t
                host.onTitle(this@BrowserTab, t)
            }
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            host.onFavicon(this@BrowserTab, icon)
        }

        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?
        ): Boolean {
            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
            val temp = WebView(context)
            temp.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url.toString()
                    v.post { v.destroy() }
                    host.onNewTab(u, this@BrowserTab)
                    return true
                }

                override fun onPageStarted(v: WebView, u: String, favicon: Bitmap?) {
                    v.post { v.destroy() }
                    if (u.startsWith("http")) host.onNewTab(u, this@BrowserTab)
                }
            }
            transport.webView = temp
            resultMsg.sendToTarget()
            return true
        }

        override fun onShowFileChooser(
            view: WebView?,
            callback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?
        ): Boolean {
            if (callback == null) return false
            host.onFileChooser(this@BrowserTab, callback)
            return true
        }

        override fun onPermissionRequest(request: PermissionRequest?) {
            if (request == null) return
            host.onPermissionRequest(this@BrowserTab, request)
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
            if (origin == null || callback == null) return
            host.onGeolocationPrompt(this@BrowserTab, origin, callback)
        }

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            if (view != null && callback != null) {
                host.onShowFullscreen(this@BrowserTab, view, callback)
            }
        }

        override fun onHideCustomView() {
            host.onHideFullscreen(this@BrowserTab)
        }

        override fun onConsoleMessage(message: android.webkit.ConsoleMessage?): Boolean {
            message ?: return false
            host.onConsole(this@BrowserTab, message.messageLevel().name, message.message() ?: "")
            return true
        }

        override fun onJsAlert(view: WebView?, u: String?, message: String?, result: JsResult?): Boolean {            result ?: return false
            MaterialAlertDialogBuilder(context)
                .setMessage(message)
                .setPositiveButton(R.string.common_ok) { _, _ -> result.confirm() }
                .setOnCancelListener { result.cancel() }
                .show()
            return true
        }

        override fun onJsConfirm(view: WebView?, u: String?, message: String?, result: JsResult?): Boolean {
            result ?: return false
            MaterialAlertDialogBuilder(context)
                .setMessage(message)
                .setNegativeButton(R.string.common_cancel) { _, _ -> result.cancel() }
                .setPositiveButton(R.string.common_ok) { _, _ -> result.confirm() }
                .setOnCancelListener { result.cancel() }
                .show()
            return true
        }

        override fun onJsPrompt(
            view: WebView?,
            u: String?,
            message: String?,
            defaultValue: String?,
            result: android.webkit.JsPromptResult?
        ): Boolean {
            result ?: return false
            val input = android.widget.EditText(context).apply {
                setText(defaultValue ?: "")
                setSingleLine()
            }
            MaterialAlertDialogBuilder(context)
                .setMessage(message)
                .setView(input)
                .setNegativeButton(R.string.common_cancel) { _, _ -> result.cancel() }
                .setPositiveButton(R.string.common_ok) { _, _ -> result.confirm(input.text.toString()) }
                .setOnCancelListener { result.cancel() }
                .show()
            return true
        }
    }

    init {
        webView.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
        webView.setBackgroundColor(ContextCompat.getColor(context, R.color.background))
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        applyRuntimeSettings()
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, !Settings.blockThirdPartyCookies)
        webView.addJavascriptInterface(PageBridge(this, host), "SwiftFoxNative")
        webView.webViewClient = client
        webView.webChromeClient = chrome
        webView.setDownloadListener(DownloadListener { u, ua, cd, mime, len ->
            if (u.startsWith("blob:") || u.startsWith("data:")) return@DownloadListener
            host.onDownload(this, DownloadRequest(u, ua, cd, mime, len))
        })
    }

    companion object {
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun newTabUrl(context: Context): String {
            val lang = context.resources.configuration.locales[0].language
            val langParam = if (lang == "zh") "zh" else "en"
            val dark = Settings.forceDark && Settings.isDark(context)
            val theme = when (Settings.theme) {
                1 -> "light"
                2 -> "dark"
                else -> if (dark) "dark" else "light"
            }
            val engine = URLEncoder.encode(Settings.engineTemplate(), "UTF-8").replace("+", "%20")
            val name = URLEncoder.encode(Settings.engineName(context), "UTF-8").replace("+", "%20")
            return "file:///android_asset/newtab.html?lang=$langParam&theme=$theme&engine=$engine&engineName=$name"
        }
    }
}
