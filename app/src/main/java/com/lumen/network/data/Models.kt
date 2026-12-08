package com.lumen.network.data

enum class ThemeMode(val label: String, val labelEn: String) {
    SYSTEM("跟随系统", "System"),
    DARK("深色", "Dark"),
    LIGHT("浅色", "Light");

    companion object {
        fun from(name: String): ThemeMode = entries.firstOrNull { it.name == name } ?: DARK
    }
}

/**
 * 连接协议：默认让引擎自己竞速，也可以手动指定一条通道。
 * key 直接作为引擎 nativeStart 的 mode 传下去（engine 认 auto / h3 / h2 / wg），
 * WireGuard 也编进了同一个 Go 引擎，三条通道可同进程无缝切换。
 */
enum class Protocol(
    val key: String,
    val label: String,
    val labelEn: String,
    val detail: String,
    val detailEn: String
) {
    AUTO("auto", "自动（H3 / H2 竞速）", "Auto (H3 / H2 race)",
        "两条通道同时拨，先出首包者胜；都不通就自动切到 WireGuard",
        "Dial both at once; first to answer wins. Falls back to WireGuard."),
    H3("h3", "MASQUE · HTTP/3", "MASQUE · HTTP/3",
        "UDP 443，延迟最低；网络封 UDP 时会失败",
        "UDP 443, lowest latency; fails when UDP is blocked."),
    H2("h2", "MASQUE · HTTP/2", "MASQUE · HTTP/2",
        "TCP 443，几乎所有网络都放行，蜂窝下最稳",
        "TCP 443, allowed by almost every network; most stable on cellular."),
    WG("wg", "WireGuard", "WireGuard",
        "UDP 2408，内置同一引擎；前两条都不通时用它",
        "UDP 2408 inside the same engine; used when the first two fail.");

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
 * 应用设置。
 *
 * 数据面固定为「Cloudflare WARP 全流量」，可调的是主题、开机自连、连接协议，
 * 以及 1.5.0 起的出口策略：连接前测速、DNS 服务器、分应用代理。
 * MTU 不交给用户：由引擎在握手时实测，之后只读展示。
 */
data class LumenSettings(
    val language: String = "system",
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
    val probeBeforeConnect: Boolean = true,
    /** 是否已确认首次启动的免责声明。 */
    val disclaimerAccepted: Boolean = false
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

enum class ConnState(val label: String, val labelEn: String) {
    IDLE("未连接", "Not connected"),
    PREPARING("正在准备", "Preparing"),
    CONNECTING("正在连接", "Connecting"),
    CONNECTED("已连接", "Connected"),
    ERROR("连接失败", "Connection failed")
}
