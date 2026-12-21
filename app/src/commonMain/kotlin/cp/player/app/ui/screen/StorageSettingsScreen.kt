package cp.player.app.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.openInFileManager
import cp.player.app.platform.rememberDirectoryPicker
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpAlertDialog
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CustomCapacityDialog
import cp.player.app.ui.component.SettingsButtonItem
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsConfirmItem
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.model.SONG_CACHE_CAPACITY_OPTIONS
import cp.player.app.ui.model.StorageSettingsModel
import cp.player.app.ui.model.isCustomSongCacheCapacity
import cp.player.app.ui.model.songCacheCapacityIndex
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.formatBytes
import cp.player.core.util.PlatformDocuments

/**
 * 下载与存储（存储管理页）。
 *
 * ### 与初版的差异
 *
 * 初版只有「改下载目录 + 清缓存」两个动作，用户看不到任何数字 —— 「存储管理」名不副实。
 * 现在补上：
 *
 * 1. **下载区给出体量与条数**：已下载音乐一行显示「N 首 · 共 X」，点进去是下载管理页
 *    （那里能删文件）；占用数字取媒体库登记值，不做全盘扫描。
 * 2. **歌曲缓存区（桌面）**：无损流落盘是**磁盘占用最大的一块**（上限 2 GiB），
 *    此前既看不到也删不掉。现在给出「N 首 · 共 X / 上限 Y」，并区分三档清理力度 ——
 *    进明细页逐首删、清 30 天未播放、清空全部。后两者都要二次确认。
 * 3. **接口缓存区**：元数据的读透缓存，此前只有登出会清。补上条数与本次会话命中率，
 *    以及清理入口。命中率是这一层唯一能被用户看见的健康指标（它要么白占内存、
 *    要么令人「数据不更新」，两种毛病都只能靠计数发现）。
 * 4. **图片缓存区先给数字再给动作**：清理按钮的反馈带「释放了多少」（清理前后各读一次）。
 * 5. **桌面端可直达目录**：下载目录与缓存目录都能一键在文件管理器中打开。
 * 6. **失败不再谎报成功**：打开目录失败、删除失败、缓存清理失败都有对应提示。
 *
 * ### 一条贯穿全页的原则
 *
 * **「清理缓存」绝不删「已下载的音乐」**：前者是播放的副作用、可被 LRU 淘汰，
 * 后者是用户显式下载的资产。两者都是磁盘上的音频文件，用户极易混淆，
 * 因此每个清理动作的副标题与确认文案里都写死了这一句。
 */
class StorageSettingsScreen : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        // pageModel 是 RoutePage 的扩展函数，只能在 Content() 里调用（见 AGENTS.md）。
        val model = pageModel { StorageSettingsModel() }
        StorageSettingsContent(
            model = model,
            onBack = { navigator.pop() },
            onOpenDownloads = { navigator.push(AppRoute.Downloads()) },
            onOpenSongCache = { navigator.push(AppRoute.SongCache) },
        )
    }
}

@Composable
private fun StorageSettingsContent(
    model: StorageSettingsModel,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSongCache: () -> Unit,
) {
    val state by model.state.collectAsState()
    val s = cpStrings()
    val downloadDir by AppModel.downloadDirFlow.collectAsState()
    val isAndroid = isAndroidPlatform()
    // Android 自定义下载目录以 SAF 目录树 URI（content://）保存；默认仍是应用私有目录。
    val customAndroidDir = if (isAndroid) downloadDir.takeIf { it.startsWith("content://") } else null
    val showOpenDir = !isAndroid || customAndroidDir != null
    val pickDownloadDir = rememberDirectoryPicker { path ->
        if (!path.isNullOrBlank()) {
            if (isAndroid && (!PlatformDocuments.isTreeUri(path) || !PlatformDocuments.hasPersistedAccess(path))) {
                UiEvents.notify(s.storage.downloadDirPermissionFailed)
            } else {
                AppModel.setDownloadDir(path)
                UiEvents.notify(s.storage.dirUpdated)
            }
        }
    }
    var showCustomCapacityDialog by remember { mutableStateOf(false) }
    var pendingMigratePath by remember { mutableStateOf<String?>(null) }
    val pickCacheDir = rememberDirectoryPicker { path ->
        if (!path.isNullOrBlank()) {
            pendingMigratePath = path
        }
    }
    // 从歌曲缓存明细页删完条目回来时，本页的数字必须是新的 ——
    // 回到这一页会重新进入组合，这个 effect 因此会重跑。
    LaunchedEffect(Unit) { model.refreshSongCache() }

    fun openDirOrNotify(target: String?, failureMessage: () -> String) {
        val ok = !target.isNullOrBlank() && openInFileManager(target)
        if (!ok) UiEvents.notify(failureMessage())
    }

    val body: @Composable (Modifier) -> Unit = { pageModifier ->
        SettingsPage(pageModifier) {
            // ---- 下载区：桌面始终 3 行（下载音乐 / 目录 / 打开目录），
            //      Android 仅在自定义了 SAF 目录时显示「打开目录」，默认私有目录仍为 2 行 ----
            val downloadRows = if (showOpenDir) 3 else 2
            SettingsSection(s.storage.sectionDownload) {
                SettingsClickItem(
                    title = s.storage.downloadedMusic,
                    subtitle = when {
                        state.downloadedCount == 0 -> s.storage.downloadedMusicEmpty
                        else -> s.storage.downloadedMusicSummary(
                            state.downloadedCount,
                            formatBytes(state.downloadedBytes),
                        )
                    },
                    index = 0,
                    total = downloadRows,
                    icon = Icons.Filled.MusicNote,
                    onClick = onOpenDownloads,
                )
                SettingsClickItem(
                    title = s.storage.downloadDir,
                    subtitle = when {
                        isAndroid -> customAndroidDir?.let { PlatformDocuments.displayName(it) ?: it }
                            ?: s.storage.downloadDirAndroid
                        else -> downloadDir.ifBlank { s.storage.downloadDirDefault }
                    },
                    index = 1,
                    total = downloadRows,
                    icon = Icons.Filled.FolderOpen,
                    onClick = { pickDownloadDir() },
                )
                if (showOpenDir) {
                    SettingsClickItem(
                        title = s.storage.openDir,
                        subtitle = s.storage.openDirNote,
                        index = 2,
                        total = downloadRows,
                        icon = Icons.AutoMirrored.Filled.OpenInNew,
                        onClick = {
                            val target = (if (isAndroid) customAndroidDir else downloadDir).orEmpty()
                            openDirOrNotify(target) {
                                s.storage.openDirFailed(target.ifBlank { s.storage.dirUnset })
                            }
                        },
                    )
                }
            }

            // ---- 歌曲缓存区：无损流落盘（桌面）与 ExoPlayer 磁盘流缓存（安卓） ----
            if (state.songCacheSupported) {
                // 行数是**算出来的**而不是写死的：清空之后两个清理动作会消失，
                // 写死会让分段卡片的末段圆角落到一个不存在的行上（首/末段判据按
                // index/total 算，见 LegacyListItem.segmentCorners）。
                val hasSongCache = state.songCacheEntries > 0
                val songCacheRows = 3 +
                    (if (hasSongCache) 2 else 0) +
                    (if (state.isRelocationSupported) 1 else 0) +
                    (if (isAndroid) 0 else 1)
                val formattedCapacity = formatBytes(state.songCacheCapacityBytes)
                val isCustomCapacity = isCustomSongCacheCapacity(state.songCacheCapacityBytes)
                var rowIndex = 0
                SettingsSection(s.storage.sectionSongCache) {
                    SettingsClickItem(
                        title = s.storage.cachedSongs,
                        subtitle = if (!hasSongCache) {
                            s.storage.cachedSongsEmpty
                        } else {
                            s.storage.cachedSongsSummary(
                                state.songCacheEntries,
                                formatBytes(state.songCacheBytes),
                                formattedCapacity,
                            )
                        },
                        index = rowIndex++,
                        total = songCacheRows,
                        icon = Icons.Filled.MusicNote,
                        onClick = onOpenSongCache,
                    )
                    // 离散预设档位（1G/2G/4G/8G）
                    SettingsSegmentedItem(
                        title = s.storage.cacheCapacity,
                        subtitle = if (isCustomCapacity) {
                            s.storage.customCapacitySubtitle(formattedCapacity)
                        } else {
                            s.storage.cacheCapacityNote
                        },
                        options = SONG_CACHE_CAPACITY_OPTIONS.map { it.second },
                        selectedIndex = songCacheCapacityIndex(state.songCacheCapacityBytes),
                        onSelect = { i ->
                            SONG_CACHE_CAPACITY_OPTIONS.getOrNull(i)?.let { model.setSongCacheCapacity(it.first) }
                        },
                        index = rowIndex++,
                        total = songCacheRows,
                        icon = Icons.Filled.Storage,
                    )
                    // 自定义上限输入
                    SettingsClickItem(
                        title = s.storage.customCapacity,
                        subtitle = if (isCustomCapacity) {
                            s.storage.customCapacitySubtitle(formattedCapacity)
                        } else {
                            s.storage.customCapacityCurrent(formattedCapacity)
                        },
                        index = rowIndex++,
                        total = songCacheRows,
                        icon = Icons.Filled.Edit,
                        onClick = { showCustomCapacityDialog = true },
                    )
                    // 没有缓存时**不渲染**这两个动作：`SettingsConfirmItem` 即使在
                    // enabled=false 时也仍然铺着 errorContainer，一行「看起来能点、
                    // 点了没反应」的红色按钮比没有这一行更糟。
                    if (hasSongCache) {
                        SettingsButtonItem(
                            text = s.storage.clearStaleCache,
                            subtitle = s.storage.clearStaleCacheNote,
                            index = rowIndex++,
                            total = songCacheRows,
                            icon = Icons.Filled.CleaningServices,
                            onClick = { model.clearSongCacheOlderThan(30) },
                        )
                        SettingsConfirmItem(
                            title = s.storage.clearSongCache,
                            subtitle = s.storage.clearSongCacheNote,
                            confirmTitle = s.storage.clearSongCacheConfirmTitle,
                            confirmMessage = s.storage.clearSongCacheConfirmMessage(
                                state.songCacheEntries,
                                formatBytes(state.songCacheBytes),
                            ),
                            onConfirm = { model.clearSongCache() },
                            index = rowIndex++,
                            total = songCacheRows,
                            icon = Icons.Filled.DeleteSweep,
                        )
                    }
                    if (state.isRelocationSupported) {
                        SettingsClickItem(
                            title = s.storage.migrateCacheDir,
                            subtitle = state.songCacheDirPath ?: s.storage.migrateCacheDirNote,
                            index = rowIndex++,
                            total = songCacheRows,
                            icon = Icons.AutoMirrored.Filled.DriveFileMove,
                            onClick = { pickCacheDir() },
                        )
                    }
                    if (!isAndroid) {
                        SettingsClickItem(
                            title = s.storage.openCacheDir,
                            subtitle = s.storage.openCacheDirNote,
                            index = rowIndex++,
                            total = songCacheRows,
                            icon = Icons.AutoMirrored.Filled.OpenInNew,
                            onClick = {
                                openDirOrNotify(AppModel.backend.songCache.cacheDirPath()) {
                                    s.storage.openCacheDirFailed
                                }
                            },
                        )
                    }
                }
            }

            // ---- 图片缓存区 ----
            SettingsSection(s.storage.sectionImageCache) {
                SettingsClickItem(
                    title = s.storage.imageCache,
                    subtitle = if (state.imageCacheBytes < 0) {
                        s.storage.imageCacheMeasuring
                    } else {
                        s.storage.imageCacheUsage(formatBytes(state.imageCacheBytes))
                    },
                    index = 0,
                    total = 2,
                    icon = Icons.Filled.PhotoLibrary,
                    onClick = null,
                )
                SettingsButtonItem(
                    text = s.storage.clearImageCache,
                    subtitle = s.storage.clearImageCacheNote,
                    index = 1,
                    total = 2,
                    icon = Icons.Filled.CleaningServices,
                    onClick = { model.clearImageCache() },
                )
            }

            SettingsNote(if (isAndroid) s.storage.noteAndroid else s.storage.noteDesktop)
        }
    }

    CpRouteScaffold(
        title = s.storage.screenTitle,
        onBack = onBack,
    ) { pageModifier -> body(pageModifier) }

    if (showCustomCapacityDialog) {
        CustomCapacityDialog(
            currentCapacityBytes = state.songCacheCapacityBytes,
            onConfirm = { bytes -> model.setSongCacheCapacity(bytes) },
            onDismiss = { showCustomCapacityDialog = false },
        )
    }

    pendingMigratePath?.let { targetPath ->
        CpAlertDialog(
            onDismissRequest = { pendingMigratePath = null },
            title = {
                CpText(
                    s.storage.migrateCacheDirConfirmTitle,
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            text = {
                CpText(
                    s.storage.migrateCacheDirConfirmMessage(targetPath),
                    style = MaterialTheme.typography.bodyMedium,
                    // 文案第二行才是**目标路径**：默认 maxLines = 1 时用户根本看不到
                    // 自己要迁去哪儿，只能盲点确认。
                    maxLines = Int.MAX_VALUE,
                )
            },
            confirmButton = {
                Button(
                    shape = MaterialTheme.shapes.large,
                    onClick = {
                        model.migrateCacheDir(targetPath)
                        pendingMigratePath = null
                    },
                ) {
                    CpText(s.storage.confirmMigrate)
                }
            },
            dismissButton = {
                TextButton(
                    shape = MaterialTheme.shapes.large,
                    onClick = { pendingMigratePath = null },
                ) {
                    CpText(s.common.dismiss)
                }
            },
        )
    }
}
