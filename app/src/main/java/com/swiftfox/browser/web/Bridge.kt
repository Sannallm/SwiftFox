package com.swiftfox.browser.web

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.gecko.util.GeckoBundle
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension

/**
 * App 与内置 WebExtension（sfbridge）之间的桥。
 *
 * GeckoView 不提供 evaluateJavascript / addJavascriptInterface，且 Android 端不支持
 * connectNative，因此使用 sendNativeMessage 双向通信：
 * - 页面事件由扩展主动上报（event）
 * - App 指令放进队列，扩展每 140ms 轮询取走（poll），执行后回报（reply）
 *
 * 注意：GeckoView 的 MessageDelegate 收发对象是 GeckoBundle（不是 JSONObject），
 * 这里做一层转换，对外仍使用 JSONObject。
 */
object Bridge {
    private const val TAG = "SFBridge"
    private const val NATIVE_APP = "swiftfox"
    private const val EXT_ID = "sfbridge@swiftfox"
    private const val EXT_URI = "resource://android/assets/extensions/sfbridge/"

    private val main = Handler(Looper.getMainLooper())
    private var seq = 0L
    private var installed = false

    @Volatile
    private var delegateSet = false
    private val pending = HashMap<Long, ((JSONObject?) -> Unit)?>()
    private val queue = ArrayDeque<JSONObject>()

    /** 页面事件（console / loginForm / blob）回调，主线程。 */
    var onEvent: ((JSONObject) -> Unit)? = null

    val ready: Boolean
        get() = installed

    fun install(runtime: GeckoRuntime) {
        if (installed) return
        installed = true
        bind(runtime, 0)
    }

    private fun bind(runtime: GeckoRuntime, attempt: Int) {
        if (delegateSet || attempt > 6) return
        try {
            runtime.webExtensionController
                .ensureBuiltIn(EXT_URI, EXT_ID)
                .accept({ ext ->
                    if (ext != null) {
                        ext.setMessageDelegate(messageDelegate, NATIVE_APP)
                        delegateSet = true
                        android.util.Log.i(TAG, "bridge ready (attempt $attempt)")
                    } else if (attempt < 6) {
                        main.postDelayed({ bind(runtime, attempt + 1) }, 1200)
                    }
                }, {
                    if (attempt < 6) main.postDelayed({ bind(runtime, attempt + 1) }, 1200)
                })
        } catch (e: Exception) {
            if (attempt < 6) main.postDelayed({ bind(runtime, attempt + 1) }, 1200)
        }
    }

    private val messageDelegate = object : WebExtension.MessageDelegate {
        override fun onMessage(
            nativeApp: String,
            message: Any,
            sender: WebExtension.MessageSender
        ): GeckoResult<Any>? {
            return handleIncoming(message)
        }
    }

    private fun handleIncoming(message: Any): GeckoResult<Any>? {
        val json = when (message) {
            is GeckoBundle -> bundleToJson(message)
            is JSONObject -> message
            else -> try {
                JSONObject(message.toString())
            } catch (_: Exception) {
                JSONObject()
            }
        }
        when (json.optString("type")) {            "poll" -> {
                val next = synchronized(queue) {
                    if (queue.isEmpty()) null else queue.removeFirst()
                }
                return wrapReply(if (next == null) null else jsonToBundle(next), message)
            }
            "event" -> {
                val callback = onEvent
                if (callback != null) main.post { callback(json) }
            }
            "reply" -> {
                val id = json.optLong("reqId", -1L)
                val callback = synchronized(pending) { pending.remove(id) }
                if (callback != null) main.post { callback(json) }
            }
        }
        return wrapReply(null, message)
    }

    private fun wrapReply(bundle: GeckoBundle?, incoming: Any): GeckoResult<Any> {
        // GeckoView 的 EventCallback 只接受 GeckoBundle，返回 JSONObject 会报
        // "Invalid event data for callback"。
        val result = GeckoResult<Any>()
        result.complete(bundle ?: GeckoBundle())
        return result
    }

    fun request(
        url: String,
        cmd: String,
        timeoutMs: Long = 9000,
        block: ((JSONObject) -> Unit)? = null,
        callback: ((JSONObject?) -> Unit)? = null
    ) {
        val payload = JSONObject().apply {
            put("cmd", cmd)
            put("url", url)
            block?.invoke(this)
        }
        val id = ++seq
        payload.put("reqId", id)
        synchronized(pending) { pending[id] = callback }
        main.postDelayed({
            val cb = synchronized(pending) { pending.remove(id) }
            cb?.invoke(null)
        }, timeoutMs)
        synchronized(queue) {
            if (queue.size < 60) queue.add(payload)
        }
    }

    private fun bundleToJson(bundle: GeckoBundle): JSONObject {
        val out = JSONObject()
        bundle.keys()?.forEach { key ->
            out.put(key, anyToJson(bundle.get(key)))
        }
        return out
    }

    private fun anyToJson(value: Any?): Any? = when (value) {
        null -> JSONObject.NULL
        is GeckoBundle -> bundleToJson(value)
        is Array<*> -> JSONArray(value.map { anyToJson(it) })
        is IntArray -> JSONArray(value.toList())
        is LongArray -> JSONArray(value.toList())
        is BooleanArray -> JSONArray(value.toList())
        else -> value
    }

    private fun jsonToBundle(json: JSONObject): GeckoBundle {
        val bundle = GeckoBundle()
        json.keys().forEach { key ->
            when (val value = json.opt(key)) {
                null, JSONObject.NULL -> {
                }
                is JSONObject -> bundle.putBundle(key, jsonToBundle(value))
                is JSONArray -> putArray(bundle, key, value)
                is Int -> bundle.putInt(key, value)
                is Long -> bundle.putLong(key, value)
                is Double -> bundle.putDouble(key, value)
                is Boolean -> bundle.putBoolean(key, value)
                else -> bundle.putString(key, value.toString())
            }
        }
        return bundle
    }

    private fun putArray(bundle: GeckoBundle, key: String, array: JSONArray) {
        if (array.length() == 0) {
            bundle.putStringArray(key, emptyArray<String>())
            return
        }
        var allObjects = true
        var allScalars = true
        for (i in 0 until array.length()) {
            when (array.opt(i)) {
                is JSONObject -> allScalars = false
                else -> allObjects = false
            }
        }
        if (allObjects) {
            val items = ArrayList<GeckoBundle>(array.length())
            for (i in 0 until array.length()) {
                items.add(jsonToBundle(array.optJSONObject(i) ?: JSONObject()))
            }
            bundle.putBundleArray(key, items.toTypedArray())
        } else if (allScalars) {
            val items = ArrayList<String>(array.length())
            for (i in 0 until array.length()) items.add(array.optString(i))
            bundle.putStringArray(key, items.toTypedArray())
        } else {
            bundle.putString(key, array.toString())
        }
    }

    fun valueInt(reply: JSONObject?): Int =
        reply?.opt("value")?.toString()?.toIntOrNull() ?: -1

    fun valueBool(reply: JSONObject?): Boolean = reply?.opt("value")?.toString() == "true"

    fun valueString(reply: JSONObject?): String? {
        val value = reply?.opt("value") ?: return null
        return if (value == JSONObject.NULL) null else value.toString()
    }

    fun valueArray(reply: JSONObject?): List<String> {
        val arr = reply?.opt("value") as? JSONArray ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) out.add(arr.optString(i))
        return out
    }
}
