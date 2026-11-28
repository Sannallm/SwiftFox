package com.swiftfox.browser.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.swiftfox.browser.MainActivity
import com.swiftfox.browser.R
import com.swiftfox.browser.data.Bookmark
import com.swiftfox.browser.data.Bookmarks
import com.swiftfox.browser.databinding.ActivityListBinding
import com.swiftfox.browser.databinding.ItemBookmarkBinding

class BookmarksActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListBinding
    private val adapter = BookmarkAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.btnBack.setIcon(Icons.BACK)
        binding.toolbarTitle.text = getString(R.string.bookmarks_title)
        binding.btnAction.visibility = android.view.View.GONE
        binding.emptyView.text = getString(R.string.bookmarks_empty)
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.btnBack.setOnClickListener { finish() }
        refresh()
    }

    private fun refresh() {
        val items = Bookmarks.all()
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

    private inner class BookmarkAdapter : RecyclerView.Adapter<BookmarkAdapter.VH>() {
        private var items: List<Bookmark> = emptyList()

        fun submit(list: List<Bookmark>) {
            items = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            return VH(ItemBookmarkBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

        inner class VH(private val b: ItemBookmarkBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: Bookmark) {
                b.bmIcon.setIcon(Icons.STAR, R.color.accent)
                b.bmTitle.text = item.title.ifBlank { item.url }
                b.bmUrl.text = item.url
                b.bmDelete.setIcon(Icons.DELETE)
                b.root.setOnClickListener { open(item.url) }
                b.bmDelete.setOnClickListener {
                    Bookmarks.remove(item.id)
                    refresh()
                }
            }
        }
    }
}
