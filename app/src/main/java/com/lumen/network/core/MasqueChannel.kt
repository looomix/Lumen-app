package com.lumen.network.core

import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import org.json.JSONObject

/**
 * MASQUE 档案（由 Go 引擎注册得到，与 WG 档案互不相干：
 * MASQUE 要求 secp256r1 密钥，WG 要求 curve25519，Cloudflare 不允许一台设备两种密钥）。
 */
data class MasqueProfile(
    val deviceId: String,
    val v4: String,
    val v6: String,
    val lastGood: String,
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
                lastGood = o.optString("lastGood"),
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
 * 入口 IP / 端口是 Cloudflare 服务端策略（H2/H3 都只开 443），客户端改不了；
 * 客户端能自由决定的是本地出口端口——这里全部交给内核随机分配，
 * 既不固定端口也不做端口扫描，避免被特征化。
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

        /** H2 门的固定入口：Cloudflare 只在 162.159.198.2 的 443 上开 CONNECT-IP（H2）。 */
        const val H2_INGRESS = "162.159.198.2"
        const val PORT = 443

        /**
         * 建两个受保护的 socket。
         * @return null 表示当前网络连 H2 入口都拨不通（连 TCP 都连不上就没必要起隧道）
         */
        fun open(service: VpnService, tcpConnectMs: Int = 4000): MasqueTransport? {
            var udp: DatagramSocket? = null
            var udpPfd: ParcelFileDescriptor? = null
            var tcp: Socket? = null
            var tcpPfd: ParcelFileDescriptor? = null
            try {
                udp = DatagramSocket()
                if (!service.protect(udp)) throw SocketException("protect(udp) 被系统拒绝")
                udpPfd = ParcelFileDescriptor.fromDatagramSocket(udp)

                tcp = Socket()
                tcp.tcpNoDelay = true
                if (!service.protect(tcp)) throw SocketException("protect(tcp) 被系统拒绝")
                tcp.connect(InetSocketAddress(InetAddress.getByName(H2_INGRESS), PORT), tcpConnectMs)
                tcpPfd = ParcelFileDescriptor.fromSocket(tcp)

                return MasqueTransport(udp, udpPfd, tcp, tcpPfd)
            } catch (e: Exception) {
                runCatching { udpPfd?.close() }
                runCatching { tcpPfd?.close() }
                runCatching { udp?.close() }
                runCatching { tcp?.close() }
                throw e
            }
        }
    }
}
