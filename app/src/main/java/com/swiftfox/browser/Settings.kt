package com.swiftfox.browser

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.net.URLEncoder

object Settings {
    private const val FILE = "swiftfox_settings"
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        if (::sp.isInitialized) return
        sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    }

    private val prefs: SharedPreferences
        get() {
            check(::sp.isInitialized) { "Settings.init() must be called first" }
            return sp
        }

    var searchEngine: String
        get() = prefs.getString("search_engine", "bing") ?: "bing"
        set(value) = prefs.edit().putString("search_engine", value).apply()

    var customEngine: String
        get() = prefs.getString("custom_engine", "https://www.bing.com/search?q=%s")
            ?: "https://www.bing.com/search?q=%s"
        set(value) = prefs.edit().putString("custom_engine", value).apply()

    var homepage: String
        get() = prefs.getString("homepage", "") ?: ""
        set(value) = prefs.edit().putString("homepage", value.trim()).apply()

    var theme: Int
        get() = prefs.getInt("theme", 0)
        set(value) = prefs.edit().putInt("theme", value).apply()

    var language: String
        get() = prefs.getString("language", "system") ?: "system"
        set(value) = prefs.edit().putString("language", value).apply()

    var forceDark: Boolean
        get() = prefs.getBoolean("force_dark", true)
        set(value) = prefs.edit().putBoolean("force_dark", value).apply()

    var desktopMode: Boolean
        get() = prefs.getBoolean("desktop_mode", false)
        set(value) = prefs.edit().putBoolean("desktop_mode", value).apply()

    var zoom: Int
        get() = prefs.getInt("zoom", 100)
        set(value) = prefs.edit().putInt("zoom", value.coerceIn(50, 200)).apply()

    var javascript: Boolean
        get() = prefs.getBoolean("javascript", true)
        set(value) = prefs.edit().putBoolean("javascript", value).apply()

    var loadImages: Boolean
        get() = prefs.getBoolean("load_images", true)
        set(value) = prefs.edit().putBoolean("load_images", value).apply()

    var popups: Boolean
        get() = prefs.getBoolean("popups", false)
        set(value) = prefs.edit().putBoolean("popups", value).apply()

    var autoplay: Boolean
        get() = prefs.getBoolean("autoplay", true)
        set(value) = prefs.edit().putBoolean("autoplay", value).apply()

    var compatMode: Boolean
        get() = prefs.getBoolean("compat_mode", false)
        set(value) = prefs.edit().putBoolean("compat_mode", value).apply()

    var downloadDir: String
        get() = prefs.getString("download_dir", "") ?: ""
        set(value) = prefs.edit().putString("download_dir", value).apply()

    var downloadThreads: Int
        get() = prefs.getInt("download_threads", 4)
        set(value) = prefs.edit().putInt("download_threads", value.coerceIn(1, 8)).apply()

    var githubAccel: Boolean
        get() = prefs.getBoolean("github_accel", true)
        set(value) = prefs.edit().putBoolean("github_accel", value).apply()

    var downloadNotify: Boolean
        get() = prefs.getBoolean("download_notify", true)
        set(value) = prefs.edit().putBoolean("download_notify", value).apply()

    var s2Enabled: Boolean
        get() = prefs.getBoolean("s2_enabled", true)
        set(value) = prefs.edit().putBoolean("s2_enabled", value).apply()

    var safeBrowsing: Boolean
        get() = prefs.getBoolean("safe_browsing", true)
        set(value) = prefs.edit().putBoolean("safe_browsing", value).apply()

    var dnt: Boolean
        get() = prefs.getBoolean("dnt", true)
        set(value) = prefs.edit().putBoolean("dnt", value).apply()

    var blockThirdPartyCookies: Boolean
        get() = prefs.getBoolean("block_third_party", true)
        set(value) = prefs.edit().putBoolean("block_third_party", value).apply()

    var devtools: Boolean
        get() = prefs.getBoolean("devtools", true)
        set(value) = prefs.edit().putBoolean("devtools", value).apply()

    var translateTarget: String
        get() = prefs.getString("translate_target", defaultTranslateTarget()) ?: defaultTranslateTarget()
        set(value) = prefs.edit().putString("translate_target", value).apply()

    var autoCheckUpdate: Boolean
        get() = prefs.getBoolean("auto_check_update", true)
        set(value) = prefs.edit().putBoolean("auto_check_update", value).apply()

    var lastUpdateCheck: Long
        get() = prefs.getLong("last_update_check", 0L)
        set(value) = prefs.edit().putLong("last_update_check", value).apply()

    var lastSeenVersion: String
        get() = prefs.getString("last_seen_version", "") ?: ""
        set(value) = prefs.edit().putString("last_seen_version", value).apply()

    var s2LastSync: Long
        get() = prefs.getLong("s2_last_sync", 0L)
        set(value) = prefs.edit().putLong("s2_last_sync", value).apply()

    private fun defaultTranslateTarget(): String {
        val lang = java.util.Locale.getDefault().language
        return if (lang == "zh") "en" else "zh"
    }

    fun engineTemplate(): String = when (searchEngine) {
        "google" -> "https://www.google.com/search?q=%s"
        "baidu" -> "https://www.baidu.com/s?wd=%s"
        "sogou" -> "https://www.sogou.com/web?query=%s"
        "duckduckgo" -> "https://duckduckgo.com/?q=%s"
        "custom" -> customEngine.let { if (it.contains("%s")) it else "https://www.bing.com/search?q=%s" }
        else -> "https://www.bing.com/search?q=%s"
    }

    fun engineName(context: Context): String = when (searchEngine) {
        "google" -> context.getString(R.string.engine_google)
        "baidu" -> context.getString(R.string.engine_baidu)
        "sogou" -> context.getString(R.string.engine_sogou)
        "duckduckgo" -> context.getString(R.string.engine_duckduckgo)
        "custom" -> context.getString(R.string.engine_custom)
        else -> context.getString(R.string.engine_bing)
    }

    fun searchUrl(query: String): String {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val template = engineTemplate()
        return if (template.contains("%s")) template.replace("%s", encoded) else template + encoded
    }

    fun isDark(context: Context): Boolean = when (theme) {
        1 -> false
        2 -> true
        else -> (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    fun applyNightMode() {
        AppCompatDelegate.setDefaultNightMode(
            when (theme) {
                1 -> AppCompatDelegate.MODE_NIGHT_NO
                2 -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }

    fun applyLanguage() {
        val locales = when (language) {
            "zh" -> LocaleListCompat.forLanguageTags("zh-CN")
            "en" -> LocaleListCompat.forLanguageTags("en")
            else -> LocaleListCompat.getEmptyLocaleList()
        }
        if (AppCompatDelegate.getApplicationLocales() != locales) {
            AppCompatDelegate.setApplicationLocales(locales)
        }
    }

    fun resetAll() {
        prefs.edit().clear().apply()
    }
}
