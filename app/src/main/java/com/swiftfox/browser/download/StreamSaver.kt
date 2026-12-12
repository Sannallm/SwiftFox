package com.swiftfox.browser.download

import android.content.Context
import com.swiftfox.browser.data.DownloadStore
import com.swiftfox.browser.data.DownloadTask
import java.io.InputStream
import java.util.UUID

/**
 * 由内核直接给出的响应流下载（Gecko 外部响应，例如需要登录态 / 一次性签名的地址）。
 * 由于响应体只能读取一次，这类任务不支持暂停续传，但支持取消与进度通知。
 */
object StreamSaver {
    fun save(
        context: Context,
        url: String,
        name: String,
        mime: String,
        length: Long,
        body: InputStream,
        reference: String
    ) {
        val id = UUID.randomUUID().toString()
        DownloadStore.init(context)
        val task = DownloadTask(
            id = id,
            url = url,
            fileName = name,
            mimeType = mime,
            referer = reference,
            totalBytes = length,
            streamed = true
        )
        DownloadStore.add(task)
        DownloadService.enqueueStream(context, id, body)
    }
}
