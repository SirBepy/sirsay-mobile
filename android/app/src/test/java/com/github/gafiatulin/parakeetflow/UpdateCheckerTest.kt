package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.update.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun compares_numeric_versions() {
        assertTrue(UpdateChecker.isNewer("1.2.0", "1.1.9"))
        assertTrue(UpdateChecker.isNewer("v2.0.0", "1.99.99"))
        assertFalse(UpdateChecker.isNewer("1.0.0", "1.0.0"))
        assertFalse(UpdateChecker.isNewer("1.0.0-beta", "1.0.0"))
    }

    @Test
    fun checks_the_releases_of_this_repo() {
        assertEquals(
            "https://api.github.com/repos/SirBepy/sirsay-android/releases/latest",
            UpdateChecker.LATEST_RELEASE_URL
        )
    }

    @Test
    fun no_published_release_is_not_an_error() {
        assertNull(UpdateChecker.parse(404, """{"message":"Not Found"}""", "1.0.0"))
    }

    @Test
    fun offers_only_a_newer_release() {
        val body = """{"tag_name":"v1.1.0","html_url":"https://example.invalid/v1.1.0","draft":false}"""
        assertEquals(
            UpdateChecker.AvailableUpdate("1.1.0", "https://example.invalid/v1.1.0"),
            UpdateChecker.parse(200, body, "1.0.0")
        )
        assertNull(UpdateChecker.parse(200, body, "1.1.0"))
    }

    @Test
    fun other_http_failures_stay_errors() {
        assertThrows(IllegalStateException::class.java) { UpdateChecker.parse(403, "", "1.0.0") }
    }
}
