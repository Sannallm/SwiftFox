package com.swiftfox.browser.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

object DownloadStore {
    const val STATUS_QUEUED = 0
    const val STATUS_RUNNING = 1
    const val STATUS_PAUSED = 2
    const val STATUS_COMPLETED = 3
    const val STATUS_FAILED = 4
    const val STATUS_CANCELLED = 5

    private val tasks = mutableListOf<DownloadTask>()
    private var file: File? = null
    private var loaded = false
    private var lastPersist = 0L

    @Synchronized
    fun init(context: Context) {
        if (loaded) return
        file = File(context.applicationContext.filesDir, "downloads.json")
        load()
        loaded = true
    }

    @Synchronized
    fun all(): List<DownloadTask> = tasks.sortedByDescending { it.createdAt }

    @Synchronized
    fun activeCount(): Int = tasks.count { it.status == STATUS_RUNNING || it.status == STATUS_QUEUED }

    @Synchronized
    fun get(id: String): DownloadTask? = tasks.firstOrNull { it.id == id }

    @Synchronized
    fun add(task: DownloadTask) {
        tasks.removeAll { it.id == task.id }
        tasks.add(0, task)
        if (tasks.size > 300) {
            val removable = tasks.filter { it.status == STATUS_COMPLETED || it.status == STATUS_CANCELLED || it.status == STATUS_FAILED }
                .sortedBy { it.createdAt }
                .toMutableList()
            while (tasks.size > 300 && removable.isNotEmpty()) {
                tasks.remove(removable.removeAt(0))
            }
        }
        persist()
    }

    @Synchronized
    fun update(id: String, block: (DownloadTask) -> Unit) {
        tasks.firstOrNull { it.id == id }?.let {
            block(it)
            persist()
        }
    }

    @Synchronized
    fun progress(id: String, downloaded: Long, total: Long, speed: Long) {
        tasks.firstOrNull { it.id == id }?.let {
            it.downloadedBytes = downloaded
            it.totalBytes = total
            it.speed = speed
            val now = System.currentTimeMillis()
            if (now - lastPersist > 3000) {
                lastPersist = now
                persist()
            }
        }
    }

    @Synchronized
    fun remove(id: String) {
        tasks.removeAll { it.id == id }
        persist()
    }

    @Synchronized
    fun clearHistory() {
        tasks.removeAll { it.status == STATUS_COMPLETED || it.status == STATUS_FAILED || it.status == STATUS_CANCELLED }
        persist()
    }

    @Synchronized
    fun persistNow() {
        persist()
    }

    private fun load() {
        val f = file ?: return
        if (!f.exists()) return
        try {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val t = DownloadTask(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    url = o.optString("url", ""),
                    fileName = o.optString("fileName", "download"),
                    mimeType = o.optString("mimeType", "application/octet-stream"),
                    referer = o.optString("referer", null),
                    userAgent = o.optString("userAgent", null),
                    cookie = o.optString("cookie", null),
                    totalBytes = o.optLong("totalBytes", -1L),
                    downloadedBytes = o.optLong("downloadedBytes", 0L),
                    localPath = o.optString("localPath", null),
                    finalUri = o.optString("finalUri", null),
                    error = o.optString("error", null),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    autoInstall = o.optBoolean("autoInstall", false),
                    streamed = o.optBoolean("streamed", false)
                )
                t.status = when (o.optInt("status", STATUS_QUEUED)) {
                    STATUS_RUNNING, STATUS_QUEUED -> if (t.downloadedBytes > 0) STATUS_PAUSED else STATUS_QUEUED
                    else -> o.optInt("status", STATUS_QUEUED)
                }
                t.speed = 0
                tasks.add(t)
            }
        } catch (_: Exception) {
        }
    }

    private fun persist() {
        if (!loaded) return
        val f = file ?: return
        try {
            val arr = JSONArray()
            tasks.forEach { t ->
                arr.put(JSONObject().apply {
                    put("id", t.id)
                    put("url", t.url)
                    put("fileName", t.fileName)
                    put("mimeType", t.mimeType)
                    put("referer", t.referer)
                    put("userAgent", t.userAgent)
                    put("cookie", t.cookie)
                    put("totalBytes", t.totalBytes)
                    put("downloadedBytes", t.downloadedBytes)
                    put("status", t.status)
                    put("localPath", t.localPath)
                    put("finalUri", t.finalUri)
                    put("error", t.error)
                    put("createdAt", t.createdAt)
                    put("autoInstall", t.autoInstall)
                    put("streamed", t.streamed)
                })
            }
            f.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }
}

data class DownloadTask(
    val id: String,
    val url: String,
    var fileName: String,
    val mimeType: String,
    val referer: String? = null,
    val userAgent: String? = null,
    val cookie: String? = null,
    var totalBytes: Long = -1L,
    var downloadedBytes: Long = 0L,
    var status: Int = DownloadStore.STATUS_QUEUED,
    var localPath: String? = null,
    var finalUri: String? = null,
    var error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val autoInstall: Boolean = false,
    /** 由内核响应流直接写入，无法暂停续传。 */
    val streamed: Boolean = false
) {
    var speed: Long = 0
    val progress: Int
        get() = if (totalBytes > 0) ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100) else 0
}
