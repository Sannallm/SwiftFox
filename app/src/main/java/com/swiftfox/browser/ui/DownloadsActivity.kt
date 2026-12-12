package com.swiftfox.browser.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.swiftfox.browser.R
import com.swiftfox.browser.data.DownloadStore
import com.swiftfox.browser.data.DownloadTask
import com.swiftfox.browser.databinding.ActivityListBinding
import com.swiftfox.browser.databinding.ItemDownloadBinding
import com.swiftfox.browser.download.DownloadService
import com.swiftfox.browser.download.Storage
import com.swiftfox.browser.download.DownloadEngine
import java.io.File
import java.util.Locale

class DownloadsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListBinding
    private val adapter = DownloadAdapter()
    private val handler = Handler(Looper.getMainLooper())
    private var ticker: Runnable? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.btnBack.setIcon(Icons.BACK)
        binding.toolbarTitle.text = getString(R.string.downloads_title)
        binding.btnAction.setIcon(Icons.DELETE)
        binding.emptyView.text = getString(R.string.downloads_empty)
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.btnBack.setOnClickListener { finish() }
        binding.btnAction.setOnClickListener {
            confirm(getString(R.string.download_clear), getString(R.string.download_clear_confirm)) {
                DownloadStore.clearHistory()
                DownloadStore.persistNow()
                refresh()
            }
        }
        refresh()
    }

    override fun onStart() {
        super.onStart()
        try {
            ContextCompat.registerReceiver(
                this,
                receiver,
                IntentFilter(DownloadService.ACTION_UPDATE),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (_: Exception) {
        }
        ticker = object : Runnable {
            override fun run() {
                refresh()
                handler.postDelayed(this, 900)
            }
        }
        handler.post(ticker!!)
    }

    override fun onStop() {
        try {
            unregisterReceiver(receiver)
        } catch (_: Exception) {
        }
        ticker?.let { handler.removeCallbacks(it) }
        ticker = null
        super.onStop()
    }

    private fun refresh() {
        val items = DownloadStore.all()
        adapter.submit(items)
        binding.emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        binding.recyclerView.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun pause(task: DownloadTask) {
        DownloadService.send(this, DownloadService.ACTION_PAUSE, task.id)
        DownloadStore.update(task.id) { it.status = DownloadStore.STATUS_PAUSED }
        refresh()
    }

    private fun resume(task: DownloadTask) {
        DownloadStore.update(task.id) { it.status = DownloadStore.STATUS_QUEUED }
        DownloadService.send(this, DownloadService.ACTION_RESUME, task.id)
        refresh()
    }

    private fun cancel(task: DownloadTask) {
        confirm(getString(R.string.download_cancel), getString(R.string.download_cancel_confirm)) {
            DownloadService.send(this, DownloadService.ACTION_CANCEL, task.id)
            DownloadStore.remove(task.id)
            refresh()
        }
    }

    private fun delete(task: DownloadTask) {
        DownloadStore.remove(task.id)
        refresh()
    }

    fun openTask(task: DownloadTask) {
        if (task.status != DownloadStore.STATUS_COMPLETED) return
        val uri = contentUri(task)
        if (uri == null) {
            toast(getString(R.string.download_file_missing))
            return
        }
        val mime = task.mimeType.lowercase(Locale.ROOT)
        when {
            mime.startsWith("image/") -> startActivity(
                Intent(this, ImagePreviewActivity::class.java)
                    .putExtra(ImagePreviewActivity.EXTRA_URI, uri.toString())
                    .putExtra(ImagePreviewActivity.EXTRA_NAME, task.fileName)
            )
            mime.startsWith("video/") || mime.startsWith("audio/") -> startActivity(
                Intent(this, VideoPreviewActivity::class.java)
                    .putExtra(VideoPreviewActivity.EXTRA_URI, uri.toString())
                    .putExtra(VideoPreviewActivity.EXTRA_NAME, task.fileName)
            )
            else -> {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, task.mimeType)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    })
                } catch (_: Exception) {
                    toast(getString(R.string.download_open_failed))
                }
            }
        }
    }

    private fun contentUri(task: DownloadTask): Uri? {
        val raw = task.finalUri ?: return null
        val uri = try {
            Uri.parse(raw)
        } catch (_: Exception) {
            return null
        }
        if (uri.scheme == "content") return uri
        val file = try {
            File(uri.path ?: return null)
        } catch (_: Exception) {
            return null
        }
        if (!file.exists()) return null
        return try {
            FileProvider.getUriForFile(this, "$packageName.files", file)
        } catch (_: Exception) {
            null
        }
    }

    private inner class DownloadAdapter : RecyclerView.Adapter<DownloadAdapter.VH>() {
        private var items: List<DownloadTask> = emptyList()

        fun submit(list: List<DownloadTask>) {
            items = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            return VH(ItemDownloadBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(items[position])

        inner class VH(private val b: ItemDownloadBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(task: DownloadTask) {
                b.dlName.text = task.fileName
                b.dlStatus.text = statusText(task)
                b.dlIcon.setIcon(iconFor(task), R.color.accent)
                b.dlSize.text = if (task.totalBytes > 0) {
                    getString(R.string.download_size, Storage.formatSize(task.downloadedBytes), Storage.formatSize(task.totalBytes))
                } else {
                    Storage.formatSize(task.downloadedBytes)
                }
                b.dlPercent.text = if (task.totalBytes > 0) "${task.progress}%" else ""
                val showProgress = task.status == DownloadStore.STATUS_RUNNING ||
                    task.status == DownloadStore.STATUS_PAUSED ||
                    task.status == DownloadStore.STATUS_QUEUED
                b.dlProgress.visibility = if (showProgress) View.VISIBLE else View.GONE
                if (showProgress) {
                    if (task.totalBytes > 0) {
                        b.dlProgress.isIndeterminate = false
                        b.dlProgress.progress = task.progress
                    } else {
                        b.dlProgress.isIndeterminate = true
                    }
                }
                b.dlAction1.setText("")
                when (task.status) {
                    DownloadStore.STATUS_RUNNING, DownloadStore.STATUS_QUEUED -> {
                        if (task.streamed) {
                            b.dlAction1.setIcon(Icons.CANCEL)
                            b.dlAction1.setOnClickListener { cancel(task) }
                        } else {
                            b.dlAction1.setIcon(Icons.PAUSE)
                            b.dlAction1.setOnClickListener { pause(task) }
                        }
                    }
                    DownloadStore.STATUS_PAUSED -> {
                        b.dlAction1.setIcon(Icons.PLAY)
                        b.dlAction1.setOnClickListener { resume(task) }
                    }
                    DownloadStore.STATUS_FAILED -> {
                        b.dlAction1.setIcon(Icons.REFRESH)
                        b.dlAction1.setOnClickListener { resume(task) }
                    }
                    DownloadStore.STATUS_COMPLETED -> {
                        b.dlAction1.setIcon(Icons.OPEN_NEW)
                        b.dlAction1.setOnClickListener { openTask(task) }
                    }
                    else -> {
                        b.dlAction1.setIcon(Icons.PLAY)
                        b.dlAction1.setOnClickListener { resume(task) }
                    }
                }
                if (task.status == DownloadStore.STATUS_COMPLETED) {
                    b.dlAction2.setIcon(Icons.DELETE)
                    b.dlAction2.setOnClickListener { delete(task) }
                } else if (task.status == DownloadStore.STATUS_FAILED || task.status == DownloadStore.STATUS_CANCELLED) {
                    b.dlAction2.setIcon(Icons.DELETE)
                    b.dlAction2.setOnClickListener { delete(task) }
                } else {
                    b.dlAction2.setIcon(Icons.CANCEL)
                    b.dlAction2.setOnClickListener { cancel(task) }
                }
                b.root.setOnClickListener {
                    if (task.status == DownloadStore.STATUS_COMPLETED) openTask(task)
                }
            }
        }
    }

    private fun statusText(task: DownloadTask): String {
        return when (task.status) {
            DownloadStore.STATUS_QUEUED -> getString(R.string.download_waiting)
            DownloadStore.STATUS_RUNNING -> {
                val size = if (task.totalBytes > 0) {
                    "${task.progress}% · ${Storage.formatSize(task.downloadedBytes)} / ${Storage.formatSize(task.totalBytes)}"
                } else Storage.formatSize(task.downloadedBytes)
                val speed = if (task.speed > 0) " · ${Storage.formatSize(task.speed)}/s" else ""
                size + speed
            }
            DownloadStore.STATUS_PAUSED -> "${getString(R.string.download_paused)} · ${task.progress}%"
            DownloadStore.STATUS_COMPLETED -> getString(R.string.download_completed) + " · " + Storage.formatSize(task.totalBytes)
            DownloadStore.STATUS_FAILED -> task.error ?: getString(R.string.download_failed)
            else -> getString(R.string.download_cancelled)
        }
    }

    private fun iconFor(task: DownloadTask): String {
        val mime = task.mimeType.lowercase(Locale.ROOT)
        val name = task.fileName.lowercase(Locale.ROOT)
        return when {
            mime.startsWith("image/") -> Icons.IMAGE
            mime.startsWith("video/") -> Icons.VIDEO
            mime.startsWith("audio/") -> Icons.MUSIC
            mime == "application/vnd.android.package-archive" || name.endsWith(".apk") -> Icons.APK
            mime == "application/pdf" || name.endsWith(".pdf") -> Icons.PDF
            name.endsWith(".zip") || name.endsWith(".rar") || name.endsWith(".7z") -> Icons.ARCHIVE
            name.endsWith(".js") || name.endsWith(".kt") || name.endsWith(".java") ||
                name.endsWith(".py") || name.endsWith(".json") || name.endsWith(".html") -> Icons.CODE
            else -> Icons.FILE
        }
    }
}
