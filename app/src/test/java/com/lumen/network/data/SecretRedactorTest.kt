package com.lumen.network.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretRedactorTest {
    @Test fun redactsMarkersJsonAndKeys() {
        val input = "token=abc123 password: hunter2 {\"private_key\":\"json-key\"} " +
            "Bearer eyJhbGciOiJIUzI1NiJ9 " +
            "-----BEGIN PRIVATE KEY-----\nMIIEvQIBADANBgkqhkiG9w0BAQEFAASC\n-----END PRIVATE KEY-----\n" +
            "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8gISIjJCUmJyg="
        val out = SecretRedactor.redact(input)
        for (secret in listOf("abc123", "hunter2", "json-key", "eyJhbGciOiJIUzI1NiJ9", "MIIEvQIBADANBgkqhkiG9w0BAQEFAASC", "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8gISIjJCUmJyg=")) {
            assertFalse("leaked $secret in $out", out.contains(secret))
        }
        assertTrue(out.contains("token=••••"))
    }

    @Test fun leavesNormalTextIntact() {
        assertEquals2("Connected · h3 162.159.198.2:443 · MTU 1280", SecretRedactor.redact("Connected · h3 162.159.198.2:443 · MTU 1280"))
    }

    private fun assertEquals2(expected: String, actual: String) {
        org.junit.Assert.assertEquals(expected, actual)
    }
}
