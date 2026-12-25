package cp.player.app.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppUpdateCheckerTest {

    @Test
    fun testCompareVersions() {
        assertEquals(0, AppUpdateChecker.compareVersions("1.5.8", "1.5.8"))
        assertTrue(AppUpdateChecker.compareVersions("1.5.9", "1.5.8") > 0)
        assertTrue(AppUpdateChecker.compareVersions("1.5.8", "1.5.9") < 0)
        assertTrue(AppUpdateChecker.compareVersions("1.6.0", "1.5.9") > 0)
        assertTrue(AppUpdateChecker.compareVersions("2.0.0", "1.99.99") > 0)
        assertTrue(AppUpdateChecker.compareVersions("1.5.9", "v1.5.8") > 0)
        assertTrue(AppUpdateChecker.compareVersions("v1.5.9", "1.5.9") == 0)
    }

    @Test
    fun testCompareVersionsWithPreRelease() {
        assertTrue(AppUpdateChecker.compareVersions("1.5.9", "1.5.9-beta.1") > 0)
        assertTrue(AppUpdateChecker.compareVersions("1.5.9-beta.2", "1.5.9-beta.1") > 0)
        assertTrue(AppUpdateChecker.compareVersions("1.5.9-beta.1", "1.5.9-alpha.1") > 0)
    }

    @Test
    fun `destructive policy matches only old to target version range`() {
        val policy = AppUpdateChecker.DestructiveUpdatePolicy(
            id = "legacy-provider-v1-v3-1.8.8",
            fromVersionAtMost = "1.8.5",
            toVersionAtLeast = "1.8.8",
            title = "Important update",
            message = "Legacy provider files will be listed before deletion.",
            removeLegacyProviders = true,
        )
        assertTrue(AppUpdateChecker.matchesDestructivePolicy(policy, "1.8.5", "1.8.8"))
        assertTrue(AppUpdateChecker.matchesDestructivePolicy(policy, "1.8.4", "1.9.0"))
        assertFalse(AppUpdateChecker.matchesDestructivePolicy(policy, "1.8.6", "1.8.8"))
        assertFalse(AppUpdateChecker.matchesDestructivePolicy(policy, "1.8.5", "1.8.7"))
    }

    @Test
    fun `extractUpdateNotes keeps only changelog body from actual release format`() {
        val body = """
            ## 更新内容 (What's Changed)

            - 新增了社交动态发布入口
            - 修复了更新日志包含非更新内容段落的问题

            ---
            **完整变更记录**: https://github.com/Aurora-Nasa-1/CPPlayer-KMP/compare/v1.12.5...v1.13.0

            ---

            ## 下载

            在本页面下方的 **Assets** 中按平台下载：

            | 平台 | 文件 | 说明 |
            |---|---|---|
            | Windows | `CPPlayer-*Setup.exe` | 安装版（推荐） |
        """.trimIndent()

        val extracted = AppUpdateChecker.extractUpdateNotes(body)
        assertEquals(
            "- 新增了社交动态发布入口\n- 修复了更新日志包含非更新内容段落的问题",
            extracted,
        )
    }

    @Test
    fun `extractUpdateNotes returns blank for empty release notes`() {
        val emptyBody = """
            ## 更新内容 (What's Changed)


            ---
            **完整变更记录**: https://github.com/Aurora-Nasa-1/CPPlayer-KMP/compare/v1.12.3...v1.12.2
        """.trimIndent()

        assertEquals("", AppUpdateChecker.extractUpdateNotes(emptyBody))
    }

    @Test
    fun `extractUpdateNotes preserves emoji headings and same-depth category headings`() {
        val body = """
            ## ✨ 更新内容 (What's Changed)

            ## 功能新增
            - 新增多版本更新日志合并

            ## 问题修复
            - 修复分类标题被截断的问题

            ## 下载
            | 平台 | 文件 |
        """.trimIndent()

        assertEquals(
            "## 功能新增\n- 新增多版本更新日志合并\n\n## 问题修复\n- 修复分类标题被截断的问题",
            AppUpdateChecker.extractUpdateNotes(body),
        )
    }

    @Test
    fun `buildChangelog combines all releases from current to latest in descending SemVer order`() {
        val releases = listOf(
            // Deliberately out of order (e.g. hotfix / backport creation order)
            AppUpdateChecker.GitHubRelease(
                tagName = "v1.13.1",
                body = "## 更新内容 (What's Changed)\n\n- 修复了一个旧版本问题\n\n## 下载\n...",
                htmlUrl = "https://example.com/v1.13.1",
            ),
            AppUpdateChecker.GitHubRelease(
                tagName = "v1.14.2",
                body = "## 更新内容 (What's Changed)\n\n- 修复了桌面端样式",
                htmlUrl = "https://example.com/v1.14.2",
            ),
            AppUpdateChecker.GitHubRelease(
                tagName = "v1.14.0",
                body = "## 更新内容 (What's Changed)\n\n- 新增了搜索建议导航",
                htmlUrl = "https://example.com/v1.14.0",
            ),
            AppUpdateChecker.GitHubRelease(
                tagName = "v1.13.0",
                body = "## 更新内容 (What's Changed)\n\n- 当前版本不应出现",
                htmlUrl = "https://example.com/v1.13.0",
            ),
            AppUpdateChecker.GitHubRelease(
                tagName = "v1.12.5",
                body = "## 更新内容 (What's Changed)\n\n- 更早版本不应出现",
                htmlUrl = "https://example.com/v1.12.5",
            ),
        )

        val combined = AppUpdateChecker.buildChangelog(releases, currentVersion = "1.13.0", targetVersion = "1.14.2")
        assertEquals(
            """
            ### v1.14.2

            - 修复了桌面端样式

            ### v1.14.0

            - 新增了搜索建议导航

            ### v1.13.1

            - 修复了一个旧版本问题
            """.trimIndent(),
            combined,
        )
    }

    @Test
    fun `buildChangelog deduplicates debug and stable releases for same version`() {
        val releases = listOf(
            AppUpdateChecker.GitHubRelease(
                tagName = "debug-v1.14.2",
                prerelease = true,
                body = "## 更新内容 (What's Changed)\n\n- 修复了问题 A",
                htmlUrl = "https://example.com/debug-v1.14.2",
            ),
            AppUpdateChecker.GitHubRelease(
                tagName = "v1.14.2",
                prerelease = false,
                body = "## 更新内容 (What's Changed)\n\n- 修复了问题 A",
                htmlUrl = "https://example.com/v1.14.2",
            ),
            AppUpdateChecker.GitHubRelease(
                tagName = "v1.14.1",
                prerelease = false,
                body = "## 更新内容 (What's Changed)\n\n- 优化了性能",
                htmlUrl = "https://example.com/v1.14.1",
            ),
        )

        val combined = AppUpdateChecker.buildChangelog(releases, currentVersion = "1.14.0", targetVersion = "1.14.2")
        assertTrue(combined.contains("### v1.14.2"))
        assertFalse(combined.contains("debug-v1.14.2"))
        assertTrue(combined.contains("### v1.14.1"))
    }

    @Test
    fun `compareVersions strips debug prefix and ignores build metadata`() {
        assertEquals(0, AppUpdateChecker.compareVersions("debug-v1.14.2+12", "1.14.2"))
        assertTrue(AppUpdateChecker.compareVersions("debug-v1.14.3", "1.14.2") > 0)
    }

    @Test
    fun `update status preserves optional diagnostics`() {
        val status = AppUpdateChecker.UpdateStatus(
            update = null,
            announcement = null,
            errorMessage = "mirror: HTTP 403",
            sourceUrl = null,
            fromCache = false,
        )
        assertEquals("mirror: HTTP 403", status.errorMessage)
        assertFalse(status.fromCache)
    }

}
