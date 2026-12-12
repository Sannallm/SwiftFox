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
            val key = "v3|$target|$text"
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
                                cache["v3|$target|${texts[idx]}"] = value
                                dirty = true
                            }
                        } else {
                            chunk.forEach { idx ->
                                val single = request(texts[idx], target)
                                if (single != null) {
                                    results[idx] = single
                                    cache["v3|$target|${texts[idx]}"] = single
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
        val bing = requestBing(text, target)
        if (bing != null) return bing
        val google = requestGoogle(text, target)
        if (google != null) return google
        return requestMyMemory(text, target)
    }

    // ---------- Bing 翻译（国内可用，自动识别源语言）----------

    private val bingLock = Any()
    private var bingKey: String? = null
    private var bingToken: String? = null
    private var bingIg: String = ""
    private var bingFetchedAt = 0L

    private fun bingTarget(target: String): String = when (target) {
        "zh" -> "zh-Hans"
        "zh-TW" -> "zh-Hant"
        else -> target
    }

    private fun fetchBingToken(): Boolean {
        val hosts = arrayOf("https://cn.bing.com/translator", "https://www.bing.com/translator")
        for (host in hosts) {
            try {
                val conn = URL(host).openConnection() as HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 7000
                conn.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                )
                if (conn.responseCode != 200) {
                    conn.disconnect()
                    android.util.Log.w("Translator", "bing token http ${conn.responseCode} @$host")
                    continue
                }
                val html = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val helper = Regex("params_AbusePreventionHelper\\s*=\\s*\\[(\\d+),\"([^\"]+)\"").find(html)
                if (helper == null) {
                    android.util.Log.w("Translator", "bing token not found @$host")
                    continue
                }
                bingKey = helper.groupValues[1]
                bingToken = helper.groupValues[2]
                bingIg = Regex("IG:\"([A-Fa-f0-9]+)\"").find(html)?.groupValues?.get(1) ?: "A1B2C3D4E5F6"
                bingFetchedAt = System.currentTimeMillis()
                return true
            } catch (_: Exception) {
            }
        }
        return false
    }

    private fun requestBing(text: String, target: String): String? {
        repeat(2) { attempt ->
            val token: String
            val key: String
            val ig: String
            synchronized(bingLock) {
                if (bingToken == null || System.currentTimeMillis() - bingFetchedAt > 8 * 60 * 1000L) {
                    fetchBingToken()
                }
                token = bingToken ?: return null
                key = bingKey ?: return null
                ig = bingIg
            }
            try {
                val body = "fromLang=auto-detect&text=" +
                    URLEncoder.encode(text.take(1200), "UTF-8") +
                    "&to=" + URLEncoder.encode(bingTarget(target), "UTF-8") +
                    "&token=" + URLEncoder.encode(token, "UTF-8") +
                    "&key=" + URLEncoder.encode(key, "UTF-8")
                val urlStr = "https://cn.bing.com/ttranslatev3?isVertical=1&IG=$ig&IID=translator.5028.1"
                val conn = URL(urlStr).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.connectTimeout = 5000
                conn.readTimeout = 8000
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                conn.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                )
                conn.setRequestProperty("Referer", "https://cn.bing.com/translator")
                conn.outputStream.use { it.write(body.toByteArray()) }
                if (conn.responseCode != 200) {
                    conn.disconnect()
                    synchronized(bingLock) { bingToken = null }
                    return@repeat
                }
                val resp = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val arr = JSONArray(resp)
                val first = arr.optJSONObject(0) ?: return@repeat
                val translations = first.optJSONArray("translations") ?: return@repeat
                val translated = translations.optJSONObject(0)?.optString("text", "") ?: ""
                if (translated.isNotBlank()) return translated
            } catch (e: Exception) {
                android.util.Log.w("Translator", "bing translate failed: ${e.message}")
                synchronized(bingLock) { bingToken = null }
            }
            if (attempt == 0) {
                synchronized(bingLock) { bingToken = null; fetchBingToken() }
            }
        }
        return null
    }

    private fun requestGoogle(text: String, target: String): String? {
        val encoded = URLEncoder.encode(text, "UTF-8")
        val urlStr = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$target&dt=t&q=$encoded"
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.connectTimeout = 3500
        conn.readTimeout = 6000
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
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    /** MyMemory 免费接口：Google 不可达时的兜底，逐行翻译。 */
    private fun requestMyMemory(text: String, target: String): String? {
        val lines = text.split("\n")
        val out = StringBuilder()
        var translatedAny = false
        for (line in lines) {
            if (line.isBlank()) {
                out.append('\n')
                continue
            }
            val source = if (line.any { it.code in 0x4E00..0x9FFF }) "zh-CN" else "en"
            val pair = "$source|" + mapTarget(target)
            val urlStr = "https://api.mymemory.translated.net/get?q=" +
                URLEncoder.encode(line.take(300), "UTF-8") +
                "&langpair=" + URLEncoder.encode(pair, "UTF-8")
            val conn = try {
                URL(urlStr).openConnection() as HttpURLConnection
            } catch (_: Exception) {
                return null
            }
            conn.connectTimeout = 7000
            conn.readTimeout = 9000
            conn.setRequestProperty("User-Agent", "SwiftFox/${com.swiftfox.browser.BuildConfig.VERSION_NAME}")
            try {
                if (conn.responseCode != 200) return null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(body)
                val status = root.optInt("responseStatus", 200)
                val data = root.optJSONObject("responseData")
                val translated = data?.optString("translatedText", "") ?: ""
                if (status != 200 || translated.isBlank()) return null
                if (translated.contains("INVALID SOURCE LANGUAGE", true) ||
                    translated.contains("INVALID TARGET LANGUAGE", true) ||
                    translated.contains("NO QUERY SPECIFIED", true) ||
                    translated.contains("QUERY LENGTH LIMIT", true)
                ) {
                    return null
                }
                out.append(translated).append('\n')
                translatedAny = true
            } catch (_: Exception) {
                return null
            } finally {
                conn.disconnect()
            }
        }
        val result = out.toString().trimEnd('\n')
        return if (translatedAny && result.isNotBlank()) result else null
    }

    private fun mapTarget(target: String): String = when (target) {
        "zh" -> "zh-CN"
        "zh-TW" -> "zh-TW"
        else -> target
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
