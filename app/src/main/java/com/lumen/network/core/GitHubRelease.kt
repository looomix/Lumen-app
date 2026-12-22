package com.lumen.network.core

import org.json.JSONObject

/** Parses the subset of the GitHub Releases API response that the app needs. */
object GitHubRelease {
    fun parseLatestTag(raw: String): String? {
        return runCatching {
            val obj = JSONObject(raw)
            val tag = obj.optString("tag_name", "").trim()
            if (tag.isBlank() || tag.length > 64) null else tag.takeUnless { obj.has("message") && !obj.has("tag_name") }
        }.getOrNull()
    }
}
