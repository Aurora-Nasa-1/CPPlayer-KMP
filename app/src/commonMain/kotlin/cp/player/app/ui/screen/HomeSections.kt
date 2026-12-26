package cp.player.app.ui.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.anim.coverFlightSource
import cp.player.app.ui.component.BentoCard
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpToggleChip
import cp.player.app.ui.component.MorphingShape
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.cpBounceClickable
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.desktopCarouselWheelScroll
import cp.player.app.ui.component.formatDurationShort
import cp.player.app.ui.component.rememberTrackMenuActions
import cp.player.app.ui.model.NewSongRegion
import cp.player.app.ui.model.PlaylistSource
import cp.player.app.ui.theme.CpExpTitle
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.insights.AnnualReportData
import cp.player.core.music.ArtistSummary
import cp.player.core.music.BannerItem
import cp.player.core.music.RankingSummary
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ============================================================ 模块

/**
 * 焦点图轮播。
 *
 * 自动翻页只做「用户没在手动翻」的时候：手动滑动期间再触发一次 `animateScrollToPage`
 * 会和手势抢控制权，表现为「滑到一半被弹走」。
 */
@Composable
internal fun BannerCarousel(
    banners: List<BannerItem>,
    onClick: (BannerItem) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = CpSpacing.desktopFocusHeight,
) {
    if (banners.isEmpty()) return
    val pagerState = rememberPagerState(pageCount = { banners.size })
    val scope = rememberCoroutineScope()

    if (banners.size > 1) {
        LaunchedEffect(banners.size) {
            while (true) {
                delay(BANNER_AUTO_ADVANCE_MS)
                if (!pagerState.isScrollInProgress) {
                    scope.launch {
                        pagerState.animateScrollToPage((pagerState.currentPage + 1) % banners.size)
                    }
                }
            }
        }
    }

    // 高度不再写死：按网易云焦点图固有宽高比（约 2.35:1）由可用宽度反推，手机端得到
    // 与图片一致的高度、不再上下硬裁；参数 height 仅作超宽屏（桌面无日推时的顶部焦点位）
    // 的高度上限（默认 desktopFocusHeight），避免全宽焦点图在宽窗里被放成巨幅。
    // 调用处不再各传 176 / 168 这类端特有写死高度，三端共用同一套比例 + 上限。
    // ⚠️ 比例高度必须真的挂在 Box 上：HorizontalPager(fillMaxSize) 需要确定高度，
    // 否则 Box 退化成「按内容高度」，整条横幅会塌成一行标题那么高（移动端实测）。
    Box(
        modifier
            .heightIn(max = height)
            .aspectRatio(2.35f),
        contentAlignment = Alignment.BottomCenter,
    ) {
        HorizontalPager(
            state = pagerState,
            // 横幅嵌在首页纵向列表里（桌面/平板走 ScrollColumn、手机走 LazyScrollColumn），
            // 与歌手专辑轮播是同一个坑：原生只吃水平滚轮分量，纯垂直滚轮被外层页面消费，
            // 于是横幅此前在桌面端只能靠自动轮播或触摸板横扫，鼠标滚轮悬停时滚不动。
            // 注意这里不用 desktopPagerMouseControl（Initial 抢先接管）：那是整页切换语义，
            // 会让鼠标停在横幅上时整页上下滚不动；横幅只是页面里的一段横向内容，
            // 应与 LazyScrollRow 一致用 Final 兜底——页面滚到头才把剩余滚轮转成翻页。
            modifier = Modifier.fillMaxSize()
                .desktopCarouselWheelScroll(
                    onScrollLeft = {
                        val target = (pagerState.currentPage - 1).coerceAtLeast(0)
                        if (target != pagerState.currentPage) {
                            scope.launch { pagerState.animateScrollToPage(target) }
                        }
                    },
                    onScrollRight = {
                        val target = (pagerState.currentPage + 1).coerceAtMost(banners.lastIndex)
                        if (target != pagerState.currentPage) {
                            scope.launch { pagerState.animateScrollToPage(target) }
                        }
                    },
                    canScrollForward = { pagerState.currentPage < banners.lastIndex },
                    canScrollBackward = { pagerState.currentPage > 0 },
                ),
        ) { page ->
            val banner = banners[page]
            // 同 DailyMixCard：白字只在图**真的画出来**之后才用。否则浅色主题下
            // 标题是白字压浅色容器，等于没有。
            var loaded by remember(banner.imageUrl) { mutableStateOf(false) }
            val bannerInteraction = remember { MutableInteractionSource() }
            Surface(
                onClick = { onClick(banner) },
                modifier = Modifier.fillMaxSize().cpPressScale(bannerInteraction, pressedScale = 0.97f),
                shape = MaterialTheme.shapes.extraLarge,
                color = cpCardSurface(),
                interactionSource = bannerInteraction,
            ) {
                Box(Modifier.fillMaxSize()) {
                    // 占位块常驻底层：图没到 / 挂了时横幅仍是一块有内容的色块，
                    // 而不是一块空壳。
                    CpCoverPlaceholder(
                        modifier = Modifier.fillMaxSize(),
                        corner = 28.dp,
                        animated = false,
                    )
                    AsyncImage(
                        model = rememberCoverImageRequest(banner.imageUrl, targetPx = 1024, cropSquare = false),
                        contentDescription = banner.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        onSuccess = { loaded = true },
                        onError = { loaded = false },
                    )
                    if (loaded) {
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.verticalGradient(
                                    // ⚠️ 用分数 colorStops：写绝对像素时 `startY` 一旦越过元素高度，
                                    // 方向会翻转、整块被 clamp 成末色。
                                    0.35f to Color.Transparent,
                                    1f to Color.Black.copy(alpha = 0.62f),
                                )
                            )
                        )
                    }
                    if (banner.title.isNotBlank()) {
                        CpText(
                            text = banner.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (loaded) Color.White else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(
                                    start = 20.dp,
                                    // 指示器钉在右下角：标题必须给它让出位置，
                                    // 否则长标题会被圆点压住尾巴。
                                    end = if (banners.size > 1) 100.dp else 20.dp,
                                    bottom = 30.dp,
                                ),
                        )
                    }
                    if (banners.size > 1) {
                        // 指示器画在**页内**而不是 pager 外面：它要跟着这一页的
                        // 「图到底加载出来没有」换配色 —— 压在图上是白点，
                        // 落在浅色占位块上必须是主题色，否则白点直接看不见。
                        BannerDots(
                            count = banners.size,
                            current = pagerState.currentPage,
                            onImage = loaded,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 20.dp, bottom = 30.dp),
                        )
                    }
                }
            }
        }
    }
}

private const val BANNER_AUTO_ADVANCE_MS = 7000L

/**
 * 焦点图指示器。
 *
 * @param onImage 当前这一页的图是否真的画出来了。压在图上的白点落在浅色占位块上会消失，
 *   所以这个状态必须传进来，不能写死颜色。
 */
@Composable
private fun BannerDots(
    count: Int,
    current: Int,
    onImage: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            val selected = index == current
            val width by animateFloatAsState(
                targetValue = if (selected) 20f else 8f,
                // 尺寸属于 spatial（可回弹），与 M3 指示器的行为一致。
                animationSpec = CpMotion.spatialFast(),
                label = "bannerDotWidth",
            )
            val active = if (onImage) Color.White else MaterialTheme.colorScheme.primary
            val inactive = if (onImage) Color.White.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant
            Box(
                Modifier
                    .size(width = width.dp, height = 6.dp)
                    .clip(CircleShape)
                    .background(if (selected) active else inactive)
            )
        }
    }
}

/**
 * 首页通用区块：标题 + 可选副标题 + 右侧动作，下面是内容。
 *
 * 全页统一走它，避免每个区块各自拼 `Surface` + `Row` + 字号 —— 那正是上一版
 * 「推荐歌单」「热门歌单」两块看起来像两个不同页面拼在一起的原因。
 *
 * @param contained 是否给整块套一层容器卡。
 *   - `true`（默认）：容器 + 内边距，用于**需要成组**的内容（排行榜的列表行、
 *     「快捷电台」的三张入口）——那些子项自身没有轮廓，不套容器会散在地上。
 *   - `false`：**不套容器**，标题直接落在页面背景上，子项自带封面/头像轮廓。
 *     用于「发现歌单 / 新碟上架 / 热门歌手」这类栅格区块。
 *
 *   ⚠️ 为什么要有这个开关：首页原先 7 个区块全是同一套
 *   `Surface(extraLarge, cpCardSurface())`，纵向排下来是一屏**等宽色带**，
 *   看不出主次，也读不出区块边界（看起来像一个东西重复了 7 遍）。
 *   把「子项自带轮廓」的那几个去掉容器后，容器只留给真正需要成组的区块，
 *   容器本身就从「每条都有的背景色」变成了**有意义的分组信号**。
 *
 *   ⚠️ 传 `false` 之前先确认子项自带轮廓（封面 / 头像 / 自带底色的行）。
 *   子项是纯文字的话，去掉容器后会直接飘在页面背景上，反而更难读。
 *
 * @param contentPadding 内容区左右内边距。默认 18dp；列表类内容（每行自带内边距）
 *   可以调小，否则会出现双重缩进。
 */
@Composable
internal fun HomeSectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    contained: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (!contained) {
        Column(modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            SectionTitleRow(
                title = title,
                subtitle = subtitle,
                trailing = trailing,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().padding(contentPadding)) { content() }
        }
        return
    }
    BentoCard(
        modifier = modifier.fillMaxWidth(),
        containerColor = cpCardSurface(),
        contentPadding = PaddingValues(bottom = 18.dp),
        fillHeight = false,
        // 激活预留的浮起层级：分组卡在非玻璃下补淡描边 + 轻阴影（浅 4dp / 深 1dp），
        // 与开放媒体墙拉开 L1/L0 层级；玻璃模式不加阴影，走模糊 + 玻璃描边（BentoCard 内部分支）。
        elevated = true,
    ) {
        SectionTitleRow(
            title = title,
            subtitle = subtitle,
            trailing = trailing,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
        )
        Spacer(Modifier.height(8.dp))
        Box(Modifier.padding(if (contentPadding == PaddingValues(0.dp)) PaddingValues(horizontal = 18.dp) else contentPadding)) { content() }
    }
}

/**
 * 区块标题行（首页专用档位）。
 *
 * 与 `SectionHeader` 的默认档位相比：字号 17sp / Medium（不做横向拉伸），
 * 并且**不再渲染副标题**。首页的大标题由首屏「为你推荐」承担，区块名只需定位；
 * 平板与桌面的首页卡片共用这一档，避免「手机上轻、宽屏上又变回 24sp ExtraBold」。
 */
@Composable
@Suppress("UNUSED_PARAMETER")
private fun SectionTitleRow(
    title: String,
    subtitle: String?,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            CpText(
                title,
                style = CpExpTitle.sectionCompact(title),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        trailing?.invoke()
    }
}

@Composable
private fun <T> HomeFilterChipRow(
    entries: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onChange: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        entries.forEach { entry ->
            CpToggleChip(
                checked = selected == entry,
                onCheckedChange = { checked -> if (checked) onChange(entry) },
                label = labelOf(entry),
            )
        }
    }
}

/**
 * 歌单来源分段。**横向可滚动**：窄屏上三个 ToggleButton 加标题会横向溢出，
 * 而分段控件一旦被裁掉一半，用户就看不到「还有别的来源」。
 */
@Composable
internal fun PlaylistSourceChips(
    selected: PlaylistSource,
    onChange: (PlaylistSource) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    HomeFilterChipRow(
        entries = PlaylistSource.entries,
        selected = selected,
        labelOf = { s.library.playlistSourceLabel(it.name) },
        onChange = onChange,
        modifier = modifier,
    )
}

/** 新歌速递的地区分段。五个选项在窄屏上必然放不下，同样走横向滚动。 */
@Composable
internal fun NewSongRegionChips(
    selected: NewSongRegion,
    onChange: (NewSongRegion) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    HomeFilterChipRow(
        entries = NewSongRegion.entries,
        selected = selected,
        labelOf = { s.library.newSongRegionLabel(it.name) },
        onChange = onChange,
        modifier = modifier,
    )
}

/**
 * 封面方块卡：1:1 封面 + 底部压暗渐变 + 标题 / 副标题。
 *
 * @param showSearchHint 点击后落到**搜索结果**而不是详情页时置 true，卡片右上角会出现
 *   一枚搜索图标 —— 让「点了会去哪」在点击之前就是可见的。
 */
@Composable
internal fun CoverTile(
    coverUrl: String?,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 封面圆角。
     *
     * ⚠️ 这里是 `Dp` 而不是 `Shape`，因为同一个值要同时喂给 `AsyncImage` 的
     * `clip()` 和 [CpCoverPlaceholder] 的 `corner` —— 后者只收 `Dp`。
     * **取值必须落在形状刻度上**：默认 20dp = `MaterialTheme.shapes.largeIncreased`；
     * 大卡片传 28dp = `shapes.extraLarge`。不要传 18 / 22 这类非标度值。
     */
    corner: Dp = 20.dp,
    showSearchHint: Boolean = false,
    flightKey: String? = null,
) {
    val overImage = !coverUrl.isNullOrBlank()
    val flightModifier = if (flightKey != null) Modifier.coverFlightSource(flightKey, corner) else Modifier
    val cardShape = cp.player.app.ui.theme.rememberCpCornerShape(corner)
    Column(
        modifier = modifier.fillMaxWidth().cpBounceClickable(shape = cardShape, onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).then(flightModifier)) {
            // 统一占位块永远铺在最底层。封面 URL 有值但图还没到 / 已经挂了时，
            // 只靠 AsyncImage 会留下一块空壳 —— 一个 1:1 的空白加底部一条孤零零的暗带，
            // 看起来像「渲染坏了」而不是「这张图暂时没有」。
            CpCoverPlaceholder(
                modifier = Modifier.fillMaxSize(),
                corner = corner,
                animated = false,
            )
            if (overImage) {
                AsyncImage(
                    model = rememberCoverImageRequest(coverUrl, targetPx = 512),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().clip(cardShape),
                    contentScale = ContentScale.Crop,
                )
            }
            // 压在图上的白字必须有兜底：没有封面时回落到主题色。
            val titleColor = if (overImage) Color.White else MaterialTheme.colorScheme.onSurface
            val subtitleColor =
                if (overImage) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant
            if (overImage) {
                Box(
                    Modifier.fillMaxSize().clip(cardShape).background(
                        // ⚠️ 分数 colorStops：绝对像素的 startY 一旦越过元素高度会翻转方向。
                        Brush.verticalGradient(
                            0.45f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.62f),
                        )
                    )
                )
            }
            Column(
                Modifier.align(Alignment.BottomStart)
                    .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            ) {
                CpText(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = titleColor,
                    maxLines = 1,
                )
                if (!subtitle.isNullOrBlank()) {
                    CpText(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor,
                        maxLines = 1,
                    )
                }
            }
            if (showSearchHint) {
                Surface(
                    shape = CircleShape,
                    color = if (overImage) Color.Black.copy(alpha = 0.42f)
                    else cpNestedSurface(),
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.Search, cpStrings().home.viewTracks,
                            tint = if (overImage) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 榜单封面卡（移动端横向列表用）。 */
@Composable
internal fun RankingTile(
    ranking: RankingSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val handleTileClick = {
        CoverFlight.openPlaylist(ranking.resourceId, ranking.coverUrl)
        onClick()
    }
    CoverTile(
        coverUrl = ranking.coverUrl,
        title = ranking.name,
        subtitle = ranking.updateFrequency,
        onClick = handleTileClick,
        flightKey = CoverFlight.playlistKey(ranking.resourceId),
        modifier = modifier,
    )
}

@Composable
internal fun ArtistTile(
    artist: ArtistSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.cpBounceClickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val avatarShape = CircleShape
            // 占位块常驻最底层，并勾一圈描边：深色主题下 primaryContainer 与卡片色非常接近，
            // 不描边的话整排歌手看起来就是 7 个「洞」，而不是 7 个待填充的头像位。
            Box(
                Modifier.fillMaxSize().clip(avatarShape).border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    shape = avatarShape,
                )
            ) {
                CpCoverPlaceholder(
                    modifier = Modifier.fillMaxSize(),
                    corner = 100.dp,
                    animated = false,
                )
            }
            if (!artist.avatarUrl.isNullOrBlank()) {
                AsyncImage(
                    model = rememberCoverImageRequest(artist.avatarUrl, targetPx = 256),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().clip(avatarShape),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        CpText(
            artist.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 新歌速递的曲目栅格：桌面两列、移动一列。 */
@Composable
internal fun NewSongGrid(
    songs: List<TrackSummary>,
    columns: Int,
    onPlay: (List<TrackSummary>, Int) -> Unit,
    onOptions: (TrackSummary) -> Unit,
) {
    if (songs.isEmpty()) return
    val safeColumns = columns.coerceAtLeast(1)
    // 按「隔列取样」而不是「连续切块」分列：这样左列拿到第 1、3、5… 首，
    // 曲目顺序是从左到右再换行，符合直觉；连续切块会变成先读完整列。
    val distributed = remember(songs, safeColumns) {
        List(safeColumns) { columnIndex ->
            songs.filterIndexed { index, _ -> index % safeColumns == columnIndex }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        distributed.forEachIndexed { columnIndex, columnTracks ->
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
            ) {
                columnTracks.forEachIndexed { indexInColumn, track ->
                    val originalIndex = columnIndex + indexInColumn * safeColumns
                    SongItem(
                        track = track,
                        index = originalIndex,
                        total = songs.size,
                        onClick = { onPlay(songs, originalIndex) },
                        onOptionsClick = { onOptions(track) },
                        actions = rememberTrackMenuActions(
                            track = track,
                            onPlay = { onPlay(songs, originalIndex) },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HomeAnnualRecapBanner(
    report: AnnualReportData,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    compact: Boolean = false,
) {
    val s = cpStrings()
    val durationText = formatDurationShort(report.totalMs, s)
    val bannerBrush = Brush.linearGradient(
        colors = listOf(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.tertiaryContainer,
        ),
    )
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable(onClick = onOpen),
    ) {
        if (compact) {
            // 窄屏将操作按钮折到下方独立行，避免把左侧标题/副标题挤成几字一行
            Column(
                modifier = Modifier
                    .background(bannerBrush)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AnnualRecapIconBadge(size = 48.dp, iconSize = 20.dp)
                    AnnualRecapTextBlock(
                        year = report.year,
                        durationText = durationText,
                        uniqueTrackCount = report.uniqueTrackCount,
                        titleMaxLines = 2,
                        subtitleMaxLines = 3,
                        textSpacing = 4.dp,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (report.coverMosaic.isNotEmpty()) {
                        AnnualCoverStack(
                            covers = report.coverMosaic,
                            tileSize = 34.dp,
                            maxCount = 3,
                            onCoverError = { url -> AppModel.reportBrokenListeningCover(null, url) },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    AnnualRecapActionButtons(
                        onDismiss = onDismiss,
                        onOpen = onOpen,
                        spacing = 8.dp,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .background(bannerBrush)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AnnualRecapIconBadge(size = 52.dp, iconSize = 22.dp)
                AnnualRecapTextBlock(
                    year = report.year,
                    durationText = durationText,
                    uniqueTrackCount = report.uniqueTrackCount,
                    titleMaxLines = 1,
                    subtitleMaxLines = 2,
                    textSpacing = 2.dp,
                    modifier = Modifier.weight(1f),
                )
                if (report.coverMosaic.isNotEmpty()) {
                    AnnualCoverStack(
                        covers = report.coverMosaic,
                        tileSize = 40.dp,
                        maxCount = 3,
                        onCoverError = { url -> AppModel.reportBrokenListeningCover(null, url) },
                    )
                }
                AnnualRecapActionButtons(
                    onDismiss = onDismiss,
                    onOpen = onOpen,
                    spacing = 4.dp,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AnnualRecapIconBadge(
    size: Dp,
    iconSize: Dp,
) {
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        MorphingShape(
            from = MaterialShapes.Sunny,
            to = MaterialShapes.Cookie9Sided,
            periodMillis = 3200,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(size),
        )
        Icon(
            imageVector = Icons.Filled.AutoAwesome,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun AnnualRecapTextBlock(
    year: Int,
    durationText: String,
    uniqueTrackCount: Int,
    titleMaxLines: Int,
    subtitleMaxLines: Int,
    textSpacing: Dp,
    modifier: Modifier = Modifier,
) {
    val ins = cpStrings().insights
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(textSpacing)) {
        CpText(
            text = ins.annualBannerTitle(year),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            maxLines = titleMaxLines,
        )
        CpText(
            text = ins.annualBannerSubtitle(durationText, uniqueTrackCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
            maxLines = subtitleMaxLines,
        )
    }
}

@Composable
private fun AnnualRecapActionButtons(
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    spacing: Dp,
) {
    val ins = cpStrings().insights
    Row(horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onDismiss) {
            CpText(ins.annualBannerDismiss)
        }
        Button(onClick = onOpen, shape = CircleShape) {
            CpText(ins.annualBannerAction, fontWeight = FontWeight.Bold)
        }
    }
}
