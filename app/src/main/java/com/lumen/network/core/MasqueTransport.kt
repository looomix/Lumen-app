package com.lumen.network.core

import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.net.DatagramSocket
import java.net.Socket
import org.json.JSONObject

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

class MasqueTransport(
    private val udpSocket: DatagramSocket?,
    private val udpPfd: ParcelFileDescriptor?,
    private val tcpSockets: List<Socket>,
    private val tcpPfds: List<ParcelFileDescriptor>
) : AutoCloseable {

    val udpFd: Int get() = udpPfd?.fd ?: -1
    val tcpFds: IntArray get() = tcpPfds.map { it.fd }.toIntArray()

    override fun close() {
        runCatching { udpPfd?.close() }
        runCatching { udpSocket?.close() }
        tcpPfds.forEach { runCatching { it.close() } }
        tcpSockets.forEach { runCatching { it.close() } }
    }

    companion object {
        // A fresh protected socket is needed for every TCP dial: once connected, a socket
        // cannot be reconnected to another gateway and dup'ing it shares that connection.
        private const val TCP_POOL_SIZE = 32

        fun open(service: VpnService, wantTcp: Boolean = true): MasqueTransport? {
            var udp: DatagramSocket? = null
            var udpPfd: ParcelFileDescriptor? = null
            val tcpSockets = ArrayList<Socket>()
            val tcpPfds = ArrayList<ParcelFileDescriptor>()

            runCatching {
                val s = DatagramSocket()
                if (service.protect(s)) {
                    udp = s
                    udpPfd = ParcelFileDescriptor.fromDatagramSocket(s)
                } else {
                    s.close()
                }
            }

            if (wantTcp) {
                repeat(TCP_POOL_SIZE) {
                    runCatching {
                        val s = Socket()
                        s.tcpNoDelay = true
                        if (service.protect(s)) {
                            val pfd = ParcelFileDescriptor.fromSocket(s)
                            tcpSockets.add(s)
                            tcpPfds.add(pfd)
                        } else {
                            s.close()
                        }
                    }
                }
            }

            if (udpPfd == null && tcpPfds.isEmpty()) {
                runCatching { udp?.close() }
                tcpSockets.forEach { runCatching { it.close() } }
                return null
            }
            return MasqueTransport(udp, udpPfd, tcpSockets, tcpPfds)
        }
    }
}