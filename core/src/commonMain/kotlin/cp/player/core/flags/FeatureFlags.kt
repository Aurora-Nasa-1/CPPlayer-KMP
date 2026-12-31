package cp.player.core.flags

import cp.player.core.util.SettingsStorage
import cp.player.core.util.defaultSettingsStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject

/**
 * Feature Flag 生命周期阶段。
 *
 * 决定开关在各发布渠道下的默认求值结果；详细治理规范见 `docs/dev/FEATURE_FLAGS.md`。
 */
enum class FlagStage {
    /** 暂缓或临时下线中：全渠道默认关闭，仅 debug / 本地运行允许调试覆写开启。 */
    HOLD,

    /** 仅开发与本地运行环境默认开启：`stable` 渠道关闭，非 `stable` 或本地运行开启。 */
    DEV_ONLY,

    /** 预发布灰度：非 `stable` 渠道（如 `debug` / `beta`）默认开启，`stable` 渠道关闭。 */
    BETA,

    /** 全量放量中：全渠道默认开启，但仍保留调试降级与应急开关能力，待稳定后应摘除。 */
    ROLLOUT,

    /** 已退役：全渠道强制关闭且忽略任何覆写，准备从枚举中清除。 */
    RETIRED,
}

/**
 * 全仓统一的 Feature Flag 注册表（唯一事实源）。
 *
 * 新增特性开关必须集中登记于此，禁止在业务文件内私自声明 `const val XXX_ENABLED`
 * 或直接写死 `if (AppVersion.isDebugBuild)` 充当半成品开关。
 *
 * @property key 稳定唯一键，格式固定为 `ff.<domain>.<name>`；退役后禁止复用。
 * @property stage 当前生命周期阶段，决定默认开启策略。
 * @property owner 负责模块或维护者，用于到期提醒与清理归属。
 * @property expiresInVersion 计划摘除开关的目标版本（SemVer），原则上不超过 3 个 minor 版本。
 * @property mutableAtRuntime 是否允许在调试开关页动态热切换；涉及引擎/原生初始化的项应设为 `false`。
 * @property summary 一句话说明用途与关闭时的回退行为。
 */
enum class FeatureFlag(
    val key: String,
    val stage: FlagStage,
    val owner: String,
    val expiresInVersion: String,
    val mutableAtRuntime: Boolean,
    val summary: String,
) {
    /**
     * A2UI 私人 DJ 台与「AI 与 A2UI」设置入口总开关。
     *
     * 历史：原为 `A2uiFeature.kt` 中的裸常量 `A2UI_ENTRY_ENABLED = false`，现收口至统一注册表；
     * 当前处于 [FlagStage.ROLLOUT]，全渠道默认开启，同时保留远端熔断与 debug 调试关闭能力。
     */
    A2UI_ENTRY(
        key = "ff.a2ui.entry",
        stage = FlagStage.ROLLOUT,
        owner = "ui/a2ui",
        expiresInVersion = "1.21.0",
        mutableAtRuntime = true,
        summary = "控制私人 DJ 台入口与「AI 与 A2UI」设置页；关闭时物理移除入口",
    ),
    SMART_SCROLL_RETURN(
        key = "ff.nav.smart_scroll_return",
        stage = FlagStage.ROLLOUT,
        owner = "ui/navigation",
        expiresInVersion = "1.24.0",
        mutableAtRuntime = true,
        summary = "控制返回页面时的语义锚点恢复与意图预测（含播放追随与续看胶囊）；关闭时回退常规滚动",
    ),
    AI_ASSISTANT_ENTRY(
        key = "ff.ai.assistant_entry",
        stage = FlagStage.ROLLOUT,
        owner = "ui/assistant",
        expiresInVersion = "2.20.0",
        mutableAtRuntime = true,
        summary = "控制独立 AI 助手入口与全能 Agent 工作台；关闭时物理移除各端入口",
    ),
}

enum class FlagResolutionSource {
    RETIRED,
    LOCAL_OVERRIDE,
    REMOTE_KILL_SWITCH,
    REMOTE_RULE,
    REMOTE_OVERRIDE,
    STAGE_DEFAULT,
}

/**
 * 单个 Feature Flag 的当前求值快照（供调试页展示与测试断言）。
 */
data class FeatureFlagSnapshot(
    val flag: FeatureFlag,
    val effectiveEnabled: Boolean,
    val defaultEnabled: Boolean,
    val overrideValue: Boolean?,
    val source: FlagResolutionSource = FlagResolutionSource.STAGE_DEFAULT,
    val remoteDetail: EvaluatedRemoteFlag? = null,
    val pendingRestart: Boolean = false,
)

/**
 * 统一 Feature Flag 运行时状态。
 *
 * 将配置与覆写表打包成不可变快照，由 [MutableStateFlow.update] 原子替换，
 * 避免在 `commonMain` 依赖 JVM 独占锁原语。
 */
internal data class FeatureFlagRuntimeState(
    val releaseChannel: String = DEFAULT_RELEASE_CHANNEL,
    val isLocalRun: Boolean = false,
    val overrides: Map<FeatureFlag, Boolean> = emptyMap(),
    val remoteOverrides: Map<String, Boolean> = emptyMap(),
    val remoteKillSwitches: Map<String, EvaluatedRemoteFlag> = emptyMap(),
    val remoteFeatures: Map<String, EvaluatedRemoteFlag> = emptyMap(),
    val pinnedNonMutableValues: Map<FeatureFlag, Boolean> = emptyMap(),
) {
    val isDebugOrLocalRun: Boolean
        get() = isLocalRun || releaseChannel != DEFAULT_RELEASE_CHANNEL
}

private const val DEFAULT_RELEASE_CHANNEL = "stable"

/**
 * Feature Flag 统一求值与调试覆写中心。
 *
 * 优先级（高 → 低）：
 * 1. [FlagStage.RETIRED] 强制返回 `false`；
 * 2. 仅当处于 debug 渠道或本地运行（`isDebugOrLocalRun == true`）时生效的本地调试覆写；
 * 3. 远端动态配置覆写（预留扩展层）；
 * 4. [FlagStage] × `releaseChannel` 的默认策略。
 */
object FeatureFlags {

    /**
     * 本地调试覆写专用存储命名空间。
     *
     * 与业务用户设置隔离，防止 `stable` 版本或常规重置设置误读实验覆写。
     */
    const val OVERRIDE_NAMESPACE = "cp_feature_flags_override"

    /**
     * 已退役并从 [FeatureFlag] 摘除的键集合。
     *
     * 清理历史开关时把 `key` 登记于此（可配合单测防回归），避免后来者无意复用旧键读到老用户磁盘残留值。
     */
    val RETIRED_FLAG_KEYS: Set<String> = emptySet()

    private val runtimeState = MutableStateFlow(FeatureFlagRuntimeState())

    // 惰性按枚举成员建流，保证枚举数量有限且无须额外同步原语。
    private val flagFlows: Map<FeatureFlag, MutableStateFlow<Boolean>> =
        FeatureFlag.entries.associateWith { flag ->
            MutableStateFlow(evaluate(flag, runtimeState.value))
        }

    // ⚠️ `SettingsStorage` 仅在配置或写入覆写时访问；未显式注入时按需取默认共享实例，
    //    避免单测或静态初始化阶段过早触碰桌面磁盘目录。
    private var overrideStorage: SettingsStorage? = null

    /**
     * 注入宿主渠道、本地运行标记与覆写存储（宿主启动或渠道变化时调用）。
     *
     * @param releaseChannel 构建渠道（如 `"stable"` / `"debug"` / `"beta"`）。
     * @param isLocalRun 是否为本地开发运行（如 `desktopRun` / IDE 调试）。
     * @param overrideStorage 可选覆写存储；缺省使用 [defaultSettingsStorage]([OVERRIDE_NAMESPACE])。
     */
    fun configure(
        releaseChannel: String,
        isLocalRun: Boolean = false,
        overrideStorage: SettingsStorage? = null,
    ) {
        val storage = overrideStorage ?: this.overrideStorage ?: defaultSettingsStorage(OVERRIDE_NAMESPACE)
        this.overrideStorage = storage
        val loadedOverrides = loadOverrides(storage)
        runtimeState.update { prev ->
            prev.copy(
                releaseChannel = releaseChannel.trim().ifEmpty { DEFAULT_RELEASE_CHANNEL },
                isLocalRun = isLocalRun,
                overrides = loadedOverrides,
                pinnedNonMutableValues = emptyMap(),
            )
        }
        publishAll()
    }

    /**
     * 注入远端动态覆写表（供测试夹具或简化集成使用）。
     */
    fun applyRemoteOverrides(remote: Map<String, Boolean>) {
        runtimeState.update { prev ->
            prev.copy(
                remoteOverrides = remote.toMap(),
                remoteKillSwitches = emptyMap(),
                remoteFeatures = emptyMap(),
            )
        }
        publishAll()
    }

    /**
     * 注入经 [RemoteConfigEvaluator] 求值后的远端云控与分批灰度状态。
     */
    fun applyEvaluatedRemoteConfig(evaluated: EvaluatedRemoteConfig?) {
        runtimeState.update { prev ->
            if (evaluated == null) {
                prev.copy(
                    remoteKillSwitches = emptyMap(),
                    remoteFeatures = emptyMap(),
                )
            } else {
                prev.copy(
                    remoteKillSwitches = evaluated.killSwitches,
                    remoteFeatures = evaluated.features,
                )
            }
        }
        publishAll()
    }

    /**
     * 读取开关当前生效状态。
     *
     * 对 `mutableAtRuntime == false` 的开关，在非测试/非显式重配场景下首次求值后锁定本进程结果，
     * 避免运行期间异步云控刷新导致底层引擎/原生库加载态撕裂。
     */
    fun isEnabled(flag: FeatureFlag): Boolean {
        val state = runtimeState.value
        val resolved = evaluate(flag, state)
        if (!flag.mutableAtRuntime && !state.pinnedNonMutableValues.containsKey(flag)) {
            runtimeState.update { prev ->
                if (prev.pinnedNonMutableValues.containsKey(flag)) prev
                else prev.copy(pinnedNonMutableValues = prev.pinnedNonMutableValues + (flag to resolved))
            }
        }
        return state.pinnedNonMutableValues[flag] ?: resolved
    }

    /** 读取命中的远端动态参数（未配置或未命中时返回 `null`）。 */
    fun payloadOf(flag: FeatureFlag): JsonObject? {
        val state = runtimeState.value
        if (flag.stage == FlagStage.RETIRED) return null
        return state.remoteFeatures[flag.key]?.takeIf { it.enabled }?.payload
    }

    /** 读取命中的远端实验变体名（未配置或未命中时返回 `null`）。 */
    fun variantOf(flag: FeatureFlag): String? {
        val state = runtimeState.value
        if (flag.stage == FlagStage.RETIRED) return null
        return state.remoteFeatures[flag.key]?.takeIf { it.enabled }?.variant
    }

    /** 订阅开关状态变化（供 Compose `collectAsState()` 或后端监听）。 */
    fun observe(flag: FeatureFlag): StateFlow<Boolean> =
        flagFlows.getValue(flag).asStateFlow()

    /** 返回当前是否允许本地调试覆写。 */
    fun canOverrideLocally(): Boolean = runtimeState.value.isDebugOrLocalRun

    /** 返回全部已登记开关的当前求值快照。 */
    fun snapshot(): List<FeatureFlagSnapshot> {
        val state = runtimeState.value
        return FeatureFlag.entries.map { flag ->
            val latest = evaluate(flag, state)
            val pinned = if (!flag.mutableAtRuntime) state.pinnedNonMutableValues[flag] else null
            val effective = pinned ?: latest
            val detail = resolveDetail(flag, state)
            FeatureFlagSnapshot(
                flag = flag,
                effectiveEnabled = effective,
                defaultEnabled = resolve(
                    stage = flag.stage,
                    releaseChannel = state.releaseChannel,
                    isLocalRun = state.isLocalRun,
                    overrideValue = null,
                    remoteOverride = state.remoteOverrides[flag.key],
                    remoteKillSwitch = state.remoteKillSwitches[flag.key]?.enabled,
                    remoteRuleValue = state.remoteFeatures[flag.key]?.enabled,
                ),
                overrideValue = state.overrides[flag],
                source = detail.first,
                remoteDetail = detail.second,
                pendingRestart = pinned != null && pinned != latest,
            )
        }
    }

    /**
     * 设置或清除单个开关的本地调试覆写。
     *
     * @param enabled 传 `null` 表示清除该开关的本地覆写，恢复默认策略。
     * @return 是否实际写入成功（`stable` 正式包、已退役或不可运行时修改的开关返回 `false`）。
     */
    fun setOverride(flag: FeatureFlag, enabled: Boolean?): Boolean {
        val current = runtimeState.value
        if (!current.isDebugOrLocalRun || flag.stage == FlagStage.RETIRED || !flag.mutableAtRuntime) {
            return false
        }
        val storage = overrideStorage ?: defaultSettingsStorage(OVERRIDE_NAMESPACE).also { overrideStorage = it }
        if (enabled == null) {
            storage.remove(flag.key)
        } else {
            storage.putString(flag.key, enabled.toString())
        }
        runtimeState.update { prev ->
            val next = prev.overrides.toMutableMap()
            if (enabled == null) next.remove(flag) else next[flag] = enabled
            prev.copy(overrides = next)
        }
        publishAll()
        return true
    }

    /** 清除全部本地调试覆写并恢复当前渠道默认策略。 */
    fun clearAllOverrides() {
        val storage = overrideStorage ?: defaultSettingsStorage(OVERRIDE_NAMESPACE).also { overrideStorage = it }
        storage.clear()
        runtimeState.update { prev -> prev.copy(overrides = emptyMap()) }
        publishAll()
    }

    /**
     * 纯函数求值内核：按优先级计算最终开关状态。
     */
    internal fun resolve(
        stage: FlagStage,
        releaseChannel: String,
        isLocalRun: Boolean,
        overrideValue: Boolean?,
        remoteOverride: Boolean? = null,
        remoteKillSwitch: Boolean? = null,
        remoteRuleValue: Boolean? = null,
    ): Boolean {
        if (stage == FlagStage.RETIRED) return false
        val isDebugOrLocalRun = isLocalRun || releaseChannel != DEFAULT_RELEASE_CHANNEL
        if (isDebugOrLocalRun && overrideValue != null) {
            return overrideValue
        }
        if (remoteKillSwitch != null) {
            return remoteKillSwitch
        }
        if (remoteRuleValue != null) {
            return remoteRuleValue
        }
        if (remoteOverride != null) {
            return remoteOverride
        }
        return when (stage) {
            FlagStage.HOLD -> false
            FlagStage.DEV_ONLY -> isDebugOrLocalRun
            FlagStage.BETA -> releaseChannel != DEFAULT_RELEASE_CHANNEL || isLocalRun
            FlagStage.ROLLOUT -> true
            FlagStage.RETIRED -> false
        }
    }

    private fun resolveDetail(
        flag: FeatureFlag,
        state: FeatureFlagRuntimeState,
    ): Pair<FlagResolutionSource, EvaluatedRemoteFlag?> {
        if (flag.stage == FlagStage.RETIRED) return FlagResolutionSource.RETIRED to null
        if (state.isDebugOrLocalRun && state.overrides[flag] != null) {
            return FlagResolutionSource.LOCAL_OVERRIDE to null
        }
        state.remoteKillSwitches[flag.key]?.let { ks ->
            return FlagResolutionSource.REMOTE_KILL_SWITCH to ks
        }
        state.remoteFeatures[flag.key]?.let { remote ->
            return FlagResolutionSource.REMOTE_RULE to remote
        }
        if (state.remoteOverrides[flag.key] != null) {
            return FlagResolutionSource.REMOTE_OVERRIDE to null
        }
        return FlagResolutionSource.STAGE_DEFAULT to null
    }

    private fun evaluate(flag: FeatureFlag, state: FeatureFlagRuntimeState): Boolean =
        resolve(
            stage = flag.stage,
            releaseChannel = state.releaseChannel,
            isLocalRun = state.isLocalRun,
            overrideValue = state.overrides[flag],
            remoteOverride = state.remoteOverrides[flag.key],
            remoteKillSwitch = state.remoteKillSwitches[flag.key]?.enabled,
            remoteRuleValue = state.remoteFeatures[flag.key]?.enabled,
        )

    private fun loadOverrides(storage: SettingsStorage): Map<FeatureFlag, Boolean> =
        buildMap {
            for (flag in FeatureFlag.entries) {
                val raw = storage.getString(flag.key)?.trim()?.lowercase() ?: continue
                when (raw) {
                    "true" -> put(flag, true)
                    "false" -> put(flag, false)
                }
            }
        }

    private fun publishAll() {
        val state = runtimeState.value
        for (flag in FeatureFlag.entries) {
            val value = if (!flag.mutableAtRuntime) {
                state.pinnedNonMutableValues[flag] ?: evaluate(flag, state)
            } else {
                evaluate(flag, state)
            }
            flagFlows.getValue(flag).value = value
        }
    }
}
