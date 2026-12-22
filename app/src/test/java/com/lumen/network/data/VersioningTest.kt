package com.lumen.network.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersioningTest {
    @Test fun comparesNumericVersions() {
        assertTrue(Versioning.isNewer("v1.6.1", "1.6.0"))
        assertTrue(Versioning.isNewer("1.7", "1.6.9"))
        assertFalse(Versioning.isNewer("1.6.0", "1.6.0"))
        assertFalse(Versioning.isNewer("1.5.9", "1.6.0"))
        assertFalse(Versioning.isNewer("", "1.6.0"))
    }

    @Test fun prereleaseIsOlderThanRelease() {
        assertTrue(Versioning.isNewer("1.6.1", "1.6.1-beta.1"))
        assertFalse(Versioning.isNewer("1.6.1-beta.1", "1.6.1"))
    }
}
