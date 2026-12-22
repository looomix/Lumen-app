package com.lumen.network.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GitHubReleaseTest {
    @Test fun parsesTagName() {
        val json = "{\"url\":\"x\",\"tag_name\":\"v1.6.1\",\"name\":\"Lumen 1.6.1\"}"
        assertEquals("v1.6.1", GitHubRelease.parseLatestTag(json))
    }

    @Test fun rejectsErrorMessageAndGarbage() {
        assertNull(GitHubRelease.parseLatestTag("{\"message\":\"API rate limit exceeded\"}"))
        assertNull(GitHubRelease.parseLatestTag("not json"))
        assertNull(GitHubRelease.parseLatestTag("{\"tag_name\":\"\"}"))
    }
}
