package io.github.cptmaverick_22.zardit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticLogTest {

    @Test
    fun redact_masksInstagramAndFacebookSessionCookies() {
        val cleaned = DiagnosticLog.redact(
            "sessionid=sess123; csrftoken=csrf123; ds_user_id=42; ig_did=igdev1; mid=mid1; rur=rur1; " +
                "c_user=99; xs=fbsecret; datr=dev1; sb=sbsecret",
        )

        for (secret in listOf("sess123", "csrf123", "igdev1", "mid1", "rur1", "fbsecret", "dev1", "sbsecret")) {
            assertFalse("Expected secret to be redacted: $secret", cleaned.contains(secret))
        }
        assertTrue(cleaned.contains("<redacted>"))
    }

    @Test
    fun redact_masksCookieAndAuthorizationHeadersAndSensitiveQueryParams() {
        val cleaned = DiagnosticLog.redact(
            "Cookie: sessionid=abc; other=xyz\n" +
                "Set-Cookie: xs=fb_val; HttpOnly\n" +
                "Authorization: Basic dXNlcjpwYXNz\n" +
                "https://cdn.example.com/v.mp4?token=secretTok&auth=secretAuth&sig=secretSig",
        )

        for (secret in listOf("other=xyz", "fb_val", "dXNlcjpwYXNz", "secretTok", "secretAuth", "secretSig")) {
            assertFalse("Expected header/query secret to be redacted: $secret", cleaned.contains(secret))
        }
        assertTrue(cleaned.contains("Cookie: <redacted>"))
        assertTrue(cleaned.contains("Set-Cookie: <redacted>"))
        assertTrue(cleaned.contains("Authorization: <redacted>"))
    }

    @Test
    fun redact_masksTrackingParameters() {
        val cleaned = DiagnosticLog.redact(
            "https://youtu.be/abc?si=share1&pp=pp1 " +
                "https://www.instagram.com/p/abc/?igsh=ig1&utm_source=feed",
        )

        for (token in listOf("share1", "pp1", "ig1", "feed")) {
            assertFalse("Expected tracking token to be redacted: $token", cleaned.contains(token))
        }
    }

    @Test
    fun redact_masksBareBearerTokens() {
        val token = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signature123"
        val cleaned = DiagnosticLog.redact("Authorization failed for Bearer $token")

        assertFalse(cleaned.contains(token))
        assertTrue(cleaned.contains("Bearer <redacted>"))
    }

    @Test
    fun redact_leavesOrdinaryLogTextAlone() {
        val text = "Downloading 1 format(s): 251 - Bearer of good news"

        assertEquals(text, DiagnosticLog.redact(text))
    }
}
