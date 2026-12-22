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

object NetworkProbe {
    private val LATENCY_TARGETS = listOf(

        "https://cloudflare.com/cdn-cgi/trace",
        "https://api.ipify.org?format=text",
        "https://www.baidu.com/favicon.ico"
    )
    private const val SPEED_URL = "https://speed.cloudflare.com/__down?bytes=262144"


    private const val ROUNDS = 4
    private const val DOWN_MS = 9999

    suspend fun measure(onSample: (SpeedSample) -> Unit = {}): QualitySnapshot = withContext(Dispatchers.IO) {
        val latencies = ArrayList<Int>(ROUNDS)
        var fails = 0
        repeat(ROUNDS) {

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
        Regex("[0-9a-fA-F:.]{7,}").find(cn ?: "")?.value ?: "unknown"
    }

    @Volatile private var releaseCache: Pair<String, Long>? = null
    private const val RELEASE_CACHE_MS = 6 * 60 * 60 * 1000L

    suspend fun latestReleaseTag(repo: String): String? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        releaseCache?.let { (tag, at) ->
            if (now - at in 0..RELEASE_CACHE_MS) return@withContext tag
        }
        val raw = fetchText("https://api.github.com/repos/$repo/releases/latest", 6_000, 65_536) ?: return@withContext null
        val tag = GitHubRelease.parseLatestTag(raw) ?: return@withContext null
        releaseCache = tag to now
        tag
    }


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

