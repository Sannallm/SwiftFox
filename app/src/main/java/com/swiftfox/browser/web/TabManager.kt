package com.swiftfox.browser.web

import android.content.Context
import android.widget.FrameLayout

class TabManager(
    private val context: Context,
    private val host: BrowserHost,
    private val container: FrameLayout
) {
    val tabs = mutableListOf<BrowserTab>()
    var active: BrowserTab? = null
        private set
    private var nextId = 1L

    fun create(url: String, select: Boolean = true): BrowserTab {
        val tab = BrowserTab(nextId++, context, host)
        tabs.add(tab)
        tab.loadInitial(url)
        if (select) select(tab)
        return tab
    }

    fun findTab(id: Long): BrowserTab? = tabs.firstOrNull { it.id == id }

    fun select(tab: BrowserTab) {
        if (!tabs.contains(tab)) return
        val old = active
        if (old === tab) {
            tab.thaw()
            return
        }
        old?.let {
            it.freeze()
            container.removeView(it.webView)
        }
        container.removeAllViews()
        if (tab.webView.parent == null) {
            container.addView(tab.webView)
        }
        tab.thaw()
        tab.webView.requestFocus()
        active = tab
    }

    fun close(tab: BrowserTab): BrowserTab? {
        val index = tabs.indexOf(tab)
        if (index < 0) return active
        tabs.remove(tab)
        if (active === tab) {
            container.removeView(tab.webView)
            active = null
            val next = tabs.getOrNull(index) ?: tabs.lastOrNull()
            if (next != null) select(next)
        }
        tab.destroy()
        return active
    }

    fun closeAll() {
        tabs.forEach {
            container.removeView(it.webView)
            it.destroy()
        }
        tabs.clear()
        active = null
    }

    fun freezeActive() {
        active?.freeze()
    }

    fun thawActive() {
        active?.thaw()
    }

    fun applySettings() {
        tabs.forEach { it.applyRuntimeSettings() }
    }
}

/** 同一进程内共享的浏览器会话，供标签管理页 / 开发者面板访问真实标签。 */
object BrowserSession {
    var manager: TabManager? = null
    var onRefresh: (() -> Unit)? = null
}
