package cp.player.app.ui.component

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import cp.player.app.i18n.CpStringsZh
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 歌曲右键菜单的分组回归。
 *
 * 判据：分隔项只能出现在「前后两组都非空」的位置 —— 菜单首尾或连续两个分隔线
 * 都会在桌面面板上渲染成空白分组（多一道 divider + 留白），看起来像坏了。
 * 这里把 [songContextMenuItems] 的几种典型动作组合都组合一遍，
 * 用离屏场景捕获返回值后逐条核对。
 *
 * ⚠️ 组合上下文里 `cpStrings()` 读的是全局语言状态，测试里固定为中文
 * （`CpStringsZh.contextMenu.playMv` 与菜单项文案一致即可，不钉死文案本身）。
 */
class SongContextMenuGroupingTest {

    /** 在离屏场景里组合一次，取出 [songContextMenuItems] 的返回值。 */
    private fun resolveItems(actions: SongMenuActions): List<CpContextMenuItem> {
        var captured: List<CpContextMenuItem> = emptyList()
        val scene = ImageComposeScene(width = 160, height = 160, density = Density(1f)) {
            CpTheme(themeMode = ThemeMode.LIGHT) {
                captured = songContextMenuItems(actions)
            }
        }
        try {
            scene.render()
            return captured
        } finally {
            scene.close()
        }
    }

    private fun assertNoDanglingSeparators(items: List<CpContextMenuItem>, caseName: String) {
        assertTrue(items.isNotEmpty(), "[$caseName] 菜单不能为空")
        assertTrue(items.first() !== CpContextMenuSeparator, "[$caseName] 菜单首项不能是分隔线")
        assertTrue(items.last() !== CpContextMenuSeparator, "[$caseName] 菜单末项不能是分隔线")
        items.zipWithNext().forEach { (a, b) ->
            assertTrue(
                !(a === CpContextMenuSeparator && b === CpContextMenuSeparator),
                "[$caseName] 不能连续出现两条分隔线",
            )
        }
    }

    @Test
    fun `只有播放时无分隔线`() {
        val items = resolveItems(SongMenuActions(onPlay = {}))
        assertEquals(1, items.size)
        assertNoDanglingSeparators(items, "只有播放")
    }

    @Test
    fun `播放加收藏加分享 分成三组`() {
        val items = resolveItems(
            SongMenuActions(onPlay = {}, onToggleFavorite = {}, onShare = {}),
        )
        // 期望：播放 | 收藏 | 分享 —— 恰好两条分隔线
        assertEquals(2, items.count { it === CpContextMenuSeparator })
        assertNoDanglingSeparators(items, "播放+收藏+分享")
    }

    @Test
    fun `全量动作 分隔线只出现在组间`() {
        val items = resolveItems(
            SongMenuActions(
                onPlay = {},
                onPlayMv = {},
                onToggleFavorite = {},
                onAddToQueue = {},
                onPlayNext = {},
                onDownload = {},
                onAddToPlaylist = {},
                onAddToLocalPlaylist = {},
                onShare = {},
                onShowInfo = {},
                onDislike = {},
                onRemoveFromPlaylist = {},
                onDelete = {},
            ),
        )
        assertNoDanglingSeparators(items, "全量动作")
        // 四组之间恰好三条分隔线；危险项（删除）必须在最后一条分隔线之后
        assertEquals(3, items.count { it === CpContextMenuSeparator })
        val lastSeparatorIndex = items.indexOfLast { it === CpContextMenuSeparator }
        assertTrue(
            items.drop(lastSeparatorIndex + 1).all { it.danger || it.label == CpStringsZh.player.dislike },
            "尾组只能是危险 / 不喜欢项，实际: ${items.drop(lastSeparatorIndex + 1).map { it.label }}",
        )
    }

    @Test
    fun `只有收藏时第一组直接放收藏 不留悬空分组`() {
        val items = resolveItems(SongMenuActions(onToggleFavorite = {}))
        assertEquals(1, items.size)
        assertNoDanglingSeparators(items, "只有收藏")
    }
}
