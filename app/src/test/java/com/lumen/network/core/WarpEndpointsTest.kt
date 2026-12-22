package com.lumen.network.core

import com.lumen.network.data.WarpProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WarpEndpointsTest {
    @Test fun matrixHasAllHostsAndPorts() {
        val all = WarpEndpoints.all()
        assertEquals(WarpEndpoints.HOSTS.size * WarpEndpoints.PORTS.size, all.size)
        assertEquals(all.size, all.toSet().size)
        assertTrue(WarpEndpoints.PORTS.size >= 7)
        assertTrue(WarpEndpoints.HOSTS.size >= 12)
        // First entries must cover several ports, not only the default port.
        val firstPorts = WarpEndpoints.ladder(null, null, 12).map { it.port }.toSet()
        assertTrue(firstPorts.containsAll(WarpEndpoints.PORTS))
    }

    @Test fun lastGoodAndProfileComeFirst() {
        val prof = WarpProfile(
            id = "id", token = "t", privateKey = "k", addressV4 = "172.16.0.2",
            addressV6 = "", peerPublicKey = "peer", endpoint = "162.159.193.1:500"
        )
        val last = WarpEndpoint("162.159.192.1", 2408)
        val ladder = WarpEndpoints.ladder(prof, last, 6)
        assertEquals(last, ladder[0])
        assertEquals(WarpEndpoint("162.159.193.1", 500), ladder[1])
        assertEquals(6, ladder.size)
        assertEquals(ladder.size, ladder.toSet().size)
        assertFalse(ladder.contains(WarpEndpoint("", 0)))
    }

    @Test fun parseValidatesPortAndHost() {
        assertEquals(WarpEndpoint("162.159.193.1", 2408), WarpEndpoints.parse(" 162.159.193.1:2408 "))
        assertEquals(null, WarpEndpoints.parse("162.159.193.1:0"))
        assertEquals(null, WarpEndpoints.parse("bad"))
    }
}
