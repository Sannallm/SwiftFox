package com.swiftfox.browser.web

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.swiftfox.browser.R
import com.swiftfox.browser.Settings
import com.swiftfox.browser.download.StreamSaver
import com.swiftfox.browser.security.Risk
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import java.net.URLEncoder
import java.util.Locale

/**
 * 单个标签页：由内置 GeckoView（Gecko 引擎）渲染。
 * 页面 JS 能力通过内置 WebExtension 桥接（见 Bridge/content.js）。
 */
class BrowserTab(
    val id: Long,
    private val context: Context,
    private val host: BrowserHost
) {
    val view: GeckoView = GeckoView(context)
    val session: GeckoSession = GeckoSession(
        GeckoSessionSettings.Builder()
            .allowJavascript(Settings.javascript)
            .suspendMediaWhenInactive(true)
            .userAgentMode(userAgentMode())
            .viewportMode(viewportMode())
            .displayMode(GeckoSessionSettings.DISPLAY_MODE_BROWSER)
            .useTrackingProtection(true)
            .build()
    )

    private var canBack = false
    private var canForward = false
    private var progress = 0

    var title: String = ""
    var url: String = ""
    var isNewTab: Boolean = false
    var translated: Boolean = false
    var pageMeta: PageMeta? = null
    var pendingRisk: Risk? = null
    var autofillPrompted: Boolean = false
    var desktopApplied: Boolean = Settings.desktopMode

    val userAgent: String
        get() = try {
            GeckoSession.getDefaultUserAgent()
        } catch (_: Exception) {
            ""
        }

    fun canGoBack(): Boolean = canBack

    fun canGoForward(): Boolean = canForward

    fun goBack() {
        if (canBack) session.goBack()
    }

    fun goForward() {
        if (canForward) session.goForward()
    }

    fun isLoading(): Boolean = progress in 1..99

    fun stopLoading() {
        try {
            session.stop()
        } catch (_: Exception) {
        }
    }

    fun applyRuntimeSettings() {
        try {
            session.settings.allowJavascript = Settings.javascript
            session.settings.userAgentMode = userAgentMode()
            session.settings.viewportMode = viewportMode()
        } catch (_: Exception) {
        }
        GeckoEngine.applySettings(context)
    }

    fun loadInitial(target: String) {
        if (target.isBlank()) loadNewTab() else navigate(target)
    }

    fun loadNewTab() {
        isNewTab = true
        url = ""
        title = context.getString(R.string.tab_new_page)
        translated = false
        pageMeta = null
        loadUrlWithHeaders(newTabUrl(context))
    }

    fun navigate(input: String) {
        val q = input.trim()
        if (q.isEmpty()) return
        val target = when {
            q.startsWith("http://") || q.startsWith("https://") ||
                q.startsWith("resource://") || q.startsWith("about:") ||
                q.startsWith("data:") -> q
            q.matches(Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")) -> q
            q.contains(" ") -> Settings.searchUrl(q)
            q.contains(".") && !q.startsWith(".") && !q.endsWith(".") -> "https://$q"
            else -> Settings.searchUrl(q)
        }
        loadUrlWithHeaders(target)
    }

    fun loadUrlWithHeaders(target: String) {
        try {
            // Gecko 只允许白名单请求头，DNT/GPC 由内核的 globalPrivacyControl 设置处理
            session.load(GeckoSession.Loader().uri(target))
        } catch (_: Exception) {
        }
    }

    fun reload() {
        try {
            if (isNewTab && url.isBlank()) loadNewTab() else session.reload()
        } catch (_: Exception) {
        }
    }

    fun freeze() {
        try {
            session.setActive(false)
        } catch (_: Exception) {
        }
    }

    fun thaw() {
        try {
            session.setActive(true)
        } catch (_: Exception) {
        }
    }

    fun applyZoom() {
        GeckoEngine.applySettings(context)
    }

    fun setDesktopMode(enabled: Boolean) {
        Settings.desktopMode = enabled
        try {
            session.settings.userAgentMode = userAgentMode()
            session.settings.viewportMode = viewportMode()
        } catch (_: Exception) {
        }
        desktopApplied = enabled
        reload()
    }

    fun evaluate(script: String, callback: ((String?) -> Unit)? = null) {
        Bridge.request(urlForBridge(), "eval", block = { it.put("code", script) }) { reply ->
            callback?.invoke(Bridge.valueString(reply))
        }
    }

    fun runJs(code: String, callback: (String?) -> Unit) {
        Bridge.request(urlForBridge(), "eval", block = { it.put("code", code) }) { reply ->
            callback(Bridge.valueString(reply))
        }
    }

    /** 内容脚本随扩展自动注入，无需手动注入。 */
    fun injectPageScripts() = Unit

    fun injectPageExtensions() = Unit

    fun requestPageMeta(callback: (PageMeta?) -> Unit) {
        Bridge.request(urlForBridge(), "meta") { reply ->
            val value = reply?.opt("value") as? JSONObject
            if (value == null) {
                callback(null)
                return@request
            }
            callback(
                PageMeta(
                    value.optString("domain", ""),
                    value.optString("title", ""),
                    value.optBoolean("hasPasswordForm", false),
                    value.optBoolean("hasDownload", false),
                    value.optBoolean("hasLogin", false),
                    value.optString("textSample", "")
                )
            )
        }
    }

    fun startTranslation(onStarted: (Int) -> Unit) {
        Bridge.request(urlForBridge(), "translateCollect") { reply ->
            val count = Bridge.valueInt(reply)
            if (count <= 0) {
                onStarted(count)
                return@request
            }
            Bridge.request(urlForBridge(), "translateTexts", timeoutMs = 12000) { reply2 ->
                val texts = Bridge.valueArray(reply2)
                if (texts.isNotEmpty()) host.onTranslateTexts(this, texts)
                onStarted(texts.size)
            }
        }
    }

    fun applyTranslations(translations: List<String>) {
        Bridge.request(urlForBridge(), "translateApply", timeoutMs = 12000, block = { o ->
            o.put("items", JSONArray(translations))
        }) { reply ->
            translated = Bridge.valueBool(reply)
        }
    }

    fun restoreOriginal() {
        Bridge.request(urlForBridge(), "translateRestore") {
            translated = false
        }
    }

    fun hasLoginForm(callback: (Boolean) -> Unit) {
        Bridge.request(urlForBridge(), "hasLogin") { reply ->
            callback(Bridge.valueBool(reply))
        }
    }

    fun autofill(username: String, password: String, callback: (Boolean) -> Unit) {
        Bridge.request(urlForBridge(), "fill", block = {
            it.put("username", username)
            it.put("password", password)
        }) { reply ->
            callback(Bridge.valueBool(reply))
        }
    }

    fun injectEruda(callback: (Boolean) -> Unit) {
        Bridge.request(urlForBridge(), "eruda", timeoutMs = 12000) { reply ->
            callback(reply?.optBoolean("ok") == true)
        }
    }

    fun find(query: String, forward: Boolean, onResult: (Int, Int) -> Unit) {
        if (query.isBlank()) {
            clearFind()
            onResult(0, 0)
            return
        }
        try {
            val flags = if (forward) {
                GeckoSession.FINDER_FIND_FORWARD
            } else {
                GeckoSession.FINDER_FIND_BACKWARDS
            }
            session.finder.find(query, flags)?.accept({ result ->
                onResult(result?.current ?: 0, result?.total ?: 0)
            }, { })
        } catch (_: Exception) {
            onResult(0, 0)
        }
    }

    fun clearFind() {
        try {
            session.finder.clear()
        } catch (_: Exception) {
        }
    }

    fun destroy() {
        try {
            view.releaseSession()
        } catch (_: Exception) {
        }
        try {
            session.close()
        } catch (_: Exception) {
        }
    }

    private fun urlForBridge(): String = if (url.isBlank()) "about:blank" else url

    private fun isNewTabUrl(u: String?): Boolean =
        u != null && u.contains("/newtab.html")

    private fun ui(block: () -> Unit) {
        (context as? Activity)?.runOnUiThread(block) ?: block()
    }

    private fun promptResult(): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> =
        GeckoResult()

    // ---------------- 导航 ----------------

    private val navigationDelegate = object : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
            s: GeckoSession,
            u: String?,
            perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean
        ) {
            val target = u ?: return
            url = target
            isNewTab = isNewTabUrl(target)
            if (!isNewTab) host.onUrl(this@BrowserTab, target)
        }

        override fun onCanGoBack(s: GeckoSession, value: Boolean) {
            canBack = value
            host.onUrl(this@BrowserTab, url)
        }

        override fun onCanGoForward(s: GeckoSession, value: Boolean) {
            canForward = value
        }

        override fun onLoadRequest(
            s: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest
        ): GeckoResult<AllowOrDeny>? {
            val target = request.uri
            if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                if (target.startsWith("http")) host.onNewTab(target, this@BrowserTab)
                return GeckoResult.deny()
            }
            if (target.startsWith("http://") || target.startsWith("https://") ||
                target.startsWith("resource://") || target.startsWith("about:") ||
                target.startsWith("data:") || target.startsWith("blob:") ||
                target.startsWith("javascript:")
            ) {
                return null
            }
            if (target.startsWith("intent:")) {
                openIntent(target)
                return GeckoResult.deny()
            }
            val scheme = try {
                Uri.parse(target).scheme?.lowercase(Locale.ROOT)
            } catch (_: Exception) {
                null
            }
            if (scheme != null) {
                try {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(target))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (_: ActivityNotFoundException) {
                } catch (_: Exception) {
                }
            }
            return GeckoResult.deny()
        }

        override fun onNewSession(s: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            if (uri.startsWith("http")) host.onNewTab(uri, this@BrowserTab)
            val result = GeckoResult<GeckoSession>()
            result.complete(null)
            return result
        }

        override fun onLoadError(
            s: GeckoSession,
            uri: String?,
            error: WebRequestError
        ): GeckoResult<String>? {
            val ssl = error.category == WebRequestError.ERROR_CATEGORY_SECURITY
            host.onPageError(this@BrowserTab, error.code.toString(), ssl)
            return null
        }
    }

    private fun openIntent(target: String) {
        try {
            val intent = Intent.parseUri(target, Intent.URI_INTENT_SCHEME)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    // ---------------- 进度 ----------------

    private val progressDelegate = object : GeckoSession.ProgressDelegate {
        override fun onPageStart(s: GeckoSession, u: String) {
            url = u
            isNewTab = isNewTabUrl(u)
            translated = false
            pageMeta = null
            pendingRisk = null
            autofillPrompted = false
            if (!isNewTab) host.onPageStarted(this@BrowserTab, u)
        }

        override fun onPageStop(s: GeckoSession, success: Boolean) {
            progress = 100
            if (!isNewTab && success) {
                host.onPageFinished(this@BrowserTab, url)
                requestPageMeta { meta ->
                    if (meta != null) {
                        pageMeta = meta
                        host.onPageMeta(this@BrowserTab, meta)
                    }
                }
            }
            host.onProgress(this@BrowserTab, 100)
        }

        override fun onProgressChange(s: GeckoSession, p: Int) {
            progress = p
            host.onProgress(this@BrowserTab, p)
        }
    }

    // ---------------- 内容 ----------------

    private val contentDelegate = object : GeckoSession.ContentDelegate {
        override fun onTitleChange(s: GeckoSession, t: String?) {
            if (isNewTab) {
                title = context.getString(R.string.tab_new_page)
                return
            }
            if (!t.isNullOrBlank()) {
                title = t
                host.onTitle(this@BrowserTab, t)
            }
        }

        override fun onExternalResponse(s: GeckoSession, response: WebResponse) {
            val headers = response.headers
            val disposition = headers["Content-Disposition"] ?: headers["content-disposition"]
            val contentType = (headers["Content-Type"] ?: headers["content-type"])?.substringBefore(';')
            val name = com.swiftfox.browser.download.Storage.fileNameFrom(
                response.uri,
                disposition,
                contentType
            )
            val mime = contentType?.takeIf { it.isNotBlank() }
                ?: com.swiftfox.browser.download.Storage.mimeFromName(name)
            val length = (headers["Content-Length"] ?: headers["content-length"])?.toLongOrNull() ?: -1L
            val body = response.body
            if (body != null) {
                StreamSaver.save(
                    context,
                    response.uri,
                    name,
                    mime,
                    length,
                    body,
                    reference = url
                )
            } else {
                host.onDownload(
                    this@BrowserTab,
                    DownloadRequest(response.uri, null, disposition, mime, length)
                )
            }
        }

        override fun onFullScreen(s: GeckoSession, fullScreen: Boolean) {
            host.onFullscreen(this@BrowserTab, fullScreen)
        }

        override fun onCrash(s: GeckoSession) {
            host.onRendererGone(this@BrowserTab)
        }

        override fun onKill(s: GeckoSession) {
            host.onRendererGone(this@BrowserTab)
        }
    }

    // ---------------- 权限 ----------------

    private val permissionDelegate = object : GeckoSession.PermissionDelegate {
        override fun onContentPermissionRequest(
            s: GeckoSession,
            perm: GeckoSession.PermissionDelegate.ContentPermission
        ): GeckoResult<Int>? {
            val result = GeckoResult<Int>()
            when (perm.permission) {
                GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> {
                    val geolocation = perm
                    host.requestAndroidPermissions(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    ) { granted ->
                        if (!granted) {
                            result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                            return@requestAndroidPermissions
                        }
                        MaterialAlertDialogBuilder(context)
                            .setTitle(R.string.perm_location)
                            .setNegativeButton(R.string.common_cancel) { _, _ ->
                                result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                            }
                            .setPositiveButton(R.string.common_ok) { _, _ ->
                                result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
                            }
                            .setOnCancelListener {
                                result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                            }
                            .show()
                        geolocation.notifyShown()
                    }
                }

                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE -> {
                    result.complete(
                        if (Settings.autoplay) {
                            GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                        } else {
                            GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                        }
                    )
                }

                GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE,
                GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION,
                GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> {
                    result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
                }

                else -> {
                    result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                }
            }
            return result
        }

        override fun onAndroidPermissionsRequest(
            s: GeckoSession,
            permissions: Array<String>?,
            callback: GeckoSession.PermissionDelegate.Callback
        ) {
            if (permissions == null || permissions.isEmpty()) {
                callback.grant()
                return
            }
            host.requestAndroidPermissions(permissions) { granted ->
                if (granted) callback.grant() else callback.reject()
            }
        }

        override fun onMediaPermissionRequest(
            s: GeckoSession,
            uri: String,
            video: Array<GeckoSession.PermissionDelegate.MediaSource>?,
            audio: Array<GeckoSession.PermissionDelegate.MediaSource>?,
            callback: GeckoSession.PermissionDelegate.MediaCallback
        ) {
            val needed = mutableListOf<String>()
            if (!video.isNullOrEmpty()) needed.add(Manifest.permission.CAMERA)
            if (!audio.isNullOrEmpty()) needed.add(Manifest.permission.RECORD_AUDIO)
            val videoSource = video?.firstOrNull()
            val audioSource = audio?.firstOrNull()
            host.requestAndroidPermissions(needed.toTypedArray()) { granted ->
                if (!granted) {
                    callback.reject()
                    return@requestAndroidPermissions
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle(
                        if (!video.isNullOrEmpty()) R.string.perm_camera else R.string.perm_mic
                    )
                    .setNegativeButton(R.string.common_cancel) { _, _ -> callback.reject() }
                    .setPositiveButton(R.string.common_ok) { _, _ ->
                        callback.grant(videoSource, audioSource)
                    }
                    .setOnCancelListener { callback.reject() }
                    .show()
            }
        }
    }

    // ---------------- JS 弹窗 ----------------

    private val promptDelegate = object : GeckoSession.PromptDelegate {
        override fun onAlertPrompt(
            s: GeckoSession,
            prompt: GeckoSession.PromptDelegate.AlertPrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = promptResult()
            ui {
                MaterialAlertDialogBuilder(context)
                    .setMessage(prompt.message)
                    .setPositiveButton(R.string.common_ok) { _, _ -> result.complete(prompt.dismiss()) }
                    .setOnCancelListener { result.complete(prompt.dismiss()) }
                    .show()
            }
            return result
        }

        override fun onButtonPrompt(
            s: GeckoSession,
            prompt: GeckoSession.PromptDelegate.ButtonPrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = promptResult()
            ui {
                MaterialAlertDialogBuilder(context)
                    .setTitle(prompt.title)
                    .setMessage(prompt.message)
                    .setNegativeButton(R.string.common_cancel) { _, _ ->
                        result.complete(
                            prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE)
                        )
                    }
                    .setPositiveButton(R.string.common_ok) { _, _ ->
                        result.complete(
                            prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE)
                        )
                    }
                    .setOnCancelListener { result.complete(prompt.dismiss()) }
                    .show()
            }
            return result
        }

        override fun onTextPrompt(
            s: GeckoSession,
            prompt: GeckoSession.PromptDelegate.TextPrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = promptResult()
            ui {
                val input = EditText(context).apply {
                    setText(prompt.defaultValue ?: "")
                    setSingleLine()
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle(prompt.title)
                    .setMessage(prompt.message)
                    .setView(input)
                    .setNegativeButton(R.string.common_cancel) { _, _ ->
                        result.complete(prompt.dismiss())
                    }
                    .setPositiveButton(R.string.common_ok) { _, _ ->
                        result.complete(prompt.confirm(input.text.toString()))
                    }
                    .setOnCancelListener { result.complete(prompt.dismiss()) }
                    .show()
            }
            return result
        }

        override fun onChoicePrompt(
            s: GeckoSession,
            prompt: GeckoSession.PromptDelegate.ChoicePrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = promptResult()
            ui {
                val choices = prompt.choices ?: emptyArray()
                val labels = choices.map { it.label ?: "" }.toTypedArray()
                if (prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE) {
                    val checked = choices.map { it.selected }.toBooleanArray()
                    MaterialAlertDialogBuilder(context)
                        .setTitle(prompt.title)
                        .setMultiChoiceItems(labels, checked) { _, which, value ->
                            checked[which] = value
                        }
                        .setNegativeButton(R.string.common_cancel) { _, _ ->
                            result.complete(prompt.dismiss())
                        }
                        .setPositiveButton(R.string.common_ok) { _, _ ->
                            val selected = choices.filterIndexed { index, _ -> checked[index] }
                            result.complete(prompt.confirm(selected.toTypedArray()))
                        }
                        .setOnCancelListener { result.complete(prompt.dismiss()) }
                        .show()
                } else {
                    MaterialAlertDialogBuilder(context)
                        .setTitle(prompt.title)
                        .setItems(labels) { _, which ->
                            result.complete(prompt.confirm(choices[which]))
                        }
                        .setNegativeButton(R.string.common_cancel) { _, _ ->
                            result.complete(prompt.dismiss())
                        }
                        .setOnCancelListener { result.complete(prompt.dismiss()) }
                        .show()
                }
            }
            return result
        }

        override fun onColorPrompt(
            s: GeckoSession,
            prompt: GeckoSession.PromptDelegate.ColorPrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = promptResult()
            ui {
                val input = EditText(context).apply {
                    setText(prompt.defaultValue ?: "")
                    setSingleLine()
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle(prompt.title)
                    .setView(input)
                    .setNegativeButton(R.string.common_cancel) { _, _ ->
                        result.complete(prompt.dismiss())
                    }
                    .setPositiveButton(R.string.common_ok) { _, _ ->
                        result.complete(prompt.confirm(input.text.toString()))
                    }
                    .setOnCancelListener { result.complete(prompt.dismiss()) }
                    .show()
            }
            return result
        }

        override fun onDateTimePrompt(
            s: GeckoSession,
            prompt: GeckoSession.PromptDelegate.DateTimePrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = promptResult()
            ui {
                val input = EditText(context).apply {
                    setText(prompt.defaultValue ?: "")
                    setSingleLine()
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle(prompt.title)
                    .setView(input)
                    .setNegativeButton(R.string.common_cancel) { _, _ ->
                        result.complete(prompt.dismiss())
                    }
                    .setPositiveButton(R.string.common_ok) { _, _ ->
                        result.complete(prompt.confirm(input.text.toString()))
                    }
                    .setOnCancelListener { result.complete(prompt.dismiss()) }
                    .show()
            }
            return result
        }

        override fun onAuthPrompt(
            s: GeckoSession,
            prompt: GeckoSession.PromptDelegate.AuthPrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = promptResult()
            ui {
                val box = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(48, 24, 48, 0)
                }
                val user = EditText(context).apply {
                    hint = context.getString(R.string.password_username)
                    setText(prompt.authOptions.username ?: "")
                    setSingleLine()
                }
                val pass = EditText(context).apply {
                    hint = context.getString(R.string.password_password)
                    setSingleLine()
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                box.addView(user)
                box.addView(pass)
                MaterialAlertDialogBuilder(context)
                    .setTitle((prompt.title ?: "").ifBlank { prompt.authOptions.uri ?: "" })
                    .setView(box)
                    .setNegativeButton(R.string.common_cancel) { _, _ ->
                        result.complete(prompt.dismiss())
                    }
                    .setPositiveButton(R.string.common_ok) { _, _ ->
                        result.complete(
                            prompt.confirm(user.text.toString(), pass.text.toString())
                        )
                    }
                    .setOnCancelListener { result.complete(prompt.dismiss()) }
                    .show()
            }
            return result
        }

        override fun onFilePrompt(
            s: GeckoSession,
            prompt: GeckoSession.PromptDelegate.FilePrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = promptResult()
            val multiple = prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE
            val types = prompt.mimeTypes ?: emptyArray()
            host.onFileChooser(this@BrowserTab, types, multiple) { uris ->
                if (uris.isEmpty()) {
                    result.complete(prompt.dismiss())
                } else {
                    result.complete(prompt.confirm(context, uris.toTypedArray()))
                }
            }
            return result
        }

        override fun onPopupPrompt(
            s: GeckoSession,
            prompt: GeckoSession.PromptDelegate.PopupPrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = promptResult()
            result.complete(
                prompt.confirm(
                    if (Settings.popups) AllowOrDeny.ALLOW else AllowOrDeny.DENY
                )
            )
            return result
        }

        override fun onBeforeUnloadPrompt(
            s: GeckoSession,
            prompt: GeckoSession.PromptDelegate.BeforeUnloadPrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = promptResult()
            ui {
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.leave_title)
                    .setMessage(R.string.leave_message)
                    .setNegativeButton(R.string.common_cancel) { _, _ ->
                        result.complete(prompt.confirm(AllowOrDeny.DENY))
                    }
                    .setPositiveButton(R.string.common_ok) { _, _ ->
                        result.complete(prompt.confirm(AllowOrDeny.ALLOW))
                    }
                    .setOnCancelListener { result.complete(prompt.confirm(AllowOrDeny.DENY)) }
                    .show()
            }
            return result
        }
    }

    init {
        view.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        view.setBackgroundColor(ContextCompat.getColor(context, R.color.background))
        session.open(GeckoEngine.runtime(context))
        session.navigationDelegate = navigationDelegate
        session.progressDelegate = progressDelegate
        session.contentDelegate = contentDelegate
        session.permissionDelegate = permissionDelegate
        session.promptDelegate = promptDelegate
        view.setSession(session)
    }

    companion object {
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private fun userAgentMode(): Int =
            if (Settings.desktopMode) {
                GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            } else {
                GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            }

        private fun viewportMode(): Int =
            if (Settings.desktopMode) {
                GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
            } else {
                GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            }

        fun newTabUrl(context: Context): String {
            val lang = context.resources.configuration.locales[0].language
            val langParam = if (lang == "zh") "zh" else "en"
            val dark = Settings.forceDark && Settings.isDark(context)
            val theme = when (Settings.theme) {
                1 -> "light"
                2 -> "dark"
                else -> if (dark) "dark" else "light"
            }
            val engine = URLEncoder.encode(Settings.engineTemplate(), "UTF-8")
            val name = URLEncoder.encode(Settings.engineName(context), "UTF-8")
            return "resource://android/assets/newtab.html?lang=$langParam&theme=$theme" +
                "&engine=$engine&engineName=$name"
        }
    }
}
