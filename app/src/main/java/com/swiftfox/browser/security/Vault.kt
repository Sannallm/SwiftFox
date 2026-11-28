package com.swiftfox.browser.security

import android.content.Context
import android.provider.Settings as AndroidSettings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class PasswordEntry(
    val id: String,
    var domain: String,
    var username: String,
    var password: String,
    var updatedAt: Long
)

/**
 * 本地密码簿：AES-256-GCM（Android Keystore 硬件保护密钥）+ GZIP 压缩，
 * 封装为 SwiftFox 自有的 .ozer 加密容器。密钥不可导出，且通过设备 ID 绑定，
 * 文件离开本机或换机后无法解密。
 */
object Vault {
    private const val KEY_ALIAS = "swiftfox_vault_key_v1"
    private const val MAGIC = "OZER"
    private const val VERSION: Byte = 1
    private const val AAD_PREFIX = "SwiftFoxVault|"

    private val entries = mutableListOf<PasswordEntry>()
    private var file: File? = null
    private var loaded = false
    private var context: Context? = null
    private var lastError: String? = null

    @Synchronized
    fun init(ctx: Context) {
        if (loaded) return
        context = ctx.applicationContext
        file = File(ctx.filesDir, "vault.ozer")
        load()
        loaded = true
    }

    @Synchronized
    fun all(): List<PasswordEntry> = entries.toList()

    @Synchronized
    fun find(domain: String): PasswordEntry? {
        val d = normalize(domain)
        return entries.firstOrNull { it.domain == d }
    }

    @Synchronized
    fun find(domain: String, username: String): PasswordEntry? {
        val d = normalize(domain)
        return entries.firstOrNull { it.domain == d && it.username == username }
    }

    @Synchronized
    fun save(domain: String, username: String, password: String): PasswordEntry {
        val d = normalize(domain)
        val existing = entries.firstOrNull { it.domain == d && it.username == username }
        val entry = if (existing != null) {
            existing.password = password
            existing.updatedAt = System.currentTimeMillis()
            existing
        } else {
            PasswordEntry(UUID.randomUUID().toString(), d, username, password, System.currentTimeMillis())
                .also { entries.add(0, it) }
        }
        persist()
        return entry
    }

    @Synchronized
    fun delete(id: String) {
        entries.removeAll { it.id == id }
        persist()
    }

    @Synchronized
    fun clear() {
        entries.clear()
        persist()
    }

    fun normalize(domain: String): String {
        var d = domain.trim().lowercase(Locale.ROOT)
        if (d.startsWith("www.")) d = d.substring(4)
        val colon = d.indexOf(':')
        if (colon > 0) d = d.substring(0, colon)
        if (d.contains("/")) d = d.substring(0, d.indexOf('/'))
        return d
    }

    fun error(): String? = lastError

    private fun load() {
        val f = file ?: return
        if (!f.exists()) return
        try {
            val bytes = f.readBytes()
            if (bytes.size < 10) return
            if (String(bytes, 0, 4) != MAGIC) return
            val version = bytes[4]
            if (version.toInt() != VERSION.toInt()) return
            val ivLen = bytes[5].toInt() and 0xff
            if (bytes.size < 6 + ivLen) return
            val iv = bytes.copyOfRange(6, 6 + ivLen)
            val cipherText = bytes.copyOfRange(6 + ivLen, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            cipher.updateAAD(aad())
            val plain = cipher.doFinal(cipherText)
            val json = GZIPInputStream(ByteArrayInputStream(plain)).bufferedReader().use { it.readText() }
            val arr = JSONArray(json)
            entries.clear()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                entries.add(
                    PasswordEntry(
                        o.optString("id", UUID.randomUUID().toString()),
                        o.optString("domain", ""),
                        o.optString("username", ""),
                        o.optString("password", ""),
                        o.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
            }
            lastError = null
        } catch (e: Exception) {
            lastError = e.message
        }
    }

    private fun persist() {
        val f = file ?: return
        try {
            val arr = JSONArray()
            entries.forEach { e ->
                arr.put(JSONObject().apply {
                    put("id", e.id)
                    put("domain", e.domain)
                    put("username", e.username)
                    put("password", e.password)
                    put("updatedAt", e.updatedAt)
                })
            }
            val raw = ByteArrayOutputStream()
            GZIPOutputStream(raw).bufferedWriter().use { it.write(arr.toString()) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            cipher.updateAAD(aad())
            val encrypted = cipher.doFinal(raw.toByteArray())
            val iv = cipher.iv
            val out = ByteArrayOutputStream()
            out.write(MAGIC.toByteArray())
            out.write(VERSION.toInt())
            out.write(iv.size)
            out.write(iv)
            out.write(encrypted)
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeBytes(out.toByteArray())
            if (f.exists()) f.delete()
            tmp.renameTo(f)
            lastError = null
        } catch (e: Exception) {
            lastError = e.message
        }
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias(KEY_ALIAS)) {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generator.generateKey()
        }
        return ks.getKey(KEY_ALIAS, null) as SecretKey
    }

    private fun aad(): ByteArray {
        val ctx = context
        val deviceId = try {
            AndroidSettings.Secure.getString(ctx?.contentResolver, AndroidSettings.Secure.ANDROID_ID) ?: ""
        } catch (_: Exception) {
            ""
        }
        return (AAD_PREFIX + (ctx?.packageName ?: "") + "|" + deviceId).toByteArray()
    }
}
