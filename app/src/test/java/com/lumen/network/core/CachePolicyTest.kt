package com.lumen.network.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CachePolicyTest {
    @Test fun acceptsFreshAndRejectsStaleOrFuture() {
        val now = 1_800_000_000_000L
        val fresh = now / 1000 - 60
        assertTrue(CachePolicy.isValidTimestamp(fresh, now))
        assertFalse(CachePolicy.isValidTimestamp(now / 1000 - 601, now))
        assertFalse(CachePolicy.isValidTimestamp(now / 1000 + 3600, now))
        assertFalse(CachePolicy.isValidTimestamp(0, now))
    }
}
