package com.swiftfox.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 轻量网页翻译引擎：按需分批请求、内存 + 磁盘双层缓存、
 * 并发翻译，失败时静默回退到原文，不阻塞页面渲染。
 */
object Translator {
    private val cache = ConcurrentHashMap<String, String>()
    private val pool = Executors.newFixedThreadPool(6)
    private val main = Handler(Looper.getMainLooper())
    private var cacheFile: File? = null
    private var dirty = false
    private var lastSave = 0L

    fun init(context: Context) {
        if (cacheFile != null) return
        cacheFile = File(context.applicationContext.filesDir, "translate_cache.json")
        try {
            val f = cacheFile ?: return
            if (!f.exists()) return
            val root = JSONObject(f.readText())
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                cache[k] = root.optString(k)
            }
        } catch (_: Exception) {
        }
    }

    fun translate(texts: List<String>, target: String, callback: (List<String>?) -> Unit) {
        if (texts.isEmpty()) {
            main.post { callback(emptyList()) }
            return
        }
        val results = arrayOfNulls<String>(texts.size)
        val pending = mutableListOf<Int>()
        texts.forEachIndexed { index, text ->
            val key = "$target|$text"
            val hit = cache[key]
            if (hit != null) results[index] = hit else pending.add(index)
        }

        val chunks = mutableListOf<List<Int>>()
        var current = mutableListOf<Int>()
        var length = 0
        pending.forEach { idx ->
            val len = texts[idx].length + 1
            if (current.isNotEmpty() && length + len > 1400) {
                chunks.add(current)
                current = mutableListOf()
                length = 0
            }
            current.add(idx)
            length += len
        }
        if (current.isNotEmpty()) chunks.add(current)

        if (chunks.isEmpty()) {
            main.post { callback(results.map { it ?: "" }) }
            return
        }

        val latch = CountDownLatch(chunks.size)
        chunks.forEach { chunk ->
            pool.execute {
                try {
                    val joined = chunk.joinToString("\n") { texts[it] }
                    val translated = request(joined, target)
                    if (translated != null) {
                        val lines = translated.split("\n")
                        if (lines.size == chunk.size) {
                            chunk.forEachIndexed { i, idx ->
                                val value = lines[i].trim()
                                results[idx] = value
                                cache["$target|${texts[idx]}"] = value
                                dirty = true
                            }
                        } else {
                            chunk.forEach { idx ->
                                val single = request(texts[idx], target)
                                if (single != null) {
                                    results[idx] = single
                                    cache["$target|${texts[idx]}"] = single
                                    dirty = true
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    latch.countDown()
                }
            }
        }
        pool.execute {
            latch.await(45, TimeUnit.SECONDS)
            saveIfNeeded()
            main.post {
                val any = results.any { !it.isNullOrBlank() }
                callback(if (any) results.map { it ?: "" } else null)
            }
        }
    }

    private fun request(text: String, target: String): String? {
        if (text.isBlank()) return text
        val encoded = URLEncoder.encode(text, "UTF-8")
        val urlStr = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$target&dt=t&q=$encoded"
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.connectTimeout = 9000
        conn.readTimeout = 12000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
        conn.setRequestProperty("Accept", "application/json,text/plain,*/*")
        return try {
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONArray(body)
            val segments = root.optJSONArray(0) ?: return null
            val sb = StringBuilder()
            for (i in 0 until segments.length()) {
                val seg = segments.optJSONArray(i) ?: continue
                sb.append(seg.optString(0))
            }
            val out = sb.toString()
            if (out.isBlank()) null else out
        } finally {
            conn.disconnect()
        }
    }

    private fun saveIfNeeded() {
        val now = System.currentTimeMillis()
        if (!dirty || now - lastSave < 15000) return
        lastSave = now
        dirty = false
        try {
            val root = JSONObject()
            var count = 0
            for ((k, v) in cache.entries) {
                if (count++ > 4000) break
                root.put(k, v)
            }
            cacheFile?.writeText(root.toString())
        } catch (_: Exception) {
        }
    }

    fun clearCache() {
        cache.clear()
        try {
            cacheFile?.delete()
        } catch (_: Exception) {
        }
    }
}
