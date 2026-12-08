package com.lumen.network.data

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    DARK("深色"),
    LIGHT("浅色");

    companion object {
        fun from(name: String): ThemeMode = entries.firstOrNull { it.name == name } ?: DARK
    }
}

/**
 * 连接协议：默认让引擎自己竞速，也可以手动指定一条通道。
 * key 直接作为引擎 nativeStart 的 mode 传下去（engine 认 auto / h3 / h2 / wg），
 * WireGuard 也编进了同一个 Go 引擎，三条通道可同进程无缝切换。
 */
enum class Protocol(val key: String, val label: String, val detail: String) {
    AUTO("auto", "自动（H3 / H2 竞速）", "两条通道同时拨，先出首包者胜；都不通就自动切到 WireGuard"),
    H3("h3", "MASQUE · HTTP/3", "UDP 443，延迟最低；网络封 UDP 时会失败"),
    H2("h2", "MASQUE · HTTP/2", "TCP 443，几乎所有网络都放行，蜂窝下最稳"),
    WG("wg", "WireGuard", "UDP 2408，内置同一引擎；前两条都不通时用它");

    companion object {
        fun from(key: String): Protocol = entries.firstOrNull { it.key == key } ?: AUTO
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
    val jitterMs: Int
)

data class AppLog(
    val id: Long,
    val time: Long,
    val level: String,
    val tag: String,
    val message: String
)

/** 已安装应用条目，供分应用代理选择器使用。 */
data class AppEntry(val packageName: String, val label: String)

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
    /** 上次成功的 MASQUE 入口 IP（全局兜底）。 */
    val masqueLastGood: String = "",
    /** 按网络指纹记的上次成功入口，见 [SettingsStore.rememberMasqueHost]。 */
    val masqueLastGoodByNet: Map<String, String> = emptyMap(),
    /** 用户在设置页选的连接协议（默认自动竞速）。 */
    val protocol: String = Protocol.AUTO.key,
    /** 分应用代理模式：off / include（只代理选中）/ exclude（代理除选中外）。 */
    val splitMode: String = "off",
    val splitApps: List<String> = emptyList(),
    /** 隧道内 DNS：1.1.1.1,1.0.0.1 / 8.8.8.8,8.8.4.4 / 223.5.5.5,223.6.6.6。 */
    val dnsServer: String = "1.1.1.1,1.0.0.1",
    /** 上次探测到的安全 MTU（1280 起步）。 */
    val masqueMtu: Int = 1280,
    /** 按网络指纹缓存的入口测速结果（JSON 字符串）。 */
    val masqueRankByNet: Map<String, String> = emptyMap(),
    /** 连接前是否做入口测速。 */
    val probeBeforeConnect: Boolean = true
) {
    val protocolMode: Protocol get() = Protocol.from(protocol)
    fun dnsServers(): List<String> =
        dnsServer.split(',', ' ').map { it.trim() }.filter { it.isNotBlank() }
}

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
