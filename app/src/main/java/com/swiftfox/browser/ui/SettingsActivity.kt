package com.swiftfox.browser.ui

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.swiftfox.browser.BuildConfig
import com.swiftfox.browser.MainActivity
import com.swiftfox.browser.R
import com.swiftfox.browser.Settings
import com.swiftfox.browser.UpdateChecker
import com.swiftfox.browser.data.HistoryDb
import com.swiftfox.browser.databinding.ActivitySettingsBinding
import com.swiftfox.browser.databinding.ItemSettingBinding
import com.swiftfox.browser.security.Vault
import com.swiftfox.browser.web.BrowserSession
import com.swiftfox.browser.web.GeckoEngine
import org.mozilla.geckoview.StorageController

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private var downloadDirRow: ItemSettingBinding? = null
    private var languageRow: ItemSettingBinding? = null
    private var themeRow: ItemSettingBinding? = null

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            Settings.downloadDir = uri.toString()
            updateDownloadDir()
        } catch (_: Exception) {
            toast(getString(R.string.settings_open_failed))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.btnBack.setIcon(Icons.BACK)
        binding.settingsTitle.text = getString(R.string.settings_title)
        binding.btnBack.setOnClickListener { finish() }
        buildRows()
    }

    private fun buildRows() {
        val container = binding.settingsContainer
        container.removeAllViews()

        addHeader()

        addSection(getString(R.string.settings_search_engine))
        addValue(
            Icons.SEARCH,
            getString(R.string.settings_search_engine),
            Settings.engineName(this)
        ) { showEngineDialog() }
        addValue(
            Icons.HOME,
            getString(R.string.settings_homepage),
            if (Settings.homepage.isBlank()) getString(R.string.homepage_newtab) else Settings.homepage
        ) { showHomepageDialog() }

        addSection(getString(R.string.settings_appearance))
        themeRow = addValue(
            Icons.DARK,
            getString(R.string.settings_theme),
            themeLabel()
        ) { showThemeDialog() }
        addSwitch(
            Icons.SECURITY,
            getString(R.string.settings_force_dark),
            getString(R.string.settings_force_dark_desc),
            Settings.forceDark
        ) {
            Settings.forceDark = it
            applyToBrowser()
        }
        languageRow = addValue(
            Icons.TRANSLATE,
            getString(R.string.settings_language),
            languageLabel()
        ) { showLanguageDialog() }

        addSection(getString(R.string.settings_browsing))
        addSwitch(Icons.DESKTOP, getString(R.string.settings_desktop), null, Settings.desktopMode) {
            Settings.desktopMode = it
            applyToBrowser()
            BrowserSession.manager?.active?.reload()
        }
        addValue(
            Icons.ZOOM,
            getString(R.string.settings_zoom),
            getString(R.string.settings_zoom_value, Settings.zoom)
        ) { showZoomDialog() }
        addSwitch(Icons.CODE, getString(R.string.settings_javascript), null, Settings.javascript) {
            Settings.javascript = it
            applyToBrowser()
            BrowserSession.manager?.active?.reload()
        }
        addSwitch(Icons.IMAGE, getString(R.string.settings_images), null, Settings.loadImages) {
            Settings.loadImages = it
            applyToBrowser()
        }
        addSwitch(Icons.OPEN_NEW, getString(R.string.settings_popups), null, Settings.popups) {
            Settings.popups = it
            applyToBrowser()
        }
        addSwitch(Icons.VIDEO, getString(R.string.settings_autoplay), null, Settings.autoplay) {
            Settings.autoplay = it
            applyToBrowser()
        }
        addSwitch(
            Icons.REFRESH,
            getString(R.string.settings_compat),
            getString(R.string.settings_compat_desc),
            Settings.compatMode
        ) {
            Settings.compatMode = it
            applyToBrowser()
            BrowserSession.manager?.active?.reload()
        }

        addSection(getString(R.string.settings_downloads))
        downloadDirRow = addValue(
            Icons.FOLDER,
            getString(R.string.settings_download_dir),
            downloadDirLabel()
        ) { showDownloadDirDialog() }
        addValue(
            Icons.DOWNLOAD,
            getString(R.string.settings_download_threads),
            getString(R.string.settings_downloads_count, Settings.downloadThreads)
        ) { showThreadsDialog() }
        addSwitch(
            Icons.SPEED,
            getString(R.string.settings_github_accel),
            getString(R.string.settings_github_accel_desc),
            Settings.githubAccel
        ) { Settings.githubAccel = it }
        addSwitch(Icons.INFO, getString(R.string.settings_notify), null, Settings.downloadNotify) {
            Settings.downloadNotify = it
        }

        addSection(getString(R.string.settings_privacy))
        addSwitch(
            Icons.SHIELD,
            getString(R.string.settings_s2),
            getString(R.string.settings_s2_desc),
            Settings.s2Enabled
        ) { Settings.s2Enabled = it }
        addSwitch(Icons.GLOBE, getString(R.string.settings_dnt), null, Settings.dnt) {
            Settings.dnt = it
        }
        addSwitch(
            Icons.LOCK,
            getString(R.string.settings_third_party_cookies),
            null,
            Settings.blockThirdPartyCookies
        ) {
            Settings.blockThirdPartyCookies = it
            applyToBrowser()
        }
        addAction(Icons.DELETE, getString(R.string.settings_clear), null) { showClearDialog() }

        addSection(getString(R.string.settings_advanced))
        addSwitch(
            Icons.BUG,
            getString(R.string.settings_devtools),
            getString(R.string.settings_devtools_desc),
            Settings.devtools
        ) {
            Settings.devtools = it
            GeckoEngine.applySettings(this)
        }
        addValue(
            Icons.TRANSLATE,
            getString(R.string.settings_translate_lang),
            translateLabel(Settings.translateTarget)
        ) { showTranslateTargetDialog() }

        addSection(getString(R.string.settings_about))
        addInfo(
            Icons.INFO,
            getString(R.string.settings_version),
            BuildConfig.VERSION_NAME
        )
        addInfo(
            Icons.CHECK,
            getString(R.string.settings_engine_version),
            engineVersion()
        )
        addAction(Icons.REFRESH, getString(R.string.settings_check_update), null) { checkUpdate() }
        addAction(Icons.SECURITY, getString(R.string.settings_licenses), null) {
            startActivity(Intent(this, LicensesActivity::class.java))
        }
        addAction(
            Icons.OPEN_NEW,
            getString(R.string.settings_github_project),
            "github.com/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}"
        ) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .setData(Uri.parse("https://github.com/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}"))
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
        addAction(Icons.REFRESH, getString(R.string.settings_reset), null) {
            confirm(getString(R.string.settings_reset), getString(R.string.settings_reset_confirm)) {
                Settings.resetAll()
                Settings.applyLanguage()
                Settings.applyNightMode()
                recreate()
            }
        }

        val footer = TextView(this).apply {
            text = "SwiftFox ${BuildConfig.VERSION_NAME}\n© 2026 SwiftFox Project"
            gravity = Gravity.CENTER
            textSize = 11f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(26), 0, dp(20))
        }
        container.addView(footer)
    }

    private fun addHeader() {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(14))
        }
        header.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        })
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        texts.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 17f
            setTextColor(color(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        texts.addView(TextView(this).apply {
            text = getString(R.string.app_slogan)
            textSize = 11f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(2), 0, 0)
        })
        header.addView(texts)
        binding.settingsContainer.addView(header)
    }

    private fun addSection(title: String) {
        val tv = TextView(this).apply {
            text = title
            textSize = 12f
            setTextColor(color(R.color.accent))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(20), dp(20), dp(20), dp(6))
        }
        binding.settingsContainer.addView(tv)
    }

    private fun addSwitch(icon: String, title: String, subtitle: String?, initial: Boolean, onChange: (Boolean) -> Unit) {
        val b = ItemSettingBinding.inflate(layoutInflater, binding.settingsContainer, false)
        b.rowIcon.visibility = View.VISIBLE
        b.rowIcon.setIcon(icon)
        b.rowTitle.text = title
        if (!subtitle.isNullOrBlank()) {
            b.rowSubtitle.visibility = View.VISIBLE
            b.rowSubtitle.text = subtitle
        }
        b.rowSwitch.visibility = View.VISIBLE
        b.root.setOnClickListener {
            val next = !b.rowSwitch.isChecked
            b.rowSwitch.isChecked = next
            b.rowSwitch.jumpDrawablesToCurrentState()
            onChange(next)
        }
        binding.settingsContainer.addView(b.root)
        b.rowSwitch.isChecked = initial
        b.rowSwitch.jumpDrawablesToCurrentState()
    }

    private fun addValue(icon: String, title: String, value: String, onClick: () -> Unit): ItemSettingBinding {
        val b = ItemSettingBinding.inflate(layoutInflater, binding.settingsContainer, false)
        b.rowIcon.visibility = View.VISIBLE
        b.rowIcon.setIcon(icon)
        b.rowTitle.text = title
        b.rowValue.visibility = View.VISIBLE
        b.rowValue.text = value
        b.rowChevron.visibility = View.VISIBLE
        b.rowChevron.setIcon(Icons.CHEVRON, R.color.text_secondary)
        b.root.setOnClickListener { onClick() }
        binding.settingsContainer.addView(b.root)
        return b
    }

    private fun addAction(icon: String, title: String, subtitle: String?, onClick: () -> Unit) {        val b = ItemSettingBinding.inflate(layoutInflater, binding.settingsContainer, false)
        b.rowIcon.visibility = View.VISIBLE
        b.rowIcon.setIcon(icon)
        b.rowTitle.text = title
        if (!subtitle.isNullOrBlank()) {
            b.rowSubtitle.visibility = View.VISIBLE
            b.rowSubtitle.text = subtitle
        }
        b.rowChevron.visibility = View.VISIBLE
        b.rowChevron.setIcon(Icons.CHEVRON, R.color.text_secondary)
        b.root.setOnClickListener { onClick() }
        binding.settingsContainer.addView(b.root)
    }

    private fun applyToBrowser() {
        BrowserSession.manager?.applySettings()
    }

    private fun addInfo(icon: String, title: String, value: String) {
        val b = ItemSettingBinding.inflate(layoutInflater, binding.settingsContainer, false)
        b.rowIcon.visibility = View.VISIBLE
        b.rowIcon.setIcon(icon)
        b.rowTitle.text = title
        b.rowValue.visibility = View.VISIBLE
        b.rowValue.text = value
        binding.settingsContainer.addView(b.root)
    }

    private fun themeLabel(): String = when (Settings.theme) {
        1 -> getString(R.string.theme_light)
        2 -> getString(R.string.theme_dark)
        else -> getString(R.string.theme_system)
    }

    private fun languageLabel(): String = when (Settings.language) {
        "zh" -> getString(R.string.lang_zh)
        "en" -> getString(R.string.lang_en)
        else -> getString(R.string.lang_system)
    }

    private fun translateLabel(code: String): String = when (code) {
        "zh" -> getString(R.string.translate_lang_zh)
        "zh-TW" -> getString(R.string.translate_lang_zh_tw)
        "en" -> getString(R.string.translate_lang_en)
        "ja" -> getString(R.string.translate_lang_ja)
        "ko" -> getString(R.string.translate_lang_ko)
        "fr" -> getString(R.string.translate_lang_fr)
        "de" -> getString(R.string.translate_lang_de)
        "es" -> getString(R.string.translate_lang_es)
        "ru" -> getString(R.string.translate_lang_ru)
        "ar" -> getString(R.string.translate_lang_ar)
        else -> code
    }

    private fun downloadDirLabel(): String {
        if (Settings.downloadDir.isBlank()) return getString(R.string.settings_download_dir_default)
        return try {
            DocumentFile.fromTreeUri(this, Uri.parse(Settings.downloadDir))?.name
                ?: getString(R.string.settings_download_dir_default)
        } catch (_: Exception) {
            getString(R.string.settings_download_dir_default)
        }
    }

    private fun engineVersion(): String {
        return try {
            val short = BuildConfig.GECKO_VERSION.split('.').take(2).joinToString(".")
            "GeckoView $short"
        } catch (_: Exception) {
            "GeckoView"
        }
    }

    private fun updateDownloadDir() {
        downloadDirRow?.let { it.rowValue.text = downloadDirLabel() }
    }

    // ---------- Dialogs ----------

    private fun showEngineDialog() {
        val ids = arrayOf("bing", "google", "baidu", "sogou", "duckduckgo", "custom")
        val labels = arrayOf(
            getString(R.string.engine_bing),
            getString(R.string.engine_google),
            getString(R.string.engine_baidu),
            getString(R.string.engine_sogou),
            getString(R.string.engine_duckduckgo),
            getString(R.string.engine_custom)
        )
        val current = ids.indexOf(Settings.searchEngine).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_search_engine)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                dialog.dismiss()
                if (ids[which] == "custom") {
                    showCustomEngineDialog()
                } else {
                    Settings.searchEngine = ids[which]
                    recreate()
                }
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun showCustomEngineDialog() {
        val input = EditText(this).apply {
            setText(Settings.customEngine)
            hint = getString(R.string.dialog_custom_engine, "%s")
            setSingleLine()
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.engine_custom)
            .setView(input)
            .setNegativeButton(R.string.common_cancel, null)
            .setPositiveButton(R.string.common_save) { _, _ ->
                var template = input.text.toString().trim()
                if (template.isEmpty()) return@setPositiveButton
                if (!template.contains("%s")) {
                    template += if (template.contains("?")) "&q=%s" else "?q=%s"
                }
                Settings.customEngine = template
                Settings.searchEngine = "custom"
                recreate()
            }
            .show()
    }

    private fun showHomepageDialog() {
        val options = arrayOf(
            getString(R.string.homepage_newtab),
            getString(R.string.homepage_custom)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_homepage)
            .setItems(options) { _, which ->
                if (which == 0) {
                    Settings.homepage = ""
                    recreate()
                } else {
                    val input = EditText(this).apply {
                        setText(Settings.homepage)
                        hint = getString(R.string.dialog_custom_homepage)
                        setSingleLine()
                    }
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.homepage_custom)
                        .setView(input)
                        .setNegativeButton(R.string.common_cancel, null)
                        .setPositiveButton(R.string.common_save) { _, _ ->
                            var url = input.text.toString().trim()
                            if (url.isNotEmpty()) {
                                if (!url.startsWith("http")) url = "https://$url"
                                Settings.homepage = url
                            }
                            recreate()
                        }
                        .show()
                }
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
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
                dialog.dismiss()
                Settings.applyNightMode()
                recreate()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun showLanguageDialog() {
        val ids = arrayOf("system", "zh", "en")
        val labels = arrayOf(
            getString(R.string.lang_system),
            getString(R.string.lang_zh),
            getString(R.string.lang_en)
        )
        val current = ids.indexOf(Settings.language).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_language)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                Settings.language = ids[which]
                dialog.dismiss()
                Settings.applyLanguage()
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
            .setTitle(R.string.settings_zoom)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                Settings.zoom = values[which]
                dialog.dismiss()
                applyToBrowser()
                recreate()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun showThreadsDialog() {
        val labels = (1..8).map { getString(R.string.settings_downloads_count, it) }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_download_threads)
            .setSingleChoiceItems(labels, Settings.downloadThreads - 1) { dialog, which ->
                Settings.downloadThreads = which + 1
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun showDownloadDirDialog() {
        val options = arrayOf(
            getString(R.string.settings_download_dir_pick),
            getString(R.string.settings_download_dir_reset)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_download_dir)
            .setItems(options) { _, which ->
                if (which == 0) {
                    try {
                        folderPicker.launch(null)
                    } catch (_: Exception) {
                        toast(getString(R.string.settings_open_failed))
                    }
                } else {
                    Settings.downloadDir = ""
                    updateDownloadDir()
                }
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun showClearDialog() {
        val labels = arrayOf(
            getString(R.string.clear_history),
            getString(R.string.clear_cache),
            getString(R.string.clear_cookies),
            getString(R.string.clear_passwords)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_clear)
            .setItems(labels) { _, which ->
                confirm(getString(R.string.settings_clear), getString(R.string.clear_confirm)) {
                    when (which) {
                        0 -> HistoryDb.clear()
                        1 -> clearCache()
                        2 -> clearCookies()
                        3 -> Vault.clear()
                    }
                    toast(getString(R.string.clear_done))
                }
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun clearCache() {
        try {
            GeckoEngine.clearData(this, StorageController.ClearFlags.ALL_CACHES)
            cacheDir?.listFiles()?.forEach { it.deleteRecursively() }
        } catch (_: Exception) {
        }
    }

    private fun clearCookies() {
        try {
            GeckoEngine.clearData(
                this,
                StorageController.ClearFlags.COOKIES or
                    StorageController.ClearFlags.DOM_STORAGES or
                    StorageController.ClearFlags.SITE_DATA
            )
        } catch (_: Exception) {
        }
    }

    private fun showTranslateTargetDialog() {
        val codes = arrayOf("zh", "zh-TW", "en", "ja", "ko", "fr", "de", "es", "ru", "ar")
        val labels = codes.map { translateLabel(it) }.toTypedArray()
        val current = codes.indexOf(Settings.translateTarget).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_translate_lang)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                Settings.translateTarget = codes[which]
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun checkUpdate() {
        toast(getString(R.string.update_checking))
        UpdateChecker.check(this, silent = false) { info ->
            if (info == null) return@check
            if (UpdateChecker.isNewer(info.version, BuildConfig.VERSION_NAME)) {
                UpdateChecker.showDialog(this, info)
            } else {
                toast(getString(R.string.update_latest))
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun recreateWithTheme() {
        if ((resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        ) {
            // 主题变化由 AppCompat 处理
        }
        recreate()
    }
}
