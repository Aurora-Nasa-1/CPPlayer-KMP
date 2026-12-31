package cp.player.app.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import cp.player.app.AppModel

/**
 * 悬浮/桌面歌词（跨平台）独立文案表。
 */
interface FloatingLyricsStrings {
    val entryTitle: String
    val entrySubtitle: String
    val entrySubtitleDesktop: String
    val entrySubtitleAndroid: String
    val screenTitle: String
    val heroSubtitleDesktop: String
    val heroSubtitleAndroid: String

    // 权限提示（Android）
    val permissionTitle: String
    val permissionSubtitle: String
    val permissionAction: String
    val permissionGranted: String

    // 基础控制分组
    val sectionBasic: String
    val enableTitle: String
    val enableSubtitleDesktop: String
    val enableSubtitleAndroid: String
    val lockTitle: String
    val lockSubtitleDesktop: String
    val lockSubtitleAndroid: String
    val alwaysOnTopTitle: String
    val alwaysOnTopSubtitle: String
    val hideWhenPausedTitle: String
    val hideWhenPausedSubtitle: String
    val resetPositionTitle: String
    val resetPositionSubtitle: String
    val resetPositionDone: String

    // 内容与动效
    val sectionContent: String
    val secondaryModeTitle: String
    val secondaryNone: String
    val secondaryTranslation: String
    val secondaryRomanization: String
    val secondaryNextLine: String
    val karaokeTitle: String
    val karaokeSubtitle: String

    // 外观
    val sectionAppearance: String
    val fontSizeTitle: String
    val backgroundOpacityTitle: String
    val textOpacityTitle: String
    val alignmentTitle: String
    val alignStart: String
    val alignCenter: String
    val alignEnd: String
    val colorPresetTitle: String
    val colorTheme: String
    val colorWhite: String
    val colorWarm: String
    val colorMint: String
    val colorRose: String
    val colorAmber: String
    val shadowTitle: String
    val shadowSubtitle: String

    // 预览与说明
    val previewTitle: String
    val previewSamplePrimary: String
    val previewSampleTranslation: String
    val previewSampleRomanization: String
    val previewSampleNextLine: String
    val tipUnlockDesktop: String
    val tipUnlockAndroid: String

    // 浮窗工具栏与托盘
    val actionPrevious: String
    val actionPlayPause: String
    val actionNext: String
    val actionLock: String
    val actionUnlock: String
    val actionClose: String
    val trayLock: String
    val trayUnlock: String
    val trayResetPos: String
    val noLyricsPlaceholder: String

    // Android 通知
    val notifyChannelName: String
    val notifyTitle: String
    val notifyTextUnlocked: String
    val notifyTextLocked: String

    fun fontSizeValue(sp: Int): String
    fun percentValue(percent: Int): String
}

object FloatingLyricsStringsZh : FloatingLyricsStrings {
    override val entryTitle = "桌面 / 悬浮歌词"
    override val entrySubtitle = "在桌面或其他应用上方显示透明逐字歌词浮窗"
    override val entrySubtitleDesktop = "置顶透明桌面歌词，支持鼠标穿透、拖拽与逐字扫光"
    override val entrySubtitleAndroid = "在其他应用上方悬浮显示逐字歌词，支持锁定穿透与样式自定义"
    override val screenTitle = "桌面 / 悬浮歌词"
    override val heroSubtitleDesktop = "透明置顶副窗，可从系统托盘随时锁定、解锁或重置位置"
    override val heroSubtitleAndroid = "独立悬浮窗歌词，支持逐字高亮、副行翻译与锁屏外跨应用显示"

    override val permissionTitle = "需要悬浮窗权限"
    override val permissionSubtitle = "请在系统设置中允许「显示在其他应用上层」，否则悬浮歌词无法弹出"
    override val permissionAction = "去授权"
    override val permissionGranted = "已授予悬浮窗权限"

    override val sectionBasic = "基础控制"
    override val enableTitle = "开启悬浮歌词"
    override val enableSubtitleDesktop = "在桌面常驻独立歌词窗口，主窗最小化到托盘后依然显示"
    override val enableSubtitleAndroid = "通过系统悬浮窗在其他应用上方实时显示当前歌词"
    override val lockTitle = "锁定（鼠标/触摸穿透）"
    override val lockSubtitleDesktop = "锁定后点击穿透到底层窗口；可在系统托盘菜单或本页解锁"
    override val lockSubtitleAndroid = "锁定后触摸直接穿透到底层应用；可在通知栏或本页一键解锁"
    override val alwaysOnTopTitle = "窗口置顶"
    override val alwaysOnTopSubtitle = "让桌面歌词始终保持在其他普通窗口之上"
    override val hideWhenPausedTitle = "暂停时隐藏歌词"
    override val hideWhenPausedSubtitle = "暂停播放时自动隐藏浮窗，恢复播放后重新出现"
    override val resetPositionTitle = "重置浮窗位置"
    override val resetPositionSubtitle = "将悬浮歌词恢复到屏幕底部居中默认位置"
    override val resetPositionDone = "已重置悬浮歌词位置"

    override val sectionContent = "内容与动效"
    override val secondaryModeTitle = "副行内容"
    override val secondaryNone = "不显示"
    override val secondaryTranslation = "翻译"
    override val secondaryRomanization = "罗马音 / 注音"
    override val secondaryNextLine = "下一句"
    override val karaokeTitle = "逐字扫光"
    override val karaokeSubtitle = "有逐字时间戳时平滑渲染当前句演唱进度；关闭后仅整句高亮"

    override val sectionAppearance = "外观样式"
    override val fontSizeTitle = "歌词字号"
    override val backgroundOpacityTitle = "背景不透明度"
    override val textOpacityTitle = "文字不透明度"
    override val alignmentTitle = "对齐方式"
    override val alignStart = "左对齐"
    override val alignCenter = "居中"
    override val alignEnd = "右对齐"
    override val colorPresetTitle = "高亮配色"
    override val colorTheme = "跟随主题"
    override val colorWhite = "纯白"
    override val colorWarm = "暖白"
    override val colorMint = "薄荷"
    override val colorRose = "浅粉"
    override val colorAmber = "琥珀"
    override val shadowTitle = "文字描边阴影"
    override val shadowSubtitle = "在浅色或复杂壁纸上提升透明歌词的可读性"

    override val previewTitle = "效果预览"
    override val previewSamplePrimary = "晚风轻踩着云朵 月亮在贩售快乐"
    override val previewSampleTranslation = "Evening breeze steps lightly on the clouds"
    override val previewSampleRomanization = "Wan feng qing cai zhe yun duo"
    override val previewSampleNextLine = "你从银河坠落 落在我的心河"
    override val tipUnlockDesktop = "提示：锁定后点击会直接穿透到底层窗口。你可以在系统托盘右键菜单里随时勾选「解锁悬浮歌词」，或回到本页关闭锁定。"
    override val tipUnlockAndroid = "提示：锁定后触摸会穿透到下层应用，请下拉通知栏点击「解锁悬浮歌词」或回到本页关闭锁定。部分国产 ROM 还需在后台管理中允许悬浮窗与自启动。"

    override val actionPrevious = "上一首"
    override val actionPlayPause = "播放 / 暂停"
    override val actionNext = "下一首"
    override val actionLock = "锁定歌词"
    override val actionUnlock = "解锁歌词"
    override val actionClose = "关闭悬浮歌词"
    override val trayLock = "锁定悬浮歌词（穿透）"
    override val trayUnlock = "解锁悬浮歌词"
    override val trayResetPos = "重置悬浮歌词位置"
    override val noLyricsPlaceholder = "CPPlayer · 暂无歌词"

    override val notifyChannelName = "悬浮歌词"
    override val notifyTitle = "CPPlayer 悬浮歌词运行中"
    override val notifyTextUnlocked = "点按歌词可呼出控制条，拖动可调整位置"
    override val notifyTextLocked = "已锁定（触摸穿透）· 点击「解锁」恢复操作"

    override fun fontSizeValue(sp: Int) = "$sp sp"
    override fun percentValue(percent: Int) = "$percent%"
}

object FloatingLyricsStringsEn : FloatingLyricsStrings {
    override val entryTitle = "Desktop / Floating lyrics"
    override val entrySubtitle = "Transparent word-by-word lyrics overlay above other apps"
    override val entrySubtitleDesktop = "Always-on-top transparent desktop lyrics with click-through and karaoke sweep"
    override val entrySubtitleAndroid = "System overlay lyrics floating over other apps with touch pass-through"
    override val screenTitle = "Desktop / Floating lyrics"
    override val heroSubtitleDesktop = "Transparent always-on-top overlay; lock, unlock, or reset anytime from the tray"
    override val heroSubtitleAndroid = "Overlay lyrics window with karaoke sweep, translation line, and touch pass-through"

    override val permissionTitle = "Overlay permission required"
    override val permissionSubtitle = "Allow \"Display over other apps\" in system settings to show floating lyrics"
    override val permissionAction = "Grant"
    override val permissionGranted = "Overlay permission granted"

    override val sectionBasic = "Controls"
    override val enableTitle = "Show floating lyrics"
    override val enableSubtitleDesktop = "Keep an independent lyrics window visible even when minimized to tray"
    override val enableSubtitleAndroid = "Display synced lyrics on top of other apps using a system overlay"
    override val lockTitle = "Lock (click / touch-through)"
    override val lockSubtitleDesktop = "Clicks pass through to underlying windows; unlock from the tray or this page"
    override val lockSubtitleAndroid = "Touches pass through to apps beneath; unlock from the notification or this page"
    override val alwaysOnTopTitle = "Always on top"
    override val alwaysOnTopSubtitle = "Keep desktop lyrics above normal windows"
    override val hideWhenPausedTitle = "Hide when paused"
    override val hideWhenPausedSubtitle = "Hide the overlay while paused and show again when playback resumes"
    override val resetPositionTitle = "Reset position"
    override val resetPositionSubtitle = "Move floating lyrics back to the default bottom-center position"
    override val resetPositionDone = "Floating lyrics position reset"

    override val sectionContent = "Content & motion"
    override val secondaryModeTitle = "Secondary line"
    override val secondaryNone = "Off"
    override val secondaryTranslation = "Translation"
    override val secondaryRomanization = "Romanization"
    override val secondaryNextLine = "Next line"
    override val karaokeTitle = "Word-by-word sweep"
    override val karaokeSubtitle = "Smoothly highlight sung characters when word timings are available"

    override val sectionAppearance = "Appearance"
    override val fontSizeTitle = "Font size"
    override val backgroundOpacityTitle = "Background opacity"
    override val textOpacityTitle = "Text opacity"
    override val alignmentTitle = "Alignment"
    override val alignStart = "Start"
    override val alignCenter = "Center"
    override val alignEnd = "End"
    override val colorPresetTitle = "Highlight color"
    override val colorTheme = "Theme"
    override val colorWhite = "White"
    override val colorWarm = "Warm"
    override val colorMint = "Mint"
    override val colorRose = "Rose"
    override val colorAmber = "Amber"
    override val shadowTitle = "Text shadow"
    override val shadowSubtitle = "Improves legibility on bright or busy wallpapers"

    override val previewTitle = "Preview"
    override val previewSamplePrimary = "Evening breeze steps lightly on the clouds"
    override val previewSampleTranslation = "晚风轻踩着云朵 月亮在贩售快乐"
    override val previewSampleRomanization = "Wan feng qing cai zhe yun duo"
    override val previewSampleNextLine = "Stars drift quietly across the open sky"
    override val tipUnlockDesktop = "Tip: While locked, clicks pass straight through. Right-click the system tray icon to unlock floating lyrics, or toggle lock off here."
    override val tipUnlockAndroid = "Tip: While locked, touches pass through to apps underneath. Pull down the notification shade and tap Unlock, or toggle lock off on this page."

    override val actionPrevious = "Previous"
    override val actionPlayPause = "Play / Pause"
    override val actionNext = "Next"
    override val actionLock = "Lock lyrics"
    override val actionUnlock = "Unlock lyrics"
    override val actionClose = "Close floating lyrics"
    override val trayLock = "Lock floating lyrics (click-through)"
    override val trayUnlock = "Unlock floating lyrics"
    override val trayResetPos = "Reset floating lyrics position"
    override val noLyricsPlaceholder = "CPPlayer · No lyrics"

    override val notifyChannelName = "Floating lyrics"
    override val notifyTitle = "CPPlayer floating lyrics active"
    override val notifyTextUnlocked = "Tap lyrics for controls, drag to reposition"
    override val notifyTextLocked = "Locked (touch-through) · Tap Unlock to interact"

    override fun fontSizeValue(sp: Int) = "$sp sp"
    override fun percentValue(percent: Int) = "$percent%"
}

fun floatingLyricsStringsOf(language: AppLanguage): FloatingLyricsStrings =
    if (CpStrings.of(language) === CpStringsEn) FloatingLyricsStringsEn else FloatingLyricsStringsZh

@Composable
fun floatingLyricsStrings(): FloatingLyricsStrings {
    val language by AppModel.appLanguageFlow.collectAsState()
    return floatingLyricsStringsOf(language)
}
