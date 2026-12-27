package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpShapeBadge
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.legacySegmentGridShape
import cp.player.app.ui.component.rememberActiveProviderSupports
import cp.player.app.ui.component.rememberSegmentShape
import cp.player.app.ui.theme.CpText as Type
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.LocalSmoothCornersEnabled
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.TrackSummary
import cp.player.core.provider.ProviderCapability
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.localDateTimeOf

/** Real artwork with a static, readable failure state, including failed requests. */
@Composable
internal fun LandingArtwork(url: String?, modifier: Modifier = Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        Icon(
            Icons.Rounded.MusicNote, null,
            Modifier.fillMaxSize(0.3f), tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = rememberCoverImageRequest(url, targetPx = 512),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/** 根据本地小时数返回问候语（不依赖 kotlinx-datetime，走跨平台 localDateTimeOf）。 */
@Composable
internal fun homeTimeGreeting(): String {
    val isZh = cpStrings() === CpStrings.zh
    val hour = remember { localDateTimeOf(currentTimeMillis()).hour }
    return if (isZh) {
        when (hour) {
            in 5..10 -> "早上好"
            in 11..13 -> "中午好"
            in 14..17 -> "下午好"
            in 18..22 -> "晚上好"
            else -> "夜深了"
        }
    } else {
        when (hour) {
            in 5..11 -> "Good morning"
            in 12..17 -> "Good afternoon"
            in 18..22 -> "Good evening"
            else -> "Late night"
        }
    }
}

/** 短列表用同一组连缀圆角，曲名、艺人与封面整行可点。 */
@Composable
internal fun MobileDailyCompactList(
    songs: List<TrackSummary>,
    onPlayIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    limit: Int = 6,
) {
    val visible = songs.take(limit)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
        visible.forEachIndexed { index, track ->
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            Surface(
                onClick = { onPlayIndex(index) },
                interactionSource = interaction,
                shape = rememberSegmentShape(index, visible.size, pressed),
                color = cpCardSurface(),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LandingArtwork(track.coverUrl, Modifier.size(48.dp).clip(MaterialTheme.shapes.medium))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        CpText(track.name, style = Type.titleSmallEmphasized)
                        CpText(track.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (track.durationMs > 0 && LocalDensity.current.fontScale < 1.6f) {
                        CpText(
                            text = formatTimeMs(track.durationMs),
                            style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

internal data class HomeQuickEntry(
    val title: String,
    val subtitle: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val onClick: () -> Unit,
    val featured: Boolean = false,
)

@Composable
internal fun HomeQuickEntries(
    actions: HomeActions,
    dailyAvailable: Boolean,
    local: Boolean,
    modifier: Modifier = Modifier,
) {
    val strings = cpStrings()
    val home = strings.home
    val recommend = rememberActiveProviderSupports(ProviderCapability.RECOMMEND)
    val entries = buildList {
        if (!local) {
            add(HomeQuickEntry(home.localLibrary, home.localLibraryNote, Icons.Rounded.FolderOpen, actions.onOpenLocalLibrary))
            if (recommend) {
                add(HomeQuickEntry(home.personalFm, home.personalFmNote, Icons.Rounded.Radio, actions.onPlayPersonalFm, true))
            }
            add(
                HomeQuickEntry(
                    home.intelligenceTitle,
                    if (dailyAvailable) home.intelligenceNote else home.intelligenceNeedsDaily,
                    Icons.Rounded.Favorite,
                    actions.onOpenIntelligence,
                    true,
                ),
            )
        }
        add(HomeQuickEntry(home.recentTitle, home.recentNote, Icons.Rounded.History, actions.onOpenRecentPlays))
        if (local) {
            add(HomeQuickEntry(strings.navigation.likedMusic, "", Icons.Rounded.Favorite, actions.onOpenLiked))
            add(HomeQuickEntry(home.posterWall, "", Icons.Rounded.Album, actions.onOpenAlbumWall))
            add(HomeQuickEntry(strings.providerManagement.screenTitle, "", Icons.Rounded.Extension, actions.onOpenProviders))
        }
    }
    MusicShortcuts(entries, modifier)
}

internal fun shortcutColumns(width: Dp, count: Int, fontScale: Float): Int {
    val unit = (if (fontScale >= 1.4f) 212.dp else 140.dp)
    val capacity = ((width + CpSpacing.listRowGap) / (unit + CpSpacing.listRowGap)).toInt().coerceAtLeast(1)
    return when {
        count <= 1 || capacity == 1 -> 1
        count <= capacity -> count
        else -> 2
    }
}

@Composable
internal fun MusicShortcuts(entries: List<HomeQuickEntry>, modifier: Modifier = Modifier) {
    if (entries.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        val columns = shortcutColumns(maxWidth, entries.size, scale)
        val rows = entries.chunked(columns)
        val scheme = MaterialTheme.colorScheme
        val smooth = LocalSmoothCornersEnabled.current
        Column(verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
            rows.forEachIndexed { rowIndex, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                    row.forEachIndexed { index, entry ->
                        val interaction = remember { MutableInteractionSource() }
                        val pressed by interaction.collectIsPressedAsState()
                        val selected = entry.featured
                        val leading = if (selected) scheme.tertiaryContainer else scheme.secondaryContainer
                        val iconTint = if (selected) scheme.onTertiaryContainer else scheme.onSecondaryContainer
                        val connectedShape = legacySegmentGridShape(rowIndex, rows.size, index, row.size, smooth)
                        Surface(
                            onClick = entry.onClick,
                            shape = if (pressed) MaterialTheme.shapes.large else connectedShape,
                            color = cpCardSurface(),
                            contentColor = scheme.onSurface,
                            interactionSource = interaction,
                            modifier = Modifier.weight(1f).cpPressScale(interaction, pressedScale = 0.98f),
                        ) {
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val roomy = maxWidth >= 224.dp && scale < 1.4f
                                val narrow = maxWidth < 174.dp && scale < 1.4f
                                val icon: @Composable () -> Unit = {
                                    Box(
                                        Modifier.size(if (narrow) 36.dp else 44.dp)
                                            .background(leading, if (selected) MaterialTheme.shapes.medium else CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(entry.icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
                                    }
                                }
                                val label: @Composable () -> Unit = {
                                    CpText(entry.title, style = Type.titleSmallEmphasized, maxLines = if (roomy) 1 else 2)
                                    if (roomy && entry.subtitle.isNotBlank()) {
                                        CpText(entry.subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                    }
                                }
                                if (narrow) {
                                    Column(
                                        Modifier.fillMaxWidth().heightIn(min = 100.dp).padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                                    ) {
                                        icon()
                                        label()
                                    }
                                } else {
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        icon()
                                        Column(Modifier.weight(1f)) { label() }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class HomeGenrePreset(
    val titleZh: String,
    val titleEn: String,
    val queryZh: String,
    val queryEn: String,
)

private val HomeGenrePresets = listOf(
    HomeGenrePreset("华语精选", "Mandopop", "华语流行", "Mandopop"),
    HomeGenrePreset("深夜Lo-Fi", "Chill & Lo-Fi", "轻音乐", "Lo-Fi"),
    HomeGenrePreset("独立摇滚", "Indie & Rock", "独立摇滚", "Indie Rock"),
    HomeGenrePreset("爵士民谣", "Jazz & Folk", "爵士", "Jazz"),
)

/**
 * M3E 曲风探索卡片组：
 * - 移动端为 2×2 双列彩色容器卡
 * - 桌面端为 4 等分单行陈列
 * 复用 `CpShapeBadge` 形成高辨识度发现入口。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HomeGenreExploreCards(
    onSelectGenre: (String) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val isZh = cpStrings() === CpStrings.zh
    val colorScheme = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale
    val polygons = remember {
        listOf(
            MaterialShapes.Cookie9Sided,
            MaterialShapes.Burst,
            MaterialShapes.Clover4Leaf,
            MaterialShapes.Sunny,
        )
    }
    val icons = remember {
        listOf(
            Icons.Rounded.Album,
            Icons.Rounded.GraphicEq,
            Icons.Rounded.Radio,
            Icons.Rounded.Favorite,
        )
    }
    val containers = listOf(
        colorScheme.primaryContainer to colorScheme.onPrimaryContainer,
        colorScheme.secondaryContainer to colorScheme.onSecondaryContainer,
        colorScheme.tertiaryContainer to colorScheme.onTertiaryContainer,
        colorScheme.surfaceContainerHighest to colorScheme.onSurface,
    )
    val badgeContainers = listOf(
        colorScheme.primary to colorScheme.onPrimary,
        colorScheme.secondary to colorScheme.onSecondary,
        colorScheme.tertiary to colorScheme.onTertiary,
        colorScheme.primaryContainer to colorScheme.onPrimaryContainer,
    )

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = shortcutColumns(maxWidth, if (compact) 2 else 4, scale)
        val compactTile = maxWidth / columns < 208.dp
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            HomeGenrePresets.chunked(columns).forEachIndexed { rowIdx, rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowItems.forEachIndexed { colIdx, preset ->
                        val index = rowIdx * columns + colIdx
                        val (bg, fg) = containers[index % containers.size]
                        val (badgeBg, badgeFg) = badgeContainers[index % badgeContainers.size]
                        val title = if (isZh) preset.titleZh else preset.titleEn
                        val query = if (isZh) preset.queryZh else preset.queryEn
                        val interaction = remember { MutableInteractionSource() }
                        Surface(
                            onClick = { onSelectGenre(query) },
                            shape = MaterialTheme.shapes.large,
                            color = bg,
                            contentColor = fg,
                            interactionSource = interaction,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = if (compact) 72.dp else 80.dp)
                                .cpPressScale(interaction, pressedScale = 0.96f),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = if (compactTile) 10.dp else 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CpShapeBadge(
                                    icon = icons[index % icons.size],
                                    polygon = polygons[index % polygons.size],
                                    size = if (compactTile) 32.dp else 44.dp,
                                    containerColor = badgeBg,
                                    contentColor = badgeFg,
                                )
                                CpText(
                                    text = title,
                                    style = if (compactTile) Type.titleSmallEmphasized else Type.titleMediumEmphasized,
                                    color = fg,
                                    maxLines = 2,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
