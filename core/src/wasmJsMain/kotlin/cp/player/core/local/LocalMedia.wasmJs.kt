package cp.player.core.local

import cp.player.core.media.LocalMediaItem
import cp.player.core.util.PlatformContext
import cp.player.core.util.PlatformSupport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf

internal actual fun localMediaReadText(path: String): String? =
    PlatformSupport.readTextFile(path)

internal actual fun localMediaWriteText(path: String, content: String): Boolean =
    PlatformSupport.writeTextFile(path, content)

private class WebLocalMediaSource(context: PlatformContext) : LocalMediaSource {
    private val dataDir = PlatformSupport.dataDir(context)
    private val _items = MutableStateFlow<List<LocalMediaItem>>(emptyList())
    private val _isScanning = MutableStateFlow(false)

    override val favorites: LocalFavorites = LocalFavorites("$dataDir/local-favorites.json")
    override val playlists: LocalPlaylistsStore = LocalPlaylistsStore("$dataDir/local-playlists.json")
    override val scanSettings: LocalScanSettingsStore = LocalScanSettingsStore("$dataDir/local-scan-settings.json")
    override val isScanningFlow: StateFlow<Boolean> = _isScanning.asStateFlow()

    override suspend fun scan(): Flow<ScanProgress> =
        flowOf(ScanProgress(scanned = 0, total = 0, batch = emptyList()))

    override suspend fun importFolder(uri: String): Int = 0

    override fun removeItem(item: LocalMediaItem) {
        _items.value = _items.value.filterNot { it.path == item.path }
    }

    override fun items(): StateFlow<List<LocalMediaItem>> = _items.asStateFlow()

    override fun addExternalItems(items: List<LocalMediaItem>) {
        if (items.isEmpty()) return
        val merged = LinkedHashMap<String, LocalMediaItem>()
        _items.value.forEach { merged[it.path] = it }
        items.forEach { merged[it.path] = it }
        _items.value = merged.values.toList()
    }
}

actual fun createLocalMediaSource(context: PlatformContext): LocalMediaSource =
    WebLocalMediaSource(context)
