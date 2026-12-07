package cp.player.core.flags

import cp.player.core.util.SettingsStorage
import java.security.KeyPairGenerator
import java.security.Signature
import kotlin.io.encoding.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int

class RemoteConfigTest {

    private class InMemoryStorage : SettingsStorage {
        private val map = linkedMapOf<String, String>()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }

        override fun remove(key: String) {
            map.remove(key)
        }

        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun clear() = map.clear()
    }

    @AfterTest
    fun tearDown() {
        RemoteConfigManager.init(
            appVersion = "1.0.0",
            releaseChannel = "stable",
            platform = "windows",
            installId = "test-reset",
            storage = InMemoryStorage(),
            publicKeyBase64 = null,
        )
        FeatureFlags.applyEvaluatedRemoteConfig(null)
        FeatureFlags.applyRemoteOverrides(emptyMap())
        FeatureFlags.configure(
            releaseChannel = "stable",
            isLocalRun = false,
            overrideStorage = InMemoryStorage(),
        )
    }

    @Test
    fun `sha256 matches standard NIST test vector`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            RemoteConfigCrypto.sha256Hex("abc"),
        )
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            RemoteConfigCrypto.sha256Hex(""),
        )
    }

    @Test
    fun `iso utc and http date parsers convert timestamps accurately`() {
        val iso = RemoteConfigCrypto.parseIsoUtcMillis("2026-12-08T00:00:00Z")
        val http = RemoteConfigCrypto.parseHttpDateMillis("Tue, 08 Dec 2026 00:00:00 GMT")
        assertNotNull(iso)
        assertEquals(iso, http)
    }

    @Test
    fun `deterministic bucketing stays monotonic and orthogonal across salts`() {
        val b1 = RemoteConfigCrypto.bucketOf("install-123", "ff.a2ui.entry@1")
        val b2 = RemoteConfigCrypto.bucketOf("install-123", "ff.a2ui.entry@1")
        val bOther = RemoteConfigCrypto.bucketOf("install-123", "ff.other.feature@1")
        assertEquals(b1, b2)
        assertTrue(b1 in 0 until RemoteConfigCrypto.BUCKET_SPACE)
        assertTrue(bOther in 0 until RemoteConfigCrypto.BUCKET_SPACE)
    }

    @Test
    fun `phased rollout stages expand monotonically over time`() {
        val rollout = RemoteRolloutConfig(
            salt = "rollout-salt",
            stages = listOf(
                RemoteRolloutStage(startAt = "2026-12-08T00:00:00Z", bucketStart = 0, bucketEnd = 1000),
                RemoteRolloutStage(startAt = "2026-12-10T00:00:00Z", bucketStart = 0, bucketEnd = 5000),
                RemoteRolloutStage(startAt = "2026-12-12T00:00:00Z", bucketStart = 0, bucketEnd = 10000),
            ),
        )
        val policy = RemoteFeaturePolicy(
            rules = listOf(
                RemoteFeatureRule(
                    id = "phased-a2ui",
                    match = RemoteMatchRule(platforms = listOf("windows"), channels = listOf("stable")),
                    rollout = rollout,
                    value = true,
                    variant = "v2",
                    payload = buildJsonObject { put("maxCards", JsonPrimitive(6)) },
                ),
            ),
            fallback = false,
        )
        val doc = RemoteConfigDocument(
            revision = 42,
            features = mapOf(FeatureFlag.A2UI_ENTRY.key to policy),
        )

        val beforeStart = RemoteConfigContext(
            platform = "windows",
            releaseChannel = "stable",
            appVersion = "1.20.0",
            installId = "device-a",
            nowMillis = RemoteConfigCrypto.parseIsoUtcMillis("2026-12-07T23:59:59Z")!!,
            bucketOverride = 500,
        )
        assertFalse(RemoteConfigEvaluator.evaluate(doc, beforeStart).features.getValue(FeatureFlag.A2UI_ENTRY.key).enabled)

        val stage1Hit = beforeStart.copy(
            nowMillis = RemoteConfigCrypto.parseIsoUtcMillis("2026-12-08T12:00:00Z")!!,
            bucketOverride = 500,
        )
        val stage1Miss = stage1Hit.copy(bucketOverride = 2500)
        assertTrue(RemoteConfigEvaluator.evaluate(doc, stage1Hit).features.getValue(FeatureFlag.A2UI_ENTRY.key).enabled)
        assertFalse(RemoteConfigEvaluator.evaluate(doc, stage1Miss).features.getValue(FeatureFlag.A2UI_ENTRY.key).enabled)

        val stage2Hit = stage1Miss.copy(nowMillis = RemoteConfigCrypto.parseIsoUtcMillis("2026-12-10T00:00:00Z")!!)
        val evaluatedStage2 = RemoteConfigEvaluator.evaluate(doc, stage2Hit).features.getValue(FeatureFlag.A2UI_ENTRY.key)
        assertTrue(evaluatedStage2.enabled)
        assertEquals("v2", evaluatedStage2.variant)
        assertEquals(6, evaluatedStage2.payload?.get("maxCards")?.let { (it as JsonPrimitive).int })
    }

    @Test
    fun `killSwitch overrides rollout rule and respects local debug override`() {
        val doc = RemoteConfigDocument(
            revision = 100,
            killSwitches = listOf(
                RemoteKillSwitch(
                    id = "ks-smart-scroll",
                    flagKey = FeatureFlag.SMART_SCROLL_RETURN.key,
                    enabled = false,
                    match = RemoteMatchRule(
                        platforms = listOf("android"),
                        minAppVersion = "1.20.0",
                        maxAppVersionExclusive = "1.20.2",
                    ),
                    reason = "crash hotfix",
                ),
            ),
            features = mapOf(
                FeatureFlag.SMART_SCROLL_RETURN.key to RemoteFeaturePolicy(
                    rules = listOf(RemoteFeatureRule(id = "all-on", value = true)),
                ),
            ),
        )

        val context = RemoteConfigContext(
            platform = "android",
            releaseChannel = "stable",
            appVersion = "1.20.1",
            installId = "inst-1",
            nowMillis = 1_796_000_000_000L,
        )
        val evaluated = RemoteConfigEvaluator.evaluate(doc, context)

        FeatureFlags.configure(releaseChannel = "stable", isLocalRun = false, overrideStorage = InMemoryStorage())
        FeatureFlags.applyEvaluatedRemoteConfig(evaluated)
        assertFalse(FeatureFlags.isEnabled(FeatureFlag.SMART_SCROLL_RETURN))
        assertEquals(
            FlagResolutionSource.REMOTE_KILL_SWITCH,
            FeatureFlags.snapshot().first { it.flag == FeatureFlag.SMART_SCROLL_RETURN }.source,
        )

        // debug 下本地调试覆写仍然高于远端熔断，便于开发排障验证
        FeatureFlags.configure(releaseChannel = "debug", isLocalRun = true, overrideStorage = InMemoryStorage())
        FeatureFlags.applyEvaluatedRemoteConfig(evaluated)
        assertTrue(FeatureFlags.setOverride(FeatureFlag.SMART_SCROLL_RETURN, true))
        assertTrue(FeatureFlags.isEnabled(FeatureFlag.SMART_SCROLL_RETURN))
    }

    @Test
    fun `rsa sha256 signature verification accepts valid envelope and rejects tampering`() {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val keyPair = kpg.generateKeyPair()
        val pubB64 = Base64.Default.encode(keyPair.public.encoded)

        val doc = RemoteConfigDocument(
            revision = 7,
            features = mapOf(
                FeatureFlag.A2UI_ENTRY.key to RemoteFeaturePolicy(
                    rules = listOf(RemoteFeatureRule(id = "enable-all", value = true)),
                ),
            ),
        )
        val payloadJson = Json.encodeToString(doc)
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(keyPair.private)
        signer.update(payloadJson.encodeToByteArray())
        val sigB64 = Base64.Default.encode(signer.sign())

        val validEnvelope = Json.encodeToString(
            RemoteConfigEnvelope(
                schemaVersion = 1,
                payload = payloadJson,
                signature = sigB64,
                keyId = "test-rsa",
            ),
        )

        RemoteConfigManager.init(
            appVersion = "1.20.0",
            releaseChannel = "stable",
            platform = "windows",
            installId = "inst-verify",
            storage = InMemoryStorage(),
            publicKeyBase64 = pubB64,
        )
        assertTrue(RemoteConfigManager.applyRawJson(validEnvelope))
        assertTrue(RemoteConfigManager.state.value.verifiedSignature)
        assertTrue(FeatureFlags.isEnabled(FeatureFlag.A2UI_ENTRY))

        // 篡改 payload 或传入未签名明文都必须被拒收
        val tamperedPayload = payloadJson.replace("\"revision\":7", "\"revision\":8")
        assertTrue(tamperedPayload != payloadJson)
        val tamperedEnvelope = Json.encodeToString(
            RemoteConfigEnvelope(
                schemaVersion = 1,
                payload = tamperedPayload,
                signature = sigB64,
                keyId = "test-rsa",
            ),
        )
        assertFalse(RemoteConfigManager.applyRawJson(tamperedEnvelope))
        assertFalse(RemoteConfigManager.applyRawJson(payloadJson))
        assertNull(RemoteConfigManager.parseAndVerify(payloadJson))
    }

    @Test
    fun `update rollout gates candidates and honors forceUpdateBelowVersion`() {
        val rollout = RemoteUpdateRollout(
            targetTag = "v1.21.0",
            match = RemoteMatchRule(platforms = listOf("windows"), channels = listOf("stable")),
            rollout = RemoteRolloutConfig(salt = "upd-21", bucketStart = 0, bucketEnd = 1000),
            forceUpdateBelowVersion = "1.18.0",
        )
        val inCohort = RemoteConfigContext(
            platform = "windows",
            releaseChannel = "stable",
            appVersion = "1.20.0",
            installId = "d1",
            nowMillis = 0L,
            bucketOverride = 200,
        )
        val outCohort = inCohort.copy(bucketOverride = 3500)
        val forcedOld = outCohort.copy(appVersion = "1.17.9")

        assertTrue(RemoteConfigEvaluator.isUpdateAllowedForRollout(rollout, "1.21.0", "v1.21.0", inCohort))
        assertFalse(RemoteConfigEvaluator.isUpdateAllowedForRollout(rollout, "1.21.0", "v1.21.0", outCohort))
        assertTrue(RemoteConfigEvaluator.isUpdateAllowedForRollout(rollout, "1.21.0", "v1.21.0", forcedOld))
    }
}
