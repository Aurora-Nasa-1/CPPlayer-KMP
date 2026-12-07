package cp.player.core.flags

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * 远端云控签名信封（托管在 GitHub Pages / jsDelivr / GitHub Raw）。
 *
 * 对原始 [payload] 字符串的 UTF-8 字节签名，避免 JSON 序列化键序差异导致验签失效。
 */
@Serializable
data class RemoteConfigEnvelope(
    val schemaVersion: Int = 1,
    val payload: String,
    val signature: String? = null,
    val keyId: String? = null,
)

/**
 * 远端云控配置主文档。
 *
 * 承载：
 * 1. [killSwitches]：应急熔断规则（按平台/渠道/版本区间强制开关，优先级高于普通灰度）；
 * 2. [features]：按 `ff.*` 键组织的灰度、白名单、分批时间阶梯与动态参数下发规则；
 * 3. [appUpdateRollout]：软件新版本推送的分批放量与强制升级策略；
 * 4. [announcements] / [destructiveUpdates]：沿用并统一 `app-update.json` 的远程公告与破坏性升级策略。
 */
@Serializable
data class RemoteConfigDocument(
    val schemaVersion: Int = 1,
    val revision: Long = 0L,
    val publishedAt: String? = null,
    val ttlSeconds: Long = DEFAULT_TTL_SECONDS,
    val killSwitches: List<RemoteKillSwitch> = emptyList(),
    val features: Map<String, RemoteFeaturePolicy> = emptyMap(),
    val appUpdateRollout: RemoteUpdateRollout? = null,
    val announcements: List<RemoteAnnouncementRule> = emptyList(),
    val destructiveUpdates: List<RemoteDestructiveUpdateRule> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val DEFAULT_TTL_SECONDS = 21_600L
        const val MIN_TTL_SECONDS = 60L
        const val MAX_TTL_SECONDS = 86_400L
    }
}

@Serializable
data class RemoteKillSwitch(
    val id: String,
    val flagKey: String,
    val enabled: Boolean = false,
    val match: RemoteMatchRule = RemoteMatchRule(),
    val reason: String? = null,
)

@Serializable
data class RemoteFeaturePolicy(
    val rules: List<RemoteFeatureRule> = emptyList(),
    val fallback: Boolean? = null,
    val fallbackVariant: String? = null,
    val fallbackPayload: JsonObject? = null,
)

@Serializable
data class RemoteFeatureRule(
    val id: String,
    val match: RemoteMatchRule = RemoteMatchRule(),
    val rollout: RemoteRolloutConfig? = null,
    val value: Boolean,
    val variant: String? = null,
    val payload: JsonObject? = null,
)

/**
 * 规则匹配定向条件（全部非空字段需同时满足）。
 */
@Serializable
data class RemoteMatchRule(
    val platforms: List<String> = emptyList(),
    val channels: List<String> = emptyList(),
    val minAppVersion: String? = null,
    val maxAppVersionExclusive: String? = null,
    val activeProviderIds: List<String> = emptyList(),
    /** 白名单：存 `SHA-256(identity)` 或 `SHA-256(identity + ":" + whitelistSalt)` 的小写 hex，不暴露明文 ID。 */
    val hashedIds: List<String> = emptyList(),
    val excludedHashedIds: List<String> = emptyList(),
    val whitelistSalt: String? = null,
)

/**
 * 确定性分批与时间阶梯放量配置。
 *
 * - 当 [stages] 非空时，按当前可信 UTC 时间选择已生效的最后一个阶段（`startAt <= now`）；
 *   若尚未到任何阶段开始时间，则视为尚未开启（返回不命中）。
 * - 当 [stages] 为空时，直接使用 `[bucketStart, bucketEnd)` 区间（万分位 `0..10_000`）。
 */
@Serializable
data class RemoteRolloutConfig(
    val bucketBy: String = BUCKET_BY_INSTALL_ID,
    val salt: String = "",
    val bucketStart: Int = 0,
    val bucketEnd: Int = RemoteConfigCrypto.BUCKET_SPACE,
    val stages: List<RemoteRolloutStage> = emptyList(),
    val paused: Boolean = false,
) {
    companion object {
        const val BUCKET_BY_INSTALL_ID = "install_id"
        const val BUCKET_BY_ACCOUNT_UID = "account_uid"
    }
}

@Serializable
data class RemoteRolloutStage(
    val startAt: String,
    val bucketStart: Int = 0,
    val bucketEnd: Int = RemoteConfigCrypto.BUCKET_SPACE,
)

@Serializable
data class RemoteUpdateRollout(
    val targetTag: String? = null,
    val minTargetVersion: String? = null,
    val maxTargetVersion: String? = null,
    val match: RemoteMatchRule = RemoteMatchRule(),
    val rollout: RemoteRolloutConfig? = null,
    val forceUpdateBelowVersion: String? = null,
)

@Serializable
data class RemoteAnnouncementRule(
    val id: String,
    val title: String,
    val message: String,
    val url: String? = null,
    val fromVersionInclusive: String? = null,
    val untilVersionExclusive: String? = null,
    val match: RemoteMatchRule? = null,
)

@Serializable
data class RemoteDestructiveUpdateRule(
    val id: String,
    val fromVersionAtMost: String,
    val toVersionAtLeast: String,
    val title: String,
    val message: String,
    val removeLegacyProviders: Boolean = false,
)
