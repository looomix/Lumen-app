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
    private val tcpSocket: Socket?,
    private val tcpPfd: ParcelFileDescriptor?
) : AutoCloseable {

    val udpFd: Int get() = udpPfd?.fd ?: -1
    val tcpFd: Int get() = tcpPfd?.fd ?: -1

    override fun close() {

        runCatching { udpPfd?.close() }
        runCatching { tcpPfd?.close() }
        runCatching { udpSocket?.close() }
        runCatching { tcpSocket?.close() }
    }

    companion object {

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
