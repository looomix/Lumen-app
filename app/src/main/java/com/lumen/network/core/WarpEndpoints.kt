package com.lumen.network.core

import com.lumen.network.data.WarpProfile

data class WarpEndpoint(val host: String, val port: Int) {
    val label: String get() = "$host:$port"
}

object WarpEndpoints {
    // Official Cloudflare WireGuard ingress is 162.159.193.0/24 (with 162.159.192.0/24 used
    // during onboarding); 195.x and 188.114.x are long-standing community gateways.
    internal val HOSTS = listOf(
        "162.159.192.1", "162.159.192.9", "162.159.192.17", "162.159.192.33",
        "162.159.192.2", "162.159.192.3", "162.159.192.4",
        "162.159.193.1", "162.159.193.5", "162.159.193.10",
        "162.159.193.2", "162.159.193.3", "162.159.193.4",
        "162.159.195.1", "162.159.195.9",
        "188.114.96.1", "188.114.97.1", "188.114.98.1"
    )

    // 2408 is the default; 500/1701/4500 are the documented WireGuard fallbacks.
    // 443/4443/8095 are the remaining Cloudflare One destination ports, tried last.
    internal val PORTS = listOf(2408, 500, 1701, 4500, 443, 4443, 8095)

    fun parse(raw: String?): WarpEndpoint? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        val host = value.substringBeforeLast(':', "").trim()
        val port = value.substringAfterLast(':', "").trim().toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535) return null
        return WarpEndpoint(host, port)
    }

    /** Full host x port matrix (18 x 7 = 126 candidates) in latency-friendly interleaved order. */
    fun all(): List<WarpEndpoint> {
        val out = ArrayList<WarpEndpoint>(HOSTS.size * PORTS.size)
        val seen = HashSet<WarpEndpoint>()
        for (offset in PORTS.indices) {
            for (i in HOSTS.indices) {
                val ep = WarpEndpoint(HOSTS[i], PORTS[(i + offset) % PORTS.size])
                if (seen.add(ep)) out.add(ep)
            }
        }
        return out
    }

    fun ladder(profile: WarpProfile?, lastGood: WarpEndpoint?, limit: Int = 12): List<WarpEndpoint> {
        val out = LinkedHashSet<WarpEndpoint>()
        lastGood?.let { out.add(it) }
        parse(profile?.endpoint)?.let { out.add(it) }
        for (ep in all()) {
            if (out.size >= limit) break
            out.add(ep)
        }
        return out.toList().take(limit)
    }
}
