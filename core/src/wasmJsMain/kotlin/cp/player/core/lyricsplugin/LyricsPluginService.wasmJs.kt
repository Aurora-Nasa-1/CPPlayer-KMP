package cp.player.core.lyricsplugin

import cp.player.core.util.PlatformContext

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
