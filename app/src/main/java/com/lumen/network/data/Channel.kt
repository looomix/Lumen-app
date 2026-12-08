package com.lumen.network.data

import org.json.JSONObject

/**
 * 通道类型。v1.4.0 起只保留 WARP over WireGuard 这一条数据面，
 * 其余类型（MASQUE / VLESS / Trojan / VMess / SS / Hysteria2 / SOCKS5）已随订阅功能一起删除。
 */
enum class ChannelKind(val label: String, val labelEn: String) {
    WARP_WG("WARP · 智能通道", "WARP · Smart channel"),
    UNKNOWN("未知", "Unknown");

    companion object {
        fun from(name: String?): ChannelKind = entries.firstOrNull { it.name == name } ?: UNKNOWN
    }
}

/** 通道模型：现在只描述内置 WARP 通道，保留健康数据用于「上次用哪个端点」的记忆。 */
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

    val statusLabel: String
        get() = when {
            !enabled -> "已停用"
            failStreak >= 3 -> "多次失败"
            verified && latencyMs >= 0 -> "${latencyMs}ms"
            verified -> "可用"
            else -> "未验证"
        }

    val statusLabelEn: String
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
