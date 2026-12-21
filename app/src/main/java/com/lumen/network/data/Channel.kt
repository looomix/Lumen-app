package com.lumen.network.data

import org.json.JSONObject

enum class ChannelKind(val label: String) {
    WARP_WG("WARP · Smart channel"),
    UNKNOWN("Unknown");

    companion object {
        fun from(name: String?): ChannelKind = entries.firstOrNull { it.name == name } ?: UNKNOWN
    }
}


data class Channel(
    val id: String,
    val name: String,
    val kind: ChannelKind,
    val host: String = "",
    val port: Int = 0,
    val enabled: Boolean = true,
    val latencyMs: Int = -1,
    val verified: Boolean = false,
    val failStreak: Int = 0
) {

    /** Status text; the values are i18n keys (or a plain latency such as "42ms"). */
    val statusLabel: String
        get() = when {
            !enabled -> "Disabled"
            failStreak >= 3 -> "Repeated failures"
            verified && latencyMs >= 0 -> "${latencyMs}ms"
            verified -> "Available"
            else -> "Unverified"
        }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("kind", kind.name)
        .put("host", host)
        .put("port", port)
        .put("enabled", enabled)
        .put("latencyMs", latencyMs)
        .put("verified", verified)
        .put("failStreak", failStreak)

    companion object {
        fun fromJson(o: JSONObject): Channel? = try {
            Channel(
                id = o.getString("id"),
                name = o.optString("name"),
                kind = ChannelKind.from(o.optString("kind")),
                host = o.optString("host"),
                port = o.optInt("port"),
                enabled = o.optBoolean("enabled", true),
                latencyMs = o.optInt("latencyMs", -1),
                verified = o.optBoolean("verified", false),
                failStreak = o.optInt("failStreak", 0),
            )
        } catch (_: Exception) {
            null
        }
    }
}
