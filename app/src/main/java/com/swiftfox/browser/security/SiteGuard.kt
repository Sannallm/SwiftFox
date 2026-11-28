package com.swiftfox.browser.security

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class Brand(
    val name: String,
    val nameEn: String,
    val tokens: List<String>,
    val domains: List<String>
)

data class Risk(
    val level: Int,
    val host: String,
    val brand: Brand?,
    val officialUrl: String?,
    val reason: String
) {
    companion object {
        const val SAFE = 0
        const val MEDIUM = 1
        const val HIGH = 2
    }
}

/**
 * OzerBrowser S2 安全引擎：
 * 基于内置/在线更新的官网品牌库，对域名进行品牌仿冒、拼写克隆、同形异义、
 * 官方域名前缀伪装、可疑顶级域与钓鱼关键词检测。全部在本地完成，零额外流量。
 */
object SiteGuard {
    private const val UPDATE_URL = "https://raw.githubusercontent.com/Sannallm/SwiftFox/main/security/official_sites.json"

    private var brands: List<Brand> = emptyList()
    private var trusted: Set<String> = emptySet()
    private var riskyTlds: Set<String> = emptySet()
    private var version = 0
    private var loaded = false
    private var context: Context? = null

    private val assessed = HashMap<String, Risk>()
    private val allowedHosts = HashSet<String>()
    private val lastSyncAttempt = longArrayOf(0L)

    private val phishWords = listOf(
        "login", "logon", "signin", "sign-in", "verify", "verification", "secure", "security",
        "account", "update", "download", "official", "support", "auth", "password", "wallet",
        "payment", "service", "help", "center", "app", "client", "setup", "install", "recovery",
        "unlock", "confirm", "portal", "manage"
    )

    private val secondLevelSuffixes = setOf(
        "com.cn", "net.cn", "org.cn", "gov.cn", "edu.cn", "ac.cn",
        "co.uk", "org.uk", "ac.uk", "com.au", "net.au", "co.jp", "co.kr",
        "com.tw", "com.hk", "com.sg", "com.br", "com.mx"
    )

    @Synchronized
    fun init(ctx: Context) {
        if (loaded) return
        context = ctx.applicationContext
        load(ctx)
    }

    private fun load(ctx: Context) {
        val update = File(ctx.filesDir, "s2_sites.json")
        try {
            if (update.exists()) {
                parse(JSONObject(update.readText()))
            } else {
                parse(JSONObject(ctx.assets.open("official_sites.json").bufferedReader().use { it.readText() }))
            }
        } catch (_: Exception) {
            try {
                parse(JSONObject(ctx.assets.open("official_sites.json").bufferedReader().use { it.readText() }))
            } catch (_: Exception) {
            }
        }
        loaded = true
    }

    private fun parse(root: JSONObject) {
        val v = root.optInt("version", 1)
        if (v < version) return
        version = v
        val b = mutableListOf<Brand>()
        root.optJSONArray("brands")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val domains = mutableListOf<String>()
                o.optJSONArray("domains")?.let { d ->
                    for (j in 0 until d.length()) domains.add(d.optString(j).lowercase(Locale.ROOT))
                }
                val tokens = mutableListOf<String>()
                o.optJSONArray("tokens")?.let { t ->
                    for (j in 0 until t.length()) tokens.add(t.optString(j).lowercase(Locale.ROOT))
                }
                if (domains.isNotEmpty() && tokens.isNotEmpty()) {
                    b.add(
                        Brand(
                            o.optString("name", domains[0]),
                            o.optString("name_en", o.optString("name", domains[0])),
                            tokens,
                            domains
                        )
                    )
                }
            }
        }
        val tr = HashSet<String>()
        root.optJSONArray("trusted_domains")?.let { arr ->
            for (i in 0 until arr.length()) tr.add(arr.optString(i).lowercase(Locale.ROOT))
        }
        val tlds = HashSet<String>()
        root.optJSONArray("risky_tlds")?.let { arr ->
            for (i in 0 until arr.length()) tlds.add(arr.optString(i).lowercase(Locale.ROOT))
        }
        brands = b
        trusted = tr
        riskyTlds = tlds
    }

    fun assess(url: String): Risk {
        val host = hostOf(url)?.lowercase(Locale.ROOT) ?: return safe("")
        if (host.isEmpty()) return safe(host)
        if (allowedHosts.contains(host)) return safe(host)
        val h = stripWww(host)
        if (h.isEmpty() || h == "localhost") return safe(host)

        if (trusted.any { h == it || h.endsWith(".$it") }) return safe(host)

        // 官方域名（含子域名）直接放行
        for (brand in brands) {
            for (domain in brand.domains) {
                val d = stripWww(domain)
                if (h == d || h.endsWith(".$d")) return safe(host)
            }
        }

        // 官方域名作为前缀的伪装，如 qq.com.evil.cn
        for (brand in brands) {
            for (domain in brand.domains) {
                val d = stripWww(domain)
                if (h.startsWith("$d.")) {
                    return risk(Risk.HIGH, host, brand, "brand")
                }
            }
        }

        val isIp = h.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) || h.contains(":")
        val phishWord = phishWords.any { h.contains(it) }
        var score = 0
        var matched: Brand? = null
        var reason = ""

        if (isIp) {
            score += 1
        }

        for (brand in brands) {
            val longHit = brand.tokens.any { it.length >= 4 && containsToken(h, it) }
            val shortHit = brand.tokens.any { it.length < 4 && containsToken(h, it) }
            if (longHit || (shortHit && phishWord)) {
                score += 2
                matched = brand
                reason = "brand"
            }
        }

        val reg = registrable(h)
        for (brand in brands) {
            for (domain in brand.domains) {
                val dReg = registrable(stripWww(domain))
                if (dReg.length <= 7) continue
                val dist = levenshtein(reg, dReg)
                if (dist in 1..2) {
                    score += if (dist == 1) 3 else 2
                    if (matched == null) {
                        matched = brand
                        reason = if (dist == 1) "typo" else "brand"
                    }
                }
                val nReg = homoglyph(reg)
                val nDom = homoglyph(dReg)
                if (nReg != reg && levenshtein(nReg, nDom) <= 1) {
                    score += 2
                    if (matched == null) {
                        matched = brand
                        reason = "typo"
                    }
                }
            }
        }

        if (h.contains("xn--")) score += 1
        if (riskyTlds.contains(tld(h))) score += 1
        if (phishWord) score += 1

        val level = when {
            score >= 3 -> Risk.HIGH
            score == 2 -> Risk.MEDIUM
            else -> Risk.SAFE
        }
        val r = if (level == Risk.SAFE) safe(host) else risk(level, host, matched, reason)
        remember(r)
        return r
    }

    fun confirmByPage(host: String, hasPasswordForm: Boolean, hasDownload: Boolean): Risk? {
        val base = assessed[host] ?: return null
        if (base.level != Risk.MEDIUM) return null
        if (hasPasswordForm || hasDownload) {
            val upgraded = base.copy(level = Risk.HIGH, reason = if (base.reason.isEmpty()) "brand" else base.reason)
            remember(upgraded)
            return upgraded
        }
        return null
    }

    fun allow(host: String) {
        allowedHosts.add(host)
    }

    fun isAllowed(host: String): Boolean = allowedHosts.contains(host)

    fun brandName(brand: Brand?, english: Boolean): String {
        if (brand == null) return ""
        return if (english) brand.nameEn.ifBlank { brand.name } else brand.name
    }

    fun syncIfNeeded(ctx: Context) {
        val now = System.currentTimeMillis()
        if (now - lastSyncAttempt[0] < 6 * 60 * 60 * 1000L) return
        lastSyncAttempt[0] = now
        Thread {
            try {
                val conn = URL(UPDATE_URL).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.setRequestProperty("User-Agent", "SwiftFox/1.0")
                if (conn.responseCode != 200) return@Thread
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(text)
                if (root.optInt("version", 0) > version) {
                    File(ctx.filesDir, "s2_sites.json").writeText(text)
                    synchronized(this) {
                        parse(root)
                    }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun remember(risk: Risk) {
        if (assessed.size > 400) assessed.clear()
        assessed[risk.host] = risk
    }

    private fun safe(host: String) = Risk(Risk.SAFE, host, null, null, "")

    private fun risk(level: Int, host: String, brand: Brand?, reason: String): Risk {
        val official = brand?.domains?.firstOrNull()?.let { "https://$it" }
        return Risk(level, host, brand, official, reason)
    }

    private fun hostOf(url: String): String? {
        return try {
            val uri = android.net.Uri.parse(url)
            uri.host
        } catch (_: Exception) {
            null
        }
    }

    private fun stripWww(host: String): String =
        if (host.startsWith("www.")) host.substring(4) else host

    private fun tld(host: String): String {
        val parts = host.split('.')
        return if (parts.size >= 2) {
            val last2 = parts.takeLast(2).joinToString(".")
            if (secondLevelSuffixes.contains(last2)) parts.last() else parts.last()
        } else host
    }

    private fun registrable(host: String): String {
        val parts = host.split('.')
        if (parts.size <= 2) return host
        val last2 = parts.takeLast(2).joinToString(".")
        return if (secondLevelSuffixes.contains(last2)) parts.takeLast(3).joinToString(".") else last2
    }

    private fun containsToken(host: String, token: String): Boolean {
        val t = token.lowercase(Locale.ROOT)
        if (t.contains(".")) return host == t || host.endsWith(".$t")
        val segments = host.split('.', '-', '_')
        if (segments.any { it == t }) return true
        if (t.length >= 6 && segments.any { it.startsWith(t) }) return true
        if (t.length >= 7 && segments.any { it.endsWith(t) }) return true
        return false
    }

    private fun homoglyph(input: String): String {
        return input
            .replace("0", "o")
            .replace("1", "l")
            .replace("3", "e")
            .replace("4", "a")
            .replace("5", "s")
            .replace("7", "t")
            .replace("rn", "m")
            .replace("vv", "w")
            .replace("@", "a")
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            System.arraycopy(cur, 0, prev, 0, cur.size)
        }
        return prev[b.length]
    }
}
