package cp.player.app.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpConnectedChoice
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.ListeningCalendar
import cp.player.app.ui.component.ListeningCalendarLegend
import cp.player.app.ui.component.MonthListeningCalendar
import cp.player.app.ui.component.MorphingShape
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.formatDurationCompact
import cp.player.app.ui.component.formatDurationShort
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.core.insights.AnnualReportData
import cp.player.core.insights.DailyAgg
import cp.player.core.insights.HeatScale
import cp.player.core.insights.Insights
import cp.player.core.insights.InsightsSummary
import cp.player.core.insights.PlayRecord
import cp.player.core.insights.RankItem
import cp.player.core.scrobble.ScrobbleHubState
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.localDateTimeOf

// ============================================================
// 概览子卡片
// ============================================================

/** M3E 年度总结高光入口卡（全年常驻可进，支持切换可用年份）。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AnnualEntryHeroCard(
    report: AnnualReportData,
    availableYears: List<Int>,
    strings: CpStrings,
    onOpenAnnual: (Int) -> Unit,
) {
    val ins = strings.insights
    val durationText = formatDurationShort(report.totalMs, strings)
    val heroBrush = Brush.linearGradient(
        colors = listOf(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.tertiaryContainer,
        ),
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable { onOpenAnnual(report.year) },
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
    ) {
        Column(
            modifier = Modifier
                .background(heroBrush)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier.size(60.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MorphingShape(
                        from = MaterialShapes.Sunny,
                        to = MaterialShapes.Cookie9Sided,
                        periodMillis = 3200,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(60.dp),
                    )
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    CpText(
                        text = "${report.year} · ${ins.annualEntryBadge}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
                    )
                    CpText(
                        text = ins.annualBannerTitle(report.year),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        maxLines = 1,
                    )
                    CpText(
                        text = ins.annualEntrySubtitle(report.year, durationText),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                        maxLines = 2,
                    )
                }
                if (report.coverMosaic.isNotEmpty()) {
                    AnnualCoverStack(
                        covers = report.coverMosaic,
                        tileSize = 42.dp,
                        maxCount = 3,
                        onCoverError = { url -> AppModel.reportBrokenListeningCover(null, url) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    availableYears.take(3).forEach { y ->
                        Surface(
                            shape = CircleShape,
                            color = if (y == report.year) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.12f)
                            },
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onOpenAnnual(y) },
                        ) {
                            CpText(
                                text = y.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (y == report.year) {
                                    MaterialTheme.colorScheme.onTertiary
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
                Button(onClick = { onOpenAnnual(report.year) }, shape = CircleShape) {
                    CpText(ins.annualEntryAction, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** 外部服务打卡同步状态卡片（Last.fm 等）。 */
@Composable
internal fun ScrobbleSyncCard(
    scrobbleState: ScrobbleHubState,
    strings: CpStrings,
    onOpenScrobble: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable { onOpenScrobble() },
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    Icons.Filled.CloudSync,
                    contentDescription = null,
                    tint = if (scrobbleState.lastFmConnected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    CpText(
                        text = if (scrobbleState.lastFmConnected) {
                            strings.scrobble.insightsSyncConnected(
                                scrobbleState.lastFmUsername.orEmpty(),
                                scrobbleState.todayScrobbledCount,
                            )
                        } else {
                            strings.scrobble.insightsSyncDisconnected
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    if (scrobbleState.pendingQueueSize > 0) {
                        CpText(
                            text = strings.scrobble.pendingQueueCount(scrobbleState.pendingQueueSize),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            TextButton(onClick = onOpenScrobble) {
                CpText(strings.scrobble.insightsGoToSettings)
            }
        }
    }
}

/** 聆听日历热力墙卡片：年视图 / 月视图共用同一份 daily 与分档比例。 */
@Composable
internal fun ListeningCalendarCard(
    daily: List<DailyAgg>,
    scale: HeatScale,
    todayKey: String,
    green: Boolean,
    showYearCalendar: Boolean,
    strings: CpStrings,
    onSelectDay: (String) -> Unit,
    onToggleGreen: () -> Unit,
) {
    InsightCard {
        // 窗口是否使用年视图由 Material 3 Adaptive 的窗口尺寸类别决定；
        // 格子尺寸仍按当前卡片真实宽度计算，避免被页面留白或侧栏影响。
        // 两者共用同一份 daily 与同一套分档，绝不允许各算一套（否则同一天在两端颜色不同）。
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (showYearCalendar) {
                val gap = 3.dp
                // 单元格宽度按可用宽度反算，但**封顶 16dp**：不封顶时 1400dp 页面上
                // 单格会到 22dp 以上，整面墙变成一坨方块、失去「密度感」。
                val cell = ((maxWidth - gap * 52) / 53).coerceIn(5.dp, 16.dp)
                ListeningCalendar(
                    daily = daily,
                    scale = scale,
                    todayKey = todayKey,
                    classicGreen = green,
                    cellSize = cell,
                    gap = gap,
                    modifier = Modifier.align(Alignment.TopCenter),
                    onDayClick = onSelectDay,
                )
            } else {
                val now = remember { localDateTimeOf(currentTimeMillis()) }
                MonthListeningCalendar(
                    daily = daily,
                    scale = scale,
                    year = now.year,
                    month = now.month,
                    todayKey = todayKey,
                    classicGreen = green,
                    onDayClick = onSelectDay,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ListeningCalendarLegend(classicGreen = green)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onToggleGreen) {
                CpText(strings.insights.paletteLabel(green))
            }
        }
    }
}

/** 某一天的明细：当天听过什么。点击日历格后展开，让日历墙成为**导航入口**而不是装饰。 */
@Composable
internal fun SelectedDayCard(
    dayKey: String,
    records: List<PlayRecord>,
    strings: CpStrings,
) {
    // 日期键形如 `yyyy-MM-dd`，直接拆比再走一次日期库便宜，也不会引入时区换算的边界。
    val parts = remember(dayKey) { dayKey.split('-') }
    val dayLabel = remember(parts, strings) {
        val y = parts.getOrNull(0).orEmpty()
        val m = parts.getOrNull(1)?.trimStart('0').orEmpty()
        val d = parts.getOrNull(2)?.trimStart('0').orEmpty()
        strings.insights.dateTitle(y, m, d)
    }
    val dayRecords = remember(records, dayKey) {
        records.filter { Insights.dateKeyOf(it.startedAt) == dayKey }.sortedBy { it.startedAt }
    }
    val totalMs = dayRecords.sumOf { it.playedMs }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface(),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CpText(
                dayLabel,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
            CpText(
                strings.insights.daySummary(formatDurationShort(totalMs, strings), dayRecords.size),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            dayRecords.forEach { r ->
                Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                    CpText(
                        r.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    CpText(
                        formatDurationShort(r.playedMs, strings),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ============================================================
// 通用洞察组件
// ============================================================

/**
 * 听歌报告的统一卡片。
 *
 * 报告页的图表、排行、日历都落在同一档 surfaceContainerLow + extraLarge 圆角上，
 * 避免「有的块是裸内容、有的块是卡片」造成的节奏断裂。
 */
@Composable
internal fun InsightCard(
    modifier: Modifier = Modifier,
    spacing: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}

/**
 * 概览页大数字 Hero：总时长一句 `displayMedium` Black 收口，
 * 下方今日 / 本周 / 连续 / 最长 / 独立歌曲一行等分。
 *
 * 这是概览页的门面层布局替换（原六卡 `MetricGrid` 只在此处不用，
 * 函数本身保留 —— 习惯页仍在用）。六项数据一项不少，只是改成
 * 「一句大的 + 一行小的」层级，总时长用 `formatDurationShort` 拼完整
 * 「N 小时 N 分」而不是窄卡的极短格式 —— Hero 有整行宽度，不存在被裁的问题。
 */
@Composable
internal fun InsightsHeroMetrics(
    summary: InsightsSummary,
    strings: CpStrings,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CpText(
                    strings.insights.metricTotal,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                    maxLines = 1,
                )
                CpAutoSizeText(
                    formatDurationShort(summary.totalMs, strings),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    minFontSize = 24.sp,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                listOf(
                    formatDurationCompact(summary.todayMs, strings) to strings.insights.metricToday,
                    formatDurationCompact(summary.weekMs, strings) to strings.insights.metricWeek,
                    strings.insights.daysLabel(summary.currentStreak) to strings.insights.metricStreak,
                    strings.insights.daysLabel(summary.longestStreak) to strings.insights.metricLongestStreak,
                    strings.insights.tracksLabel(summary.uniqueTrackCount) to strings.insights.metricUniqueTracks,
                ).forEach { (value, label) ->
                    HeroMetricCell(value = value, label = label, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun HeroMetricCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        CpAutoSizeText(
            value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            minFontSize = 13.sp,
        )
        CpText(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
            maxLines = 2,
        )
    }
}

/**
 * 指标卡网格（习惯页继续使用；概览页已改 [InsightsHeroMetrics] 大数字 Hero）。
 *
 * 三列在手机上每张只有约 100dp，`headlineSmall` 的数字会被截成「2 小…」。
 * 这里按可用宽度降到两列，让六张卡排成 3×2；宽屏仍保持 3×2 的紧凑节奏。
 */
@Composable
internal fun MetricGrid(metrics: List<Pair<String, String>>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 560.dp) 3 else 2
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            metrics.chunked(columns).forEach { row ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    row.forEach { (value, label) ->
                        MetricCard(value = value, label = label, compact = columns == 2, modifier = Modifier.weight(1f))
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun MetricCard(
    value: String,
    label: String,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface(),
        modifier = modifier,
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CpText(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            CpAutoSizeText(
                value,
                // 两列时卡片内容宽度约 138dp；英文「1,284 tracks」在 headlineSmall
                // 下会溢出，降一档到 titleLarge 仍保持 M3E 的层级感；再放不下就缩字。
                style = if (compact) {
                    MaterialTheme.typography.titleLarge
                } else {
                    MaterialTheme.typography.headlineSmall
                },
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                minFontSize = 14.sp,
                // 兜底省略号由 CpText 自己接管：溢出时桌面端悬停可看全，
                // 这里不再手写 `overflow`（CpText 固定用 Ellipsis）。
            )
        }
    }
}

/**
 * 概览页排行行：左侧大号名次数字 + 名称/横条。
 *
 * 名次用 `headlineMedium` Black，前三名为 `primary`、其余 `onSurfaceVariant`；
 * 横条归一逻辑与普通 [RankRow] 一致（按最大值比例），只是名次列有了存在感。
 * 习惯页的歌曲榜仍用普通 [RankRow]，两处刻意不强行统一 —— 概览讲门面，习惯讲数据。
 */
@Composable
internal fun RankRowExpressive(rank: Int, item: RankItem, maxMs: Long, strings: CpStrings) {
    val rankColor = if (rank <= 3) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CpText(
            text = rank.toString(),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = rankColor,
            maxLines = 1,
            modifier = Modifier.widthIn(min = 36.dp),
        )
        RankBarColumn(
            item = item,
            maxMs = maxMs,
            labelStyle = MaterialTheme.typography.titleSmall,
            labelFontWeight = FontWeight.SemiBold,
            strings = strings,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 排行行：横条长度按最大值归一（习惯页歌曲榜继续使用）。 */
@Composable
internal fun RankRow(item: RankItem, maxMs: Long, strings: CpStrings) {
    RankBarColumn(
        item = item,
        maxMs = maxMs,
        labelStyle = MaterialTheme.typography.bodyLarge,
        labelFontWeight = null,
        strings = strings,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    )
}

@Composable
private fun RankBarColumn(
    item: RankItem,
    maxMs: Long,
    labelStyle: TextStyle,
    labelFontWeight: FontWeight?,
    strings: CpStrings,
    modifier: Modifier = Modifier,
) {
    val fraction = if (maxMs <= 0L) 0f else (item.playedMs.toFloat() / maxMs).coerceIn(0f, 1f)
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CpText(
                item.label,
                style = labelStyle,
                fontWeight = labelFontWeight,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            CpText(
                formatDurationShort(item.playedMs, strings),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(cpNestedSurface()),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

/**
 * 极简柱状图。
 *
 * 刻意不引图表库：这里只需要「若干等宽柱子」这一种形态，
 * 引一个图表库会为它带来主题适配、版本冲突与包体三份成本。
 */
@Composable
internal fun BarChart(values: List<Long>, labels: List<String>) {
    val max = values.maxOrNull() ?: 0L
    Row(
        Modifier.fillMaxWidth().height(112.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        values.forEachIndexed { index, v ->
            val fraction = if (max <= 0L) 0f else (v.toFloat() / max).coerceIn(0.02f, 1f)
            Column(
                Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height((84 * fraction).dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.primary),
                )
                CpText(
                    labels.getOrElse(index) { "" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Sona M3E 每日聆听胶囊柱状图：支持 7 天 / 30 天切换与点击柱条查看当日详情。
 */
@Composable
internal fun CpListeningDayChart(
    daily: List<DailyAgg>,
    strings: CpStrings,
) {
    val isZh = strings.insights.tabOverview == "概览"
    var windowIndex by remember { mutableIntStateOf(0) }
    val windowDays = if (windowIndex == 0) 7 else 30
    val bars = remember(daily, windowDays) {
        daily.sortedBy { it.date }.takeLast(windowDays)
    }
    var selectedDate by remember(bars) { mutableStateOf(bars.lastOrNull()?.date) }
    val selectedAgg = bars.firstOrNull { it.date == selectedDate } ?: bars.lastOrNull()
    val maxMs = (bars.maxOfOrNull { it.playedMs } ?: 0L).coerceAtLeast(1L)

    InsightCard(spacing = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                CpText(
                    text = if (isZh) "每日聆听趋势" else "Daily Listening Trend",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                selectedAgg?.let { agg ->
                    CpText(
                        text = "${agg.date} · ${formatDurationShort(agg.playedMs, strings)} (${agg.playCount}x)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            CpConnectedChoice(
                selectedIndex = windowIndex,
                labels = listOf(if (isZh) "7天" else "7D", if (isZh) "30天" else "30D"),
                onSelect = { windowIndex = it },
                modifier = Modifier.width(128.dp),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().height(118.dp),
            horizontalArrangement = Arrangement.spacedBy(if (bars.size > 14) 3.dp else 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            bars.forEachIndexed { idx, agg ->
                val isSelected = agg.date == selectedAgg?.date
                val targetFraction = (agg.playedMs.toFloat() / maxMs).coerceIn(0.08f, 1f)
                val animatedFraction by animateFloatAsState(
                    targetValue = targetFraction,
                    animationSpec = CpMotion.spatialFast(),
                    label = "day-bar-$idx",
                )
                val barColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
                    },
                    animationSpec = CpMotion.effects(),
                    label = "day-bar-color-$idx",
                )
                val labelText = when {
                    bars.size <= 7 -> agg.date.takeLast(5)
                    idx == 0 || idx == bars.lastIndex || idx == bars.size / 2 -> agg.date.takeLast(5)
                    else -> ""
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(MaterialTheme.shapes.small)
                        .clickable { selectedDate = agg.date },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((92 * animatedFraction).dp)
                            .clip(CircleShape)
                            .background(barColor),
                    )
                    Spacer(Modifier.height(4.dp))
                    CpText(
                        text = labelText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * 离屏预览夹具：只组合报告页的「卡片节奏」骨架（指标 / 图表 / 排行）。
 *
 * 真实页面依赖 `AppModel`，在 desktopTest 的离屏场景里会拉起后端初始化；
 * 这里用同一批私有组件与同一组间距常量出图，专门核对卡片圆角、内边距与区块间距。
 */
@Composable
internal fun InsightsReportPreview() {
    val strings = CpStrings.zh
    Column(
        Modifier.fillMaxWidth().padding(CpSpacing.pageHorizontal),
        verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
    ) {
        CpConnectedChoice(
            selectedIndex = 0,
            labels = listOf(strings.insights.tabOverview, strings.insights.tabHabits, strings.insights.tabRecent),
            onSelect = {},
        )
        Spacer(Modifier.height(12.dp))
        MetricGrid(
            listOf(
                "2.7 小时" to strings.insights.metricToday,
                "12.1 小时" to strings.insights.metricWeek,
                "286 小时" to strings.insights.metricTotal,
                "18 天" to strings.insights.metricStreak,
                "42 天" to strings.insights.metricLongestStreak,
                "1,284 首" to strings.insights.metricUniqueTracks,
            ),
        )
        Spacer(Modifier.height(20.dp))
        SectionHeader(title = strings.insights.hourlyTitle, supportingText = strings.insights.hourlyNote)
        Spacer(Modifier.height(8.dp))
        InsightCard {
            BarChart(
                values = listOf(0, 2, 5, 8, 12, 18, 24, 30, 36, 28, 20, 16, 22, 30, 34, 28, 24, 20, 18, 16, 12, 8, 4, 2),
                labels = (0..23).map { if (it % 6 == 0) it.toString() else "" },
            )
        }
        Spacer(Modifier.height(20.dp))
        SectionHeader(title = strings.insights.topArtistsTitle, supportingText = strings.insights.rankedByPlayTime)
        Spacer(Modifier.height(8.dp))
        InsightCard(spacing = 8.dp) {
            listOf(
                RankItem("a", "椎名林檎", 28_000_000L, 128),
                RankItem("b", "宇多田ヒカル", 21_000_000L, 96),
                RankItem("c", "東京事変", 15_000_000L, 72),
            ).forEach { item ->
                RankRow(item, 28_000_000L, strings)
            }
        }
    }
}
