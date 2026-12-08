package com.lumen.network.core

import com.lumen.network.data.QualitySnapshot
import com.lumen.network.data.SpeedSample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.math.sqrt

/**
 * 网络探测与自检。
 * 延迟探测使用多个可达目标依次尝试（国内网络下单一远端目标容易被误判为 100% 丢包），
 * 自检项覆盖：基础网络、DNS 解析、Google 可达性、WARP 隧道。
 */
object NetworkProbe {
    private val LATENCY_TARGETS = listOf(
        // 先测 Cloudflare 自己的 trace：它和隧道同侧，测到的是「到出口」的延迟。
        // 原来把百度放第一位，隧道里访问国内站点要绕一圈，稳定显示 3–4 秒，
        // 看起来像隧道很慢，其实是测量目标选错了。
        "https://cloudflare.com/cdn-cgi/trace",
        "https://api.ipify.org?format=text",
        "https://www.baidu.com/favicon.ico"
    )
    private const val SPEED_URL = "https://speed.cloudflare.com/__down?bytes=262144"

    /** 延迟探测轮数：4 轮足够画出 Sparkline，再多只是多等。 */
    private const val ROUNDS = 4
    private const val DOWN_MS = 9999

    suspend fun measure(onSample: (SpeedSample) -> Unit = {}): QualitySnapshot = withContext(Dispatchers.IO) {
        val latencies = ArrayList<Int>(ROUNDS)
        var fails = 0
        repeat(ROUNDS) {
            // 3 个目标并行测一轮，取最快的一个作为本轮延迟。
            // 串行时只要第一个目标（cloudflare trace 有 302 跳转）慢，整轮就会被它拖到 2 秒以上；
            // 这里只关心「隧道到出口的往返」，取最小值更能反映链路本身。
            var best = -1
            if (fails < 2) {
                val results = LATENCY_TARGETS.map { target ->
                    async(Dispatchers.IO) { httpPing(target, 3_000) }
                }.awaitAll().filter { it > 0 }
                best = results.minOrNull() ?: -1
            }
            val ok = best >= 0
            fails = if (ok) 0 else fails + 1
            val ms = if (ok) best else DOWN_MS
            latencies.add(ms)
            onSample(SpeedSample(System.currentTimeMillis(), ms.toDouble()))
        }
        val valid = latencies.filter { it < 9999 }
        val latency = if (valid.isEmpty()) -1 else valid.average().toInt()
        val loss = ((latencies.size - valid.size) * 100 / latencies.size)
        val jitter = if (valid.size < 2) 0 else {
            val mean = valid.average()
            sqrt(valid.sumOf { (it - mean) * (it - mean) } / valid.size).toInt()
        }

        // 全部探测都失败时不必再下载 256KB：那条路一定是空的，只会再阻塞 8 秒。
        var throughput = 0.0
        if (valid.isNotEmpty()) try {
            val t = System.currentTimeMillis()
            val conn = URL(SPEED_URL).openConnection() as HttpsURLConnection
            conn.connectTimeout = 5_000
            conn.readTimeout = 8_000
            conn.useCaches = false
            conn.setRequestProperty("User-Agent", "Lumen/1.0 (Android)")
            conn.setRequestProperty("Connection", "close")
            val size = conn.inputStream.use { it.readBytes() }.size
            val seconds = (System.currentTimeMillis() - t).coerceAtLeast(1) / 1000.0
            throughput = size * 8.0 / 1_000_000.0 / seconds
        } catch (_: Exception) {
        }

        QualitySnapshot(latency, loss, throughput, jitter)
    }

    /** 直接对 URL 发一次 HTTPS 请求并返回状态码（0 表示连接失败），用于判断"到底能不能访问"。 */
    suspend fun httpsStatus(url: String, timeout: Int = 12_000): Int = withContext(Dispatchers.IO) {
        var conn: javax.net.ssl.HttpsURLConnection? = null
        try {
            conn = URL(url).openConnection() as javax.net.ssl.HttpsURLConnection
            conn.connectTimeout = timeout
            conn.readTimeout = timeout
            conn.requestMethod = "GET"
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "Lumen/1.1 (Android)")
            conn.setRequestProperty("Connection", "close")
            conn.responseCode
        } catch (_: Exception) {
            0
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    /** @return 该次请求的 RTT（毫秒），失败返回 -1。 */
    private fun httpPing(url: String, timeout: Int): Int {
        var conn: HttpsURLConnection? = null
        val t = System.currentTimeMillis()
        return try {
            conn = URL(url).openConnection() as HttpsURLConnection
            conn.connectTimeout = timeout
            conn.readTimeout = timeout
            conn.requestMethod = "GET"
            conn.useCaches = false
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Range", "bytes=0-0")
            conn.setRequestProperty("User-Agent", "Lumen/1.0 (Android)")
            conn.setRequestProperty("Connection", "close")
            conn.inputStream.use { it.read() }
            (System.currentTimeMillis() - t).toInt()
        } catch (_: Exception) {
            -1
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    /** 出口 IP：依次尝试多个服务，避免单一站点不可达时显示"未知"。 */
    suspend fun publicIp(): String = withContext(Dispatchers.IO) {
        val direct = fetchText("https://api.ipify.org?format=text", 5_000)
        if (direct != null && looksLikeIp(direct)) return@withContext direct.trim()

        val trace = fetchText("https://cloudflare.com/cdn-cgi/trace", 5_000)
        trace?.lineSequence()
            ?.firstOrNull { it.startsWith("ip=") }
            ?.removePrefix("ip=")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { return@withContext it }

        val cn = fetchText("https://myip.ipip.net", 5_000)
        Regex("[0-9a-fA-F:.]{7,}").find(cn ?: "")?.value ?: "未知"
    }

    /**
     * 读取 GitHub 最新 release 的 tag（v1.4.x）。失败返回 null。
     * 只取 8KB，避免把整个 release JSON（含所有资产描述）读进来。
     */
    suspend fun latestReleaseTag(repo: String): String? = withContext(Dispatchers.IO) {
        val raw = fetchText("https://api.github.com/repos/$repo/releases/latest", 6_000, 8_192) ?: return@withContext null
        Regex("\"tag_name\"\\s*:\\s*\"([^\"]+)\"").find(raw)?.groupValues?.getOrNull(1)
    }

    /** 系统 DNS 解析测试。 */
    suspend fun systemDnsTest(host: String = "www.baidu.com"): String? = withContext(Dispatchers.IO) {
        try {
            InetAddress.getAllByName(host).firstOrNull()?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchText(url: String, timeout: Int, maxChars: Int = 512): String? {
        var conn: HttpsURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpsURLConnection
            conn.connectTimeout = timeout
            conn.readTimeout = timeout
            conn.useCaches = false
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Lumen/1.0 (Android)")
            conn.setRequestProperty("Connection", "close")
            conn.inputStream.bufferedReader().use { it.readText().take(maxChars) }
        } catch (_: Exception) {
            null
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun looksLikeIp(value: String): Boolean {
        val v = value.trim()
        return v.isNotEmpty() && v.length <= 45 && v.all { it.isDigit() || it == '.' || it == ':' || it.lowercaseChar() in 'a'..'f' }
    }

}

