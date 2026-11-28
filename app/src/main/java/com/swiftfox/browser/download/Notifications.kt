package com.swiftfox.browser.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.swiftfox.browser.R
import com.swiftfox.browser.data.DownloadStore
import com.swiftfox.browser.data.DownloadTask
import com.swiftfox.browser.ui.DownloadsActivity

object Notifications {
    const val CHANNEL = "swiftfox_downloads"
    const val FOREGROUND_ID = 1001

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL,
            context.getString(R.string.download_notif_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.download_notif_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun progress(context: Context, task: DownloadTask, paused: Boolean): Notification {
        val percent = task.progress
        val status = when {
            paused -> context.getString(R.string.download_paused)
            task.totalBytes > 0 -> "${percent}% · ${Storage.formatSize(task.downloadedBytes)} / ${Storage.formatSize(task.totalBytes)}"
            else -> Storage.formatSize(task.downloadedBytes)
        }
        val speed = if (!paused && task.speed > 0) " · ${Storage.formatSize(task.speed)}/s" else ""
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_swiftfox)
            .setContentTitle(task.fileName)
            .setContentText(status + speed)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, percent, task.totalBytes <= 0)
            .setContentIntent(openDownloads(context))

        val toggleAction = if (paused) {
            action(context, DownloadService.ACTION_RESUME, task.id, R.string.download_resume, 201)
        } else {
            action(context, DownloadService.ACTION_PAUSE, task.id, R.string.download_pause, 202)
        }
        builder.addAction(toggleAction)
        builder.addAction(action(context, DownloadService.ACTION_CANCEL, task.id, R.string.download_cancel, 203))
        return builder.build()
    }

    fun update(context: Context, task: DownloadTask) {
        if (!com.swiftfox.browser.Settings.downloadNotify) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        try {
            manager.notify(FOREGROUND_ID, progress(context, task, task.status == DownloadStore.STATUS_PAUSED))
        } catch (_: Exception) {
        }
    }

    fun completed(context: Context, task: DownloadTask) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_swiftfox)
            .setContentTitle(task.fileName)
            .setContentText(context.getString(R.string.download_completed))
            .setAutoCancel(true)
            .setContentIntent(openDownloads(context))
        if (task.autoInstall) {
            val intent = InstallHelper.installIntent(context, task)
            if (intent != null) {
                val pending = PendingIntent.getActivity(
                    context,
                    301,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                builder.addAction(0, context.getString(R.string.update_install), pending)
            }
        }
        try {
            manager.notify(task.id.hashCode(), builder.build())
        } catch (_: Exception) {
        }
    }

    fun failed(context: Context, task: DownloadTask, message: String?) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_swiftfox)
            .setContentTitle(task.fileName)
            .setContentText(message ?: context.getString(R.string.download_failed))
            .setAutoCancel(true)
            .setContentIntent(openDownloads(context))
        try {
            manager.notify(task.id.hashCode(), builder.build())
        } catch (_: Exception) {
        }
    }

    fun cancel(context: Context, taskId: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        try {
            manager.cancel(taskId.hashCode())
        } catch (_: Exception) {
        }
    }

    private fun openDownloads(context: Context): PendingIntent {
        val intent = Intent(context, DownloadsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            100,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun action(context: Context, action: String, id: String, titleRes: Int, code: Int): NotificationCompat.Action {
        val intent = Intent(context, DownloadService::class.java).apply {
            this.action = action
            putExtra(DownloadService.EXTRA_ID, id)
        }
        val pending = PendingIntent.getService(
            context,
            code,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Action(0, context.getString(titleRes), pending)
    }
}
