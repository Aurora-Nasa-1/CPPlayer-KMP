package cp.player.core.lyrics

import cp.player.core.api.AmllTtmlClient
import cp.player.core.api.LrclibLyricsClient
import cp.player.core.lyricsplugin.LyricsPluginService
import cp.player.core.lyricsplugin.LyricsPluginSourceInfo
import cp.player.core.music.UnifiedMusicSource
import cp.player.core.util.PlatformContext
import cp.player.core.util.SettingsStorage

private class WebLyricsPluginService : LyricsPluginService {
    override suspend fun listSources(): List<LyricsPluginSourceInfo> = emptyList()
    override suspend fun setEnabled(id: String, enabled: Boolean) {}
    override suspend fun importPluginZip(zipPath: String): List<String> = emptyList()
    override suspend fun deletePlugin(id: String): Boolean = false
    override suspend fun pluginConfig(id: String): Map<String, String> = emptyMap()
    override suspend fun setPluginConfigValue(id: String, key: String, value: String) {}
    override fun listSourcesSync(): List<LyricsPluginSourceInfo> = emptyList()
    override fun close() {}
}

actual fun createLyricsPluginService(context: PlatformContext, cacheDir: String?): LyricsPluginService =
    WebLyricsPluginService()

private class WebLyricsSourceRegistry(
    amllClient: AmllTtmlClient?,
    lrclibClient: LrclibLyricsClient?,
    unifiedSource: UnifiedMusicSource?,
) : LyricsSourceRegistry {
    private val builtin: List<LyricsSource> = buildList {
        if (amllClient != null) add(AmllLyricsSource(amllClient))
        if (lrclibClient != null) add(LrclibLyricsSource(lrclibClient))
        add(ProviderLyricsSource(unifiedSource))
    }
    private var orderedIds: List<String> = builtin.map { it.id }
    private val disabledIds = HashSet<String>()

    override suspend fun orderedSources(): List<LyricsSource> {
        val byId = builtin.associateBy { it.id }
        return orderedIds.mapNotNull { id -> byId[id]?.takeUnless { id in disabledIds } }
    }

    override suspend fun allSources(): List<LyricsSourceEntry> {
        val byId = builtin.associateBy { it.id }
        return orderedIds.mapNotNull { id ->
            val src = byId[id] ?: return@mapNotNull null
            LyricsSourceEntry(
                id = src.id,
                name = src.name,
                localizeName = src.localizeName,
                bundled = src.bundled,
                removable = !src.bundled,
                capabilities = src.capabilities,
                enabled = src.id !in disabledIds,
            )
        }
    }

    override suspend fun setOrder(orderedIds: List<String>) {
        val known = builtin.map { it.id }.toSet()
        val head = orderedIds.filter { it in known }.distinct()
        val tail = this.orderedIds.filter { it !in head }
        this.orderedIds = head + tail
    }

    override suspend fun setEnabled(id: String, enabled: Boolean) {
        if (enabled) disabledIds.remove(id) else disabledIds.add(id)
    }

    override suspend fun reload() {}

    override fun displayNameOf(source: LyricsSource): String = source.name
}

actual fun createLyricsSourceRegistry(
    context: PlatformContext,
    plugins: LyricsPluginService,
    amllClient: AmllTtmlClient?,
    lrclibClient: LrclibLyricsClient?,
    legacySettings: SettingsStorage?,
    unifiedSource: UnifiedMusicSource?,
): LyricsSourceRegistry = WebLyricsSourceRegistry(amllClient, lrclibClient, unifiedSource)
