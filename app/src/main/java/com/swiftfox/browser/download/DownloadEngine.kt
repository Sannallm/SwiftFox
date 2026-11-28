package com.swiftfox.browser.download

import android.content.Context
import com.swiftfox.browser.Settings
import com.swiftfox.browser.data.DownloadTask
import com.swiftfox.browser.web.BrowserTab
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * 多线程分段下载引擎：
 * - 探测服务器 Range 支持，按线程数切分区间并发下载
 * - 进度实时落盘，支持断点续传
 * - GitHub / raw 资源自动启用镜像加速并回退直连
 * - 弱网下自动重试并退避
 */
class DownloadEngine(
    private val context: Context,
    private val task: DownloadTask,
    private val listener: (Long, Long, Long) -> Unit
) {
    enum class Result { COMPLETED, PAUSED, FAILED, CANCELLED }

    @Volatile
    private var paused = false

    @Volatile
    private var cancelled = false

    private val workDir = File(context.filesDir, "download_tmp").apply { mkdirs() }
    private val partFile = File(workDir, "${task.id}.part")
    private val metaFile = File(workDir, "${task.id}.sfmeta")

    private var total: Long = task.totalBytes
    private var sourceUrl: String = task.url
    private var segments: MutableList<Segment> = mutableListOf()
    private var supportsRanges = false
    private var singleDone = task.downloadedBytes
    private val completedBytes = AtomicLong(task.downloadedBytes)
    private var errorMessage: String? = null
    private val connections = java.util.Collections.synchronizedSet(HashSet<HttpURLConnection>())

    fun pause() {
        paused = true
        disconnectAll()
    }

    fun cancel() {
        cancelled = true
        disconnectAll()
    }

    private fun disconnectAll() {
        synchronized(connections) {
            connections.forEach {
                try {
                    it.disconnect()
                } catch (_: Exception) {
                }
            }
            connections.clear()
        }
    }

    private data class Segment(val start: Long, val end: Long, var done: Long)

    private data class Probe(val url: String, val total: Long, val supportsRanges: Boolean)

    fun run(): Result {
        try {
            if (cancelled) return Result.CANCELLED
            restoreMeta()
            if (total <= 0 || segments.isEmpty()) {
                val probe = resolve()
                if (probe == null) {
                    errorMessage = "无法连接到下载服务器"
                    return Result.FAILED
                }
                sourceUrl = probe.url
                total = probe.total
                supportsRanges = probe.supportsRanges
                if (!supportsRanges) {
                    partFile.delete()
                    singleDone = 0
                    completedBytes.set(0)
                }
            }
            if (total > 0) {
                val usable = workDir.usableSpace
                if (usable in 1 until total) {
                    errorMessage = "存储空间不足"
                    return Result.FAILED
                }
            }

            val threads = if (supportsRanges && total > 1_500_000) {
                Settings.downloadThreads.coerceAtMost(8)
            } else 1

            if (threads <= 1) {
                if (!supportsRanges) {
                    segments.clear()
                    singleDone = 0
                }
                return singleStream()
            }

            if (segments.isEmpty()) {
                val count = threads
                val chunk = total / count
                for (i in 0 until count) {
                    val start = i * chunk
                    val end = if (i == count - 1) total - 1 else (start + chunk - 1)
                    segments.add(Segment(start, end, 0))
                }
                saveMeta()
            }

            return segmented()
        } catch (e: Exception) {
            errorMessage = e.message ?: "下载失败"
            return Result.FAILED
        }
    }

    fun lastError(): String? = errorMessage

    private fun resolve(): Probe? {
        val candidates = mutableListOf<String>()
        val host = try {
            URL(task.url).host.lowercase()
        } catch (_: Exception) {
            ""
        }
        val isGithub = host == "github.com" || host.endsWith("githubusercontent.com") ||
            host == "objects.githubusercontent.com" || host == "codeload.github.com"
        if (Settings.githubAccel && isGithub) {
            candidates.add("https://ghfast.top/" + task.url)
            candidates.add("https://ghproxy.net/" + task.url)
            candidates.add("https://gh-proxy.com/" + task.url)
        }
        candidates.add(task.url)
        for (url in candidates) {
            val probe = probe(url) ?: continue
            if (probe.supportsRanges && probe.total > 0) return probe
        }
        for (url in candidates) {
            val probe = probe(url) ?: continue
            if (probe.total > 0) return probe
        }
        return null
    }

    private fun probe(urlStr: String): Probe? {
        var conn: HttpURLConnection? = null
        return try {
            conn = open(urlStr, "bytes=0-0")
            val code = conn.responseCode
            if (code == 206) {
                val range = conn.getHeaderField("Content-Range") ?: ""
                val total = range.substringAfterLast('/', "-1").trim().toLongOrNull() ?: -1L
                Probe(urlStr, total, true)
            } else if (code == 200) {
                val length = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
                Probe(urlStr, length, false)
            } else if (code == 416) {
                val range = conn.getHeaderField("Content-Range") ?: ""
                val total = range.substringAfterLast('/', "-1").trim().toLongOrNull() ?: -1L
                Probe(urlStr, total, true)
            } else null
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun segmented(): Result {
        randomFile().use { raf ->
            if (total > 0) {
                try {
                    if (raf.length() < total) raf.setLength(total)
                } catch (_: Exception) {
                }
            }
            val latch = CountDownLatch(segments.size)
            val pool = Executors.newFixedThreadPool(segments.size)
            val errors = AtomicLong(0)
            segments.forEach { seg ->
                pool.execute {
                    try {
                        if (!downloadSegment(seg, raf)) errors.incrementAndGet()
                    } finally {
                        latch.countDown()
                    }
                }
            }

            val reporter = Thread {
                var lastBytes = completedBytes.get()
                var lastTime = System.currentTimeMillis()
                var speed = 0L
                while (latch.count > 0) {
                    try {
                        Thread.sleep(600)
                    } catch (_: InterruptedException) {
                        break
                    }
                    val done = segments.sumOf { it.done }
                    val now = System.currentTimeMillis()
                    val delta = done - lastBytes
                    val elapsed = (now - lastTime).coerceAtLeast(1)
                    speed = if (delta >= 0) delta * 1000 / elapsed else 0
                    lastBytes = done
                    lastTime = now
                    listener(done, total, speed)
                    saveMeta()
                }
            }
            reporter.isDaemon = true
            reporter.start()

            latch.await()
            pool.shutdown()
            reporter.interrupt()

            val done = segments.sumOf { it.done }
            task.downloadedBytes = done
            if (cancelled) {
                cleanup()
                return Result.CANCELLED
            }
            if (paused) {
                saveMeta()
                return Result.PAUSED
            }
            if (errors.get() > 0 && (total <= 0 || done < total)) {
                saveMeta()
                errorMessage = "网络中断，请重试"
                return Result.FAILED
            }
            finishFile()
            return Result.COMPLETED
        }
    }

    private fun singleStream(): Result {
        var attempt = 0
        while (attempt < 3) {
            if (paused) return Result.PAUSED
            if (cancelled) {
                cleanup()
                return Result.CANCELLED
            }
            var conn: HttpURLConnection? = null
            try {
                val range = if (supportsRanges && singleDone > 0) "bytes=$singleDone-" else null
                conn = open(sourceUrl, range)
                val code = conn.responseCode
                if (code !in 200..299) throw IOException("HTTP $code")
                if (code == 200) {
                    singleDone = 0
                }
                task.downloadedBytes = singleDone
                if (code == 200 && total <= 0) {
                    total = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1
                }

                RandomAccessFile(partFile, "rw").use { raf ->
                    if (singleDone > 0) raf.seek(singleDone) else raf.setLength(0)
                    conn.inputStream.use { input ->
                        val buf = ByteArray(64 * 1024)
                        var lastReport = 0L
                        var lastBytes = singleDone
                        while (true) {
                            if (paused) {
                                task.downloadedBytes = singleDone
                                if (supportsRanges && total > 0) {
                                    segments.clear()
                                    segments.add(Segment(0, total - 1, singleDone))
                                    saveMeta()
                                }
                                return Result.PAUSED
                            }
                            if (cancelled) {
                                task.downloadedBytes = singleDone
                                cleanup()
                                return Result.CANCELLED
                            }
                            val read = input.read(buf)
                            if (read < 0) break
                            raf.write(buf, 0, read)
                            singleDone += read
                            task.downloadedBytes = singleDone
                            val now = System.currentTimeMillis()
                            if (now - lastReport > 600) {
                                val speed = (singleDone - lastBytes) * 1000 / (now - lastReport).coerceAtLeast(1)
                                listener(singleDone, total, speed)
                                lastBytes = singleDone
                                lastReport = now
                            }
                        }
                    }
                }
                if (total > 0 && singleDone < total) {
                    throw IOException("传输未完成")
                }
                finishFile()
                return Result.COMPLETED
            } catch (e: Exception) {
                attempt++
                errorMessage = e.message
                if (paused) return Result.PAUSED
                if (cancelled) return Result.CANCELLED
                if (attempt >= 3) return Result.FAILED
                try {
                    Thread.sleep(1000L * attempt)
                } catch (_: InterruptedException) {
                }
            } finally {
                conn?.disconnect()
            }
        }
        return Result.FAILED
    }

    private fun downloadSegment(seg: Segment, raf: RandomAccessFile): Boolean {
        var attempt = 0
        while (attempt < 3) {
            if (paused || cancelled) return false
            var conn: HttpURLConnection? = null
            try {
                val from = seg.start + seg.done
                if (from > seg.end) return true
                conn = open(sourceUrl, "bytes=$from-${seg.end}")
                val code = conn.responseCode
                if (code == 416) {
                    seg.done = seg.end - seg.start + 1
                    return true
                }
                if (code !in 200..299) throw IOException("HTTP $code")
                conn.inputStream.use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (paused || cancelled) return false
                        val read = input.read(buf)
                        if (read < 0) break
                        synchronized(raf) {
                            raf.seek(seg.start + seg.done)
                            raf.write(buf, 0, read)
                        }
                        seg.done += read
                        completedBytes.addAndGet(read.toLong())
                    }
                }
                return true
            } catch (e: Exception) {
                attempt++
                if (paused || cancelled) return false
                if (attempt >= 3) {
                    errorMessage = e.message
                    return false
                }
                try {
                    Thread.sleep(800L * attempt)
                } catch (_: InterruptedException) {
                }
            } finally {
                conn?.disconnect()
            }
        }
        return false
    }

    private fun finishFile() {
        val publish = Storage.publish(context, partFile, task.fileName, task.mimeType)
        task.finalUri = publish.first
        task.localPath = publish.second
        task.fileName = publish.second.substringAfterLast('/')
        task.downloadedBytes = if (total > 0) total else task.downloadedBytes
        task.totalBytes = if (total > 0) total else task.downloadedBytes
        metaFile.delete()
    }

    private fun cleanup() {
        try {
            partFile.delete()
            metaFile.delete()
        } catch (_: Exception) {
        }
    }

    private fun randomFile(): RandomAccessFile = RandomAccessFile(partFile, "rw")

    private fun open(urlStr: String, range: String?): HttpURLConnection {
        val safe = urlStr.replace(" ", "%20")
        val conn = URL(safe).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 25000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", task.userAgent ?: BrowserTab.DESKTOP_UA)
        conn.setRequestProperty("Accept", "*/*")
        conn.setRequestProperty("Accept-Encoding", "identity")
        if (!task.cookie.isNullOrBlank()) conn.setRequestProperty("Cookie", task.cookie)
        if (!task.referer.isNullOrBlank()) conn.setRequestProperty("Referer", task.referer)
        if (range != null) conn.setRequestProperty("Range", range)
        connections.add(conn)
        return conn
    }

    private fun saveMeta() {
        try {
            val root = JSONObject().apply {
                put("url", sourceUrl)
                put("total", total)
                put("ranges", supportsRanges)
                put("segments", JSONArray().apply {
                    segments.forEach { s ->
                        put(JSONObject().apply {
                            put("start", s.start)
                            put("end", s.end)
                            put("done", s.done)
                        })
                    }
                })
            }
            metaFile.writeText(root.toString())
        } catch (_: Exception) {
        }
    }

    private fun restoreMeta() {
        if (!metaFile.exists() || !partFile.exists()) return
        try {
            val root = JSONObject(metaFile.readText())
            val metaUrl = root.optString("url", "")
            if (metaUrl.isEmpty() || metaUrl != task.url) return
            sourceUrl = metaUrl
            total = root.optLong("total", -1L)
            supportsRanges = root.optBoolean("ranges", false)
            val arr = root.optJSONArray("segments") ?: JSONArray()
            segments.clear()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                segments.add(Segment(o.optLong("start"), o.optLong("end"), o.optLong("done")))
            }
            if (segments.isEmpty()) {
                singleDone = partFile.length()
            } else {
                singleDone = segments.sumOf { it.done }
            }
            completedBytes.set(singleDone)
        } catch (_: Exception) {
        }
    }
}
