package com.swiftfox.browser

import android.app.Activity
import android.content.Intent
import android.net.Uri
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.swiftfox.browser.data.DownloadStore
import com.swiftfox.browser.data.DownloadTask
import com.swiftfox.browser.download.DownloadService
import com.swiftfox.browser.download.Storage
import com.swiftfox.browser.ui.toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class UpdateInfo(
    val version: String,
    val notes: String,
    val apkUrl: String?,
    val releaseUrl: String
)

object UpdateChecker {

    fun maybeAutoCheck(activity: Activity) {
        if (!Settings.autoCheckUpdate) return
        val now = System.currentTimeMillis()
        if (now - Settings.lastUpdateCheck < 24 * 60 * 60 * 1000L) return
        Settings.lastUpdateCheck = now
        check(activity, silent = true) { info ->
            if (info != null && isNewer(info.version, BuildConfig.VERSION_NAME)) {
                Settings.lastSeenVersion = info.version
                showDialog(activity, info)
            }
        }
    }

    fun check(activity: Activity, silent: Boolean, onResult: (UpdateInfo?) -> Unit) {
        Thread {
            val info = try {
                fetch()
            } catch (_: Exception) {
                null
            }
            activity.runOnUiThread {
                if (activity.isFinishing) return@runOnUiThread
                if (info == null) {
                    if (!silent) activity.toast(activity.getString(R.string.update_failed))
                }
                onResult(info)
            }
        }.start()
    }

    fun showDialog(activity: Activity, info: UpdateInfo) {
        val message = buildString {
            append(info.notes.ifBlank { activity.getString(R.string.update_no_notes) })
            append("\n\n")
            append(activity.getString(R.string.settings_version))
            append(": ")
            append(BuildConfig.VERSION_NAME)
            append("  →  ")
            append(info.version)
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.update_new_version, info.version))
            .setMessage(message)
            .setNegativeButton(R.string.update_later, null)
            .setPositiveButton(R.string.update_now) { _, _ ->
                if (info.apkUrl != null) {
                    download(activity, info)
                } else {
                    try {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.releaseUrl)))
                    } catch (_: Exception) {
                    }
                }
            }
            .show()
    }

    private fun download(activity: Activity, info: UpdateInfo) {
        val url = info.apkUrl ?: return
        val name = Storage.fileNameFrom(url, null, "application/vnd.android.package-archive")
        val task = DownloadTask(
            UUID.randomUUID().toString(),
            url,
            if (name.endsWith(".apk")) name else "SwiftFox-${info.version}.apk",
            "application/vnd.android.package-archive",
            autoInstall = true
        )
        DownloadStore.init(activity)
        DownloadStore.add(task)
        DownloadService.enqueue(activity, task.id)
        activity.toast(activity.getString(R.string.update_downloading))
    }

    private fun fetch(): UpdateInfo? {
        val api = "https://api.github.com/repos/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/releases/latest"
        val conn = URL(api).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 10000
        conn.setRequestProperty("User-Agent", "SwiftFox/${BuildConfig.VERSION_NAME}")
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        if (conn.responseCode == 404) {
            return UpdateInfo(
                "0.0.0",
                "",
                null,
                "https://github.com/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}"
            )
        }
        if (conn.responseCode != 200) return null
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        val o = JSONObject(text)
        val tag = o.optString("tag_name", "").trim().removePrefix("v").removePrefix("V")
        val body = o.optString("body", "")
        val html = o.optString("html_url", "https://github.com/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}")
        var apk: String? = null
        o.optJSONArray("assets")?.let { arr ->
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                val name = a.optString("name", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apk = a.optString("browser_download_url", null)
                    break
                }
            }
        }
        return UpdateInfo(tag.ifBlank { "0.0.0" }, highlights(body), apk, html)
    }

    private fun highlights(body: String): String {
        if (body.isBlank()) return ""
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val bullets = lines.filter {
            it.startsWith("- ") || it.startsWith("* ") || it.startsWith("• ") || it.matches(Regex("^\\d+[.)]\\s+.*"))
        }.map {
            it.removePrefix("- ").removePrefix("* ").removePrefix("• ").trim()
        }
        if (bullets.isNotEmpty()) return bullets.take(8).joinToString("\n") { "•  $it" }
        return body.take(400)
    }

    fun isNewer(remote: String, local: String): Boolean {
        val a = remote.split('.').map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val b = local.split('.').map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrNull(i) ?: 0
            val y = b.getOrNull(i) ?: 0
            if (x != y) return x > y
        }
        return false
    }
}
