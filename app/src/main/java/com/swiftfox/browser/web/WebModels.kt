package com.swiftfox.browser.web

import android.net.Uri
import com.swiftfox.browser.security.Risk

data class LoginForm(
    val domain: String,
    val username: String,
    val password: String,
    val url: String
)

data class PageMeta(
    val domain: String,
    val title: String,
    val hasPasswordForm: Boolean,
    val hasDownload: Boolean,
    val hasLogin: Boolean,
    val textSample: String
)

data class DownloadRequest(
    val url: String,
    val userAgent: String?,
    val contentDisposition: String?,
    val mimeType: String?,
    val contentLength: Long
)

/** 浏览器 UI 事件回调：由标签页（内置 Gecko 内核）触发，Activity 消费。 */
interface BrowserHost {
    fun onProgress(tab: BrowserTab, progress: Int) {}
    fun onTitle(tab: BrowserTab, title: String) {}
    fun onUrl(tab: BrowserTab, url: String) {}
    fun onPageStarted(tab: BrowserTab, url: String) {}
    fun onPageFinished(tab: BrowserTab, url: String) {}
    fun onDownload(tab: BrowserTab, request: DownloadRequest) {}
    fun onNewTab(url: String, from: BrowserTab) {}
    fun onSecurityRisk(tab: BrowserTab, risk: Risk) {}
    fun onPageMeta(tab: BrowserTab, meta: PageMeta) {}
    fun onLoginForm(tab: BrowserTab, form: LoginForm) {}
    fun onTranslateTexts(tab: BrowserTab, texts: List<String>) {}
    fun onBlobDownload(tab: BrowserTab, name: String, mime: String, bytes: ByteArray) {}
    fun onConsole(tab: BrowserTab, level: String, message: String) {}
    fun onNetwork(tab: BrowserTab, url: String) {}
    fun onPageError(tab: BrowserTab, description: String, isSsl: Boolean) {}
    fun onRendererGone(tab: BrowserTab) {}
    fun onFullscreen(tab: BrowserTab, enter: Boolean) {}

    fun onFileChooser(
        tab: BrowserTab,
        mimeTypes: Array<String>,
        multiple: Boolean,
        onResult: (List<Uri>) -> Unit
    ) {
        onResult(emptyList())
    }

    fun requestAndroidPermissions(permissions: Array<String>, onResult: (Boolean) -> Unit) {
        onResult(false)
    }
}
