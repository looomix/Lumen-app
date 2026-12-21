package com.lumen.network.data

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light"),
    MIDNIGHT("Midnight"),
    OCEAN("Ocean"),
    AURORA("Aurora"),
    SUNSET("Sunset"),
    SAKURA("Sakura"),
    NORD("Nord");

    companion object {
        fun from(name: String): ThemeMode = entries.firstOrNull { it.name == name } ?: DARK
    }
}

enum class Protocol(
    val key: String,
    val label: String,
    val detail: String
) {
    AUTO("auto", "Auto (H3 / H2 race)",
        "Dial both at once; first to answer wins. Falls back to WireGuard."),
    H3("h3", "MASQUE · HTTP/3",
        "UDP 443, lowest latency; fails when UDP is blocked."),
    H2("h2", "MASQUE · HTTP/2",
        "TCP 443, allowed by almost every network; most stable on cellular."),
    WG("wg", "WireGuard",
        "UDP 2408 inside the same engine; used when the first two fail.");

    companion object {
        fun from(key: String): Protocol = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

data class SpeedSample(val time: Long, val value: Double)


data class TunnelTraffic(
    val upBytes: Long = 0,
    val downBytes: Long = 0
)

data class QualitySnapshot(
    val latencyMs: Int,
    val lossPercent: Int,
    val throughputMbps: Double,
    val jitterMs: Int
)

data class AppLog(
    val id: Long,
    val time: Long,
    val level: String,
    val tag: String,
    val message: String
)


data class AppEntry(val packageName: String, val label: String)

data class LumenSettings(
    val language: String = "system",
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val autoConnect: Boolean = false,
    val warpProfile: WarpProfile? = null,
    val warpEndpoint: String = "",
    val endpointCursor: Int = 0,

    val masqueProfile: String = "",

    val masqueLastGood: String = "",

    val masqueLastGoodByNet: Map<String, String> = emptyMap(),

    val protocol: String = Protocol.AUTO.key,

    val splitMode: String = "off",
    val splitApps: List<String> = emptyList(),

    val dnsServer: String = "1.1.1.1,1.0.0.1",

    val masqueMtu: Int = 1280,

    val masqueRankByNet: Map<String, String> = emptyMap(),

    val probeBeforeConnect: Boolean = true,

    val disclaimerAccepted: Boolean = false
) {
    val protocolMode: Protocol get() = Protocol.from(protocol)
    fun dnsServers(): List<String> =
        dnsServer.split(',', ' ').map { it.trim() }.filter { it.isNotBlank() }
}


data class WarpProfile(
    val id: String,
    val token: String,
    val privateKey: String,
    val addressV4: String,
    val addressV6: String,
    val peerPublicKey: String,
    val endpoint: String = "engage.cloudflareclient.com:2408"
) {
    val ready: Boolean
        get() = privateKey.isNotBlank() && peerPublicKey.isNotBlank() &&
            addressV4.isNotBlank() && endpoint.isNotBlank()

    fun toJson(): String = org.json.JSONObject()
        .put("id", id)
        .put("token", token)
        .put("privateKey", privateKey)
        .put("addressV4", addressV4)
        .put("addressV6", addressV6)
        .put("peerPublicKey", peerPublicKey)
        .put("endpoint", endpoint)
        .toString()

    companion object {
        fun fromJson(raw: String): WarpProfile? = try {
            val o = org.json.JSONObject(raw)
            WarpProfile(
                id = o.optString("id"),
                token = o.optString("token"),
                privateKey = o.optString("privateKey"),
                addressV4 = o.optString("addressV4"),
                addressV6 = o.optString("addressV6"),
                peerPublicKey = o.optString("peerPublicKey"),
                endpoint = o.optString("endpoint", "engage.cloudflareclient.com:2408")
            )
        } catch (_: Exception) {
            null
        }
    }
}

enum class ConnState(val label: String) {
    IDLE("Not connected"),
    PREPARING("Preparing"),
    CONNECTING("Connecting"),
    CONNECTED("Connected"),
    ERROR("Connection failed")
}
