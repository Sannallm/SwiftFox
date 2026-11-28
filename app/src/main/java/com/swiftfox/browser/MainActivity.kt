package com.swiftfox.browser

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.swiftfox.browser.data.Bookmarks
import com.swiftfox.browser.data.DownloadStore
import com.swiftfox.browser.data.DownloadTask
import com.swiftfox.browser.data.HistoryDb
import com.swiftfox.browser.databinding.ActivityMainBinding
import com.swiftfox.browser.download.DownloadService
import com.swiftfox.browser.download.Storage
import com.swiftfox.browser.security.PasswordEntry
import com.swiftfox.browser.security.Risk
import com.swiftfox.browser.security.SiteGuard
import com.swiftfox.browser.security.Vault
import com.swiftfox.browser.ui.BookmarksActivity
import com.swiftfox.browser.ui.DevToolsActivity
import com.swiftfox.browser.ui.DownloadsActivity
import com.swiftfox.browser.ui.HistoryActivity
import com.swiftfox.browser.ui.Icons
import com.swiftfox.browser.ui.PasswordsActivity
import com.swiftfox.browser.ui.SettingsActivity
import com.swiftfox.browser.ui.TabsActivity
import com.swiftfox.browser.ui.color
import com.swiftfox.browser.ui.dp
import com.swiftfox.browser.ui.hideKeyboard
import com.swiftfox.browser.ui.setIcon
import com.swiftfox.browser.ui.toast
import com.swiftfox.browser.web.BrowserHost
import com.swiftfox.browser.web.BrowserSession
import com.swiftfox.browser.web.BrowserTab
import com.swiftfox.browser.web.DownloadRequest
import com.swiftfox.browser.web.LoginForm
import com.swiftfox.browser.web.PageMeta
import com.swiftfox.browser.web.TabManager
import com.swiftfox.browser.web.DevToolsBus
import org.json.JSONObject
import java.util.UUID

class MainActivity : AppCompatActivity(), BrowserHost {

    private lateinit var binding: ActivityMainBinding
    private lateinit var tabManager: TabManager
    private var warnedHosts = HashSet<String>()
    private val translateTargets = HashMap<Long, String>()
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var pendingMediaRequest: PermissionRequest? = null
    private var pendingGeo: Pair<String, GeolocationPermissions.Callback>? = null
    private var errorView: View? = null
    private var appliedDesktop = false
    private var grantedPermissionHosts = HashSet<String>()
    private var pendingDownloadAfterPermission: (() -> Unit)? = null

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = pendingFileCallback
        pendingFileCallback = null
        if (callback == null) return@registerForActivityResult
        if (result.resultCode == Activity.RESULT_OK) {
            callback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
        } else {
            callback.onReceiveValue(null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setIcon(Icons.BACK)
        binding.btnForward.setIcon(Icons.FORWARD)
        binding.btnHome.setIcon(Icons.HOME)
        binding.btnTabs.setIcon(Icons.TAB)
        binding.btnMenu.setIcon(Icons.MENU)
        binding.btnReload.setIcon(Icons.RELOAD)
        binding.siteIcon.setIcon(Icons.GLOBE, R.color.text_secondary)

        tabManager = TabManager(this, this, binding.contentContainer)
        BrowserSession.manager = tabManager
        BrowserSession.onRefresh = {
            if (tabManager.tabs.isEmpty()) {
                openNewTab("")
            } else {
                syncFromActive()
            }
        }
        appliedDesktop = Settings.desktopMode

        binding.btnBack.setOnClickListener { val t = tabManager.active; if (t?.webView?.canGoBack() == true) t.webView.goBack() }
        binding.btnForward.setOnClickListener { val t = tabManager.active; if (t?.webView?.canGoForward() == true) t.webView.goForward() }
        binding.btnHome.setOnClickListener { openNewTab("") }
        binding.btnTabs.setOnClickListener { startActivity(Intent(this, TabsActivity::class.java)) }
        binding.btnMenu.setOnClickListener { showMenu() }
        binding.btnReload.setOnClickListener {
            val t = tabManager.active ?: return@setOnClickListener
            if (t.webView.progress in 1..99) t.webView.stopLoading() else t.reload()
        }

        setupAddressBar()

        onBackPressedDispatcher.addCallback(this) {
            val tab = tabManager.active
            if (tab != null && tab.webView.canGoBack()) {
                tab.webView.goBack()
            } else if (tab != null && tabManager.tabs.size > 1) {
                tabManager.close(tab)
                syncFromActive()
            } else {
                finish()
            }
        }

        val deepLink = intent?.data
        if (savedInstanceState == null) {
            if (deepLink != null) openNewTab(deepLink.toString()) else openNewTab("")
        } else {
            val restored = savedInstanceState.getString("active_url", "")
            openNewTab(restored ?: "")
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("active_url", tabManager.active?.url ?: "")
    }

    private fun setupAddressBar() {
        binding.addressBar.setOnFocusChangeListener { _, hasFocus ->
            val tab = tabManager.active
            if (hasFocus) {
                tab?.let {
                    it.webView.clearFocus()
                    it.evaluate(
                        "(function(){try{if(document.activeElement&&document.activeElement.blur){document.activeElement.blur()}}catch(e){}})()"
                    )
                    val full = if (it.isNewTab) "" else it.url
                    binding.addressBar.setText(full)
                    binding.addressBar.setSelection(0, binding.addressBar.text.length)
                }
                binding.addressBar.post {
                    val imm = getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                    imm?.showSoftInput(binding.addressBar, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                }
            } else {
                tab?.let { updateAddress(it) }
            }
        }
        binding.addressBar.setOnClickListener {
            binding.addressBar.setSelection(0, binding.addressBar.text.length)
        }
        binding.addressBar.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                commitAddress()
                true
            } else false
        }
        binding.addressBar.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
            ) {
                commitAddress()
                true
            } else false
        }
    }

    private fun commitAddress() {
        val text = binding.addressBar.text.toString().trim()
        val tab = tabManager.active
        if (text.isNotEmpty() && tab != null) {
            tab.navigate(text)
        }
        binding.addressBar.clearFocus()
        hideKeyboard(binding.addressBar)
    }

    private fun openNewTab(url: String) {
        val initial = url.ifBlank { Settings.homepage }
        tabManager.create(initial, true)
        binding.addressBar.clearFocus()
        hideKeyboard(binding.addressBar)
        syncFromActive()
    }

    private fun syncFromActive() {
        val tab = tabManager.active ?: return
        updateAddress(tab)
        updateNav(tab)
        updateTabsBadge()
        binding.progressBar.visibility = View.INVISIBLE
        tab.pendingRisk?.let { risk ->
            if (risk.level == Risk.HIGH) showSecurityWarning(tab, risk)
            else tab.pageMeta?.let { meta ->
                SiteGuard.confirmByPage(meta.domain, meta.hasPasswordForm, meta.hasDownload)?.let {
                    showSecurityWarning(tab, it)
                }
            }
        }
    }

    private fun updateAddress(tab: BrowserTab) {
        if (binding.addressBar.hasFocus()) return
        if (tab.isNewTab) {
            binding.addressBar.setText("")
            binding.siteIcon.setIcon(Icons.GLOBE, R.color.text_secondary)
        } else {
            val display = tab.url.removePrefix("https://").removePrefix("http://")
                .let { if (it.endsWith("/")) it.dropLast(1) else it }
            binding.addressBar.setText(display)
            binding.addressBar.setSelection(display.length)
            val secure = tab.url.startsWith("https://")
            binding.siteIcon.setIcon(if (secure) Icons.LOCK else Icons.GLOBE, R.color.text_secondary)
        }
    }

    private fun updateNav(tab: BrowserTab) {
        val canBack = tab.webView.canGoBack()
        val canForward = tab.webView.canGoForward()
        binding.btnBack.alpha = if (canBack) 1f else 0.3f
        binding.btnForward.alpha = if (canForward) 1f else 0.3f
    }

    private fun updateTabsBadge() {
        val count = tabManager.tabs.size
        binding.tabBadge.visibility = if (count > 0) View.VISIBLE else View.GONE
        binding.tabBadge.text = if (count > 9) "9+" else count.toString()
    }

    private fun hideError() {
        errorView?.let { binding.contentContainer.removeView(it) }
        errorView = null
    }

    private fun showError(description: String, ssl: Boolean) {
        hideError()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(color(R.color.background))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        val badge = TextView(this).apply {
            text = "!"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(color(R.color.white))
            setBackgroundResource(R.drawable.bg_warning_dot)
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
        }
        val title = TextView(this).apply {
            text = getString(R.string.error_title)
            textSize = 19f
            setTextColor(color(R.color.text_primary))
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(6))
        }
        val desc = TextView(this).apply {
            text = if (ssl) getString(R.string.error_ssl)
            else if (description.isNotBlank()) description else getString(R.string.error_desc)
            textSize = 13f
            setTextColor(color(R.color.text_secondary))
            gravity = Gravity.CENTER
        }
        val retry = TextView(this).apply {
            text = getString(R.string.error_retry)
            textSize = 15f
            setTextColor(color(R.color.white))
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_button_primary)
            layoutParams = LinearLayout.LayoutParams(dp(150), dp(44)).apply { topMargin = dp(22) }
            setOnClickListener {
                hideError()
                tabManager.active?.reload()
            }
        }
        layout.addView(badge)
        layout.addView(title)
        layout.addView(desc)
        layout.addView(retry)
        binding.contentContainer.addView(layout)
        errorView = layout
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.let { openNewTab(it.toString()) }
    }

    override fun onResume() {
        super.onResume()
        tabManager.thawActive()
        if (appliedDesktop != Settings.desktopMode) {
            appliedDesktop = Settings.desktopMode
            tabManager.tabs.forEach { it.applyRuntimeSettings() }
            tabManager.active?.reload()
        } else {
            tabManager.applySettings()
        }
        syncFromActive()
        SiteGuard.syncIfNeeded(this)
        UpdateChecker.maybeAutoCheck(this)
    }

    override fun onPause() {
        tabManager.freezeActive()
        super.onPause()
    }

    override fun onDestroy() {
        if (BrowserSession.manager === tabManager) {
            BrowserSession.manager = null
            BrowserSession.onRefresh = null
        }
        tabManager.closeAll()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_F12) {
            openDevTools()
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.isCtrlPressed &&
            (event.keyCode == KeyEvent.KEYCODE_I || event.keyCode == KeyEvent.KEYCODE_J)
        ) {
            openDevTools()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    // ---------- BrowserHost ----------

    override fun onProgress(tab: BrowserTab, progress: Int) {
        if (tab !== tabManager.active) return
        if (progress in 1..99) {
            binding.progressBar.visibility = View.VISIBLE
            binding.progressBar.progress = progress
            binding.btnReload.setIcon(Icons.CLOSE)
        } else if (progress >= 100) {
            binding.progressBar.visibility = View.INVISIBLE
            binding.btnReload.setIcon(Icons.RELOAD)
            updateNav(tab)
        }
    }

    override fun onTitle(tab: BrowserTab, title: String) {
        if (tab === tabManager.active && title.isNotBlank()) {
            // 标题保持在标签管理器中展示
        }
    }

    override fun onUrl(tab: BrowserTab, url: String) {
        if (tab === tabManager.active) {
            updateAddress(tab)
            updateNav(tab)
        }
    }

    override fun onPageStarted(tab: BrowserTab, url: String) {
        hideError()
        if (tab === tabManager.active) {
            updateAddress(tab)
            binding.progressBar.visibility = View.VISIBLE
            binding.progressBar.progress = 0
        }
        if (!Settings.s2Enabled) return
        if (!url.startsWith("http")) return
        val risk = SiteGuard.assess(url)
        tab.pendingRisk = null
        if (risk.level >= Risk.MEDIUM) {
            tab.pendingRisk = risk
            if (risk.level == Risk.HIGH && tab === tabManager.active) {
                showSecurityWarning(tab, risk)
            }
        }
    }

    override fun onPageFinished(tab: BrowserTab, url: String) {
        if (tab === tabManager.active) {
            binding.progressBar.visibility = View.INVISIBLE
            binding.btnReload.setIcon(Icons.RELOAD)
            updateAddress(tab)
            updateNav(tab)
        }
        if (url.startsWith("http") && !url.contains("newtab.html") && tab.title.isNotBlank()) {
            HistoryDb.add(tab.title, url)
        }
        maybeAutofill(tab)
    }

    override fun onDownload(tab: BrowserTab, request: DownloadRequest) {
        if (request.url.startsWith("data:")) return
        val name = Storage.fileNameFrom(request.url, request.contentDisposition, request.mimeType)
        val mime = request.mimeType?.takeIf { it.isNotBlank() } ?: Storage.mimeFromName(name)
        val task = DownloadTask(
            UUID.randomUUID().toString(),
            request.url,
            name,
            mime,
            referer = tab.url,
            userAgent = request.userAgent ?: BrowserTab.DESKTOP_UA,
            cookie = CookieManager.getInstance().getCookie(request.url)
        )
        DownloadStore.add(task)
        DownloadService.enqueue(this, task.id)
        toast(getString(R.string.download_started))
        requestNotificationPermission()
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 502)
        }
    }

    override fun onNewTab(url: String, from: BrowserTab) {
        openNewTab(url)
    }

    override fun onSecurityRisk(tab: BrowserTab, risk: Risk) {
        showSecurityWarning(tab, risk)
    }

    override fun onPageMeta(tab: BrowserTab, meta: PageMeta) {
        tab.pageMeta = meta
        val pending = tab.pendingRisk ?: return
        if (pending.level != Risk.MEDIUM) return
        val confirmed = SiteGuard.confirmByPage(meta.domain, meta.hasPasswordForm, meta.hasDownload) ?: return
        if (tab === tabManager.active) showSecurityWarning(tab, confirmed)
    }

    override fun onLoginForm(tab: BrowserTab, form: LoginForm) {
        if (form.password.isBlank()) return
        val existing = Vault.find(form.domain, form.username)
        if (existing != null && existing.password == form.password) return
        showSavePasswordDialog(form)
    }

    override fun onTranslateTexts(tab: BrowserTab, texts: List<String>) {
        val target = translateTargets.remove(tab.id) ?: Settings.translateTarget
        Translator.translate(texts, target) { result ->
            if (result == null) {
                toast(getString(R.string.translate_failed))
            } else {
                tab.applyTranslations(result)
                if (tab === tabManager.active) toast(getString(R.string.translate_done))
            }
        }
    }

    override fun onBlobDownload(tab: BrowserTab, name: String, mime: String, bytes: ByteArray) {
        Thread {
            val saved = Storage.saveBytes(this, name, mime, bytes)
            runOnUiThread {
                if (saved == null) {
                    toast(getString(R.string.download_open_failed))
                } else {
                    val task = DownloadTask(
                        UUID.randomUUID().toString(),
                        tab.url,
                        saved.second.substringAfterLast('/'),
                        mime,
                        totalBytes = bytes.size.toLong(),
                        downloadedBytes = bytes.size.toLong(),
                        status = DownloadStore.STATUS_COMPLETED,
                        localPath = saved.second,
                        finalUri = saved.first
                    )
                    DownloadStore.add(task)
                    toast(getString(R.string.download_saved_to, saved.second))
                }
            }
        }.start()
    }

    override fun onConsole(tab: BrowserTab, level: String, message: String) {
        DevToolsBus.addConsole(level, message)
    }

    override fun onNetwork(tab: BrowserTab, url: String) {
        DevToolsBus.addNetwork(url)
    }

    override fun onPageError(tab: BrowserTab, description: String, isSsl: Boolean) {
        if (tab === tabManager.active) showError(description, isSsl)
    }

    override fun onRendererGone(tab: BrowserTab) {
        tabManager.close(tab)
        if (tabManager.tabs.isEmpty()) openNewTab("") else syncFromActive()
        toast("页面渲染进程已重新启动")
    }

    override fun onFileChooser(tab: BrowserTab, callback: ValueCallback<Array<Uri>>) {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = callback
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        try {
            filePicker.launch(Intent.createChooser(intent, getString(R.string.download_open)))
        } catch (_: Exception) {
            pendingFileCallback = null
            callback.onReceiveValue(null)
        }
    }

    override fun onPermissionRequest(tab: BrowserTab, request: PermissionRequest) {
        val host = Uri.parse(request.origin.toString()).host ?: ""
        if (grantedPermissionHosts.contains(host)) {
            request.grant(request.resources)
            return
        }
        val needed = mutableListOf<String>()
        if (request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) needed.add(Manifest.permission.CAMERA)
        if (request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) needed.add(Manifest.permission.RECORD_AUDIO)
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        pendingMediaRequest = request
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), 500)
        } else {
            MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.perm_camera))
                .setMessage(getString(R.string.perm_camera))
                .setNegativeButton(R.string.common_cancel) { _, _ ->
                    pendingMediaRequest = null
                    request.deny()
                }
                .setPositiveButton(R.string.common_ok) { _, _ ->
                    grantedPermissionHosts.add(host)
                    pendingMediaRequest = null
                    request.grant(request.resources)
                }
                .show()
        }
    }

    override fun onGeolocationPrompt(tab: BrowserTab, origin: String, callback: GeolocationPermissions.Callback) {
        val host = Uri.parse(origin).host ?: origin
        if (grantedPermissionHosts.contains("geo:$host")) {
            callback.invoke(origin, true, false)
            return
        }
        pendingGeo = origin to callback
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.perm_location))
                .setNegativeButton(R.string.common_cancel) { _, _ ->
                    pendingGeo?.second?.invoke(origin, false, false)
                    pendingGeo = null
                }
                .setPositiveButton(R.string.common_ok) { _, _ ->
                    grantedPermissionHosts.add("geo:$host")
                    pendingGeo?.second?.invoke(origin, true, false)
                    pendingGeo = null
                }
                .show()
        } else {
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                501
            )
        }
    }

    override fun onShowFullscreen(tab: BrowserTab, view: View, callback: WebChromeClient.CustomViewCallback) {
        if (fullscreenView != null) return
        fullscreenView = view
        fullscreenCallback = callback
        val decor = window.decorView as FrameLayout
        decor.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        binding.root.visibility = View.GONE
        WindowCompat.getInsetsController(window, decor).hide(WindowInsetsCompat.Type.systemBars())
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onHideFullscreen(tab: BrowserTab) {
        val view = fullscreenView ?: return
        fullscreenView = null
        (window.decorView as FrameLayout).removeView(view)
        binding.root.visibility = View.VISIBLE
        WindowCompat.getInsetsController(window, window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        when (requestCode) {
            500 -> {
                val request = pendingMediaRequest
                pendingMediaRequest = null
                if (request == null) return
                if (granted) {
                    grantedPermissionHosts.add(Uri.parse(request.origin.toString()).host ?: "")
                    request.grant(request.resources)
                } else {
                    request.deny()
                }
            }
            501 -> {
                val geo = pendingGeo
                pendingGeo = null
                if (geo != null) {
                    geo.second.invoke(geo.first, granted, false)
                }
            }
        }
    }

    // ---------- 密码簿 ----------

    private fun maybeAutofill(tab: BrowserTab) {
        if (tab !== tabManager.active) return
        if (tab.autofillPrompted) return
        if (!tab.url.startsWith("http")) return
        val host = Uri.parse(tab.url).host ?: return
        val entry = Vault.find(host) ?: return
        binding.contentContainer.postDelayed({
            if (isFinishing || tab !== tabManager.active || tab.autofillPrompted) return@postDelayed
            tab.hasLoginForm { has ->
                if (has && !isFinishing) {
                    tab.autofillPrompted = true
                    showAutofillSheet(tab, entry)
                }
            }
        }, 800)
    }

    private fun showSavePasswordDialog(form: LoginForm) {
        if (isFinishing) return
        val view = layoutInflater.inflate(R.layout.dialog_password, null)
        val username = view.findViewById<EditText>(R.id.dlgUsername)
        val password = view.findViewById<EditText>(R.id.dlgPassword)
        val eye = view.findViewById<TextView>(R.id.dlgEye)
        view.findViewById<TextView>(R.id.dlgDesc).text = getString(R.string.password_save_desc)
        username.setText(form.username)
        password.setText(form.password)
        eye.setIcon(Icons.EYE)
        var visible = false
        eye.setOnClickListener {
            visible = !visible
            password.inputType = if (visible) {
                android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            password.setSelection(password.text.length)
            eye.setIcon(if (visible) Icons.EYE_OFF else Icons.EYE)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.password_save_title)
            .setView(view)
            .setNegativeButton(R.string.password_cancel, null)
            .setPositiveButton(R.string.password_save) { _, _ ->
                val u = username.text.toString()
                val p = password.text.toString()
                if (p.isNotBlank()) {
                    Vault.save(form.domain, u, p)
                    toast(getString(R.string.password_saved))
                }
            }
            .show()
    }

    private fun showAutofillSheet(tab: BrowserTab, entry: PasswordEntry) {
        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.sheet_autofill, null)
        view.findViewById<TextView>(R.id.afTitle).text = getString(R.string.password_autofill_title)
        view.findViewById<TextView>(R.id.afDesc).text =
            getString(R.string.password_autofill_desc, entry.domain)
        view.findViewById<TextView>(R.id.afFill).text = getString(R.string.password_fill)
        view.findViewById<TextView>(R.id.afLater).text = getString(R.string.password_later)
        view.findViewById<TextView>(R.id.afLater).setOnClickListener { dialog.dismiss() }
        view.findViewById<TextView>(R.id.afFill).setOnClickListener {
            dialog.dismiss()
            tab.autofill(entry.username, entry.password) { ok ->
                if (!ok) toast(getString(R.string.toast_auto_fill_failed))
            }
        }
        dialog.setContentView(view)
        dialog.show()
    }

    // ---------- 安全警示 ----------

    private fun showSecurityWarning(tab: BrowserTab, risk: Risk) {
        if (tab !== tabManager.active) return
        val host = risk.host
        if (warnedHosts.contains(host) || SiteGuard.isAllowed(host)) return
        warnedHosts.add(host)
        if (isFinishing) return
        val english = resources.configuration.locales[0].language == "en"
        val brand = SiteGuard.brandName(risk.brand, english)
        val dialog = BottomSheetDialog(this)
        dialog.setCancelable(false)
        val view = layoutInflater.inflate(R.layout.sheet_security, null)
        view.findViewById<TextView>(R.id.secTitle).text = getString(R.string.security_title)
        view.findViewById<TextView>(R.id.secLine1).text = getString(R.string.security_line1)
        view.findViewById<TextView>(R.id.secLine2).text = getString(R.string.security_line2)
        val reason = when (risk.reason) {
            "typo" -> getString(R.string.security_reason_typo, brand)
            "brand" -> getString(R.string.security_reason_brand, brand)
            else -> getString(R.string.security_reason_phish)
        }
        view.findViewById<TextView>(R.id.secReason).text = reason
        val official = risk.officialUrl
        val officialView = view.findViewById<TextView>(R.id.secOfficial)
        officialView.text = if (official != null) getString(R.string.security_official_of, official) else ""
        officialView.visibility = if (official != null) View.VISIBLE else View.GONE
        val go = view.findViewById<TextView>(R.id.secGoOfficial)
        go.text = getString(R.string.security_go_official)
        go.visibility = if (official != null) View.VISIBLE else View.GONE
        go.setOnClickListener {
            dialog.dismiss()
            if (official != null) tab.loadUrlWithHeaders(official)
        }
        view.findViewById<TextView>(R.id.secContinue).text = getString(R.string.security_continue)
        view.findViewById<TextView>(R.id.secContinue).setOnClickListener {
            SiteGuard.allow(host)
            dialog.dismiss()
            toast(getString(R.string.security_continue_toast))
        }
        view.findViewById<TextView>(R.id.secClose).setIcon(Icons.CLOSE)
        view.findViewById<TextView>(R.id.secClose).setOnClickListener {
            SiteGuard.allow(host)
            dialog.dismiss()
        }
        dialog.setContentView(view)
        dialog.show()
    }

    // ---------- 菜单与工具 ----------

    private fun showMenu() {
        val sheet = BottomSheetDialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(14))
        }
        val handle = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(8)
            }
            setBackgroundResource(R.drawable.bg_handle)
        }
        root.addView(handle)

        val tab = tabManager.active
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(16), dp(22), dp(10))
        }
        header.addView(TextView(this).apply {
            text = tab?.title?.takeIf { it.isNotBlank() } ?: getString(R.string.tab_new_page)
            textSize = 15f
            setTextColor(color(R.color.text_primary))
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        header.addView(TextView(this).apply {
            text = if (tab == null || tab.isNewTab) "" else tab.url.removePrefix("https://").removePrefix("http://")
            textSize = 11f
            setTextColor(color(R.color.text_secondary))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            setPadding(0, dp(3), 0, 0)
        })
        root.addView(header)

        fun add(icon: String, title: String, checked: Boolean? = null, enabled: Boolean = true, action: () -> Unit) {
            root.addView(menuRow(icon, title, checked, enabled) {
                sheet.dismiss()
                action()
            })
        }

        add(Icons.ADD, getString(R.string.menu_new_tab)) { openNewTab("") }
        add(Icons.STAR, getString(R.string.menu_bookmarks)) { startActivity(Intent(this, BookmarksActivity::class.java)) }
        add(Icons.HISTORY, getString(R.string.menu_history)) { startActivity(Intent(this, HistoryActivity::class.java)) }
        add(Icons.DOWNLOAD, getString(R.string.menu_downloads)) { startActivity(Intent(this, DownloadsActivity::class.java)) }
        add(Icons.KEY, getString(R.string.menu_passwords)) { startActivity(Intent(this, PasswordsActivity::class.java)) }
        add(Icons.TRANSLATE, getString(R.string.menu_translate), enabled = tab?.url?.startsWith("http") == true) {
            showTranslateDialog()
        }
        if (tab?.translated == true) {
            add(Icons.TRANSLATE, getString(R.string.translate_restore)) {
                tab.restoreOriginal()
                toast(getString(R.string.translate_restore))
            }
        }
        add(
            Icons.DESKTOP,
            getString(R.string.menu_desktop),
            checked = Settings.desktopMode,
            enabled = true
        ) {
            Settings.desktopMode = !Settings.desktopMode
            tabManager.tabs.forEach { it.applyRuntimeSettings() }
            tabManager.active?.reload()
            toast(getString(if (Settings.desktopMode) R.string.toast_desktop_on else R.string.toast_desktop_off))
        }
        add(Icons.DARK, getString(R.string.menu_dark), checked = Settings.isDark(this)) { showThemeDialog() }
        add(Icons.FIND, getString(R.string.menu_find), enabled = tab?.url?.startsWith("http") == true) { showFindDialog() }
        add(Icons.ZOOM, getString(R.string.menu_zoom)) { showZoomDialog() }
        add(Icons.SHARE, getString(R.string.menu_share), enabled = tab?.url?.startsWith("http") == true) { sharePage() }
        val bookmarked = tab != null && !tab.isNewTab && Bookmarks.find(tab.url) != null
        add(
            if (bookmarked) Icons.STAR else Icons.STAR_BORDER,
            getString(if (bookmarked) R.string.menu_remove_bookmark else R.string.menu_add_bookmark),
            enabled = tab != null && !tab.isNewTab
        ) { toggleBookmark() }
        add(
            Icons.BUG,
            getString(R.string.menu_devtools),
            enabled = tab?.url?.startsWith("http") == true && Settings.devtools
        ) { openDevTools() }
        add(Icons.SETTINGS, getString(R.string.menu_settings)) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        add(Icons.CLOSE, getString(R.string.menu_exit)) { finishAffinity() }

        sheet.setContentView(
            android.widget.ScrollView(this).apply {
                isFillViewport = false
                addView(root, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        )
        sheet.show()
    }

    private fun menuRow(
        icon: String,
        label: String,
        checked: Boolean?,
        enabled: Boolean,
        action: () -> Unit
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
            setPadding(dp(22), 0, dp(18), 0)
            val outValue = android.util.TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
            if (outValue.resourceId != 0) {
                background = ContextCompat.getDrawable(this@MainActivity, outValue.resourceId)
            }
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.38f
            setOnClickListener { if (enabled) action() }
        }
        row.addView(TextView(this).apply {
            setIcon(icon)
            textSize = 20f
            layoutParams = LinearLayout.LayoutParams(dp(30), ViewGroup.LayoutParams.WRAP_CONTENT)
            gravity = Gravity.CENTER
        })
        row.addView(TextView(this).apply {
            text = label
            textSize = 15f
            setTextColor(color(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(16)
            }
        })
        if (checked != null) {
            row.addView(SwitchMaterial(this).apply {
                isChecked = checked
                isClickable = false
                isFocusable = false
            })
        }
        return row
    }

    private fun showThemeDialog() {
        val labels = arrayOf(
            getString(R.string.theme_system),
            getString(R.string.theme_light),
            getString(R.string.theme_dark)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_theme)
            .setSingleChoiceItems(labels, Settings.theme) { dialog, which ->
                Settings.theme = which
                Settings.applyNightMode()
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun showZoomDialog() {
        val values = intArrayOf(50, 75, 100, 125, 150, 175, 200)
        val labels = values.map { "$it%" }.toTypedArray()
        val current = values.indexOfFirst { it == Settings.zoom }.coerceAtLeast(2)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.menu_zoom)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                Settings.zoom = values[which]
                tabManager.tabs.forEach { it.applyZoom() }
                dialog.dismiss()
                toast(getString(R.string.toast_zoom_applied))
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun sharePage() {
        val tab = tabManager.active ?: return
        if (!tab.url.startsWith("http")) {
            toast(getString(R.string.toast_nothing_to_share))
            return
        }
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, tab.url)
            putExtra(Intent.EXTRA_SUBJECT, tab.title)
        }
        try {
            startActivity(Intent.createChooser(share, getString(R.string.menu_share)))
        } catch (_: Exception) {
            toast(getString(R.string.toast_share_failed))
        }
    }

    private fun toggleBookmark() {
        val tab = tabManager.active ?: return
        if (tab.isNewTab) return
        val existing = Bookmarks.find(tab.url)
        if (existing != null) {
            Bookmarks.remove(existing.id)
            toast(getString(R.string.bookmark_removed))
        } else {
            Bookmarks.add(tab.title, tab.url)
            toast(getString(R.string.bookmark_added))
        }
    }

    private fun openDevTools() {
        val tab = tabManager.active ?: return
        if (!tab.url.startsWith("http")) {
            toast(getString(R.string.devtools_available_only_web))
            return
        }
        if (!Settings.devtools) {
            toast(getString(R.string.settings_devtools_desc))
            return
        }
        startActivity(
            Intent(this, DevToolsActivity::class.java)
                .putExtra(DevToolsActivity.EXTRA_TAB_ID, tab.id)
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showFindDialog() {
        val tab = tabManager.active ?: return
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
        }
        val input = EditText(this).apply {
            hint = getString(R.string.find_hint)
            setSingleLine()
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val result = TextView(this).apply {
            textSize = 12f
            setTextColor(color(R.color.text_secondary))
            setPadding(dp(4), dp(8), 0, 0)
        }
        layout.addView(input)
        layout.addView(result)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.menu_find)
            .setView(layout)
            .setNegativeButton(R.string.common_close, null)
            .setNeutralButton(R.string.find_prev, null)
            .setPositiveButton(R.string.find_next, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                tab.webView.findNext(true)
            }
            dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                tab.webView.findNext(false)
            }
        }
        tab.webView.setFindListener { active, total, _ ->
            result.text = if (total == 0) getString(R.string.find_no_result)
            else getString(R.string.find_result, active, total)
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                tab.webView.findAllAsync(s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        dialog.setOnDismissListener {
            tab.webView.clearMatches()
            tab.webView.setFindListener(null)
        }
        dialog.show()
        input.requestFocus()
    }

    private fun showTranslateDialog() {
        val tab = tabManager.active ?: return
        val codes = arrayOf("zh", "zh-TW", "en", "ja", "ko", "fr", "de", "es", "ru", "ar")
        val labels = arrayOf(
            getString(R.string.translate_lang_zh),
            getString(R.string.translate_lang_zh_tw),
            getString(R.string.translate_lang_en),
            getString(R.string.translate_lang_ja),
            getString(R.string.translate_lang_ko),
            getString(R.string.translate_lang_fr),
            getString(R.string.translate_lang_de),
            getString(R.string.translate_lang_es),
            getString(R.string.translate_lang_ru),
            getString(R.string.translate_lang_ar)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.translate_target)
            .setItems(labels) { dialog, which ->
                dialog.dismiss()
                translatePage(tab, codes[which])
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun translatePage(tab: BrowserTab, target: String) {
        if (tab.translated) {
            tab.restoreOriginal()
        }
        translateTargets[tab.id] = target
        toast(getString(R.string.translate_progress))
        tab.startTranslation { count ->
            if (count <= 0) toast(getString(R.string.translate_failed))
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 503)
        }
    }
}
