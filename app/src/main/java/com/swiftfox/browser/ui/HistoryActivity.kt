package com.swiftfox.browser.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.swiftfox.browser.MainActivity
import com.swiftfox.browser.R
import com.swiftfox.browser.data.HistoryDb
import com.swiftfox.browser.data.HistoryEntry
import com.swiftfox.browser.databinding.ActivityListBinding
import com.swiftfox.browser.databinding.ItemHistoryBinding

class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListBinding
    private val adapter = HistoryAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.btnBack.setIcon(Icons.BACK)
        binding.toolbarTitle.text = getString(R.string.history_title)
        binding.btnAction.setIcon(Icons.DELETE)
        binding.emptyView.text = getString(R.string.history_empty)
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.btnBack.setOnClickListener { finish() }
        binding.btnAction.setOnClickListener {
            confirm(getString(R.string.history_clear), getString(R.string.history_clear_confirm)) {
                HistoryDb.clear()
                refresh()
            }
        }
        refresh()
    }

    private fun refresh() {
        val items = HistoryDb.recent()
        adapter.submit(items)
        binding.emptyView.visibility = if (items.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun open(url: String) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .setData(Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    private inner class HistoryAdapter : RecyclerView.Adapter<HistoryAdapter.VH>() {
        private var items: List<HistoryEntry> = emptyList()

        fun submit(list: List<HistoryEntry>) {
            items = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            return VH(ItemHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

        inner class VH(private val b: ItemHistoryBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: HistoryEntry) {
                b.histIcon.setIcon(Icons.HISTORY, R.color.text_secondary)
                b.histTitle.text = item.title.ifBlank { item.url }
                b.histUrl.text = item.url
                b.histTime.text = DateUtils.formatDateTime(
                    this@HistoryActivity,
                    item.visitedAt,
                    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME
                )
                b.histDelete.setIcon(Icons.DELETE)
                b.root.setOnClickListener { open(item.url) }
                b.histDelete.setOnClickListener {
                    HistoryDb.delete(item.id)
                    refresh()
                }
            }
        }
    }
}
