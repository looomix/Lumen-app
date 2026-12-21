package com.lumen.network.core

import com.lumen.network.data.Keys
import com.lumen.network.ui.i18n.I18n
import com.lumen.network.data.SettingsStore
import com.lumen.network.data.WarpProfile
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object WarpClient {

    private const val REG = "https://api.cloudflareclient.com/v0a2158/reg"
    private const val UA = "okhttp/3.12.1"
    private const val CF_VERSION = "a-6.10-2158"
    const val DEFAULT_ENDPOINT = "engage.cloudflareclient.com:2408"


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

        
        val pair = GoEngine.keyPair() ?: throw IllegalStateException(I18n.tr("Cannot generate WireGuard key pair"))
        val body = JSONObject()
            .put("key", pair.second)
            .put("install_id", "")
            .put("fcm_token", "")
            .put("tos", "2023-01-01T00:00:00.000+00:00")
            .put("model", "PC")
            .put("type", "Android")
            .put("locale", "en_US")

        log("INFO", "WARP", "Registering WARP account…")
        val raw = http("POST", REG, body.toString(), null)
        val res = JSONObject(raw)
        if (!res.optBoolean("success", true)) {
            throw IllegalStateException(I18n.trf("Registration rejected: %s", res.optJSONArray("errors")?.toString().orEmpty().take(160)))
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
            log("ERROR", "WARP", "Missing config fields: addresses=$addresses peer=$peer")
            throw IllegalStateException(I18n.tr("Incomplete response from WARP registration"))
        }


        try {
            http("PATCH", "$REG/$id", JSONObject().put("warp_enabled", true).toString(), token)
            log("INFO", "WARP", "Free WARP egress enabled")
        } catch (e: Exception) {
            log("WARN", "WARP", "Enabling WARP failed, still trying to connect: ${e.message ?: e.javaClass.simpleName}")
        }

        val profile = WarpProfile(
            id = id,
            token = token,
            privateKey = pair.first,
            addressV4 = v4,
            addressV6 = v6,
            peerPublicKey = peerKey,
            endpoint = endpoint
        )
        log("INFO", "WARP", "Account ready · address $v4 · endpoint $endpoint")
        return profile
    }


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
