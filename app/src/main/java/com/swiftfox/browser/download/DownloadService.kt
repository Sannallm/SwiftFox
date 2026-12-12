package com.swiftfox.browser.download

import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.swiftfox.browser.download.DownloadEngine.Result
import com.swiftfox.browser.data.DownloadStore
import com.swiftfox.browser.data.DownloadTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

class DownloadService : Service() {

    companion object {
        const val ACTION_START = "com.swiftfox.browser.download.START"
        const val ACTION_PAUSE = "com.swiftfox.browser.download.PAUSE"
        const val ACTION_RESUME = "com.swiftfox.browser.download.RESUME"
        const val ACTION_CANCEL = "com.swiftfox.browser.download.CANCEL"
        const val ACTION_STREAM = "com.swiftfox.browser.download.STREAM"
        const val EXTRA_ID = "task_id"
        const val ACTION_UPDATE = "com.swiftfox.browser.DOWNLOAD_UPDATE"

        private val streamMap = ConcurrentHashMap<String, InputStream>()

        fun enqueue(context: Context, taskId: String) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_ID, taskId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun enqueueStream(context: Context, taskId: String, stream: InputStream) {
            streamMap[taskId] = stream
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_STREAM
                putExtra(EXTRA_ID, taskId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun send(context: Context, action: String, taskId: String) {
            val intent = Intent(context, DownloadService::class.java).apply {
                this.action = action
                putExtra(EXTRA_ID, taskId)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var engine: DownloadEngine? = null
    private var currentId: String? = null
    private var streamJob: Job? = null
    private var streamId: String? = null
    private var streamInput: InputStream? = null

    @Volatile
    private var streamCancelled = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        DownloadStore.init(this)
        Notifications.createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        val id = intent?.getStringExtra(EXTRA_ID)
        when (intent?.action) {
            ACTION_START -> {
                if (id != null) {
                    DownloadStore.update(id) { t ->
                        if (t.status != DownloadStore.STATUS_COMPLETED && t.status != DownloadStore.STATUS_RUNNING) {
                            t.status = DownloadStore.STATUS_QUEUED
                        }
                    }
                }
                ensureForeground()
                pump()
            }
            ACTION_PAUSE -> {
                if (id != null && id == currentId) {
                    engine?.pause()
                }
                if (id != null && id != currentId) {
                    DownloadStore.update(id) { it.status = DownloadStore.STATUS_PAUSED }
                    broadcast(id)
                }
                ensureForeground()
            }
            ACTION_RESUME -> {
                if (id != null) {
                    DownloadStore.update(id) { it.status = DownloadStore.STATUS_QUEUED }
                    ensureForeground()
                    pump()
                }
            }
            ACTION_CANCEL -> {
                if (id != null && id == streamId) {
                    streamCancelled = true
                    try {
                        streamInput?.close()
                    } catch (_: Exception) {
                    }
                } else if (id != null && id == currentId) {
                    engine?.cancel()
                } else if (id != null) {
                    cancelFiles(id)
                    DownloadStore.remove(id)
                    Notifications.cancel(this, id)
                    broadcast(id)
                    stopIfIdle()
                }
            }
            ACTION_STREAM -> {
                if (id != null) startStream(id)
            }
            else -> {
                ensureForeground()
                pump()
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureForeground() {
        try {
            val task = currentId?.let { DownloadStore.get(it) }
            val notification = if (task != null) {
                Notifications.progress(this, task, task.status == DownloadStore.STATUS_PAUSED)
            } else {
                Notifications.progress(
                    this,
                    DownloadTask("preparing", "", getString(com.swiftfox.browser.R.string.downloads_title), "application/octet-stream"),
                    false
                )
            }
            startForeground(Notifications.FOREGROUND_ID, notification)
        } catch (_: Exception) {
        }
    }

    private fun pump() {
        if (job?.isActive == true) return
        val next = DownloadStore.all()
            .filter { it.status == DownloadStore.STATUS_QUEUED }
            .minByOrNull { it.createdAt }
        if (next == null) {
            stopIfIdle()
            return
        }
        currentId = next.id
        DownloadStore.update(next.id) {
            it.status = DownloadStore.STATUS_RUNNING
            it.error = null
        }
        try {
            startForeground(Notifications.FOREGROUND_ID, Notifications.progress(this, next, false))
        } catch (_: Exception) {
        }

        val downloader = DownloadEngine(this, next) { done, total, speed ->
            DownloadStore.progress(next.id, done, total, speed)
            val current = DownloadStore.get(next.id) ?: return@DownloadEngine
            if (com.swiftfox.browser.Settings.downloadNotify) Notifications.update(this, current)
            broadcast(next.id)
        }
        engine = downloader
        job = scope.launch {
            val result = downloader.run()
            withContext(Dispatchers.Main) {
                handleResult(next.id, downloader, result)
            }
        }
    }

    private fun handleResult(taskId: String, downloader: DownloadEngine, result: Result) {
        job = null
        engine = null
        currentId = null
        val task = DownloadStore.get(taskId)
        when (result) {
            Result.COMPLETED -> {
                if (task != null) {
                    DownloadStore.update(taskId) {
                        it.status = DownloadStore.STATUS_COMPLETED
                        it.downloadedBytes = if (it.totalBytes > 0) it.totalBytes else it.downloadedBytes
                        it.finalUri = task.finalUri
                        it.localPath = task.localPath
                        it.fileName = task.fileName
                    }
                    Notifications.completed(this, DownloadStore.get(taskId) ?: task)
                    if (task.autoInstall) {
                        InstallHelper.startInstall(this, task)
                    }
                }
                broadcast(taskId)
            }
            Result.PAUSED -> {
                DownloadStore.update(taskId) { it.status = DownloadStore.STATUS_PAUSED }
                DownloadStore.persistNow()
                task?.let { if (com.swiftfox.browser.Settings.downloadNotify) Notifications.update(this, it) }
                broadcast(taskId)
            }
            Result.CANCELLED -> {
                cancelFiles(taskId)
                DownloadStore.remove(taskId)
                Notifications.cancel(this, taskId)
                broadcast(taskId)
            }
            Result.FAILED -> {
                val message = downloader.lastError()
                DownloadStore.update(taskId) {
                    it.status = DownloadStore.STATUS_FAILED
                    it.error = message
                }
                task?.let {
                    Notifications.cancel(this, taskId)
                    Notifications.failed(this, it, message)
                }
                broadcast(taskId)
            }
        }
        pump()
    }

    private fun startStream(taskId: String) {
        val stream = streamMap.remove(taskId) ?: return
        val task = DownloadStore.get(taskId)
        if (task == null) {
            try {
                stream.close()
            } catch (_: Exception) {
            }
            return
        }
        DownloadStore.update(taskId) { it.status = DownloadStore.STATUS_RUNNING }
        try {
            startForeground(
                Notifications.FOREGROUND_ID,
                Notifications.progress(this, DownloadStore.get(taskId) ?: task, false)
            )
        } catch (_: Exception) {
        }
        streamId = taskId
        streamInput = stream
        streamCancelled = false
        streamJob = scope.launch {
            val dir = File(filesDir, "download_tmp").apply { mkdirs() }
            val part = File(dir, "$taskId.part")
            var done = 0L
            var lastReport = 0L
            var lastBytes = 0L
            try {
                part.outputStream().use { out ->
                    stream.use { input ->
                        streamInput = input
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (streamCancelled) throw InterruptedException("cancelled")
                            val read = input.read(buf)
                            if (read < 0) break
                            out.write(buf, 0, read)
                            done += read
                            val now = System.currentTimeMillis()
                            if (now - lastReport > 600) {
                                val speed = (done - lastBytes) * 1000 /
                                    (now - lastReport).coerceAtLeast(1)
                                DownloadStore.progress(taskId, done, task.totalBytes, speed)
                                val cur = DownloadStore.get(taskId)
                                if (cur != null &&
                                    com.swiftfox.browser.Settings.downloadNotify
                                ) {
                                    Notifications.update(this@DownloadService, cur)
                                }
                                broadcast(taskId)
                                lastReport = now
                                lastBytes = done
                            }
                        }
                    }
                }
                if (streamCancelled) throw InterruptedException("cancelled")
                val publish = Storage.publish(this@DownloadService, part, task.fileName, task.mimeType)
                DownloadStore.update(taskId) {
                    it.status = DownloadStore.STATUS_COMPLETED
                    it.downloadedBytes = done
                    if (it.totalBytes <= 0) it.totalBytes = done
                    it.finalUri = publish.first
                    it.localPath = publish.second
                    it.fileName = publish.second.substringAfterLast('/')
                }
                DownloadStore.get(taskId)?.let { Notifications.completed(this@DownloadService, it) }
            } catch (e: Exception) {
                try {
                    part.delete()
                } catch (_: Exception) {
                }
                if (streamCancelled) {
                    DownloadStore.remove(taskId)
                    Notifications.cancel(this@DownloadService, taskId)
                } else {
                    DownloadStore.update(taskId) {
                        it.status = DownloadStore.STATUS_FAILED
                        it.error = e.message ?: "下载失败"
                    }
                    DownloadStore.get(taskId)?.let {
                        Notifications.failed(this@DownloadService, it, it.error)
                    }
                }
            } finally {
                streamInput = null
                streamId = null
                broadcast(taskId)
                stopIfIdle()
            }
        }
    }

    private fun cancelFiles(taskId: String) {
        try {
            val dir = File(filesDir, "download_tmp")
            File(dir, "$taskId.part").delete()
            File(dir, "$taskId.sfmeta").delete()
        } catch (_: Exception) {
        }
    }

    private fun broadcast(taskId: String) {
        try {
            val intent = Intent(ACTION_UPDATE).setPackage(packageName).putExtra(EXTRA_ID, taskId)
            sendBroadcast(intent)
        } catch (_: Exception) {
        }
    }

    private fun stopIfIdle() {
        if (job?.isActive == true || streamJob?.isActive == true) return
        if (DownloadStore.all().any { it.status == DownloadStore.STATUS_QUEUED || it.status == DownloadStore.STATUS_RUNNING }) return
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

object InstallHelper {
    fun installIntent(context: Context, task: DownloadTask): Intent? {
        val uriStr = task.finalUri ?: return null
        val uri: Uri = try {
            Uri.parse(uriStr)
        } catch (_: Exception) {
            return null
        }
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun startInstall(context: Context, task: DownloadTask): Boolean {
        val intent = installIntent(context, task) ?: return false
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
