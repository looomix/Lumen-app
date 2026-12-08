package com.lumen.network.core

import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.net.DatagramSocket
import java.net.Socket
import org.json.JSONObject

/**
 * MASQUE 档案（由 Go 引擎注册得到，与 WG 档案互不相干：
 * MASQUE 要求 secp256r1 密钥，WG 要求 curve25519，Cloudflare 不允许一台设备两种密钥）。
 */
data class MasqueProfile(
    val deviceId: String,
    val v4: String,
    val v6: String,
    val raw: String
) {
    companion object {
        fun parse(raw: String): MasqueProfile? = try {
            val o = JSONObject(raw)
            val id = o.optString("deviceId")
            val v4 = o.optString("addrV4")
            val peer = o.optString("peerKey")
            if (id.isBlank() || v4.isBlank() || peer.isBlank()) null
            else MasqueProfile(
                deviceId = id,
                v4 = v4.substringBefore('/'),
                v6 = o.optString("addrV6").substringBefore('/'),
                raw = raw
            )
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * 一条 MASQUE 隧道要用的两个传输 socket，都已 protect 到物理网络。
 *
 * 关键变化（1.5.0）：TCP socket 只创建、不预连。
 * 上一版在这里把 TCP 钉死在 162.159.198.2:443，导致引擎的 H2 入口池再宽也只有
 * 一个能用的组合。现在由 Go 引擎在 dup 出来的 fd 上做非阻塞 connect，
 * 想连 199.2:8443 就连 199.2:8443，而 socket 依然受 VpnService 保护。
 */
class MasqueTransport(
    private val udpSocket: DatagramSocket?,
    private val udpPfd: ParcelFileDescriptor?,
    private val tcpSocket: Socket?,
    private val tcpPfd: ParcelFileDescriptor?
) : AutoCloseable {

    val udpFd: Int get() = udpPfd?.fd ?: -1
    val tcpFd: Int get() = tcpPfd?.fd ?: -1

    override fun close() {
        // 先解 PFD 再关 socket：反过来会让 PFD 持有失效 fd
        runCatching { udpPfd?.close() }
        runCatching { tcpPfd?.close() }
        runCatching { udpSocket?.close() }
        runCatching { tcpSocket?.close() }
    }

    companion object {
        /**
         * 建一条（或两条）受保护的传输 socket。
         *
         * 两个 socket 都是「有就用、没有也能继续」：
         * UDP 建不起来还有 TCP（H2），TCP 拨不通还有 UDP（H3）。
         *
         * @param wantTcp 只有可能用到 H2 时才值得准备 TCP（mode=h3 时省掉）
         */
        fun open(service: VpnService, wantTcp: Boolean = true): MasqueTransport? {
            var udp: DatagramSocket? = null
            var udpPfd: ParcelFileDescriptor? = null
            var tcp: Socket? = null
            var tcpPfd: ParcelFileDescriptor? = null

            runCatching {
                val s = DatagramSocket()
                if (service.protect(s)) {
                    udp = s
                    udpPfd = ParcelFileDescriptor.fromDatagramSocket(s)
                } else {
                    s.close()
                }
            }

            if (wantTcp) runCatching {
                // 只创建、不 connect：目标入口由引擎决定。
                val s = Socket()
                s.tcpNoDelay = true
                if (service.protect(s)) {
                    tcp = s
                    tcpPfd = ParcelFileDescriptor.fromSocket(s)
                } else {
                    s.close()
                }
            }

            if (udpPfd == null && tcpPfd == null) {
                runCatching { udp?.close() }
                runCatching { tcp?.close() }
                return null
            }
            return MasqueTransport(udp, udpPfd, tcp, tcpPfd)
        }
    }
}
