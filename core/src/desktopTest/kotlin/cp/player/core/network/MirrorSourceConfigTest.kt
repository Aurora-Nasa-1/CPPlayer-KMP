package cp.player.core.network

import cp.player.core.util.SettingsStorage
import kotlin.test.Test
import kotlin.test.assertEquals

class MirrorSourceConfigTest {
    private class MemoryStorage : SettingsStorage {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
        override fun contains(key: String): Boolean = key in map
        override fun clear() = map.clear()
        override fun getAll(): Map<String, String> = map.toMap()
        override fun putAll(entries: Map<String, String>) = map.putAll(entries)
        override fun replaceAll(entries: Map<String, String>) {
            map.clear()
            map.putAll(entries)
        }
    }

    @Test
    fun `withCacheBust appends query token safely`() {
        assertEquals(
            "https://cdn.aurora-nasa.shop/app/releases-index.json",
            MirrorSourceConfig.withCacheBust(
                "https://cdn.aurora-nasa.shop/app/releases-index.json",
                null,
            ),
        )
        assertEquals(
            "https://cdn.aurora-nasa.shop/app/releases-index.json?t=12345",
            MirrorSourceConfig.withCacheBust(
                "https://cdn.aurora-nasa.shop/app/releases-index.json",
                12345L,
            ),
        )
        assertEquals(
            "https://cdn.aurora-nasa.shop/app/releases-index.json?v=1&t=12345",
            MirrorSourceConfig.withCacheBust(
                "https://cdn.aurora-nasa.shop/app/releases-index.json?v=1",
                12345L,
            ),
        )
    }

    @Test
    fun `mirror urls include cache bust token when supplied`() {
        val storage = MemoryStorage()
        MirrorSourceConfig.setMode(NetworkMirrorMode.MIRROR, storage)

        assertEquals(
            "${MirrorSourceConfig.DEFAULT_MIRROR_BASE_URL}/app/releases-index.json?t=99",
            MirrorSourceConfig.appReleasesIndexUrl(storage, cacheBustToken = 99L),
        )
        assertEquals(
            "${MirrorSourceConfig.DEFAULT_MIRROR_BASE_URL}/app/app-update.json?t=99",
            MirrorSourceConfig.appUpdateManifestUrl(storage, cacheBustToken = 99L),
        )
        assertEquals(
            listOf(
                "${MirrorSourceConfig.DEFAULT_MIRROR_BASE_URL}/remote-config/v1/config.json?t=99",
                "https://example.com/config.json",
            ),
            MirrorSourceConfig.remoteConfigEndpoints(
                githubEndpoints = listOf("https://example.com/config.json"),
                storage = storage,
                cacheBustToken = 99L,
            ),
        )
        assertEquals(
            listOf(
                "${MirrorSourceConfig.DEFAULT_MIRROR_BASE_URL}/plugins/v2/index.json?t=99",
                "https://example.com/v2.json",
                "https://example.com/v1.json",
            ),
            MirrorSourceConfig.pluginCatalogUrls(
                officialUrl = "https://example.com/v2.json",
                fallbackV1Url = "https://example.com/v1.json",
                storage = storage,
                cacheBustToken = 99L,
            ),
        )
    }
}
