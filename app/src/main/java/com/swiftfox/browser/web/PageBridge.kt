package com.swiftfox.browser.web

import android.util.Base64
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject

class PageBridge(private val tab: BrowserTab, private val host: BrowserHost) {

    private fun ui(block: () -> Unit) {
        tab.webView.post(block)
    }

    @JavascriptInterface
    fun onConsole(level: String, message: String) {
        ui { host.onConsole(tab, level, message.take(4000)) }
    }

    @JavascriptInterface
    fun onLoginForm(json: String) {
        try {
            val o = JSONObject(json)
            val form = LoginForm(
                o.optString("domain", ""),
                o.optString("username", ""),
                o.optString("password", ""),
                o.optString("url", "")
            )
            if (form.password.isNotEmpty()) ui { host.onLoginForm(tab, form) }
        } catch (_: Exception) {
        }
    }

    @JavascriptInterface
    fun onPageMeta(json: String) {
        try {
            val o = JSONObject(json)
            val meta = PageMeta(
                o.optString("domain", ""),
                o.optString("title", ""),
                o.optBoolean("hasPasswordForm", false),
                o.optBoolean("hasDownload", false),
                o.optBoolean("hasLogin", false),
                o.optString("textSample", "")
            )
            ui { host.onPageMeta(tab, meta) }
        } catch (_: Exception) {
        }
    }

    @JavascriptInterface
    fun onTranslateTexts(json: String) {
        try {
            val arr = JSONArray(json)
            val texts = mutableListOf<String>()
            for (i in 0 until arr.length()) texts.add(arr.optString(i))
            ui { host.onTranslateTexts(tab, texts) }
        } catch (_: Exception) {
        }
    }

    @JavascriptInterface
    fun onBlobDownload(name: String, mime: String, base64: String) {
        try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            ui { host.onBlobDownload(tab, name.ifBlank { "download" }, mime, bytes) }
        } catch (_: Exception) {
        }
    }
}
