package com.swiftfox.browser.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class Bookmark(
    val id: String,
    var title: String,
    var url: String,
    val createdAt: Long = System.currentTimeMillis()
)

object Bookmarks {
    private val items = mutableListOf<Bookmark>()
    private var file: File? = null
    private var loaded = false

    @Synchronized
    fun init(context: Context) {
        if (loaded) return
        file = File(context.applicationContext.filesDir, "bookmarks.json.gz")
        load()
        loaded = true
    }

    @Synchronized
    fun all(): List<Bookmark> = items.toList()

    @Synchronized
    fun find(url: String): Bookmark? = items.firstOrNull { it.url == url }

    @Synchronized
    fun add(title: String, url: String): Bookmark {
        items.firstOrNull { it.url == url }?.let { return it }
        val bm = Bookmark(UUID.randomUUID().toString(), title.ifBlank { url }, url)
        items.add(0, bm)
        persist()
        return bm
    }

    @Synchronized
    fun remove(id: String) {
        items.removeAll { it.id == id }
        persist()
    }

    @Synchronized
    fun removeByUrl(url: String) {
        items.removeAll { it.url == url }
        persist()
    }

    @Synchronized
    fun clear() {
        items.clear()
        persist()
    }

    private fun load() {
        val f = file ?: return
        if (!f.exists()) return
        try {
            val text = GZIPInputStream(f.inputStream()).bufferedReader().use { it.readText() }
            val arr = JSONArray(text)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                items.add(
                    Bookmark(
                        o.optString("id", UUID.randomUUID().toString()),
                        o.optString("title", ""),
                        o.optString("url", ""),
                        o.optLong("created", System.currentTimeMillis())
                    )
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun persist() {
        val f = file ?: return
        try {
            val arr = JSONArray()
            items.forEach { b ->
                arr.put(JSONObject().apply {
                    put("id", b.id)
                    put("title", b.title)
                    put("url", b.url)
                    put("created", b.createdAt)
                })
            }
            GZIPOutputStream(f.outputStream()).bufferedWriter().use { it.write(arr.toString()) }
        } catch (_: Exception) {
        }
    }
}
