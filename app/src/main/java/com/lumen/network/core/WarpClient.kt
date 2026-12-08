package com.lumen.network.core

import com.lumen.network.data.Keys
import com.lumen.network.data.SettingsStore
import com.lumen.network.data.WarpProfile
import com.wireguard.config.Config
import com.wireguard.crypto.KeyPair
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Cloudflare WARP 客户端：注册免费账号 → 拿到 WireGuard 配置 → 交给
 * wireguard-go（[com.wireguard.android.backend.GoBackend]）建立全流量隧道。
 *
 * 这是"装上就能访问境外站点"的关键：不依赖用户自备服务器。
 * 注册接口与 WARP 端点均使用 Cloudflare 官方公开接口，账号为免费类型。
 */
object WarpClient {

    private const val REG = "https://api.cloudflareclient.com/v0a2158/reg"
    private const val UA = "okhttp/3.12.1"
    private const val CF_VERSION = "a-6.10-2158"
    const val DEFAULT_ENDPOINT = "engage.cloudflareclient.com:2408"

    /** 已有可用配置就复用，否则注册一个新账号并持久化。 */
    suspend fun ensureProfile(
        existing: WarpProfile?,
        store: SettingsStore,
        log: (String, String, String) -> Unit = { _, _, _ -> }
    ): WarpProfile {
        if (existing != null && existing.ready) return existing
        val profile = register(log)
        store.set(Keys.warpProfile, profile.toJson())
        return profile
    }

    fun register(log: (String, String, String) -> Unit = { _, _, _ -> }): WarpProfile {
        val pair = KeyPair()
        val body = JSONObject()
            .put("key", pair.publicKey.toBase64())
            .put("install_id", "")
            .put("fcm_token", "")
            .put("tos", "2023-01-01T00:00:00.000+00:00")
            .put("model", "PC")
            .put("type", "Android")
            .put("locale", "en_US")

        log("INFO", "WARP", "正在注册 WARP 账号…")
        val raw = http("POST", REG, body.toString(), null)
        log("INFO", "WARP", "注册响应：${raw.take(360)}")
        val res = JSONObject(raw)
        if (!res.optBoolean("success", true)) {
            throw IllegalStateException("注册被拒绝：${res.optJSONArray("errors")?.toString().orEmpty().take(160)}")
        }
        val id = res.optString("id")
        val token = res.optString("token")
        val config = res.getJSONObject("config")
        val addresses = config.getJSONObject("interface").getJSONObject("addresses")
        val v4 = firstAddress(addresses, "v4")
        val v6 = firstAddress(addresses, "v6")
        val peer = config.getJSONArray("peers").getJSONObject(0)
        val peerKey = peer.optString("public_key")
        val endpoint = peer.optJSONObject("endpoint")?.optString("host").orEmpty()
            .ifBlank { DEFAULT_ENDPOINT }

        if (v4.isBlank() || peerKey.isBlank()) {
            log("ERROR", "WARP", "配置字段缺失：addresses=$addresses peer=$peer")
            throw IllegalStateException("WARP 注册返回内容不完整")
        }

        // 免费账号默认 warp_enabled=false，需要显式开启才会走 WARP 出口。
        try {
            http("PATCH", "$REG/$id", JSONObject().put("warp_enabled", true).toString(), token)
            log("INFO", "WARP", "已启用免费 WARP 出口")
        } catch (e: Exception) {
            log("WARN", "WARP", "启用 WARP 失败，仍尝试连接：${e.message ?: e.javaClass.simpleName}")
        }

        val profile = WarpProfile(
            id = id,
            token = token,
            privateKey = pair.privateKey.toBase64(),
            addressV4 = v4,
            addressV6 = v6,
            peerPublicKey = peerKey,
            endpoint = endpoint
        )
        log("INFO", "WARP", "账号就绪 · 地址 $v4 · 端点 $endpoint")
        return profile
    }

    fun toConfig(profile: WarpProfile): Config =
        BufferedReader(profile.toWgQuick().reader()).use { Config.parse(it) }

    /** 用指定端点生成配置：同一份账号可以逐个端点试连，协议参数完全一致。 */
    fun toConfig(profile: WarpProfile, endpoint: WarpEndpoint): Config =
        BufferedReader(profile.toWgQuick(endpoint.toWgQuickString()).reader()).use { Config.parse(it) }

    /** 不同客户端/版本返回的 addresses 可能是数组，也可能是字符串，两种都接受。 */
    private fun firstAddress(obj: JSONObject, key: String): String {
        val value = obj.opt(key) ?: return ""
        return when (value) {
            is org.json.JSONArray -> value.optString(0)
            is String -> value
            else -> ""
        }
    }

    private fun http(method: String, url: String, body: String, token: String?): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 20_000
            conn.readTimeout = 25_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("CF-Client-Version", CF_VERSION)
            if (!token.isNullOrBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
            OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { s ->
                BufferedReader(InputStreamReader(s, "UTF-8")).use { it.readText() }
            }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("HTTP $code ${text.take(120)}")
            return text
        } finally {
            conn.disconnect()
        }
    }
}
