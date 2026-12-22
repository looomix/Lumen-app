package com.lumen.network.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetCacheTest {
    @Test fun parseAndEncodeRoundTrip() {
        val map = linkedMapOf("wifi" to "162.159.198.2:443", "cell" to "162.159.199.2:1701")
        val encoded = NetCache.encode(map)
        val decoded = NetCache.parse(encoded)
        assertEquals(listOf("wifi", "cell"), decoded.keys.toList())
        assertEquals(map, decoded)
    }

    @Test fun legacyJsonObjectFormatIsAccepted() {
        val parsed = NetCache.parse("{\"wifi\":\"host-a\",\"cell\":\"host-b\"}")
        assertEquals("host-a", parsed["wifi"])
        assertEquals("host-b", parsed["cell"])
    }

    @Test fun lruEvictsOldestAndRefreshesExisting() {
        var map = linkedMapOf<String, String>()
        for (i in 1..NetCache.MAX_NET_KEYS) map = NetCache.put(map, "net$i", "v$i")
        assertEquals(NetCache.MAX_NET_KEYS, map.size)
        map = NetCache.put(map, "net4", "updated")
        assertEquals("net4", map.keys.last())
        assertEquals("updated", map["net4"])
        map = NetCache.put(map, "new", "value")
        assertFalse(map.containsKey("net1"))
        assertTrue(map.containsKey("new"))
        assertEquals(NetCache.MAX_NET_KEYS, map.size)
    }

    @Test fun malformedInputReturnsEmpty() {
        assertEquals(0, NetCache.parse("not json").size)
        assertEquals(0, NetCache.parse("").size)
    }
}
