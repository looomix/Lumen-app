package com.lumen.network.core

import com.lumen.network.data.WarpProfile

/**
 * 一个 Cloudflare WARP 入口（主机 + 端口）。
 *
 * WARP 的可用性高度依赖「哪个 anycast IP + 哪个端口」在你当前网络里没被封，
 * 所以端点必须是一个候选池，而不是写死一个域名。
 */
data class WarpEndpoint(val host: String, val port: Int) {

    val label: String get() = "$host:$port"

    fun toWgQuickString(): String = "$host:$port"
}

/**
 * WARP 端点候选池。
 *
 * 顺序即优先级：上次成功的 → 账号注册返回的 → 内置网段 × 端口交错。
 * 交错是为了让前几个候选覆盖不同端口，而不是连着试 8 个 2408。
 */
object WarpEndpoints {

    /** Cloudflare anycast 常见入口网段，不做全网段扫描，只取常用主机。 */
    private val HOSTS = listOf(
        "162.159.192.1", "162.159.192.9", "162.159.192.17", "162.159.192.33",
        "162.159.193.1", "162.159.193.5", "162.159.193.10",
        "162.159.195.1", "162.159.195.9",
        "188.114.96.1", "188.114.97.1", "188.114.98.1"
    )

    /** 2408 是官方默认；其余端口用来穿过「只封单一端口」的网络。 */
    private val PORTS = listOf(2408, 500, 1701, 4500, 443)

    fun parse(raw: String?): WarpEndpoint? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        val host = value.substringBeforeLast(':', "").trim()
        val port = value.substringAfterLast(':', "").trim().toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535) return null
        return WarpEndpoint(host, port)
    }

    /**
     * @param profile 已注册的 WARP 账号（可为空，为空时只用内置候选）
     * @param lastGood 该网络下上次成功的端点
     * @param limit 一次连接最多尝试几个端点，避免用户等太久
     */
    fun ladder(profile: WarpProfile?, lastGood: WarpEndpoint?, limit: Int = 5): List<WarpEndpoint> {
        val out = LinkedHashSet<WarpEndpoint>()
        lastGood?.let { out.add(it) }
        parse(profile?.endpoint)?.let { out.add(it) }

        val total = HOSTS.size * PORTS.size
        var i = 0
        while (out.size < limit && i < total) {
            // 主机与端口同时轮换：前 5 个候选就能覆盖 5 个端口、5 个不同主机。
            out.add(WarpEndpoint(HOSTS[i % HOSTS.size], PORTS[i % PORTS.size]))
            i++
        }
        return out.toList().take(limit)
    }
}
