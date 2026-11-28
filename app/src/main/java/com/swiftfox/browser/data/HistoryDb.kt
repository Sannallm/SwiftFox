package com.swiftfox.browser.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class HistoryEntry(val id: Long, val title: String, val url: String, val visitedAt: Long)

object HistoryDb {
    private var helper: Helper? = null

    fun init(context: Context) {
        if (helper == null) helper = Helper(context.applicationContext)
    }

    fun add(title: String, url: String) {
        if (!url.startsWith("http")) return
        val db = helper?.writableDatabase ?: return
        try {
            val values = ContentValues().apply {
                put("title", title.take(300))
                put("url", url.take(2000))
                put("visited", System.currentTimeMillis())
            }
            db.insert("history", null, values)
            db.delete("history", "id NOT IN (SELECT id FROM history ORDER BY visited DESC LIMIT 2000)", null)
        } catch (_: Exception) {
        }
    }

    fun recent(limit: Int = 1000): List<HistoryEntry> {
        val db = helper?.readableDatabase ?: return emptyList()
        val list = mutableListOf<HistoryEntry>()
        try {
            db.rawQuery("SELECT id, title, url, visited FROM history ORDER BY visited DESC LIMIT $limit", null).use { c ->
                while (c.moveToNext()) {
                    list.add(HistoryEntry(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getLong(3)))
                }
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun delete(id: Long) {
        try {
            helper?.writableDatabase?.delete("history", "id=?", arrayOf(id.toString()))
        } catch (_: Exception) {
        }
    }

    fun clear() {
        try {
            helper?.writableDatabase?.delete("history", null, null)
        } catch (_: Exception) {
        }
    }

    private class Helper(context: Context) : SQLiteOpenHelper(context, "swiftfox_history.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE history (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT, url TEXT, visited INTEGER)")
            db.execSQL("CREATE INDEX idx_visited ON history(visited)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    }
}
