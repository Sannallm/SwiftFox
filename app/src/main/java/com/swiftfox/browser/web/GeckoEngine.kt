package com.swiftfox.browser.web

import android.content.Context
import com.swiftfox.browser.Settings
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

/**
 * 内置 GeckoView 内核（Mozilla Gecko 引擎）：
 * 渲染、JS、网络、存储全部由 APK 内置的 libxul 提供，不依赖系统 WebView，
 * 因此内核版本固定为打包时的版本，不再受设备厂商影响。
 */
object GeckoEngine {
    private var runtime: GeckoRuntime? = null

    fun runtime(context: Context): GeckoRuntime {
        runtime?.let { return it }
        val app = context.applicationContext
        val builder = GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(Settings.javascript)
            .remoteDebuggingEnabled(Settings.devtools)
            .consoleOutput(Settings.devtools)
            .globalPrivacyControlEnabled(Settings.dnt)
            .loginAutofillEnabled(false)
            .aboutConfigEnabled(Settings.devtools)
            .fontSizeFactor(Settings.zoom / 100f)
            .preferredColorScheme(colorScheme(app))
            .contentBlocking(
                ContentBlocking.Settings.Builder()
                    .cookieBehavior(
                        if (Settings.blockThirdPartyCookies) {
                            ContentBlocking.CookieBehavior.ACCEPT_NON_TRACKERS
                        } else {
                            ContentBlocking.CookieBehavior.ACCEPT_ALL
                        }
                    )
                    .safeBrowsing(
                        if (Settings.safeBrowsing) {
                            ContentBlocking.SafeBrowsing.DEFAULT
                        } else {
                            ContentBlocking.SafeBrowsing.NONE
                        }
                    )
                    .antiTracking(
                        if (Settings.compatMode) {
                            ContentBlocking.AntiTracking.NONE
                        } else {
                            ContentBlocking.AntiTracking.DEFAULT
                        }
                    )
                    .build()
            )
        val rt = GeckoRuntime.create(app, builder.build())
        runtime = rt
        Bridge.install(rt)
        return rt
    }

    fun applySettings(context: Context) {
        val rt = runtime ?: return
        try {
            val s = rt.settings
            s.setJavaScriptEnabled(Settings.javascript)
            s.setRemoteDebuggingEnabled(Settings.devtools)
            s.setConsoleOutputEnabled(Settings.devtools)
            s.setGlobalPrivacyControl(Settings.dnt)
            s.setFontSizeFactor(Settings.zoom / 100f)
            s.setPreferredColorScheme(colorScheme(context))
            s.setAboutConfigEnabled(Settings.devtools)
        } catch (_: Exception) {
        }
    }

    fun clearData(context: Context, flags: Long) {
        try {
            runtime?.storageController?.clearData(flags)
        } catch (_: Exception) {
        }
    }

    fun engineVersion(): String = org.mozilla.geckoview.BuildConfig.MOZ_APP_VERSION

    private fun colorScheme(context: Context): Int = when {
        Settings.forceDark && Settings.isDark(context) -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
        Settings.isDark(context) -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
        else -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
    }
}
