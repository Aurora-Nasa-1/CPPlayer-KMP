package cp.player.app.i18n

/**
 * 听歌报告 / 诊断 / 关于三页 + 日历组件的文案。
 *
 * `calendar` 单独成组是因为 `ListeningCalendar` 被「听歌报告」以外的页面复用过
 * （组件在 `ui/component`），它的文案不该挂在某个页面的组下。其余成员摊平在 `InsightsStrings`
 * 顶层，调用点统一走 `s.insights.xxx`。
 */
interface InsightStrings {
    // —— 听歌报告页（概览 / 习惯 / 最近三个 tab）——
    val screenTitle: String
    val tabOverview: String
    val tabHabits: String
    val tabRecent: String

    /** 写库失败时那条警告的标题；正文是原始错误串，刻意不译（见 `HealthScreen` 同款约定）。 */
    val writeErrorTitle: String

    val clearTitle: String
    val clearMessage: String
    val clearConfirmLabel: String

    val recentEmptyTitle: String
    val recentEmptyNote: String

    /** @param count 最近播放的曲目数。 */
    fun recentCount(count: Int): String

    /** 最近播放里不属于当前音源的行尾徽标。 */
    val recentOtherSourceBadge: String

    /** 最近播放顶部关于「其他音源不可播」的说明。 */
    val recentOtherSourceNote: String

    /** 尝试播放 / 入队其他音源曲目时的提示。 */
    val recentOtherSourceBlocked: String

    /** 本地文件在最近播放里的音源名。 */
    val recentLocalSource: String

    val metricToday: String
    val metricWeek: String
    val metricTotal: String
    val metricStreak: String
    val metricLongestStreak: String
    val metricUniqueTracks: String

    fun daysLabel(days: Int): String
    fun tracksLabel(count: Int): String

    val calendarTitle: String
    val calendarNote: String
    val calendarEmptyTitle: String
    val calendarEmptyNote: String

    /** 配色切换按钮的标签。 */
    fun paletteLabel(classicGreen: Boolean): String

    /** @param month 已去掉前导零的月份（1–12），由调用方从日期键拆出。 */
    fun dateTitle(year: String, month: String, day: String): String

    /** @param duration 已格式化的当天总时长；@param count 当天听过的首数。 */
    fun daySummary(duration: String, count: Int): String

    val metricCompletionRate: String
    val metricSkipRate: String
    val metricNewTracks: String

    /** 分母为 0 时比率无处可算，显示这个占位符（中英同形）。 */
    val noData: String

    val hourlyTitle: String
    val hourlyNote: String
    val weekdayTitle: String
    val weekdayNote: String

    val topArtistsTitle: String
    val topTracksTitle: String
    val rankedByPlayTime: String

    // —— 声音年轮（24 小时昼夜色环）——
    val sonicRingTitle: String
    val sonicRingNote: String
    val sonicRingExport: String
    val sonicRingExporting: String
    val sonicRingSaveDialogTitle: String
    val sonicRingSaved: String
    fun sonicRingSavedTo(path: String): String
    val sonicRingSaveFailed: String
    fun sonicRingPeakHour(hour: Int): String
    fun sonicRingHourDetail(hour: Int, duration: String, sharePercent: Int): String
    val sonicRingEmptyHint: String
    val sonicPersonaMidnight: String
    val sonicPersonaDawn: String
    val sonicPersonaNoon: String
    val sonicPersonaDusk: String
    val sonicPersonaIdle: String

    // —— 听歌记录与年度总结设置 ——
    val insightsSettingsTitle: String
    val insightsSettingsSubtitle: String
    val sectionRecording: String
    val recordingEnabledTitle: String
    val recordingEnabledNote: String
    val incognitoTitle: String
    val incognitoNote: String
    val minDurationTitle: String
    val minDurationNote: String
    fun secondsLabel(seconds: Int): String
    val sectionAnnualTiming: String
    val annualTimingModeTitle: String
    val annualTimingModeNote: String
    val annualModeWindow: String
    val annualModeAlways: String
    val annualModeManual: String
    val annualPreviewNowTitle: String
    val annualPreviewNowNote: String
    val annualResetPromptTitle: String
    val annualResetPromptNote: String
    val annualResetPromptDone: String
    val sectionBackup: String
    val exportHistoryTitle: String
    val exportHistoryNote: String
    fun exportHistorySuccess(count: Int): String
    val exportHistoryFailed: String
    val importHistoryTitle: String
    val importHistoryNote: String
    fun importHistorySuccess(added: Int, skipped: Int): String
    val importHistoryFailed: String
    fun clearYearTitle(year: Int): String
    fun clearYearConfirmMessage(year: Int): String

    // —— 年度总结入口、横幅与开场时机 ——
    val annualEntryBadge: String
    val annualEntryAction: String
    fun annualEntrySubtitle(year: Int, duration: String): String
    fun annualBannerTitle(year: Int): String
    fun annualBannerSubtitle(duration: String, tracks: Int): String
    val annualBannerAction: String

    // —— 云端听歌数据互通 ——
    val cloudSyncTitle: String
    val cloudSyncNote: String
    val cloudSyncRefresh: String
    val cloudSyncSyncing: String
    val cloudSyncWeek: String
    val cloudSyncMonth: String
    val cloudSyncAllTime: String
    val cloudSyncTotalDuration: String
    val cloudSyncTotalPlays: String
    val cloudSyncTodayPlays: String
    val cloudSyncEmpty: String
    val cloudSyncUnsupported: String
    val cloudSyncFailed: String
    fun cloudSyncPlayCount(count: Int): String

    // —— 不感兴趣歌曲列表（M3E）——
    val dislikeListTitle: String
    val dislikeListNote: String
    val dislikeListRefresh: String
    val dislikeListLoading: String
    val dislikeListEmptyTitle: String
    val dislikeListEmptyNote: String
    val dislikeListUnsupported: String
    val dislikeListFailed: String
    fun dislikeListCount(count: Int): String
    val annualBannerDismiss: String
    fun annualDialogTitle(year: Int): String
    fun annualDialogBody(duration: String, topArtist: String?): String
    val annualDialogOpen: String
    val annualDialogLater: String

    // —— M3E 年度总结沉浸故事页 ——
    fun annualScreenTitle(year: Int): String
    fun annualNoDataTitle(year: Int): String
    val annualNoDataNote: String
    val annualChapterNames: List<String>
    val annualBgmOn: String
    val annualBgmOff: String
    fun annualNowAuditioning(name: String): String
    val annualPrologueTag: String
    fun annualPrologueHeadline(year: Int): String
    val annualFirstTrackLabel: String
    val annualLatestTrackLabel: String
    val annualVolumeTag: String
    fun annualVolumeHeadline(hoursText: String): String
    fun annualVolumeMovieEquivalent(movies: Int): String
    fun annualActiveDays(days: Int): String
    fun annualDiscoveries(count: Int): String
    fun annualArtistsCount(count: Int): String
    fun annualAlbumsCount(count: Int): String
    fun annualLosslessShare(percent: Int): String
    val annualAnthemTag: String
    fun annualAnthemRepeats(count: Int): String
    fun annualAnthemStreak(count: Int): String
    fun annualAnthemPeakDay(dateKey: String, count: Int): String
    val annualMuseTag: String
    fun annualMuseShare(percent: Int): String
    fun annualMuseSignatureTrack(name: String): String
    val annualTopAlbumsTitle: String
    val annualRhythmTag: String
    fun annualPeakMonthLabel(month: Int, duration: String): String
    fun annualPeakDayTitle(dateKey: String): String
    fun annualStreakWindow(days: Int, start: String, end: String): String
    fun annualMonthShort(month: Int): String
    val annualHabitsTag: String
    val annualSourceBreakdownTitle: String
    fun annualSourceName(sourceType: String): String
    val annualLatestNightTitle: String
    fun annualLatestNightTime(dateKey: String, hhmm: String): String
    val annualPersonaTag: String
    fun annualPersonaTitle(id: cp.player.core.insights.ListeningPersonaId): String
    fun annualPersonaQuote(id: cp.player.core.insights.ListeningPersonaId): String
    val annualRadarLabels: List<String>
    val annualRadarTitle: String
    val annualHourlyStripTitle: String
    fun annualChapterProgress(current: Int, total: Int): String
    val annualFinaleTag: String
    fun annualFinaleHeadline(year: Int): String
    val annualSavePlaylist: String
    fun annualPlaylistSaved(name: String): String
    val annualPlayTopTracks: String
    val annualExportPoster: String
    val annualExportStoryCard: String
    val annualPosterSaved: String
    val annualPosterFailed: String
    val annualShareSummary: String
    fun annualShareBody(year: Int, duration: String, topTrack: String?, topArtist: String?): String
    fun annualPlaylistTitle(year: Int): String
    val annualAiBadgeAi: String
    val annualAiBadgeLocal: String
    val annualAiRefreshing: String
    val annualAiRefreshAction: String
    val annualAiUpdatedToast: String
    val annualAiRefreshSkippedToast: String
    val annualAiHideNotes: String
    val annualAiShowNotes: String
    val annualLyricEchoTag: String
    val annualAiLetterTitle: String
    val annualAiSetupPromptTitle: String
    val annualAiSetupPromptNote: String
    val annualAiSetupAction: String
    fun annualAiLensName(lens: cp.player.core.insights.AnnualNarrativeLens): String
    val annualNextMixTitle: String
    val annualNextMixSubtitle: String
    fun annualNextMixPlaylistTitle(targetYear: Int): String
    val annualNextMixGenerate: String
    val annualNextMixGenerating: String
    val annualNextMixPlay: String
    val annualNextMixSave: String
    val annualNextMixRefresh: String
    val annualNextMixFailed: String
    val annualPosterStyleClassic: String
    val annualPosterStyleChronicle: String

    // —— 诊断页 ——
    /**
     * ⚠️ **这一组只收「用户读得懂」的标题与说明**：接口名、耗时、等级码
     * （`OK` / `WARN` / `ERROR`）与后端返回的原始串都是技术内容，**刻意不译** ——
     * 诊断页的价值就在于原样透出，翻译它只会让人没法跟日志对上。
     */
    /** 顶栏清空按钮的图标语义 + 确认框的确认词。 */
    val healthClear: String
    val healthClearConfirmTitle: String

    /** @param count 现有调用记录条数。 */
    fun healthClearConfirmMessage(count: Int): String

    fun healthAllCount(count: Int): String
    val healthErrorsOnly: String
    val healthEmptyRecords: String

    val levelOk: String
    val levelWarning: String
    val levelError: String

    /** @param status 已按当前语言取好的等级词。 */
    fun overallStatus(status: String): String

    /** @param total 记录总数（「最近 100 条」是页面既有口径，故写死在文案里）。 */
    fun overviewNote(total: Int): String

    /** 拼在日志行末尾的「· 回退自 X」片段，含前导分隔符。 */
    fun fallbackFrom(source: String): String

    val rawResponseTitle: String
    val close: String

    // —— 关于与支持页 ——
    val sectionVersion: String
    val currentVersion: String
    val commitHash: String
    val checkUpdate: String
    val checking: String

    /** @param version 形如 `1.2.0`（不含前缀 `v`，由文案自己加）。 */
    fun updateFound(version: String): String

    val upToDate: String

    val sectionProject: String
    val githubRepo: String
    val sectionMaintainer: String
    val maintainerRole: String
    val sectionSupport: String
    val supportTitle: String
    val supportNote: String

    val updateDialogTitle: String
    val changelog: String
    val downloadUpdate: String

    // —— 听歌日历墙（`ListeningCalendar` / 月视图 / 图例）与时长格式化 ——
    val calendar: Calendar

    interface Calendar {
        /** 周一到周日的缩写，与 `Insights.weekdayIndexOf` 的「周一 = 0」对齐。 */
        val weekdayLabels: List<String>

        val legendLess: String
        val legendMore: String

        /** 整面墙的读屏概述：逐格挂语义会让读屏用户划几百次。 */
        fun overviewDescription(weeks: Int, recordedDays: Int): String

        // —— 时长格式化（`formatDurationShort` / `formatDurationCompact`）——
        val noPlayback: String
        fun hoursAndMinutes(hours: Long, minutes: Long): String
        fun hoursLabel(hours: Long): String
        fun minutesLabel(minutes: Long): String
        val underOneMinute: String

        val compactZero: String
        fun compactMinutes(minutes: Long): String

        /** @param value 已按「最多一位小数」拼好的小时数文本（如 `3` / `3.5`）。 */
        fun compactHours(value: String): String
    }
}

object InsightStringsZh : InsightStrings {
    override val screenTitle = "听歌报告"
    override val tabOverview = "概览"
    override val tabHabits = "习惯"
    override val tabRecent = "最近"

    override val writeErrorTitle = "统计可能不完整"

    override val clearTitle = "清空听歌记录"
    override val clearMessage = "将删除全部收听历史与统计。此操作无法恢复。"
    override val clearConfirmLabel = "清空"

    override val recentEmptyTitle = "还没有最近播放"
    override val recentEmptyNote = "播放歌曲后会显示在这里"
    override fun recentCount(count: Int) = "完整历史列表 · 共 $count 首"
    override val recentOtherSourceBadge = "其他音源"
    override val recentOtherSourceNote = "其他音源的歌曲已置灰，切换音源后可播放"
    override val recentOtherSourceBlocked = "其他音源的歌曲不可播放或加入队列"
    override val recentLocalSource = "本地"

    override val metricToday = "今日"
    override val metricWeek = "本周"
    override val metricTotal = "累计"
    override val metricStreak = "当前连续"
    override val metricLongestStreak = "最长连续"
    override val metricUniqueTracks = "听过曲目"
    override fun daysLabel(days: Int) = "$days 天"
    override fun tracksLabel(count: Int) = "$count 首"

    override val calendarTitle = "听歌日历"
    override val calendarNote = "一天一格，颜色 = 当天收听时长"
    override val calendarEmptyTitle = "还没有收听记录"
    override val calendarEmptyNote = "播放任意歌曲后，这里会开始记录你的听歌习惯"
    override fun paletteLabel(classicGreen: Boolean) =
        if (classicGreen) "配色：经典绿" else "配色：跟随主题"

    override fun dateTitle(year: String, month: String, day: String) = "$year 年 $month 月 $day 日"
    override fun daySummary(duration: String, count: Int) = "$duration · $count 首"

    override val metricCompletionRate = "完播率"
    override val metricSkipRate = "跳过率"
    override val metricNewTracks = "新歌发现"
    override val noData = "—"

    override val hourlyTitle = "作息分布"
    override val hourlyNote = "按小时累计的收听时长"
    override val weekdayTitle = "一周分布"
    override val weekdayNote = "周一到周日"

    override val topArtistsTitle = "常听歌手"
    override val topTracksTitle = "常听歌曲"
    override val rankedByPlayTime = "按收听时长"

    override val sonicRingTitle = "声音年轮"
    override val sonicRingNote = "24 小时昼夜色环映射你的听歌节律，点击扇区查看时段详情"
    override val sonicRingExport = "导出年轮卡"
    override val sonicRingExporting = "正在生成…"
    override val sonicRingSaveDialogTitle = "保存声音年轮卡片"
    override val sonicRingSaved = "声音年轮卡片已保存"
    override fun sonicRingSavedTo(path: String) = "声音年轮卡片已保存到 $path"
    override val sonicRingSaveFailed = "声音年轮卡片保存失败"
    override fun sonicRingPeakHour(hour: Int) = "巅峰时段 ${hour.toString().padStart(2, '0')}:00"
    override fun sonicRingHourDetail(hour: Int, duration: String, sharePercent: Int) =
        "${hour.toString().padStart(2, '0')}:00 – ${((hour + 1) % 24).toString().padStart(2, '0')}:00 · $duration（占全天 $sharePercent%）"
    override val sonicRingEmptyHint = "开始听歌后，这里会为你绘制专属的 24 小时昼夜声色年轮"
    override val sonicPersonaMidnight = "深夜漫游者"
    override val sonicPersonaDawn = "晨光序曲"
    override val sonicPersonaNoon = "白昼专注者"
    override val sonicPersonaDusk = "黄昏拾音人"
    override val sonicPersonaIdle = "静待第一声"

    override val insightsSettingsTitle = "听歌记录与年度总结"
    override val insightsSettingsSubtitle = "采集开关、无痕模式、过滤门槛、导出备份与年度弹出时机"
    override val sectionRecording = "听歌记录采集"
    override val recordingEnabledTitle = "记录本地听歌历史"
    override val recordingEnabledNote = "按月追加保存在本地，用于听歌日历、声音年轮与年度总结"
    override val incognitoTitle = "无痕收听模式"
    override val incognitoNote = "开启后暂停记录听歌时长，也不会同步至外部打卡平台"
    override val minDurationTitle = "最低有效收听门槛"
    override val minDurationNote = "单次播放低于该时长将忽略，避免快速切歌刷榜"
    override fun secondsLabel(seconds: Int) = "$seconds 秒"
    override val sectionAnnualTiming = "年度总结展示时机"
    override val annualTimingModeTitle = "首页横幅与提示时机"
    override val annualTimingModeNote = "控制何时主动展示年度总结提醒；无论如何设置，随时都可从「听歌报告」进入"
    override val annualModeWindow = "年末与新年季（12月15日–1月15日）"
    override val annualModeAlways = "全年首页常驻横幅"
    override val annualModeManual = "仅手动进入（关闭主动提醒）"
    override val annualPreviewNowTitle = "立即体验年度总结"
    override val annualPreviewNowNote = "不受日期限制，直接打开当年（或最近有记录年份）的年度总结"
    override val annualResetPromptTitle = "重置本年度提醒状态"
    override val annualResetPromptNote = "清除「当年已提示 / 已关闭横幅」标记，立即在黄金窗口重新触发"
    override val annualResetPromptDone = "已重置年度总结提醒状态"
    override val sectionBackup = "记录备份与清理"
    override val exportHistoryTitle = "导出完整听歌记录 (.jsonl)"
    override val exportHistoryNote = "将全部播放历史导出为可阅读、可跨设备导入合并的 JSONL 文件"
    override fun exportHistorySuccess(count: Int) = "已导出 $count 条听歌记录"
    override val exportHistoryFailed = "导出听歌记录失败"
    override val importHistoryTitle = "导入并合并听歌记录 (.jsonl)"
    override val importHistoryNote = "按记录唯一标识自动去重，不覆盖本机已有历史"
    override fun importHistorySuccess(added: Int, skipped: Int) =
        if (skipped > 0) "已合并导入 $added 条记录（跳过 $skipped 行异常数据）" else "已合并导入 $added 条新记录"
    override val importHistoryFailed = "导入听歌记录失败"
    override fun clearYearTitle(year: Int) = "仅清空 $year 年记录"
    override fun clearYearConfirmMessage(year: Int) = "将删除 $year 年的全部收听历史与统计，其他年份不受影响。"

    override val annualEntryBadge = "年度总结"
    override val annualEntryAction = "打开年度回顾"
    override fun annualEntrySubtitle(year: Int, duration: String) = "$year 年已陪伴你 $duration · 点击进入 M3E 沉浸故事"
    override fun annualBannerTitle(year: Int) = "你的 $year 年度听歌总结已就绪"
    override fun annualBannerSubtitle(duration: String, tracks: Int) = "这一年聆听 $duration · 邂逅 $tracks 首旋律，点击开启回顾"
    override val annualBannerAction = "立即开启"

    override val cloudSyncTitle = "云端听歌数据"
    override val cloudSyncNote = "同步当前音源的听歌统计、排行与打卡状态"
    override val cloudSyncRefresh = "同步"
    override val cloudSyncSyncing = "同步中…"
    override val cloudSyncWeek = "近一周"
    override val cloudSyncMonth = "近一月"
    override val cloudSyncAllTime = "全部"
    override val cloudSyncTotalDuration = "累计时长"
    override val cloudSyncTotalPlays = "累计播放"
    override val cloudSyncTodayPlays = "今日播放"
    override val cloudSyncEmpty = "暂无云端听歌数据，点击同步拉取"
    override val cloudSyncUnsupported = "当前音源暂不支持云端听歌统计"
    override val cloudSyncFailed = "云端听歌数据拉取失败"
    override fun cloudSyncPlayCount(count: Int) = "$count 次"

    override val dislikeListTitle = "不感兴趣"
    override val dislikeListNote = "这些歌曲已从推荐流中过滤；上游接口为只读列表，点击歌曲可试听核对"
    override val dislikeListRefresh = "刷新"
    override val dislikeListLoading = "正在读取…"
    override val dislikeListEmptyTitle = "列表为空"
    override val dislikeListEmptyNote = "还没有标记为「不感兴趣」的歌曲"
    override val dislikeListUnsupported = "当前音源暂不支持读取「不感兴趣」列表"
    override val dislikeListFailed = "读取失败"
    override fun dislikeListCount(count: Int) = "$count 首"
    override val annualBannerDismiss = "暂不提示"
    override fun annualDialogTitle(year: Int) = "$year 声音年鉴已装订完成"
    override fun annualDialogBody(duration: String, topArtist: String?) =
        if (!topArtist.isNullOrBlank()) {
            "这一年你一共听了 $duration，$topArtist 是最常陪在你耳边的声音。要现在开启年度回顾吗？"
        } else {
            "这一年你一共听了 $duration。所有旋律与高光时刻都已整理妥当，要现在开启年度回顾吗？"
        }
    override val annualDialogOpen = "开启年度回顾"
    override val annualDialogLater = "稍后查看"

    override fun annualScreenTitle(year: Int) = "$year 年度听歌总结"
    override fun annualNoDataTitle(year: Int) = "$year 年还没有足够的听歌记录"
    override val annualNoDataNote = "至少累积 10 次收听或 30 分钟聆听后，这里就会为你生成专属的年度声音故事。"
    override val annualChapterNames = listOf("序幕", "体量", "单曲", "歌手", "节律", "癖好", "人格", "终章")
    override val annualBgmOn = "章节配乐中"
    override val annualBgmOff = "开启配乐"
    override fun annualNowAuditioning(name: String) = "正在试听 · $name"
    override val annualPrologueTag = "PROLOGUE · 年度初见"
    override fun annualPrologueHeadline(year: Int) = "$year 年的声浪，从这里被点亮"
    override val annualFirstTrackLabel = "年度第一首响起的歌"
    override val annualLatestTrackLabel = "最近一次停留在耳边的歌"
    override val annualVolumeTag = "VOLUME · 时间的重量"
    override fun annualVolumeHeadline(hoursText: String) = "这一年你用耳朵走过了 $hoursText"
    override fun annualVolumeMovieEquivalent(movies: Int) = "相当于连看约 $movies 场沉浸电影"
    override fun annualActiveDays(days: Int) = "$days 个听歌日"
    override fun annualDiscoveries(count: Int) = "$count 首新邂逅"
    override fun annualArtistsCount(count: Int) = "$count 位音乐人"
    override fun annualAlbumsCount(count: Int) = "$count 张专辑"
    override fun annualLosslessShare(percent: Int) = "无损 / Hi-Res 占比 $percent%"
    override val annualAnthemTag = "ANTHEM · 循环执念"
    override fun annualAnthemRepeats(count: Int) = "全年共播放 $count 遍"
    override fun annualAnthemStreak(count: Int) = "最高连续单曲循环 $count 遍"
    override fun annualAnthemPeakDay(dateKey: String, count: Int) = "$dateKey 单日循环了 $count 遍"
    override val annualMuseTag = "MUSE · 年度挚爱歌手"
    override fun annualMuseShare(percent: Int) = "占据了你全年 $percent% 的聆听时光"
    override fun annualMuseSignatureTrack(name: String) = "最常播代表作《$name》"
    override val annualTopAlbumsTitle = "年度常驻专辑"
    override val annualRhythmTag = "RHYTHM · 昼夜与四季"
    override fun annualPeakMonthLabel(month: Int, duration: String) = "${month}月听歌最浓 · $duration"
    override fun annualPeakDayTitle(dateKey: String) = "年度巅峰听歌日 · $dateKey"
    override fun annualStreakWindow(days: Int, start: String, end: String) = "最长连续 $days 天（$start ~ $end）"
    override fun annualMonthShort(month: Int) = "${month}月"
    override val annualHabitsTag = "HABITS · 你的收听癖好"
    override val annualSourceBreakdownTitle = "旋律从哪里来"
    override fun annualSourceName(sourceType: String) = when (sourceType) {
        "personal_fm" -> "私人漫游 FM"
        "daily" -> "每日推荐"
        "playlist" -> "精选歌单"
        "album" -> "专辑聆听"
        "search" -> "主动搜索"
        "listen_together" -> "一起听"
        "local" -> "本地无损曲库"
        else -> "曲库随心听"
    }
    override val annualLatestNightTitle = "最晚一次深夜戴上耳机"
    override fun annualLatestNightTime(dateKey: String, hhmm: String) = "$dateKey · $hhmm"
    override val annualPersonaTag = "PERSONA · 年度声音人格"
    override fun annualPersonaTitle(id: cp.player.core.insights.ListeningPersonaId) = when (id) {
        cp.player.core.insights.ListeningPersonaId.MIDNIGHT_WANDERER -> "深夜巡航浪漫派"
        cp.player.core.insights.ListeningPersonaId.DAWN_CHORUS -> "晨光序曲唤醒者"
        cp.player.core.insights.ListeningPersonaId.LOOP_ROMANTIC -> "单曲循环执念家"
        cp.player.core.insights.ListeningPersonaId.TRACK_EXPLORER -> "无界新声猎手"
        cp.player.core.insights.ListeningPersonaId.LOSSLESS_AUDIOPHILE -> "母带级声学信徒"
        cp.player.core.insights.ListeningPersonaId.ALL_DAY_COMPANION -> "全天候节拍同行者"
    }
    override fun annualPersonaQuote(id: cp.player.core.insights.ListeningPersonaId) = when (id) {
        cp.player.core.insights.ListeningPersonaId.MIDNIGHT_WANDERER -> "城市入睡之后，真正属于你的世界才在耳机里亮起。"
        cp.player.core.insights.ListeningPersonaId.DAWN_CHORUS -> "第一缕光线落下前，你已经用旋律为今天定好了节奏。"
        cp.player.core.insights.ListeningPersonaId.LOOP_ROMANTIC -> "遇到真正击中灵魂的那几分钟，你愿意反复停留一整晚。"
        cp.player.core.insights.ListeningPersonaId.TRACK_EXPLORER -> "你不愿重复昨天的歌单，总在下一首未知里收获惊喜。"
        cp.player.core.insights.ListeningPersonaId.LOSSLESS_AUDIOPHILE -> "呼吸、泛音与空间空气感，每一丝细节都值得被认真听见。"
        cp.player.core.insights.ListeningPersonaId.ALL_DAY_COMPANION -> "无论晴雨与忙碌间隙，音乐始终是你最稳妥的生活背景。"
    }
    override val annualRadarLabels = listOf("夜行深度", "探索广度", "专一执念", "沉浸完整")
    override val annualRadarTitle = "四维听歌雷达"
    override val annualHourlyStripTitle = "24 小时昼夜声波"
    override fun annualChapterProgress(current: Int, total: Int) = "第 $current / $total 章"
    override val annualFinaleTag = "FINALE · 封存这一年"
    override fun annualFinaleHeadline(year: Int) = "把 $year 的回响，存进下一年"
    override val annualSavePlaylist = "收藏为年度歌单"
    override fun annualPlaylistSaved(name: String) = "已创建本地歌单「$name」"
    override val annualPlayTopTracks = "连播年度 Top 曲目"
    override val annualExportPoster = "导出长图海报"
    override val annualExportStoryCard = "导出 1080×1920 故事卡"
    override val annualPosterSaved = "年度海报已保存"
    override val annualPosterFailed = "年度海报保存失败"
    override val annualShareSummary = "分享文字总结"
    override fun annualShareBody(year: Int, duration: String, topTrack: String?, topArtist: String?): String =
        buildString {
            append("我的 $year 年度听歌报告：累计聆听 $duration")
            if (!topArtist.isNullOrBlank()) append("，年度歌手是 $topArtist")
            if (!topTrack.isNullOrBlank()) append("，年度单曲是《$topTrack》")
            append("。— 来自 CPPlayer")
        }
    override fun annualPlaylistTitle(year: Int) = "$year 年度高频旋律"
    override val annualAiBadgeAi = "AI 声音编年史"
    override val annualAiBadgeLocal = "声音档案"
    override val annualAiRefreshing = "正在润色…"
    override val annualAiRefreshAction = "更新 AI 乐评"
    override val annualAiUpdatedToast = "已更新年度 AI 乐评"
    override val annualAiRefreshSkippedToast = "已保留当前解读，可稍后再试"
    override val annualAiHideNotes = "只看客观数据"
    override val annualAiShowNotes = "显示声音旁白"
    override val annualLyricEchoTag = "LYRIC ECHO · 真实歌词题记"
    override val annualAiLetterTitle = "写给这一年的声音短笺"
    override val annualAiSetupPromptTitle = "接入你的 AI，解锁年度乐评与歌词共鸣"
    override val annualAiSetupPromptNote = "仅发送脱敏年度摘要，支持 OpenAI / DeepSeek / Gemini / 本地 Ollama"
    override val annualAiSetupAction = "配置 AI"
    override fun annualAiLensName(lens: cp.player.core.insights.AnnualNarrativeLens) = when (lens) {
        cp.player.core.insights.AnnualNarrativeLens.RADIO_DJ -> "电台 DJ"
        cp.player.core.insights.AnnualNarrativeLens.SHARP_CRITIC -> "毒舌乐评"
        cp.player.core.insights.AnnualNarrativeLens.ARCHIVIST -> "档案员"
    }
    override val annualNextMixTitle = "跨年续章歌单"
    override val annualNextMixSubtitle = "顺着今年的听歌指纹，为你挑一打明年开篇继续听的新歌"
    override fun annualNextMixPlaylistTitle(targetYear: Int) = "$targetYear 续章预热"
    override val annualNextMixGenerate = "生成续章歌单"
    override val annualNextMixGenerating = "正在策划续章…"
    override val annualNextMixPlay = "播放续章"
    override val annualNextMixSave = "存为歌单"
    override val annualNextMixRefresh = "换一批"
    override val annualNextMixFailed = "暂无可延续的曲目，先收藏或播放几首歌试试"
    override val annualPosterStyleClassic = "数据年鉴"
    override val annualPosterStyleChronicle = "歌词题记"

    override val healthClear = "清空"
    override val healthClearConfirmTitle = "清空诊断记录"
    override fun healthClearConfirmMessage(count: Int) = "确定清空全部 $count 条调用记录吗？"
    override fun healthAllCount(count: Int) = "全部 $count"
    override val healthErrorsOnly = "仅异常"
    override val healthEmptyRecords = "暂无调用记录"

    override val levelOk = "健康"
    override val levelWarning = "存在警告"
    override val levelError = "存在错误"
    override fun overallStatus(status: String) = "综合状态：$status"
    override fun overviewNote(total: Int) = "最近 100 条综合判定 · 共 $total 条记录"
    override fun fallbackFrom(source: String) = " · 回退自 $source"

    override val rawResponseTitle = "API 原始返回内容"
    override val close = "关闭"

    override val sectionVersion = "版本信息"
    override val currentVersion = "当前版本"
    override val commitHash = "提交哈希"
    override val checkUpdate = "检查更新"
    override val checking = "正在检查..."
    override fun updateFound(version: String) = "发现新版本: v$version"
    override val upToDate = "已是最新版本"

    override val sectionProject = "项目信息"
    // 「GitHub」是品牌名，刻意保持原文（别当漏译改掉）。
    override val githubRepo = "GitHub 项目"
    override val sectionMaintainer = "维护者"
    override val maintainerRole = "创建者 & 主要维护者"
    override val sectionSupport = "支持项目"
    override val supportTitle = "支持本项目"
    override val supportNote = "在项目主页查看说明与支持方式"

    override val updateDialogTitle = "发现新版本"
    override val changelog = "更新日志"
    override val downloadUpdate = "下载更新"

    override val calendar: InsightStrings.Calendar = object : InsightStrings.Calendar {
        override val weekdayLabels = listOf("一", "二", "三", "四", "五", "六", "日")
        override val legendLess = "少"
        override val legendMore = "多"
        override fun overviewDescription(weeks: Int, recordedDays: Int) =
            "听歌日历，最近 $weeks 周，共 $recordedDays 天有收听记录"

        override val noPlayback = "没有收听"
        override fun hoursAndMinutes(hours: Long, minutes: Long) = "$hours 小时 $minutes 分"
        override fun hoursLabel(hours: Long) = "$hours 小时"
        override fun minutesLabel(minutes: Long) = "$minutes 分钟"
        override val underOneMinute = "不到 1 分钟"

        override val compactZero = "0 分"
        override fun compactMinutes(minutes: Long) = "$minutes 分"
        override fun compactHours(value: String) = "$value 小时"
    }
}

object InsightStringsEn : InsightStrings {
    override val screenTitle = "Listening report"
    override val tabOverview = "Overview"
    override val tabHabits = "Habits"
    override val tabRecent = "Recent"

    override val writeErrorTitle = "Stats may be incomplete"

    override val clearTitle = "Clear listening history"
    override val clearMessage = "This deletes all listening history and stats. It cannot be undone."
    override val clearConfirmLabel = "Clear"

    override val recentEmptyTitle = "No recent plays yet"
    override val recentEmptyNote = "Tracks you play will show up here"
    override fun recentCount(count: Int) =
        "Full history · $count ${if (count == 1) "track" else "tracks"}"
    override val recentOtherSourceBadge = "Other source"
    override val recentOtherSourceNote = "Tracks from other sources are dimmed. Switch source to play them."
    override val recentOtherSourceBlocked = "Tracks from other sources can't be played or queued."
    override val recentLocalSource = "Local"

    override val metricToday = "Today"
    override val metricWeek = "This week"
    override val metricTotal = "All time"
    override val metricStreak = "Current streak"
    override val metricLongestStreak = "Longest streak"
    override val metricUniqueTracks = "Tracks heard"
    override fun daysLabel(days: Int) = "$days ${if (days == 1) "day" else "days"}"
    override fun tracksLabel(count: Int) = "$count ${if (count == 1) "track" else "tracks"}"

    override val calendarTitle = "Listening calendar"
    override val calendarNote = "One cell per day; color = time listened that day"
    override val calendarEmptyTitle = "No listening records yet"
    override val calendarEmptyNote = "Play any track and your listening habits will start showing up here"
    override fun paletteLabel(classicGreen: Boolean) =
        if (classicGreen) "Palette: classic green" else "Palette: match theme"

    override fun dateTitle(year: String, month: String, day: String): String {
        val name = month.toIntOrNull()?.let { MONTH_ABBR.getOrNull(it - 1) } ?: return "$year-$month-$day"
        return "$name $day, $year"
    }

    override fun daySummary(duration: String, count: Int) =
        "$duration · $count ${if (count == 1) "track" else "tracks"}"

    override val metricCompletionRate = "Completion rate"
    override val metricSkipRate = "Skip rate"
    override val metricNewTracks = "New tracks"
    override val noData = "—"

    override val hourlyTitle = "By hour"
    override val hourlyNote = "Listening time totaled for each hour of the day"
    override val weekdayTitle = "By weekday"
    override val weekdayNote = "Monday through Sunday"

    override val topArtistsTitle = "Top artists"
    override val topTracksTitle = "Top tracks"
    override val rankedByPlayTime = "By listening time"

    override val sonicRingTitle = "Sonic Color Ring"
    override val sonicRingNote = "A 24-hour circadian color ring of your listening rhythm — tap any sector to inspect"
    override val sonicRingExport = "Export card"
    override val sonicRingExporting = "Rendering…"
    override val sonicRingSaveDialogTitle = "Save Sonic Ring Card"
    override val sonicRingSaved = "Sonic Ring card saved"
    override fun sonicRingSavedTo(path: String) = "Sonic Ring card saved to $path"
    override val sonicRingSaveFailed = "Failed to save Sonic Ring card"
    override fun sonicRingPeakHour(hour: Int) = "Peak ${hour.toString().padStart(2, '0')}:00"
    override fun sonicRingHourDetail(hour: Int, duration: String, sharePercent: Int) =
        "${hour.toString().padStart(2, '0')}:00–${((hour + 1) % 24).toString().padStart(2, '0')}:00 · $duration ($sharePercent%)"
    override val sonicRingEmptyHint = "Play some music to illuminate your 24-hour circadian listening ring"
    override val sonicPersonaMidnight = "Midnight Wanderer"
    override val sonicPersonaDawn = "Morning Ritual"
    override val sonicPersonaNoon = "Daylight Flow"
    override val sonicPersonaDusk = "Golden Hour"
    override val sonicPersonaIdle = "Awaiting First Note"

    override val insightsSettingsTitle = "Listening History & Annual Recap"
    override val insightsSettingsSubtitle = "Recording toggle, incognito mode, thresholds, export & recap timing"
    override val sectionRecording = "Recording"
    override val recordingEnabledTitle = "Record listening history"
    override val recordingEnabledNote = "Saved locally in monthly JSONL shards for calendar, Sonic Ring & annual recap"
    override val incognitoTitle = "Incognito listening"
    override val incognitoNote = "Pause local history logging and external scrobbling while enabled"
    override val minDurationTitle = "Minimum valid play duration"
    override val minDurationNote = "Plays shorter than this threshold are ignored to filter rapid skips"
    override fun secondsLabel(seconds: Int) = "${seconds}s"
    override val sectionAnnualTiming = "Annual Recap Timing"
    override val annualTimingModeTitle = "Home banner & prompt schedule"
    override val annualTimingModeNote = "Controls when the app surfaces your recap automatically; manual access is always available"
    override val annualModeWindow = "Year-end window (Dec 15 – Jan 15)"
    override val annualModeAlways = "Always show home banner"
    override val annualModeManual = "Manual only (no auto prompts)"
    override val annualPreviewNowTitle = "Open Annual Recap now"
    override val annualPreviewNowNote = "Launch the recap experience immediately regardless of date"
    override val annualResetPromptTitle = "Reset annual prompt state"
    override val annualResetPromptNote = "Clear the dismissed/prompted flag for the active recap year"
    override val annualResetPromptDone = "Annual prompt timing reset"
    override val sectionBackup = "Backup & Cleanup"
    override val exportHistoryTitle = "Export listening history (.jsonl)"
    override val exportHistoryNote = "Save all play records to a portable JSONL file"
    override fun exportHistorySuccess(count: Int) = "Exported $count listening records"
    override val exportHistoryFailed = "Failed to export listening history"
    override val importHistoryTitle = "Import & merge history (.jsonl)"
    override val importHistoryNote = "Deduplicates by record ID without overwriting local records"
    override fun importHistorySuccess(added: Int, skipped: Int) =
        if (skipped > 0) "Merged $added records ($skipped malformed lines skipped)" else "Merged $added new records"
    override val importHistoryFailed = "Failed to import listening history"
    override fun clearYearTitle(year: Int) = "Clear $year records only"
    override fun clearYearConfirmMessage(year: Int) = "Delete all listening history for $year. Other years remain untouched."

    override val annualEntryBadge = "Year Recap"
    override val annualEntryAction = "Open Recap"
    override fun annualEntrySubtitle(year: Int, duration: String) = "$duration together in $year · Tap for M3E interactive story"
    override fun annualBannerTitle(year: Int) = "Your $year Year in Music is ready"
    override fun annualBannerSubtitle(duration: String, tracks: Int) = "$duration listened across $tracks tracks — tap to relive it"
    override val annualBannerAction = "Explore"

    override val cloudSyncTitle = "Cloud Listening Data"
    override val cloudSyncNote = "Sync listening stats, rankings, and scrobble state from the active provider"
    override val cloudSyncRefresh = "Sync"
    override val cloudSyncSyncing = "Syncing…"
    override val cloudSyncWeek = "Week"
    override val cloudSyncMonth = "Month"
    override val cloudSyncAllTime = "All time"
    override val cloudSyncTotalDuration = "Total time"
    override val cloudSyncTotalPlays = "Total plays"
    override val cloudSyncTodayPlays = "Today"
    override val cloudSyncEmpty = "No cloud listening data yet. Tap Sync to fetch."
    override val cloudSyncUnsupported = "The active provider does not support cloud listening stats"
    override val cloudSyncFailed = "Failed to load cloud listening data"
    override fun cloudSyncPlayCount(count: Int) = "$count plays"

    override val dislikeListTitle = "Not Interested"
    override val dislikeListNote = "Filtered from recommendations. The upstream endpoint is read-only; tap any track to preview."
    override val dislikeListRefresh = "Refresh"
    override val dislikeListLoading = "Loading…"
    override val dislikeListEmptyTitle = "Nothing here"
    override val dislikeListEmptyNote = "You have not marked any tracks as not interested."
    override val dislikeListUnsupported = "The active provider does not support the dislike list."
    override val dislikeListFailed = "Failed to load"
    override fun dislikeListCount(count: Int) = if (count == 1) "1 track" else "$count tracks"
    override val annualBannerDismiss = "Dismiss"
    override fun annualDialogTitle(year: Int) = "Your $year Sonic Chronicle is ready"
    override fun annualDialogBody(duration: String, topArtist: String?) =
        if (!topArtist.isNullOrBlank()) {
            "You spent $duration in music this year, with $topArtist leading the soundtrack. Ready to unwrap your recap?"
        } else {
            "You spent $duration in music this year. Every highlight and rhythm is ready to unwrap."
        }
    override val annualDialogOpen = "Unwrap Recap"
    override val annualDialogLater = "Later"

    override fun annualScreenTitle(year: Int) = "$year Year in Music"
    override fun annualNoDataTitle(year: Int) = "Not enough listening data for $year yet"
    override val annualNoDataNote = "Listen to at least 10 plays or 30 minutes to unlock your expressive annual story."
    override val annualChapterNames = listOf("Prologue", "Volume", "Anthem", "Muse", "Rhythm", "Habits", "Persona", "Finale")
    override val annualBgmOn = "Soundtrack on"
    override val annualBgmOff = "Soundtrack"
    override fun annualNowAuditioning(name: String) = "Now playing · $name"
    override val annualPrologueTag = "PROLOGUE · FIRST SPARK"
    override fun annualPrologueHeadline(year: Int) = "How $year first began to sound"
    override val annualFirstTrackLabel = "First song played this year"
    override val annualLatestTrackLabel = "Most recent note on your ear"
    override val annualVolumeTag = "VOLUME · TIME IN SOUND"
    override fun annualVolumeHeadline(hoursText: String) = "$hoursText spent inside music"
    override fun annualVolumeMovieEquivalent(movies: Int) = "Roughly $movies feature films back-to-back"
    override fun annualActiveDays(days: Int) = "$days active days"
    override fun annualDiscoveries(count: Int) = "$count discoveries"
    override fun annualArtistsCount(count: Int) = "$count artists"
    override fun annualAlbumsCount(count: Int) = "$count albums"
    override fun annualLosslessShare(percent: Int) = "$percent% Lossless / Hi-Res"
    override val annualAnthemTag = "ANTHEM · ON REPEAT"
    override fun annualAnthemRepeats(count: Int) = "Played $count times this year"
    override fun annualAnthemStreak(count: Int) = "Longest streak: $count loops in a row"
    override fun annualAnthemPeakDay(dateKey: String, count: Int) = "$count plays on $dateKey alone"
    override val annualMuseTag = "MUSE · TOP ARTIST"
    override fun annualMuseShare(percent: Int) = "Held $percent% of your entire year"
    override fun annualMuseSignatureTrack(name: String) = "Signature track: $name"
    override val annualTopAlbumsTitle = "Top Albums"
    override val annualRhythmTag = "RHYTHM · SEASONS & HOURS"
    override fun annualPeakMonthLabel(month: Int, duration: String) = "Peak month: ${MONTH_ABBR.getOrElse(month - 1) { month.toString() }} · $duration"
    override fun annualPeakDayTitle(dateKey: String) = "Loudest day · $dateKey"
    override fun annualStreakWindow(days: Int, start: String, end: String) = "Longest $days-day streak ($start – $end)"
    override fun annualMonthShort(month: Int) = MONTH_ABBR.getOrElse(month - 1) { month.toString() }
    override val annualHabitsTag = "HABITS · LISTENING DNA"
    override val annualSourceBreakdownTitle = "Where the music came from"
    override fun annualSourceName(sourceType: String) = when (sourceType) {
        "personal_fm" -> "Personal FM"
        "daily" -> "Daily Picks"
        "playlist" -> "Playlists"
        "album" -> "Albums"
        "search" -> "Search"
        "listen_together" -> "Listen Together"
        "local" -> "Local Library"
        else -> "Library"
    }
    override val annualLatestNightTitle = "Latest late-night session"
    override fun annualLatestNightTime(dateKey: String, hhmm: String) = "$dateKey · $hhmm"
    override val annualPersonaTag = "PERSONA · SONIC IDENTITY"
    override fun annualPersonaTitle(id: cp.player.core.insights.ListeningPersonaId) = when (id) {
        cp.player.core.insights.ListeningPersonaId.MIDNIGHT_WANDERER -> "Midnight Wanderer"
        cp.player.core.insights.ListeningPersonaId.DAWN_CHORUS -> "Dawn Chorus"
        cp.player.core.insights.ListeningPersonaId.LOOP_ROMANTIC -> "Loop Romantic"
        cp.player.core.insights.ListeningPersonaId.TRACK_EXPLORER -> "Sonic Explorer"
        cp.player.core.insights.ListeningPersonaId.LOSSLESS_AUDIOPHILE -> "Hi-Res Purist"
        cp.player.core.insights.ListeningPersonaId.ALL_DAY_COMPANION -> "All-Day Companion"
    }
    override fun annualPersonaQuote(id: cp.player.core.insights.ListeningPersonaId) = when (id) {
        cp.player.core.insights.ListeningPersonaId.MIDNIGHT_WANDERER -> "When the city goes quiet, your headphones turn into a universe."
        cp.player.core.insights.ListeningPersonaId.DAWN_CHORUS -> "Before the morning rush begins, you already set the tempo."
        cp.player.core.insights.ListeningPersonaId.LOOP_ROMANTIC -> "When a song hits the nerve, you stay in those four minutes all night."
        cp.player.core.insights.ListeningPersonaId.TRACK_EXPLORER -> "Always chasing the next unfamiliar melody instead of replaying yesterday."
        cp.player.core.insights.ListeningPersonaId.LOSSLESS_AUDIOPHILE -> "Every breath, overtone, and room decay matters to your ears."
        cp.player.core.insights.ListeningPersonaId.ALL_DAY_COMPANION -> "Through busy hours and quiet pauses, music stayed beside you."
    }
    override val annualRadarLabels = listOf("Nocturnal", "Exploration", "Loyalty", "Immersion")
    override val annualRadarTitle = "4-Axis Sonic Radar"
    override val annualHourlyStripTitle = "24-Hour Circadian Pulse"
    override fun annualChapterProgress(current: Int, total: Int) = "$current / $total"
    override val annualFinaleTag = "FINALE · KEEP THE ECHO"
    override fun annualFinaleHeadline(year: Int) = "Carry $year forward"
    override val annualSavePlaylist = "Save as Local Playlist"
    override fun annualPlaylistSaved(name: String) = "Saved local playlist “$name”"
    override val annualPlayTopTracks = "Play Top Tracks"
    override val annualExportPoster = "Export Summary Poster"
    override val annualExportStoryCard = "Export 1080×1920 Card"
    override val annualPosterSaved = "Annual poster saved"
    override val annualPosterFailed = "Failed to save annual poster"
    override val annualShareSummary = "Share Text Recap"
    override fun annualShareBody(year: Int, duration: String, topTrack: String?, topArtist: String?): String =
        buildString {
            append("My $year in Music: $duration listened")
            if (!topArtist.isNullOrBlank()) append(", top artist $topArtist")
            if (!topTrack.isNullOrBlank()) append(", #1 track “$topTrack”")
            append(". — CPPlayer")
        }
    override fun annualPlaylistTitle(year: Int) = "$year Top Replay"
    override val annualAiBadgeAi = "AI Liner Notes"
    override val annualAiBadgeLocal = "Sonic Archive"
    override val annualAiRefreshing = "Updating…"
    override val annualAiRefreshAction = "Refresh AI notes"
    override val annualAiUpdatedToast = "Annual AI liner notes updated"
    override val annualAiRefreshSkippedToast = "Kept current notes for now"
    override val annualAiHideNotes = "Hide liner notes"
    override val annualAiShowNotes = "Show liner notes"
    override val annualLyricEchoTag = "LYRIC ECHO · VERBATIM LYRIC"
    override val annualAiLetterTitle = "A note on your year in sound"
    override val annualAiSetupPromptTitle = "Connect AI for deeper liner notes"
    override val annualAiSetupPromptNote = "Sends only a compact anonymized summary; works with OpenAI, DeepSeek, Gemini, or local Ollama"
    override val annualAiSetupAction = "Configure AI"
    override fun annualAiLensName(lens: cp.player.core.insights.AnnualNarrativeLens) = when (lens) {
        cp.player.core.insights.AnnualNarrativeLens.RADIO_DJ -> "Radio DJ"
        cp.player.core.insights.AnnualNarrativeLens.SHARP_CRITIC -> "Sharp Critic"
        cp.player.core.insights.AnnualNarrativeLens.ARCHIVIST -> "Archivist"
    }
    override val annualNextMixTitle = "Next Chapter Mix"
    override val annualNextMixSubtitle = "Fresh tracks curated from this year's sonic fingerprint to open the year ahead"
    override fun annualNextMixPlaylistTitle(targetYear: Int) = "$targetYear Next Chapter"
    override val annualNextMixGenerate = "Curate next year"
    override val annualNextMixGenerating = "Curating mix…"
    override val annualNextMixPlay = "Play mix"
    override val annualNextMixSave = "Save mix"
    override val annualNextMixRefresh = "Remix"
    override val annualNextMixFailed = "No continuation tracks ready yet—play or favorite a few songs first"
    override val annualPosterStyleClassic = "Data Recap"
    override val annualPosterStyleChronicle = "Lyric Chronicle"

    override val healthClear = "Clear"
    override val healthClearConfirmTitle = "Clear diagnostics log"
    override fun healthClearConfirmMessage(count: Int) =
        "Clear all $count ${if (count == 1) "record" else "records"}?"
    override fun healthAllCount(count: Int) = "All $count"
    override val healthErrorsOnly = "Errors only"
    override val healthEmptyRecords = "No call records yet"

    override val levelOk = "Healthy"
    override val levelWarning = "Warnings found"
    override val levelError = "Errors found"
    override fun overallStatus(status: String) = "Overall status: $status"
    override fun overviewNote(total: Int) =
        "Last 100 calls · $total ${if (total == 1) "record" else "records"} in all"
    override fun fallbackFrom(source: String) = " · fallback from $source"

    override val rawResponseTitle = "Raw API response"
    override val close = "Close"

    override val sectionVersion = "Version"
    override val currentVersion = "Current version"
    override val commitHash = "Commit hash"
    override val checkUpdate = "Check for updates"
    override val checking = "Checking for updates…"
    override fun updateFound(version: String) = "New version available: v$version"
    override val upToDate = "Up to date"

    override val sectionProject = "Project"
    // “GitHub” is a brand name — kept as-is on purpose (not a missing translation).
    override val githubRepo = "GitHub repository"
    override val sectionMaintainer = "Maintainer"
    override val maintainerRole = "Creator & lead maintainer"
    override val sectionSupport = "Support the project"
    override val supportTitle = "Support this project"
    override val supportNote = "See the project page for ways to support it"

    override val updateDialogTitle = "New version available"
    override val changelog = "Changelog"
    override val downloadUpdate = "Download update"

    override val calendar: InsightStrings.Calendar = object : InsightStrings.Calendar {
        override val weekdayLabels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        override val legendLess = "Less"
        override val legendMore = "More"
        override fun overviewDescription(weeks: Int, recordedDays: Int) =
            "Listening calendar, last $weeks ${if (weeks == 1) "week" else "weeks"}, " +
                "$recordedDays ${if (recordedDays == 1) "day" else "days"} with listening time"

        override val noPlayback = "No listening time"
        override fun hoursAndMinutes(hours: Long, minutes: Long) =
            "$hours ${if (hours == 1L) "hour" else "hours"} " +
                "$minutes ${if (minutes == 1L) "minute" else "minutes"}"
        override fun hoursLabel(hours: Long) = "$hours ${if (hours == 1L) "hour" else "hours"}"
        override fun minutesLabel(minutes: Long) = "$minutes ${if (minutes == 1L) "minute" else "minutes"}"
        override val underOneMinute = "Less than a minute"

        override val compactZero = "0 min"
        override fun compactMinutes(minutes: Long) = "$minutes min"
        override fun compactHours(value: String) = "$value hr"
    }
}

private val MONTH_ABBR = listOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun",
    "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
)
