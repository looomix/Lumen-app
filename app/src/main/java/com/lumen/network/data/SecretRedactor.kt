package com.lumen.network.data

/** Redacts credentials and key material before logs leave the engine. */
object SecretRedactor {
    private val pem = Regex("-----BEGIN [A-Z0-9 ]+-----[\\s\\S]*?-----END [A-Z0-9 ]+-----")
    private val jsonField = Regex("(?i)(\"(?:private[_-]?key|token|secret|password|authorization|psk)\"\\s*:\\s*\")([^\"]*)(\")")
    private val marker = Regex("(?i)\\b(token|secret|password|private[_-]?key|authorization|psk)\\s*[=:]\\s*(?:(Bearer)\\s+)?([^\\s&\"',;]+)")
    private val bearer = Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]{8,}")
    private val base64 = Regex("(?<![A-Za-z0-9+/=])[A-Za-z0-9+/]{40,}={0,2}(?![A-Za-z0-9+/=])")
    private val hex = Regex("(?<![0-9a-fA-F])[0-9a-fA-F]{32,}(?![0-9a-fA-F])")

    fun redact(text: String): String {
        var out = pem.replace(text, "[redacted-pem]")
        out = jsonField.replace(out) { m -> m.groupValues[1] + "••••" + m.groupValues[3] }
        out = marker.replace(out) { m ->
            val key = m.groupValues[1]
            val bearerWord = m.groupValues[2]
            if (bearerWord.isNotEmpty()) "$key=$bearerWord ••••" else "$key=••••"
        }
        out = bearer.replace(out, "Bearer ••••")
        out = base64.replace(out, "••••")
        out = hex.replace(out, "••••")
        return out
    }
}
