package com.lumen.network.core

import com.lumen.network.data.WarpProfile

data class WarpEndpoint(val host: String, val port: Int) {

    val label: String get() = "$host:$port"
}

object WarpEndpoints {


    private val HOSTS = listOf(
        "162.159.192.1", "162.159.192.9", "162.159.192.17", "162.159.192.33",
        "162.159.193.1", "162.159.193.5", "162.159.193.10",
        "162.159.195.1", "162.159.195.9",
        "188.114.96.1", "188.114.97.1", "188.114.98.1"
    )


    private val PORTS = listOf(2408, 500, 1701, 4500, 443)

    fun parse(raw: String?): WarpEndpoint? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        val host = value.substringBeforeLast(':', "").trim()
        val port = value.substringAfterLast(':', "").trim().toIntOrNull() ?: return null
        if (host.isEmpty() || port !in 1..65535) return null
        return WarpEndpoint(host, port)
    }

    fun ladder(profile: WarpProfile?, lastGood: WarpEndpoint?, limit: Int = 5): List<WarpEndpoint> {
        val out = LinkedHashSet<WarpEndpoint>()
        lastGood?.let { out.add(it) }
        parse(profile?.endpoint)?.let { out.add(it) }

        val total = HOSTS.size * PORTS.size
        var i = 0
        while (out.size < limit && i < total) {

            out.add(WarpEndpoint(HOSTS[i % HOSTS.size], PORTS[i % PORTS.size]))
            i++
        }
        return out.toList().take(limit)
    }
}
