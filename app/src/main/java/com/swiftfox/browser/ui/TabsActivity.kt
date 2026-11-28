package com.swiftfox.browser.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.swiftfox.browser.R
import com.swiftfox.browser.databinding.ActivityTabsBinding
import com.swiftfox.browser.databinding.ItemTabBinding
import com.swiftfox.browser.web.BrowserSession
import com.swiftfox.browser.web.BrowserTab

class TabsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTabsBinding
    private val adapter = TabAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTabsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setIcon(Icons.BACK)
        binding.btnNewTab.setIcon(Icons.ADD)
        binding.tabsTitle.text = getString(R.string.tabs_title)
        binding.tabsEmpty.text = getString(R.string.tabs_empty)
        binding.tabList.layoutManager = GridLayoutManager(this, 2)
        binding.tabList.adapter = adapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnNewTab.setOnClickListener {
            BrowserSession.manager?.create("", true)
            refresh()
            BrowserSession.onRefresh?.invoke()
            finish()
        }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val manager = BrowserSession.manager ?: run {
            finish()
            return
        }
        adapter.submit(manager.tabs.toList(), manager.active)
        val empty = manager.tabs.isEmpty()
        binding.tabsEmpty.visibility = if (empty) android.view.View.VISIBLE else android.view.View.GONE
        binding.tabList.visibility = if (empty) android.view.View.GONE else android.view.View.VISIBLE
        binding.tabsTitle.text = getString(R.string.tabs_count, manager.tabs.size)
    }

    private inner class TabAdapter : RecyclerView.Adapter<TabAdapter.VH>() {
        private var items: List<BrowserTab> = emptyList()
        private var active: BrowserTab? = null

        fun submit(list: List<BrowserTab>, current: BrowserTab?) {
            items = list
            active = current
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemTabBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.bind(items[position])
        }

        inner class VH(private val b: ItemTabBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(tab: BrowserTab) {
                b.tabTitle.text = tab.title.ifBlank { getString(R.string.tab_new_page) }
                b.tabUrl.text = if (tab.isNewTab) getString(R.string.tab_new_page)
                else tab.url.removePrefix("https://").removePrefix("http://")
                b.tabClose.setIcon(Icons.CLOSE)
                b.root.alpha = if (tab === active) 1f else 0.82f
                b.root.setOnClickListener {
                    BrowserSession.manager?.select(tab)
                    BrowserSession.onRefresh?.invoke()
                    finish()
                }
                b.tabClose.setOnClickListener {
                    val manager = BrowserSession.manager ?: return@setOnClickListener
                    manager.close(tab)
                    if (manager.tabs.isEmpty()) manager.create("", true)
                    BrowserSession.onRefresh?.invoke()
                    refresh()
                }
            }
        }
    }
}
