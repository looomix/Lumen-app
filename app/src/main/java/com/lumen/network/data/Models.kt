package com.lumen.network.data

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    DARK("深色"),
    LIGHT("浅色");

    companion object {
        fun from(name: String): ThemeMode = entries.firstOrNull { it.name == name } ?: DARK
    }
}

data class SpeedSample(val time: Long, val value: Double)

/** 隧道真实流量统计：上行=应用到网络，下行=网络回应用。 */
data class TunnelTraffic(
    val upBytes: Long = 0,
    val downBytes: Long = 0
)

data class QualitySnapshot(
    val latencyMs: Int,
    val lossPercent: Int,
    val throughputMbps: Double,
    val jitterMs: Int,
    val timestamp: Long = System.currentTimeMillis()
)

data class AppLog(
    val id: Long,
    val time: Long,
    val level: String,
    val tag: String,
    val message: String
)

/**
 * 上游 SOCKS5 配置。支持直接粘贴 socks5://user:pass@host:port，
 * 也支持 host:port 加独立账号密码两种写法。
 */

/**
 * 应用设置。WARP 全流量模式下可调的只有主题与开机自连：
 * 路由范围、DNS、MTU、分应用控制在单一数据面里没有第二种选择，代码里直接按最优值写死，
 * 不再提供「调了也不生效」的开关。
 */
data class LumenSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val autoConnect: Boolean = false,
    val warpProfile: WarpProfile? = null,
    val warpEndpoint: String = "",
    val endpointCursor: Int = 0,
    /** MASQUE 档案 JSON 原文；空表示还没注册过。 */
    val masqueProfile: String = "",
    /** 上次成功的 MASQUE 协议（h2 / h3），空表示走 auto。 */
    val masqueMode: String = "",
    /** 上次成功的 MASQUE 入口 IP。 */
    val masqueLastGood: String = ""
)

/** Cloudflare WARP 账号配置（注册接口返回），用于生成 WireGuard 配置。 */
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

    /**
     * wg-quick 文本，交给 Config.parse 使用。
     * @param endpointOverride 用候选端点替代注册返回的端点，供 [com.lumen.network.core.WarpConnector] 逐个试连
     */
    fun toWgQuick(endpointOverride: String? = null): String = buildString {
        appendLine("[Interface]")
        appendLine("PrivateKey = $privateKey")
        appendLine("Address = $addressV4/32")
        if (addressV6.isNotBlank()) appendLine("Address = $addressV6/128")
        appendLine("DNS = 1.1.1.1, 1.0.0.1")
        appendLine("MTU = 1280")
        appendLine()
        appendLine("[Peer]")
        appendLine("PublicKey = $peerPublicKey")
        appendLine("AllowedIPs = 0.0.0.0/0, ::/0")
        appendLine("Endpoint = ${endpointOverride ?: endpoint}")
        appendLine("PersistentKeepalive = 25")
    }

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
    IDLE("未连接"),
    PREPARING("正在准备"),
    CONNECTING("正在连接"),
    CONNECTED("已连接"),
    DISCONNECTING("正在断开"),
    ERROR("连接失败")
}
