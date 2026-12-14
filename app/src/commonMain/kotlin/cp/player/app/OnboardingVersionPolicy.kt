package cp.player.app

import cp.player.core.util.SemVer
import cp.player.core.util.SettingsStorage

/**
 * 新手引导的跨大版本重触发策略。
 *
 * 约定：从 `1.x`（未记录版本或主版本号 `< 2`）升级到 `2.x`（主版本号 `>= 2`）时，
 * 即便用户在 `1.x` 已完成过引导，也重置一次 `onboarding_done`，让用户重新体验 `2.x` 新手引导。
 */
internal object OnboardingVersionPolicy {
    const val KEY_ONBOARDING_DONE = "onboarding_done"
    const val KEY_ONBOARDING_VERSION = "onboarding_version"

    private const val MIN_RETRIGGER_TARGET_MAJOR = 2

    fun isOnboardingDone(storage: SettingsStorage): Boolean =
        storage.getString(KEY_ONBOARDING_DONE)?.toBooleanStrictOrNull() ?: false

    /**
     * 在应用启动完成版本初始化后校验并迁移新手引导完成态。
     *
     * - 未完成过引导：保持 `false`；
     * - 已完成过引导、目标版本为 `2.x+` 且历史引导版本缺失（老 `1.x`）或主版本号 `< 2`：
     *   重置 `onboarding_done = false` 并返回 `false`；此时**不**写入新版本号，
     *   直到用户在新版引导页完成或跳过（[markOnboardingDone]）才记录，防止中途退出导致下次跳过；
     * - 已完成过引导且无需重置：若缺少版本号（例如老 `1.x` 升到新 `1.x`），补写当前规范化版本号。
     */
    fun resolveAndMigrateOnStartup(
        storage: SettingsStorage,
        currentVersionName: String,
    ): Boolean {
        if (!isOnboardingDone(storage)) return false

        val currentMajor = SemVer.parseOrNull(currentVersionName)?.major ?: return true
        val recordedRaw = storage.getString(KEY_ONBOARDING_VERSION)?.takeIf { it.isNotBlank() }
        val recordedMajor = recordedRaw?.let { SemVer.parseOrNull(it)?.major }

        if (currentMajor >= MIN_RETRIGGER_TARGET_MAJOR &&
            (recordedMajor == null || recordedMajor < MIN_RETRIGGER_TARGET_MAJOR)
        ) {
            storage.putString(KEY_ONBOARDING_DONE, false.toString())
            return false
        }

        if (recordedMajor == null) {
            storage.putString(KEY_ONBOARDING_VERSION, normalizeVersion(currentVersionName))
        }
        return true
    }

    /**
     * 持久化引导完成态；置为 `true` 时同步记录当前版本号，置为 `false` 时清理版本记录。
     */
    fun markOnboardingDone(
        storage: SettingsStorage,
        done: Boolean,
        currentVersionName: String,
    ) {
        storage.putString(KEY_ONBOARDING_DONE, done.toString())
        if (done) {
            storage.putString(KEY_ONBOARDING_VERSION, normalizeVersion(currentVersionName))
        } else {
            storage.remove(KEY_ONBOARDING_VERSION)
        }
    }

    private fun normalizeVersion(versionName: String): String =
        SemVer.normalize(versionName).ifEmpty { versionName.trim() }
}
