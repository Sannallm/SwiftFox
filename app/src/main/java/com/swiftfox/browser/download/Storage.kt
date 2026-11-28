package com.swiftfox.browser.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.swiftfox.browser.Settings
import java.io.File
import java.net.URLDecoder
import java.util.Locale

object Storage {

    fun fileNameFrom(url: String, disposition: String?, mime: String?): String {
        disposition?.let { d ->
            val star = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(d)
            if (star != null) {
                try {
                    return sanitize(URLDecoder.decode(star.groupValues[1], "UTF-8"))
                } catch (_: Exception) {
                }
            }
            val plain = Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(d)
            if (plain != null) return sanitize(plain.groupValues[1])
        }
        val path = try {
            Uri.parse(url).lastPathSegment ?: ""
        } catch (_: Exception) {
            ""
        }
        val decoded = try {
            URLDecoder.decode(path, "UTF-8")
        } catch (_: Exception) {
            path
        }
        val name = sanitize(decoded)
        if (name.isNotBlank() && name.contains('.')) return name
        val ext = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: "bin"
        return (if (name.isBlank()) "download" else name) + "." + ext
    }

    fun mimeFromName(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    fun sanitize(name: String): String {
        var n = name.substringAfterLast('/').substringAfterLast('\\')
        n = n.replace(Regex("[\\\\:*?\"<>|\\r\\n\\t]"), "_").trim()
        if (n.isEmpty() || n == "." || n == "..") n = "download"
        if (n.length > 120) {
            val ext = n.substringAfterLast('.', "")
            val base = n.substringBeforeLast('.')
            n = base.take(100) + if (ext.isNotEmpty()) ".$ext" else ""
        }
        return n
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val kb = 1024.0
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var i = 0
        while (value >= kb && i < units.size - 1) {
            value /= kb
            i++
        }
        return if (i == 0) "${bytes} B" else String.format(Locale.US, "%.1f %s", value, units[i])
    }

    /**
     * 将临时文件发布到用户可见的下载目录：
     * Android 10+ 使用 MediaStore，Android 9 使用公共目录，若用户自定义了 SAF 目录则写入该目录。
     * @return Pair(可访问的 uri 字符串, 展示用路径)
     */
    fun publish(context: Context, temp: File, fileName: String, mime: String): Pair<String?, String> {
        val tree = Settings.downloadDir
        if (tree.isNotEmpty()) {
            try {
                val root = DocumentFile.fromTreeUri(context, Uri.parse(tree))
                if (root != null && root.canWrite()) {
                    var name = fileName
                    var index = 1
                    while (root.findFile(name) != null) {
                        name = fileName.substringBeforeLast('.') + " (" + index + ")." +
                            fileName.substringAfterLast('.', "bin")
                        index++
                    }
                    val doc = root.createFile(mime, name)
                    if (doc != null) {
                        context.contentResolver.openOutputStream(doc.uri)?.use { out ->
                            temp.inputStream().use { it.copyTo(out) }
                        }
                        temp.delete()
                        return Pair(doc.uri.toString(), doc.name ?: name)
                    }
                }
            } catch (_: Exception) {
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SwiftFox")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        temp.inputStream().use { it.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    temp.delete()
                    return Pair(uri.toString(), "Download/SwiftFox/$fileName")
                }
            } catch (_: Exception) {
            }
        }

        // Android 9 或 MediaStore 失败：公共下载目录
        try {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SwiftFox")
            if (!dir.exists()) dir.mkdirs()
            var target = File(dir, fileName)
            var index = 1
            while (target.exists()) {
                target = File(dir, fileName.substringBeforeLast('.') + " (" + index + ")." +
                    fileName.substringAfterLast('.', "bin"))
                index++
            }
            temp.copyTo(target, overwrite = true)
            temp.delete()
            return Pair(Uri.fromFile(target).toString(), target.absolutePath)
        } catch (_: Exception) {
        }

        // 最终兜底：应用私有目录
        try {
            val dir = File(context.filesDir, "downloads")
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, fileName)
            temp.copyTo(target, overwrite = true)
            temp.delete()
            return Pair(Uri.fromFile(target).toString(), target.absolutePath)
        } catch (_: Exception) {
        }
        return Pair(null, temp.absolutePath)
    }

    fun saveBytes(context: Context, name: String, mime: String, bytes: ByteArray): Pair<String?, String>? {
        val dir = File(context.cacheDir, "blob")
        if (!dir.exists()) dir.mkdirs()
        val temp = File(dir, sanitize(name))
        return try {
            temp.writeBytes(bytes)
            publish(context, temp, sanitize(name), mime)
        } catch (_: Exception) {
            null
        }
    }
}
