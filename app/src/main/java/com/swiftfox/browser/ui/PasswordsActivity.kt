package com.swiftfox.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.swiftfox.browser.R
import com.swiftfox.browser.databinding.ActivityListBinding
import com.swiftfox.browser.databinding.ItemPasswordBinding
import com.swiftfox.browser.security.PasswordEntry
import com.swiftfox.browser.security.Vault

class PasswordsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListBinding
    private val adapter = PasswordAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.btnBack.setIcon(Icons.BACK)
        binding.toolbarTitle.text = getString(R.string.password_title)
        binding.btnAction.visibility = View.GONE
        binding.emptyView.text = getString(R.string.password_empty)
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.btnBack.setOnClickListener { finish() }
        refresh()
    }

    private fun refresh() {
        val items = Vault.all()
        adapter.submit(items)
        binding.emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun copy(text: String) {
        val manager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        manager.setPrimaryClip(ClipData.newPlainText("SwiftFox", text))
        toast(getString(R.string.password_copied))
    }

    private inner class PasswordAdapter : RecyclerView.Adapter<PasswordAdapter.VH>() {
        private var items: List<PasswordEntry> = emptyList()

        fun submit(list: List<PasswordEntry>) {
            items = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            return VH(ItemPasswordBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

        inner class VH(private val b: ItemPasswordBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(entry: PasswordEntry) {
                b.pwIcon.setIcon(Icons.KEY, R.color.accent)
                b.pwDomain.text = entry.domain
                b.pwUsername.text = entry.username.ifBlank { "—" }
                b.pwPassword.text = entry.password
                b.pwPassword.visibility = View.GONE
                b.pwEye.setIcon(Icons.EYE)
                b.pwCopy.setIcon(Icons.COPY)
                b.pwDelete.setIcon(Icons.DELETE)
                var visible = false
                b.pwEye.setOnClickListener {
                    visible = !visible
                    b.pwPassword.visibility = if (visible) View.VISIBLE else View.GONE
                    b.pwEye.setIcon(if (visible) Icons.EYE_OFF else Icons.EYE)
                }
                b.pwCopy.setOnClickListener { copy(entry.password) }
                b.pwDelete.setOnClickListener {
                    confirm(getString(R.string.common_delete), getString(R.string.password_delete_confirm)) {
                        Vault.delete(entry.id)
                        toast(getString(R.string.password_deleted))
                        refresh()
                    }
                }
                b.root.setOnClickListener { copy(entry.username) }
            }
        }
    }
}
