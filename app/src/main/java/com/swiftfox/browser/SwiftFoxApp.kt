package com.swiftfox.browser

import android.app.Application
import android.webkit.WebView
import com.swiftfox.browser.data.Bookmarks
import com.swiftfox.browser.data.DownloadStore
import com.swiftfox.browser.data.HistoryDb
import com.swiftfox.browser.download.Notifications
import com.swiftfox.browser.security.SiteGuard
import com.swiftfox.browser.security.Vault

class SwiftFoxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        Settings.applyLanguage()
        Settings.applyNightMode()
        WebView.setWebContentsDebuggingEnabled(Settings.devtools)
        SiteGuard.init(this)
        Vault.init(this)
        Bookmarks.init(this)
        HistoryDb.init(this)
        DownloadStore.init(this)
        Translator.init(this)
        Notifications.createChannels(this)
        SiteGuard.syncIfNeeded(this)
    }
}
