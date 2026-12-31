package cp.player.app.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Storage
import cp.player.app.platform.isAndroidPlatform

/**
 * 常用、播放、存储、快捷键与 AI 设置入口定义。
 */
internal fun generalEntries(): List<SettingsEntry> = listOf(
    SettingsEntry(
        id = "appearance",
        group = SettingsGroup.ESSENTIAL,
        titleOf = { it.settings.itemAppearance.title },
        subtitleOf = { it.settings.itemAppearance.subtitle + " · " + it.appearance.themeMode },
        icon = Icons.Filled.Palette,
        accent = SettingsAccent.PRIMARY,
        keywords = listOf(
            "外观与主题", "appearance",
            "主题", "深色", "浅色", "暗黑", "取色", "配色", "纯黑", "oled", "amoled", "省电", "theme", "dark", "light",
            "动态取色", "莫奈", "monet", "material you", "动效", "转场", "流体", "流光", "背景", "封面飞行",
            "圆角", "字体", "font", "roundness", "专辑", "专辑名", "歌曲列表", "album",
            "滑动", "左滑", "右滑", "下一首", "队列", "手势", "swipe", "gesture", "queue",
            "语言", "中文", "英文", "简体", "繁体", "汉化", "翻译", "界面语言", "language", "locale", "chinese", "english", "i18n",
        ),
        subItems = subItems {
            item(
                id = "appearance_theme_mode",
                titleOf = { it.appearance.themeMode },
                subtitleOf = {
                    joinLabels(it.appearance.themeModeSystem, it.appearance.themeModeLight, it.appearance.themeModeDark)
                },
                keywords = listOf("主题", "深色", "浅色", "暗黑", "跟随系统", "夜间模式", "theme", "dark", "light", "mode"),
                sectionOf = { it.appearance.sectionLook },
            )
            item(
                id = "appearance_language",
                titleOf = { it.settings.itemLanguage.title },
                subtitleOf = { it.settings.itemLanguage.subtitle },
                keywords = listOf("语言", "界面语言", "中文", "英文", "简体", "繁体", "翻译", "locale", "language", "english", "chinese"),
                sectionOf = { it.language.screenTitle },
            )
            section({ it.appearance.sectionLook }) {
                item(
                    id = "appearance_color_source",
                    titleOf = { it.appearance.colorSource },
                    subtitleOf = {
                        joinLabels(it.appearance.colorSourceCover, it.appearance.colorSourcePlatform, it.appearance.colorSourceFixed)
                    },
                    keywords = listOf("取色", "动态取色", "配色", "莫奈", "Monet", "Material You", "封面取色", "种子色", "color"),
                )
                item(
                    id = "appearance_fixed_color_preset",
                    titleOf = { it.appearance.fixedColorPreset },
                    subtitleOf = { it.appearance.fixedColorPresetNote },
                    keywords = listOf("固定配色", "主题色", "预设", "色板", "fixed color", "accent", "preset"),
                )
                item(
                    id = "appearance_palette_style",
                    titleOf = { it.appearance.paletteStyle },
                    subtitleOf = { it.appearance.paletteStyleNote },
                    keywords = listOf(
                        "调色风格", "配色风格", "鲜明", "表现力", "果缤纷", "palette style",
                        "vibrant", "expressive", "tonal spot", "fruit salad",
                    ),
                )
                item(
                    id = "appearance_player_cover_scope",
                    titleOf = { it.appearance.playerCoverScope },
                    subtitleOf = {
                        joinLabels(it.appearance.playerCoverScopeMiniTarget, it.appearance.playerCoverScopeFullTarget)
                    },
                    keywords = listOf(
                        "取色", "封面", "迷你播放器", "大播放器", "播放器取色", "仅迷你", "仅大", "取色范围",
                        "player cover", "color scope", "mini player", "full player",
                    ),
                )
                item(
                    id = "appearance_pure_black",
                    titleOf = { it.appearance.pureBlack },
                    subtitleOf = { it.appearance.pureBlackNote },
                    keywords = listOf("纯黑", "oled", "amoled", "纯黑背景", "黑色", "省电", "black"),
                )
                item(
                    id = "appearance_smooth_corners",
                    titleOf = { it.appearance.smoothCorners },
                    subtitleOf = { it.appearance.smoothCornersNote },
                    keywords = listOf("平滑圆角", "连续圆角", "圆角", "超椭圆", "squircle", "smooth corners", "continuous corners", "corner", "shape"),
                )
            }
            section({ it.appearance.sectionCustomBackground }) {
                item(
                    id = "appearance_custom_background",
                    titleOf = { it.appearance.customBackground },
                    subtitleOf = { it.appearance.customBackgroundNote },
                    keywords = listOf("自定义背景", "背景图片", "壁纸", "播放器背景", "界面背景", "custom background", "wallpaper", "image"),
                )
                item(
                    id = "appearance_custom_background_scope",
                    titleOf = { it.appearance.customBackgroundScope },
                    subtitleOf = {
                        joinLabels(it.appearance.customBackgroundScopePlayer, it.appearance.customBackgroundScopeInterface)
                    },
                    keywords = listOf("自定义背景", "应用范围", "播放器", "界面", "background scope", "player", "interface"),
                )
                item(
                    id = "appearance_custom_background_player_image",
                    titleOf = { it.appearance.customBackgroundPlayerImage },
                    subtitleOf = { it.appearance.customBackgroundImageEmpty },
                    keywords = listOf("播放器背景", "背景图片", "选择图片", "壁纸", "player background", "wallpaper", "image"),
                )
                item(
                    id = "appearance_custom_background_interface_image",
                    titleOf = { it.appearance.customBackgroundInterfaceImage },
                    subtitleOf = { it.appearance.customBackgroundImageEmpty },
                    keywords = listOf("界面背景", "背景图片", "选择图片", "壁纸", "interface background", "wallpaper", "image"),
                )
                item(
                    id = "appearance_custom_background_color_extract",
                    titleOf = { it.appearance.customBackgroundColorExtract },
                    subtitleOf = { it.appearance.customBackgroundColorExtractNote },
                    keywords = listOf("背景取色", "取色", "动态取色", "配色", "主题色", "extract color", "background color", "palette"),
                )
                item(
                    id = "appearance_custom_background_fluid_follow_player",
                    titleOf = { it.appearance.fluidBackgroundFollowPlayer },
                    subtitleOf = { it.appearance.fluidBackgroundFollowPlayerNote },
                    keywords = listOf(
                        "流体背景", "不跟随", "跟随播放器", "封面取色", "背景图取色", "壁纸取色",
                        "fluid background", "follow player", "artwork color", "background image", "palette",
                    ),
                )
                item(
                    id = "appearance_custom_background_split_tuning",
                    titleOf = { it.appearance.customBackgroundSplitTuning },
                    subtitleOf = { it.appearance.customBackgroundSplitTuningNote },
                    keywords = listOf("分别调节", "独立调节", "压暗", "模糊", "split", "player", "interface", "dim", "blur"),
                )
                item(
                    id = "appearance_custom_background_dim",
                    titleOf = { it.appearance.customBackgroundDim },
                    subtitleOf = { it.appearance.customBackgroundDimNote },
                    keywords = listOf("压暗", "压暗度", "亮度", "遮罩", "暗度", "dim", "dimming", "darkness", "overlay"),
                )
                item(
                    id = "appearance_custom_background_blur",
                    titleOf = { it.appearance.customBackgroundBlur },
                    subtitleOf = { it.appearance.customBackgroundBlurNote },
                    keywords = listOf("模糊", "模糊度", "高斯模糊", "毛玻璃", "blur", "frosted"),
                )
                item(
                    id = "appearance_custom_background_glass",
                    titleOf = { it.appearance.customBackgroundGlass },
                    subtitleOf = { it.appearance.customBackgroundGlassNote },
                    keywords = listOf("流体玻璃", "毛玻璃", "透明", "控件", "liquid glass", "glass", "transparent", "blur"),
                )
            }
            section({ it.appearance.sectionMotion }) {
                item(
                    id = "appearance_cover_flight",
                    titleOf = { it.appearance.coverFlight },
                    subtitleOf = { it.appearance.coverFlightNote },
                    keywords = listOf("封面", "飞行动画", "展开动画", "转场", "过渡", "动效", "flight", "animation"),
                )
                item(
                    id = "appearance_fluid_background",
                    titleOf = { it.appearance.fluidBackground },
                    subtitleOf = { it.appearance.fluidBackgroundNote },
                    keywords = listOf("流体", "流光", "动态背景", "渐变", "模糊", "弥散光晕", "fluid", "ambient", "background"),
                )
                item(
                    id = "appearance_fluid_background_style",
                    titleOf = { it.appearance.fluidBackgroundStyle },
                    subtitleOf = { it.appearance.fluidBackgroundStyleNote },
                    keywords = listOf("毛玻璃", "封面", "背景", "frosted", "glass", "artwork", "Apple Music"),
                )
                item(
                    id = "appearance_fluid_background_dark_overlay",
                    titleOf = { it.appearance.fluidBackgroundDarkOverlay },
                    subtitleOf = { it.appearance.fluidBackgroundDarkOverlayNote },
                    keywords = listOf("流体", "暗色", "深色", "遮罩", "fluid", "dark", "overlay"),
                )
                item(
                    id = "appearance_fluid_background_fps",
                    titleOf = { it.appearance.fluidBackgroundFps },
                    subtitleOf = { it.appearance.fluidBackgroundFpsNote },
                    keywords = listOf("流体", "帧率", "FPS", "刷新率", "省电", "fluid", "frame rate"),
                )
                section(mobileOnly = true) {
                    item(
                        id = "appearance_auto_hide_bottom_bar",
                        titleOf = { it.appearance.autoHideBottomBar },
                        subtitleOf = { it.appearance.autoHideBottomBarNote },
                        keywords = listOf("底栏", "播放条", "隐藏底栏", "自动隐藏", "收起底栏", "全屏", "沉浸", "bottom bar"),
                    )
                    item(
                        id = "appearance_bottom_bar_style",
                        titleOf = { it.appearance.bottomBarStyle },
                        subtitleOf = { it.appearance.bottomBarStyleNote },
                        keywords = listOf("底栏", "导航栏", "底部导航", "悬浮", "胶囊", "全宽", "贴边", "样式", "bottom bar", "navigation bar", "floating", "full width"),
                    )
                    item(
                        id = "appearance_bottom_bar_compact",
                        titleOf = { it.appearance.bottomBarCompact },
                        subtitleOf = { it.appearance.bottomBarCompactNote },
                        keywords = listOf("底栏", "导航栏", "紧凑", "仅图标", "高度", "compact", "bottom bar", "navigation bar"),
                    )
                    item(
                        id = "appearance_bottom_bar_corner",
                        titleOf = { it.appearance.bottomBarCorner },
                        subtitleOf = { it.appearance.bottomBarCornerNote },
                        keywords = listOf("底栏", "导航栏", "圆角", "半径", "corner", "radius", "bottom bar", "navigation bar"),
                    )
                }
                item(
                    id = "appearance_mini_player_floating",
                    titleOf = { it.appearance.miniPlayerFloating },
                    subtitleOf = { it.appearance.miniPlayerFloatingNote },
                    keywords = listOf("迷你播放器", "底部播放器", "播放条", "悬浮", "贴边", "停靠", "融合", "mini player", "floating", "docked", "bottom bar"),
                )
                item(
                    id = "appearance_predictive_back",
                    titleOf = { it.appearance.predictiveBack },
                    subtitleOf = { it.appearance.predictiveBackNote },
                    keywords = listOf("预测性返回", "手势返回", "侧滑返回", "边缘返回", "返回动画", "predictive back", "gesture", "back"),
                    androidOnly = true,
                )
                item(
                    id = "appearance_remember_scroll_position",
                    titleOf = { it.appearance.rememberScrollPosition },
                    subtitleOf = { it.appearance.rememberScrollPositionNote },
                    keywords = listOf("返回", "位置", "滚动位置", "记忆位置", "恢复位置", "scroll", "position", "restore", "back"),
                )
                item(
                    id = "appearance_smart_return_prediction",
                    titleOf = { it.appearance.smartReturnPrediction },
                    subtitleOf = { it.appearance.smartReturnPredictionNote },
                    keywords = listOf("智能", "预测", "返回", "正在播放", "续看", "胶囊", "smart", "prediction", "resume"),
                )
            }
            section({ it.appearance.sectionContent }) {
                item(
                    id = "appearance_show_song_album",
                    titleOf = { it.appearance.showSongAlbum },
                    subtitleOf = { it.appearance.showSongAlbumNote },
                    keywords = listOf("专辑", "专辑名", "歌曲列表", "单曲信息", "副标题", "album"),
                )
                item(
                    id = "appearance_playlist_fast_scrollbar",
                    titleOf = { it.appearance.playlistFastScrollbar },
                    subtitleOf = { it.appearance.playlistFastScrollbarNote },
                    keywords = listOf("滚动条", "首字母", "字母", "索引", "快速滚动", "歌单", "胶囊", "scrollbar", "fast scroll", "index"),
                )
                item(
                    id = "appearance_song_swipe_actions",
                    titleOf = { it.appearance.songSwipeActions },
                    subtitleOf = { it.appearance.songSwipeActionsNote },
                    keywords = listOf("滑动", "左滑", "右滑", "下一首", "队列", "添加到队列", "手势", "歌曲列表", "swipe", "gesture", "play next", "queue"),
                    androidOnly = true,
                )
                item(
                    id = "appearance_playlist_double_click",
                    titleOf = { it.appearance.playlistDoubleClickToPlay },
                    subtitleOf = { it.appearance.playlistDoubleClickToPlayNote },
                    keywords = listOf("双击", "单击", "歌单", "焦点框", "框", "播放", "桌面", "double click", "single click", "playlist", "focus"),
                    desktopOnly = true,
                )
                item(
                    id = "appearance_desktop_context_menu_large",
                    titleOf = { it.appearance.desktopContextMenuLarge },
                    subtitleOf = { it.appearance.desktopContextMenuLargeNote },
                    keywords = listOf("右键菜单", "更多菜单", "菜单放大", "放大", "行高", "桌面", "context menu", "more menu", "large menu", "enlarge"),
                    desktopOnly = true,
                )
            }
            section({ it.appearance.desktopWidgetSection }, desktopOnly = true) {
                item(
                    id = "appearance_desktop_widget",
                    titleOf = { it.appearance.desktopWidgetTitle },
                    subtitleOf = { it.appearance.desktopWidgetNote },
                    keywords = listOf("小组件", "桌面小组件", "悬浮", "m3e", "widget", "desktop widget", "now playing"),
                )
                item(
                    id = "appearance_desktop_widget_preset",
                    titleOf = { it.appearance.desktopWidgetPreset },
                    keywords = listOf("小组件", "形态", "尺寸", "4x1", "4x2", "2x2", "widget", "layout", "preset"),
                )
                item(
                    id = "appearance_desktop_widget_pin",
                    titleOf = { it.appearance.desktopWidgetAlwaysOnTop },
                    subtitleOf = { it.appearance.desktopWidgetAlwaysOnTopNote },
                    keywords = listOf("小组件", "置顶", "悬浮", "always on top", "pin", "widget"),
                )
            }
            item(
                id = "appearance_android_widget_pin",
                titleOf = { it.appearance.androidWidgetPinCard },
                subtitleOf = { it.appearance.androidWidgetPinCardNote },
                keywords = listOf("小组件", "桌面小组件", "添加到桌面", "m3e", "widget", "home screen", "glance"),
                sectionOf = { it.appearance.androidWidgetSection },
                androidOnly = true,
            )
            section({ it.appearance.sectionMobile }, androidOnly = true) {
                item(
                    id = "appearance_modern_mobile_player",
                    titleOf = { it.appearance.playerStyle },
                    subtitleOf = { it.appearance.playerStyleNote },
                    keywords = listOf("标准", "简约", "表现力", "m3e", "播放器样式", "播放页", "播放界面", "歌词", "封面", "布局", "手机播放器", "player", "layout"),
                )
                item(
                    id = "appearance_mobile_player_layout",
                    titleOf = { it.appearance.mobilePreferences },
                    subtitleOf = { it.appearance.mobilePreferencesNote },
                    keywords = listOf("播放界面", "歌词翻译", "沉浸歌词", "恢复默认", "播放器"),
                )
            }
            section({ it.appearance.playerCoverAndSeekSection }, androidOnly = true) {
                item(
                    id = "mobile_player_three_pane",
                    titleOf = { it.appearance.playerThreePaneLayout },
                    subtitleOf = { it.appearance.playerThreePaneLayoutNote },
                    keywords = listOf("三段式", "左右滑动", "横滑", "m3e", "歌词", "评论", "three-pane", "swipe", "pager"),
                )
                item(
                    id = "mobile_player_wavy_seekbar",
                    titleOf = { it.appearance.playerWavySeekBar },
                    subtitleOf = { it.appearance.playerWavySeekBarNote },
                    keywords = listOf("波浪", "波形", "进度条", "m3e", "wavy", "seekbar", "progress"),
                )
            }
            item(
                id = "appearance_desktop_player_volume",
                titleOf = { it.appearance.desktopPlayerVolume },
                subtitleOf = { it.appearance.desktopPlayerVolumeNote },
                keywords = listOf("音量", "控制条", "桌面", "volume", "slider", "desktop"),
                sectionOf = { it.appearance.desktopPlayerControls },
                desktopOnly = true,
            )
            section({ it.appearance.playerLyricsPresentation }) {
                item(
                    id = "mobile_player_lyrics_mini",
                    titleOf = { it.playback.showMiniPlayerLyrics },
                    subtitleOf = { it.playback.showMiniPlayerLyricsSubtitle },
                    keywords = listOf("迷你播放器", "歌词", "歌手", "mini player"),
                )
                item(
                    id = "mobile_player_translation",
                    titleOf = { it.appearance.playerLyricsTranslation },
                    subtitleOf = { it.appearance.playerLyricsTranslationNote },
                    keywords = listOf("歌词翻译", "双语", "译文", "translation"),
                )
                item(
                    id = "mobile_player_lyrics_ruby",
                    titleOf = { it.playback.showRubyLyrics },
                    subtitleOf = { it.playback.showRubyLyricsSubtitle },
                    keywords = listOf("注音", "假名", "振假名", "日文", "furigana"),
                )
                item(
                    id = "mobile_player_lyrics_romanization",
                    titleOf = { it.playback.showRomanizationLyrics },
                    subtitleOf = { it.playback.showRomanizationLyricsSubtitle },
                    keywords = listOf("罗马音", "音译", "拼音", "读音", "romanization", "romaji"),
                )
                item(
                    id = "mobile_player_lyrics_alignment",
                    titleOf = { it.playback.lyricsAlignmentMode },
                    subtitleOf = { it.playback.lyricsAlignmentModeSubtitle },
                    keywords = listOf("歌词位置", "靠左", "靠右", "对齐", "对唱", "alignment", "left", "right"),
                )
                item(
                    id = "mobile_player_lyrics_segmentation",
                    titleOf = { it.playback.lyricsWordSegmentation },
                    subtitleOf = { it.playback.lyricsWordSegmentationSubtitle },
                    keywords = listOf("分词", "断句", "换行", "日文", "segmentation"),
                )
                item(
                    id = "mobile_player_lyrics_karaoke",
                    titleOf = { it.playback.smartKaraokeLrc },
                    subtitleOf = { it.playback.smartKaraokeLrcSubtitle },
                    keywords = listOf("逐字", "卡拉OK", "高亮", "karaoke"),
                )
                item(
                    id = "mobile_player_lyrics_source",
                    titleOf = { it.playback.lyricsSource },
                    subtitleOf = { it.playback.lyricsSourceNote },
                    keywords = listOf("歌词来源", "AMLL", "歌词库", "lyrics source"),
                )
            }
            section({ it.appearance.playerLyricsImmersive }, androidOnly = true) {
                item(
                    id = "mobile_player_lyrics_immersive",
                    titleOf = { it.appearance.playerLyricsImmersiveToggle },
                    subtitleOf = { it.appearance.playerLyricsImmersiveNote },
                    keywords = listOf("沉浸歌词", "全屏歌词", "隐藏控制栏", "immersive"),
                )
                item(
                    id = "mobile_player_lyrics_timeout",
                    titleOf = { it.appearance.playerLyricsImmersiveTimeout },
                    subtitleOf = { it.appearance.playerLyricsImmersiveTimeoutNote },
                    keywords = listOf("沉浸歌词", "等待时间", "自动隐藏", "timeout"),
                )
            }
            item(
                id = "mobile_player_reset",
                titleOf = { it.appearance.playerReset },
                subtitleOf = { it.appearance.playerResetNote },
                keywords = listOf("恢复默认", "重置", "播放器设置", "reset"),
                sectionOf = { it.appearance.playerResetSection },
                androidOnly = true,
            )
            section({ it.fontPacks.sectionTitle }) {
                item(
                    id = "appearance_font_roundness",
                    titleOf = { it.appearance.fontRoundness },
                    subtitleOf = { it.appearance.fontRoundnessNote },
                    keywords = listOf("圆滑", "方正", "字体", "字形", "圆润", "roundness", "font"),
                )
                item(
                    id = "appearance_font_google_sans",
                    titleOf = { it.fontPacks.googleSansTitle },
                    subtitleOf = { it.fontPacks.googleSansNote },
                    keywords = listOf("Google Sans", "拉丁", "英文", "数字", "默认字体", "latin", "font"),
                )
                item(
                    id = "appearance_font_noto_sans_jp",
                    titleOf = { it.fontPacks.japaneseTitle },
                    subtitleOf = { it.fontPacks.japaneseNote },
                    keywords = listOf("Noto Sans JP", "日文", "日语", "假名", "日文汉字", "japanese", "font"),
                )
                item(
                    id = "appearance_font_misans",
                    titleOf = { it.fontPacks.misansTitle },
                    subtitleOf = { it.fontPacks.misansNote },
                    keywords = listOf("MiSans", "中文", "汉字", "标点", "小米", "chinese", "font"),
                )
            }
            item(
                id = "appearance_mobile_preview",
                titleOf = { it.appearance.mobilePreview },
                subtitleOf = { it.appearance.mobilePreviewOff },
                keywords = listOf("手机", "手机版", "移动端", "mobile", "preview", "紧凑", "竖屏", "phone"),
                sectionOf = { it.appearance.sectionPreview },
                desktopOnly = true,
                debugOnly = true,
            )
            item(
                id = "navigation_dynamic_tab",
                titleOf = { it.navigation.settingsReplaceSearchTitle },
                subtitleOf = { it.navigation.settingsReplaceSearchHint },
                keywords = listOf("动态", "搜索", "tab", "替代", "顶栏", "导航", "dynamic", "search", "navigation"),
                sectionOf = { it.navigation.settingsSectionMainTab },
                hideOnTablet = true,
            )
            section({ it.navigation.settingsSectionVisibility }, hideOnTablet = true) {
                item(
                    id = "navigation_hide_dynamic",
                    titleOf = { it.navigation.settingsHideDynamicTitle },
                    subtitleOf = { it.navigation.settingsHideDynamicHint },
                    keywords = listOf("动态", "隐藏", "入口", "导航", "dynamic", "hide", "navigation"),
                )
                item(
                    id = "navigation_hide_messages",
                    titleOf = { it.navigation.settingsHideMessagesTitle },
                    subtitleOf = { it.navigation.settingsHideMessagesHint },
                    keywords = listOf("消息", "私信", "隐藏", "入口", "导航", "messages", "hide", "navigation"),
                )
            }
            item(
                id = "navigation_provider_support",
                titleOf = { it.navigation.settingsSupportTitle },
                subtitleOf = { it.navigation.settingsSupportHint },
                keywords = listOf("音源", "支持", "能力", "不支持", "隐藏", "capability", "provider"),
                sectionOf = { it.navigation.settingsSectionProviderSupport },
                hideOnTablet = true,
            )
        },
        screen = { targetId ->
            if (isAndroidPlatform()) {
                if (targetId != null && targetId.startsWith("mobile_player_")) {
                    MobilePlayerSettingsScreen(targetId)
                } else if (targetId == "appearance_mobile_player_layout") {
                    MobilePlayerSettingsScreen(targetId)
                } else {
                    AppearanceSettingsScreen(targetId)
                }
            } else {
                AppearanceSettingsScreen(targetId)
            }
        },
    ),
    SettingsEntry(
        id = "playback",
        group = SettingsGroup.ESSENTIAL,
        titleOf = { it.settings.itemPlayback.title },
        subtitleOf = { it.settings.itemPlayback.subtitle },
        icon = Icons.Filled.PlayArrow,
        accent = SettingsAccent.SECONDARY,
        keywords = listOf(
            "音质", "无损", "hires", "quality",
            "flick", "engine", "wasapi", "exclusive", "独占", "bit-perfect", "源码",
            "内核", "发烧", "dsd", "asio", "声卡", "音频", "输出", "dac",
            "音效", "均衡器", "均衡", "eq", "peq", "调音", "混音", "平衡", "响度",
            "预加载", "preload", "一起听", "点歌", "下一首", "添加到下一首", "listen together",
            "音频焦点", "焦点", "打断", "混音", "降音", "duck", "audio focus", "来电",
        ),
        subItems = subItems {
            section({ it.playback.sectionQuality }) {
                item(
                    id = "playback_quality",
                    titleOf = { it.playback.defaultQuality },
                    subtitleOf = {
                        joinLabels(
                            it.quality.labelOf("standard"),
                            it.quality.labelOf("exhigh"),
                            it.quality.labelOf("lossless"),
                            it.quality.labelOf("hires"),
                            it.quality.labelOf("sky"),
                        )
                    },
                    keywords = listOf("音质", "无损", "flac", "hires", "极高", "高品质", "码率", "quality", "lossless"),
                )
                item(
                    id = "playback_metered_quality",
                    titleOf = { it.playback.meteredQuality },
                    subtitleOf = { it.playback.meteredQualityNote },
                    keywords = listOf("移动网络", "蜂窝数据", "流量", "省流量", "移动数据音质", "metered", "cellular"),
                    androidOnly = true,
                )
                item(
                    id = "playback_preload",
                    titleOf = { it.playback.preloadNext },
                    subtitleOf = { it.playback.preloadNextNote },
                    keywords = listOf("预加载", "缓冲", "预读", "提前加载", "preload", "buffer"),
                )
            }
            item(
                id = "playback_audio_engine",
                titleOf = { if (isAndroidPlatform()) it.engine.titleAndroid else it.engine.titleDesktop },
                subtitleOf = {
                    if (isAndroidPlatform()) it.playback.engineDetailAndroidNote else it.playback.engineDetailDesktopNote
                },
                keywords = listOf(
                    "音频引擎", "内核", "flick", "engine", "发烧", "hires", "dac", "直通", "源码输出",
                    "独占", "共享", "输出模式", "media3", "exoplayer", "oboe", "ffmpeg", "解码",
                ),
                sectionOf = {
                    if (isAndroidPlatform()) it.playback.sectionAudioEngineAndroid else it.playback.sectionAudioOutputDesktop
                },
            )
            item(
                id = "playback_ffmpeg_decoder",
                titleOf = { it.engine.ffmpegEnableTitle },
                subtitleOf = {
                    if (isAndroidPlatform()) it.engine.ffmpegEnableNoteAndroid else it.engine.ffmpegEnableNoteDesktop
                },
                keywords = listOf(
                    "ffmpeg", "解码", "decoder", "格式", "ape", "wma", "tta", "tak", "ac3", "dts",
                    "mka", "webm", "扩展解码", "media3", "flick",
                ),
                sectionOf = { it.engine.sectionFfmpeg },
            )
            item(
                id = "playback_wasapi_exclusive",
                titleOf = { it.engine.wasapiExclusiveTitle },
                subtitleOf = { it.engine.wasapiExclusiveNoteWindows },
                keywords = listOf(
                    "wasapi", "独占", "exclusive", "硬件独占", "bit-perfect", "源码", "混音器", "声卡",
                    "共享", "shared", "默认关闭",
                ),
                sectionOf = { it.playback.sectionAudioOutputDesktop },
                desktopOnly = true,
            )
            section({ it.playback.sectionAudioEngineAndroid }, androidOnly = true) {
                item(
                    id = "playback_android_usb_exclusive",
                    titleOf = { it.engine.androidUsbExclusiveTitle },
                    subtitleOf = { it.engine.androidUsbExclusiveNote },
                    keywords = listOf(
                        "aaudio", "usb", "dac", "uac2", "独占", "exclusive", "小尾巴", "释放", "无声",
                    ),
                )
                item(
                    id = "playback_android_usb_auto_resume",
                    titleOf = { it.engine.androidUsbAutoResumeTitle },
                    subtitleOf = { it.engine.androidUsbAutoResumeNote },
                    keywords = listOf(
                        "usb", "重连", "断开", "自动恢复", "小尾巴", "耳机", "插拔", "reconnect", "resume",
                    ),
                )
            }
            section({ it.playback.sectionAudioFocus }, androidOnly = true) {
                item(
                    id = "playback_android_audio_focus_preset",
                    titleOf = { it.playback.audioFocusPresetTitle },
                    subtitleOf = { it.playback.audioFocusPresetStandardDesc },
                    keywords = listOf(
                        "音频焦点", "焦点", "打断", "混音", "共存", "降音", "duck", "audio focus", "来电", "导航",
                    ),
                )
                item(
                    id = "playback_android_audio_focus_permanent",
                    titleOf = { it.playback.audioFocusPermanentLossTitle },
                    subtitleOf = { it.playback.audioFocusPermanentLossNote },
                    keywords = listOf(
                        "音频焦点", "抢占", "其他应用", "短视频", "混音", "暂停", "keep playing", "audio focus",
                    ),
                )
                item(
                    id = "playback_android_audio_focus_transient",
                    titleOf = { it.playback.audioFocusTransientLossTitle },
                    subtitleOf = { it.playback.audioFocusTransientPauseResume },
                    keywords = listOf(
                        "音频焦点", "来电", "通话", "语音", "自动恢复", "transient", "audio focus",
                    ),
                )
                item(
                    id = "playback_android_audio_focus_duck",
                    titleOf = { it.playback.audioFocusDuckLossTitle },
                    subtitleOf = { it.playback.audioFocusTransientDuck },
                    keywords = listOf(
                        "音频焦点", "导航", "提示音", "降音", "duck", "audio focus",
                    ),
                )
                item(
                    id = "playback_android_audio_focus_duck_volume",
                    titleOf = { it.playback.audioFocusDuckVolumeTitle },
                    subtitleOf = { it.playback.audioFocusDuckVolumeNote },
                    keywords = listOf(
                        "音频焦点", "降音比例", "音量", "duck", "volume", "audio focus",
                    ),
                )
            }
            item(
                id = "playback_crossfade",
                titleOf = { it.playback.sectionFade },
                subtitleOf = { it.playback.fadeNote },
                keywords = listOf(
                    "交叉淡入淡出", "淡入淡出", "淡入", "淡出", "渐变", "平滑过渡", "切歌过渡",
                    "智能混音", "自动混音", "混音", "情绪", "切入点", "bpm", "曲线",
                    "crossfade", "fade", "smart mix", "automix",
                ),
                sectionOf = { it.playback.sectionFade },
            )
            item(
                id = "playback_keep_progress",
                titleOf = { it.playback.keepLastPlayback },
                subtitleOf = { it.playback.keepLastPlaybackNote },
                keywords = listOf("记忆播放", "断点续播", "进度", "恢复播放", "历史进度", "resume", "progress"),
                sectionOf = { it.playback.sectionLastPlayback },
            )
            item(
                id = "playback_auto_play",
                titleOf = { it.playback.autoPlayMode },
                subtitleOf = { it.playback.autoPlayModeNote },
                keywords = listOf(
                    "自动播放", "打开播放", "启动播放", "自启", "开机播放", "日推", "每日推荐", "续播",
                    "auto play", "autoplay", "startup", "daily", "resume",
                ),
                sectionOf = { it.playback.sectionAutoPlay },
            )
            item(
                id = "playback_listen_together_add_next",
                titleOf = { it.social.together.addNextOnPlay },
                subtitleOf = { it.social.together.addNextOnPlayNote },
                keywords = listOf("一起听", "点歌", "下一首", "下一首播放", "添加到下一首", "listen together", "add next"),
                sectionOf = { it.player.listenTogether },
            )
            item(
                id = "playback_device_capabilities",
                titleOf = { it.deviceCapabilities.entryTitle },
                subtitleOf = { it.deviceCapabilities.entrySubtitle },
                keywords = listOf(
                    "设备能力", "硬解", "硬件解码", "解码器", "播放链路", "信号路径", "输出路由",
                    "offload", "mediacodec", "codec", "hardware decode", "decoder", "signal path",
                    "device capabilities", "playback chain", "pcm float", "pro audio", "low latency",
                    "bit-perfect", "flac", "dsd", "alac", "opus",
                ),
                sectionOf = {
                    if (isAndroidPlatform()) it.playback.sectionAudioEngineAndroid else it.playback.sectionAudioOutputDesktop
                },
            )
            item(
                id = "playback_audio_effect",
                titleOf = { it.audioEffect.screenTitle },
                subtitleOf = { it.audioEffect.entrySubtitle },
                keywords = listOf("音效", "均衡器", "eq", "equalizer", "调音", "频段", "高音", "低音", "中音", "peq"),
                sectionOf = { it.engine.sectionEffects },
            )
            item(
                id = "audio_effect_presets",
                titleOf = { it.audioEffect.equalizerPreset },
                subtitleOf = {
                    joinLabels(
                        it.audioEffect.presetPop,
                        it.audioEffect.presetRock,
                        it.audioEffect.presetVocal,
                        it.audioEffect.presetBassBoost,
                    )
                },
                keywords = listOf("预设", "风格", "低音增强", "人声", "摇滚", "流行", "古典", "bass", "preset"),
                sectionOf = { it.audioEffect.sectionEqualizer },
            )
            item(
                id = "audio_effect_balance",
                titleOf = { it.audioEffect.balance },
                subtitleOf = { it.audioEffect.balanceNote },
                keywords = listOf("声道", "平衡", "左右", "偏音", "声像", "balance", "pan"),
                sectionOf = { it.audioEffect.sectionMixer },
            )
            item(
                id = "audio_effect_loudness",
                titleOf = { it.audioEffect.levelingEnabled },
                subtitleOf = { it.audioEffect.levelingEnabledNote },
                keywords = listOf("响度", "音量均衡", "归一化", "防爆音", "防破音", "削顶", "loudness", "normalization"),
                sectionOf = { it.audioEffect.sectionLeveling },
            )
        },
        screen = { targetId -> PlaybackSettingsScreen(targetId) },
    ),
    SettingsEntry(
        id = "storage",
        group = SettingsGroup.ESSENTIAL,
        titleOf = { it.settings.itemStorage.title },
        subtitleOf = { it.settings.itemStorage.subtitle },
        icon = Icons.Filled.Storage,
        accent = SettingsAccent.PRIMARY,
        keywords = listOf(
            "下载", "目录", "缓存", "清理", "空间", "存储", "cache", "download",
            // 无损流落盘是磁盘占用最大的一块，用户找它时用的多半是这几个词。
            "歌曲缓存", "无损", "离线", "接口缓存", "命中率",
        ),
        subItems = subItems {
            item(
                id = "storage_download_dir",
                titleOf = { it.storage.downloadDir },
                subtitleOf = {
                    if (isAndroidPlatform()) it.storage.downloadDirAndroid else it.storage.downloadDirDefault
                },
                keywords = listOf("下载", "目录", "文件夹", "路径", "存储位置", "download", "folder", "path"),
                sectionOf = { it.storage.sectionDownload },
            )
            section({ it.storage.sectionSongCache }) {
                item(
                    id = "storage_song_cache_limit",
                    titleOf = { it.storage.cacheCapacity },
                    subtitleOf = { it.storage.cacheCapacityNote },
                    keywords = listOf("缓存容量", "缓存上限", "缓存大小", "配额", "容量上限", "歌曲缓存", "cache limit"),
                )
                item(
                    id = "storage_song_cache_inspect",
                    titleOf = { it.songCache.screenTitle },
                    subtitleOf = { it.storage.cachedSongs },
                    keywords = listOf("已缓存", "缓存列表", "查看缓存", "离线歌曲", "歌曲明细", "cache list"),
                )
                item(
                    id = "storage_clear_song_cache",
                    titleOf = { it.storage.clearSongCache },
                    subtitleOf = { it.storage.clearSongCacheNote },
                    keywords = listOf("清理歌曲缓存", "清空缓存", "释放空间", "删除缓存", "clear song cache"),
                )
            }
            section({ it.storage.sectionImageCache }) {
                item(
                    id = "storage_clear_image_cache",
                    titleOf = { it.storage.clearImageCache },
                    subtitleOf = { it.storage.clearImageCacheNote },
                    keywords = listOf("清理图片", "封面缓存", "清空图片缓存", "删除图片", "clear image cache"),
                )
                item(
                    id = "storage_clear_http_cache",
                    titleOf = { it.settings.clearHttpCacheTitle },
                    subtitleOf = { it.settings.clearHttpCacheNote },
                    keywords = listOf("网络缓存", "接口缓存", "数据缓存", "刷新接口", "clear http cache"),
                )
            }
        },
        screen = { _ -> StorageSettingsScreen() },
    ),
    SettingsEntry(
        id = "backup_restore",
        group = SettingsGroup.ESSENTIAL,
        titleOf = { it.backup.entryTitle },
        subtitleOf = { it.backup.entrySubtitle },
        icon = Icons.Filled.Backup,
        accent = SettingsAccent.SECONDARY,
        keywords = listOf(
            "备份", "恢复", "导入", "导出", "WebDAV", "云备份", "同步", "坚果云", "nextcloud", "alist", "owncloud",
            "backup", "restore", "export", "import", "webdav", "dav", "sync", "zip", "json", "迁移",
        ),
        subItems = subItems {
            section({ it.backup.sectionLocal }) {
                item(
                    id = "backup_export_zip",
                    titleOf = { it.backup.exportZipTitle },
                    subtitleOf = { it.backup.exportZipSubtitle },
                    keywords = listOf("导出", "备份", "zip", "export", "backup"),
                )
                item(
                    id = "backup_import_zip",
                    titleOf = { it.backup.importZipTitle },
                    subtitleOf = { it.backup.importZipSubtitle },
                    keywords = listOf("恢复", "导入", "zip", "restore", "import"),
                )
                item(
                    id = "backup_export_json",
                    titleOf = { it.backup.exportJsonTitle },
                    subtitleOf = { it.backup.exportJsonSubtitle },
                    keywords = listOf("json", "导出", "设置", "export"),
                )
                item(
                    id = "backup_import_json",
                    titleOf = { it.backup.importJsonTitle },
                    subtitleOf = { it.backup.importJsonSubtitle },
                    keywords = listOf("json", "导入", "恢复", "import"),
                )
            }
            section({ it.backup.sectionWebDav }) {
                item(
                    id = "backup_webdav_config",
                    titleOf = { it.backup.webDavEnabled },
                    subtitleOf = { it.backup.webDavEnabledNote },
                    keywords = listOf("webdav", "坚果云", "nextcloud", "alist", "云备份", "同步", "自动备份"),
                )
                item(
                    id = "backup_webdav_now",
                    titleOf = { it.backup.webDavBackupNow },
                    subtitleOf = { it.backup.webDavBackupNowNote },
                    keywords = listOf("立即备份", "上传", "云备份", "webdav"),
                )
            }
        },
        screen = { _ -> BackupRestoreSettingsScreen() },
    ),
    SettingsEntry(
        id = "shortcuts",
        group = SettingsGroup.ESSENTIAL,
        titleOf = { it.settings.itemShortcuts.title },
        subtitleOf = { it.settings.itemShortcuts.subtitle },
        icon = Icons.Filled.Keyboard,
        accent = SettingsAccent.SECONDARY,
        keywords = listOf(
            "快捷键", "键盘", "热键", "组合键", "键位", "翻页", "外接键盘", "蓝牙键盘", "外设", "音量", "搜索", "下载",
            "shortcut", "hotkey", "keyboard", "pageup", "pagedown", "home", "end",
        ),
        subItems = subItems {
            section({ it.shortcuts.screenTitle }, requiresKeyboard = true) {
                item(
                    id = "shortcuts_enabled",
                    titleOf = { it.shortcuts.shortcutsEnabled },
                    subtitleOf = { it.shortcuts.shortcutsEnabledNote },
                    keywords = listOf("启用快捷键", "键盘开关", "外接键盘", "bluetooth keyboard", "enable shortcuts"),
                )
                item(
                    id = "shortcuts_global",
                    titleOf = { it.settings.itemShortcuts.title },
                    subtitleOf = { it.settings.itemShortcuts.subtitle },
                    keywords = listOf(
                        "快捷键", "热键", "键盘", "按键", "空格", "全局快捷键", "翻页",
                        "shortcut", "hotkey", "pageup", "pagedown", "home", "end",
                    ),
                )
            }
        },
        requiresKeyboard = true,
        screen = { _ -> ShortcutSettingsScreen() },
    ),
    SettingsEntry(
        id = "ai_settings",
        group = SettingsGroup.ACCOUNT_PROVIDER,
        titleOf = { it.ai.settingsTitle },
        subtitleOf = { it.ai.settingsSubtitle },
        icon = Icons.Filled.AutoAwesome,
        accent = SettingsAccent.TERTIARY,
        keywords = listOf(
            "ai", "a2ui", "大模型", "api key", "base uri", "openai", "claude", "anthropic", "deepseek", "gemini", "ollama",
            "responses", "预设", "自定义预设", "推理强度", "思考", "最大上下文", "上下文", "reasoning", "context", "preset",
            "多模态", "逐字歌词", "卡拉OK", "对齐", "karaoke", "alignment", "multimodal", "智能", "agent",
            "歌词翻译", "翻译", "translate", "translation", "lyrics",
            "接着听", "续播", "智能续播", "queue continue", "auto continue",
            "mcp", "skill", "技能", "预算", "用量", "token", "协议"
        ),
        subItems = subItems {
            item(
                id = "ai_provider",
                titleOf = { it.ai.sectionConnection },
                subtitleOf = { it.ai.settingsSubtitle },
                keywords = listOf("ai", "provider", "base uri", "api key", "端点", "密钥", "claude", "anthropic", "deepseek", "gemini", "openai", "协议"),
                sectionOf = { it.ai.sectionConnection },
            )
            item(
                id = "ai_responses_api",
                titleOf = { "OpenAI Responses API" },
                subtitleOf = { "优先走 /responses，不支持时自动回退 Chat Completions" },
                keywords = listOf("responses", "openai", "/responses", "端点", "开关"),
                sectionOf = { it.ai.sectionConnection },
            )
            item(
                id = "ai_custom_presets",
                titleOf = { "自定义供应商预设" },
                subtitleOf = { "创建、切换和管理多个供应商端点与模型列表" },
                keywords = listOf("预设", "新建预设", "自定义预设", "preset", "添加模型"),
                sectionOf = { it.ai.sectionConnection },
            )
            item(
                id = "ai_reasoning_effort",
                titleOf = { "推理强度" },
                subtitleOf = { "默认 / 关闭 / 低 / 中 / 高 / 极高" },
                keywords = listOf("推理", "思考", "强度", "reasoning", "effort", "thinking", "budget"),
                sectionOf = { "模型与参数" },
            )
            item(
                id = "ai_max_context",
                titleOf = { "最大上下文窗口" },
                subtitleOf = { "自定义 tokens 上限与 Agent 自动折叠阈值" },
                keywords = listOf("最大上下文", "上下文", "context", "tokens", "窗口"),
                sectionOf = { "模型与参数" },
            )
            section({ it.ai.sectionFeatures }) {
                item(
                    id = "ai_karaoke_alignment",
                    titleOf = { it.ai.karaokeAlignmentTitle },
                    subtitleOf = { it.ai.karaokeAlignmentNote },
                    keywords = listOf("逐字", "卡拉OK", "多模态", "对齐", "歌词", "karaoke", "alignment", "multimodal", "ai"),
                )
                item(
                    id = "ai_lyrics_translation",
                    titleOf = { it.ai.lyricsTranslationTitle },
                    subtitleOf = { it.ai.lyricsTranslationNote },
                    keywords = listOf("歌词翻译", "翻译", "外语", "译文", "lyrics", "translation", "translate", "ai"),
                )
                item(
                    id = "ai_queue_continue",
                    titleOf = { it.ai.queueContinueTitle },
                    subtitleOf = { it.ai.queueContinueNote },
                    keywords = listOf("接着听", "续播", "智能续播", "队列", "queue", "continue", "auto", "ai"),
                )
                item(
                    id = "ai_annual_insights",
                    titleOf = { it.ai.annualInsightsTitle },
                    subtitleOf = { it.ai.annualInsightsNote },
                    keywords = listOf("年度总结", "编年史", "乐评", "歌词题记", "annual", "recap", "chronicle", "ai"),
                )
                item(
                    id = "ai_assistant",
                    titleOf = { "AI 助手（Agent 工作台）" },
                    subtitleOf = { "独立多会话界面，支持工具调用、内联审批与撤销" },
                    keywords = listOf("助手", "agent", "对话", "工作台", "assistant", "mcp", "skill"),
                )
            }
            item(
                id = "ai_test_connection",
                titleOf = { it.ai.sectionDiagnostics },
                subtitleOf = { it.ai.testConnectionNote },
                keywords = listOf("测试", "延迟", "ping", "连通性", "诊断", "test", "用量", "预算", "token"),
                sectionOf = { it.ai.sectionDiagnostics },
            )
            item(
                id = "ai_debug_logging",
                titleOf = { it.ai.debugLoggingTitle },
                subtitleOf = { it.ai.debugLoggingNote },
                keywords = listOf("调试", "原文", "日志", "debug", "raw"),
                sectionOf = { it.ai.sectionDiagnostics },
            )
            if (cp.player.app.ui.a2ui.A2UI_ENTRY_ENABLED) {
                item(
                    id = "ai_expressive_motion",
                    titleOf = { it.ai.motionTitle },
                    subtitleOf = { it.ai.motionNote },
                    keywords = listOf("动效", "m3e", "expressive", "弹簧", "波形", "触感", "震动", "motion"),
                    sectionOf = { it.ai.sectionBehavior },
                )
            }
        },
        screen = { targetId -> AiSettingsScreen(targetId) },
    ),
)
