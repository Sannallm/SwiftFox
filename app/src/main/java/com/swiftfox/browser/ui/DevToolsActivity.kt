package com.swiftfox.browser.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.swiftfox.browser.R
import com.swiftfox.browser.databinding.ActivityDevtoolsBinding
import com.swiftfox.browser.web.BrowserSession
import com.swiftfox.browser.web.BrowserTab
import com.swiftfox.browser.web.DevToolsBus

class DevToolsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TAB_ID = "tab_id"
    }

    private lateinit var binding: ActivityDevtoolsBinding
    private var tabId = 0L
    private var tab: BrowserTab? = null
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refreshLogs()
            handler.postDelayed(this, 900)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDevtoolsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        tabId = intent.getLongExtra(EXTRA_TAB_ID, 0L)
        tab = BrowserSession.manager?.findTab(tabId)
        if (tab == null) {
            toast(getString(R.string.devtools_available_only_web))
            finish()
            return
        }
        binding.btnBack.setIcon(Icons.BACK)
        binding.btnReload.setIcon(Icons.RELOAD)
        binding.devTitleBar.text = getString(R.string.devtools_title)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnReload.setOnClickListener {
            tab?.reload()
            binding.devConsole.postDelayed({ fillInfo() }, 900)
        }
        binding.btnClear.setOnClickListener {
            DevToolsBus.clearConsole()
            refreshLogs()
        }
        binding.btnClearNet.setOnClickListener {
            DevToolsBus.clearNetwork()
            refreshLogs()
        }
        binding.btnRun.setOnClickListener {
            val code = binding.devJsInput.text.toString().trim()
            if (code.isEmpty()) return@setOnClickListener
            tab?.runJs(code) { result ->
                DevToolsBus.addConsole("eval", result ?: "null")
                refreshLogs()
            }
            binding.devJsInput.setText("")
        }
        binding.btnEruda.setOnClickListener {
            tab?.injectEruda { ok ->
                if (ok) {
                    finish()
                } else {
                    toast(getString(R.string.devtools_eruda_failed))
                }
            }
        }
        binding.btnRemote.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.devtools_remote)
                .setMessage(R.string.devtools_remote_desc)
                .setPositiveButton(R.string.common_ok, null)
                .show()
        }
        fillInfo()
        refreshLogs()
    }

    override fun onResume() {
        super.onResume()
        tab?.thaw()
        fillInfo()
        refreshLogs()
        handler.postDelayed(ticker, 900)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun fillInfo() {
        val t = tab ?: return
        binding.devUrl.text = t.url
        binding.devPageTitle.text = t.title
        binding.devUa.text = try {
            t.webView.settings.userAgentString
        } catch (_: Exception) {
            ""
        }
    }

    private fun refreshLogs() {
        val console = DevToolsBus.consoleText()
        binding.devConsole.text = console.ifBlank { getString(R.string.devtools_empty_console) }
        val net = DevToolsBus.networkText()
        binding.devNetwork.text = net.ifBlank { getString(R.string.devtools_empty_network) }
    }
}
