package cp.player.app.auth

import cp.player.core.provider.ProviderWebViewLoginRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebViewLoginHelperTest {

    @Test
    fun mergeRawAndFilterCookieKeys() {
        val merged = WebViewCookieCollector.mergeRawCookieHeaders(
            rawHeaders = listOf("a=1; b=2", "b=3; c=4"),
            allowedKeys = listOf("b", "c"),
        )
        assertEquals("b=3; c=4", merged)
    }

    @Test
    fun requiredKeysCheckCookieAndLocalStorage() {
        assertTrue(
            WebViewCookieCollector.hasAllRequiredKeys(
                cookieHeader = "MUSIC_U=abc",
                requiredKeys = listOf("MUSIC_U", "token"),
                localStorage = mapOf("token" to "xyz"),
            ),
        )
        assertFalse(
            WebViewCookieCollector.hasAllRequiredKeys(
                cookieHeader = "MUSIC_U=abc",
                requiredKeys = listOf("MUSIC_U", "missing"),
            ),
        )
    }

    @Test
    fun parseDynamicConfigFromWebViewUrlKeyJson() {
        val raw = """
            {
              "sessionId": "sess-123",
              "cookieDomains": [".example.com", "music.example.com"],
              "requiredCookieKeys": ["sid", "authToken"],
              "localStorageKeys": ["authToken"],
              "cookieScript": "localStorage.getItem('authToken')",
              "mode": "hybrid"
            }
        """.trimIndent()
        val parsed = WebViewCookieCollector.parseDynamicWebViewConfig(
            rawPayload = raw,
            fallbackLoginUrl = "https://login.example.com/",
        )
        assertEquals("sess-123", parsed.sessionId)
        val rule = assertNotNull(parsed.ruleOverride)
        assertEquals(listOf("https://example.com", "https://music.example.com"), rule.resolvedCookieUrls)
        assertEquals(listOf("sid", "authToken"), rule.resolvedRequiredCookieKeys)
        assertEquals(listOf("authToken"), rule.resolvedLocalStorageKeys)
        assertEquals("localStorage.getItem('authToken')", rule.resolvedCookieScript)
        assertEquals("hybrid", rule.resolvedMode)
    }

    @Test
    fun parsePlainSessionIdRemainsUntouched() {
        val parsed = WebViewCookieCollector.parseDynamicWebViewConfig(
            rawPayload = "plain-session-id-42",
            fallbackLoginUrl = "https://login.example.com/",
        )
        assertEquals("plain-session-id-42", parsed.sessionId)
        assertNull(parsed.ruleOverride)
    }

    @Test
    fun manifestRuleRejectsInsecureSchemes() {
        val bad = ProviderWebViewLoginRule(loginUrl = "http://example.com/login")
        assertNotNull(bad.validationError())

        val badScriptUrl = ProviderWebViewLoginRule(
            loginUrl = "https://example.com/login",
            cookieUrls = listOf("javascript:alert(1)"),
        )
        assertNotNull(badScriptUrl.validationError())

        val ok = ProviderWebViewLoginRule(
            loginUrl = "https://example.com/login",
            cookieUrls = listOf("https://example.com"),
            localStorageKeys = listOf("token"),
            cookieScript = "localStorage.getItem('token')",
        )
        assertNull(ok.validationError())
    }
}
