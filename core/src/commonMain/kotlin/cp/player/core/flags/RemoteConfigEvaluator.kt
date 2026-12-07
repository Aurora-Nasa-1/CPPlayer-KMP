package cp.player.core.flags

import cp.player.core.util.SemVer
import kotlinx.serialization.json.JsonObject

/**
 * 远端规则求值所需的客户端上下文快照。
 */
data class RemoteConfigContext(
    val platform: String,
    val releaseChannel: String,
    val appVersion: String,
    val installId: String,
    val accountUid: String? = null,
    val activeProviderId: String? = null,
    val nowMillis: Long,
    /** 仅调试面板模拟预览用，强制指定万分位桶号（`0..9999`）。 */
    val bucketOverride: Int? = null,
)

enum class RemoteDecisionKind {
    KILL_SWITCH,
    RULE_MATCHED,
    POLICY_FALLBACK,
}

data class EvaluatedRemoteFlag(
    val enabled: Boolean,
    val kind: RemoteDecisionKind,
    val ruleId: String,
    val variant: String? = null,
    val payload: JsonObject? = null,
    val bucket: Int? = null,
    val stageWindow: String? = null,
    val reason: String? = null,
)

data class EvaluatedRemoteConfig(
    val revision: Long,
    val killSwitches: Map<String, EvaluatedRemoteFlag>,
    val features: Map<String, EvaluatedRemoteFlag>,
    val appUpdateRollout: RemoteUpdateRollout?,
    val announcements: List<RemoteAnnouncementRule>,
    val destructiveUpdates: List<RemoteDestructiveUpdateRule>,
)

/**
 * 纯函数远端云控与灰度分批求值器。
 */
object RemoteConfigEvaluator {

    fun evaluate(
        document: RemoteConfigDocument,
        context: RemoteConfigContext,
    ): EvaluatedRemoteConfig {
        val killSwitches = linkedMapOf<String, EvaluatedRemoteFlag>()
        for (ks in document.killSwitches) {
            if (ks.flagKey.isBlank()) continue
            if (matches(ks.match, context)) {
                // 同一个 flag 命中多条熔断时以首条为准（规则按优先级顺序排列）。
                // 不用 putIfAbsent：该 API 仅 JVM 可用，commonMain 还要编译 wasmJs。
                if (ks.flagKey !in killSwitches) {
                    killSwitches[ks.flagKey] = EvaluatedRemoteFlag(
                        enabled = ks.enabled,
                        kind = RemoteDecisionKind.KILL_SWITCH,
                        ruleId = ks.id,
                        reason = ks.reason,
                    )
                }
            }
        }

        val features = linkedMapOf<String, EvaluatedRemoteFlag>()
        for ((flagKey, policy) in document.features) {
            evaluatePolicy(flagKey, policy, context)?.let { features[flagKey] = it }
        }

        return EvaluatedRemoteConfig(
            revision = document.revision,
            killSwitches = killSwitches,
            features = features,
            appUpdateRollout = document.appUpdateRollout,
            announcements = document.announcements.filter { ann ->
                val matchOk = ann.match?.let { matches(it, context) } ?: true
                matchOk && SemVer.isInRange(
                    version = context.appVersion,
                    minInclusive = ann.fromVersionInclusive,
                    maxExclusive = ann.untilVersionExclusive,
                )
            },
            destructiveUpdates = document.destructiveUpdates,
        )
    }

    /** 判断某候选更新版本号/Tag 是否允许向当前设备灰度放量。 */
    fun isUpdateAllowedForRollout(
        rolloutPolicy: RemoteUpdateRollout?,
        targetVersion: String,
        targetTag: String,
        context: RemoteConfigContext,
    ): Boolean {
        if (rolloutPolicy == null) return true
        // 强制兜底低版本升级不受灰度阻断。
        val forceBelow = rolloutPolicy.forceUpdateBelowVersion?.takeIf { it.isNotBlank() }
        if (forceBelow != null && SemVer.compare(context.appVersion, forceBelow) < 0) {
            return true
        }
        val tagFilter = rolloutPolicy.targetTag?.takeIf { it.isNotBlank() }
        if (tagFilter != null && tagFilter != targetTag) {
            return true
        }
        if (!SemVer.isInRange(
                version = targetVersion,
                minInclusive = rolloutPolicy.minTargetVersion,
                maxInclusive = rolloutPolicy.maxTargetVersion,
            )
        ) {
            return true
        }
        if (!matches(rolloutPolicy.match, context)) return false
        val rollout = rolloutPolicy.rollout ?: return true
        return evaluateRollout(
            flagKey = "app.update.$targetTag",
            rollout = rollout,
            context = context,
        ).matched
    }

    internal fun evaluatePolicy(
        flagKey: String,
        policy: RemoteFeaturePolicy,
        context: RemoteConfigContext,
    ): EvaluatedRemoteFlag? {
        for (rule in policy.rules) {
            if (!matches(rule.match, context)) continue
            val rolloutResult = if (rule.rollout != null) {
                evaluateRollout(flagKey, rule.rollout, context)
            } else {
                RolloutEvaluation(matched = true, bucket = null, stageWindow = null)
            }
            if (rolloutResult.matched) {
                return EvaluatedRemoteFlag(
                    enabled = rule.value,
                    kind = RemoteDecisionKind.RULE_MATCHED,
                    ruleId = rule.id,
                    variant = rule.variant,
                    payload = rule.payload,
                    bucket = rolloutResult.bucket,
                    stageWindow = rolloutResult.stageWindow,
                )
            }
        }
        val fallback = policy.fallback ?: return null
        return EvaluatedRemoteFlag(
            enabled = fallback,
            kind = RemoteDecisionKind.POLICY_FALLBACK,
            ruleId = "fallback",
            variant = policy.fallbackVariant,
            payload = policy.fallbackPayload,
        )
    }

    internal fun matches(rule: RemoteMatchRule, context: RemoteConfigContext): Boolean {
        if (rule.platforms.isNotEmpty() &&
            rule.platforms.none { it.equals(context.platform, ignoreCase = true) }
        ) {
            return false
        }
        if (rule.channels.isNotEmpty() &&
            rule.channels.none { it.equals(context.releaseChannel, ignoreCase = true) }
        ) {
            return false
        }
        if (!SemVer.isInRange(
                version = context.appVersion,
                minInclusive = rule.minAppVersion,
                maxExclusive = rule.maxAppVersionExclusive,
            )
        ) {
            return false
        }
        if (rule.activeProviderIds.isNotEmpty()) {
            val active = context.activeProviderId?.trim().orEmpty()
            if (active.isEmpty() || rule.activeProviderIds.none { it.equals(active, ignoreCase = true) }) {
                return false
            }
        }
        if (rule.excludedHashedIds.isNotEmpty() &&
            matchesHashedIdentity(rule.excludedHashedIds, rule.whitelistSalt, context)
        ) {
            return false
        }
        if (rule.hashedIds.isNotEmpty() &&
            !matchesHashedIdentity(rule.hashedIds, rule.whitelistSalt, context)
        ) {
            return false
        }
        return true
    }

    private fun matchesHashedIdentity(
        targets: List<String>,
        salt: String?,
        context: RemoteConfigContext,
    ): Boolean {
        val candidates = buildList {
            if (context.installId.isNotBlank()) add(context.installId)
            val uid = context.accountUid?.trim()?.takeIf { it.isNotEmpty() }
            if (uid != null) add(uid)
        }
        if (candidates.isEmpty()) return false
        val normalizedTargets = targets.mapTo(HashSet(targets.size)) { it.trim().lowercase() }
        for (raw in candidates) {
            val input = if (salt.isNullOrEmpty()) raw else "$raw:$salt"
            if (RemoteConfigCrypto.sha256Hex(input) in normalizedTargets) return true
        }
        return false
    }

    internal data class RolloutEvaluation(
        val matched: Boolean,
        val bucket: Int?,
        val stageWindow: String?,
    )

    internal fun evaluateRollout(
        flagKey: String,
        rollout: RemoteRolloutConfig,
        context: RemoteConfigContext,
    ): RolloutEvaluation {
        if (rollout.paused) return RolloutEvaluation(matched = false, bucket = null, stageWindow = "paused")
        val identity = resolveBucketIdentity(rollout.bucketBy, context)
            ?: return RolloutEvaluation(matched = false, bucket = null, stageWindow = "no-identity")
        val effectiveSalt = rollout.salt.ifBlank { flagKey }
        val bucket = context.bucketOverride?.coerceIn(0, RemoteConfigCrypto.BUCKET_SPACE - 1)
            ?: RemoteConfigCrypto.bucketOf(identity, effectiveSalt)

        val (start, end, windowLabel) = if (rollout.stages.isNotEmpty()) {
            val activeStage = rollout.stages
                .mapNotNull { stage ->
                    val ts = RemoteConfigCrypto.parseIsoUtcMillis(stage.startAt) ?: return@mapNotNull null
                    ts to stage
                }
                .filter { (ts, _) -> ts <= context.nowMillis }
                .maxByOrNull { (ts, _) -> ts }
                ?.second
                ?: return RolloutEvaluation(matched = false, bucket = bucket, stageWindow = "not-started")
            Triple(
                activeStage.bucketStart.coerceIn(0, RemoteConfigCrypto.BUCKET_SPACE),
                activeStage.bucketEnd.coerceIn(0, RemoteConfigCrypto.BUCKET_SPACE),
                "${activeStage.startAt} [${activeStage.bucketStart},${activeStage.bucketEnd})",
            )
        } else {
            Triple(
                rollout.bucketStart.coerceIn(0, RemoteConfigCrypto.BUCKET_SPACE),
                rollout.bucketEnd.coerceIn(0, RemoteConfigCrypto.BUCKET_SPACE),
                "[${rollout.bucketStart},${rollout.bucketEnd})",
            )
        }

        val hit = start < end && bucket in start until end
        return RolloutEvaluation(matched = hit, bucket = bucket, stageWindow = windowLabel)
    }

    private fun resolveBucketIdentity(bucketBy: String, context: RemoteConfigContext): String? =
        when (bucketBy.trim().lowercase()) {
            RemoteRolloutConfig.BUCKET_BY_ACCOUNT_UID -> context.accountUid?.trim()?.takeIf { it.isNotEmpty() }
            else -> context.installId.trim().takeIf { it.isNotEmpty() }
        }
}
