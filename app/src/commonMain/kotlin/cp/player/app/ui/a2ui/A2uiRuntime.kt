package cp.player.app.ui.a2ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import cp.player.app.AppModel
import cp.player.app.i18n.AiStrings
import cp.player.app.i18n.AiStringsZh
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppNavigator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.util.UiEvents
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.playback.EqBand
import cp.player.core.playback.EqualizerConfig
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

@Composable
internal fun rememberA2uiRuntime(): A2uiRuntime {
    val strings = cpStrings()
    val runtime = remember { A2uiRuntime() }
    SideEffect { runtime.strings = strings.ai }
    return runtime
}

/**
 * 自研 M3E A2UI 跨平台运行时（全 `commonMain` 实现，覆盖 Android / Desktop / WasmJS）。
 *
 * 负责流式 JSON 分帧、增量 Surface 状态机、真实曲目校验索引与响应式数据模型。
 */
class A2uiRuntime internal constructor() {
    private var pendingJson = ""
    private val verifiedTrackMap = LinkedHashMap<String, A2uiTrackRef>()

    internal var strings: AiStrings = AiStringsZh

    internal var surfaces by mutableStateOf<List<A2uiSurfaceState>>(emptyList())
        private set

    var isGenerating by mutableStateOf(false)
        private set

    var statusLine by mutableStateOf("")
        private set

    var errorText by mutableStateOf<String?>(null)
        private set

    var receivedMessages by mutableIntStateOf(0)
        private set

    var rawOutput by mutableStateOf("")
        private set

    var activeScene by mutableStateOf(A2uiScene.DJ_DESK)
        private set

    internal fun registerVerifiedTracks(tracks: Collection<A2uiTrackRef>) {
        tracks.forEach { track ->
            if (track.mediaId.isNotBlank()) {
                verifiedTrackMap[track.mediaId] = track
            }
        }
        if (surfaces.isNotEmpty()) {
            val snapshot = verifiedTrackMap.toMap()
            surfaces = surfaces.map { it.copy(verifiedTracks = snapshot) }
        }
    }

    suspend fun generate(
        prompt: String,
        scene: A2uiScene = activeScene,
    ): Result<Unit> = runCatching {
        if (isGenerating) return@runCatching
        val query = prompt.trim()
        require(query.isNotEmpty()) { strings.statusPromptRequired }

        activeScene = scene
        isGenerating = true
        errorText = null
        statusLine = strings.statusPreparing
        pendingJson = ""
        receivedMessages = 0
        rawOutput = ""
        deleteAllSurfaces()

        try {
            val config = AiConfigManager.instance.currentConfig
            require(config.isFeatureEnabled(AiFeatureId.A2UI_DJ_DESK)) { strings.statusDisabled }
            val context = A2uiAgentContext.fromCurrentPlayer(prompt = query, scene = scene)
            registerVerifiedTracks(context.allTracks)

            if (!config.hasValidCredentials()) {
                require(config.offlineSimulation) { strings.statusNoKeyOfflineDisabled }
                statusLine = strings.statusLocalSearching
                val local = A2uiAgent.localSurface(context, strings)
                registerVerifiedTracks(local.verifiedTracks)
                feed(local.messages.joinToString("\n"))
                flush()
            } else {
                statusLine = strings.statusConnecting(config.provider.displayName)
                val result = AiConfigManager.instance.streamChat(
                    prompt = query,
                    systemPrompt = A2uiAgent.systemPrompt(context, strings),
                    onChunk = { chunk ->
                        statusLine = strings.statusReceiving
                        if (rawOutput.length < 64_000) {
                            rawOutput += chunk
                        }
                        feed(chunk)
                    },
                    config = config,
                    debugFeature = "M3E A2UI (${scene.wireValue})",
                )
                result.exceptionOrNull()?.let { failure ->
                    if (failure is CancellationException) throw failure
                    if (!config.offlineSimulation) throw failure
                    statusLine = strings.statusOnlineFallback
                    deleteAllSurfaces()
                    val local = A2uiAgent.localSurface(context, strings)
                    registerVerifiedTracks(local.verifiedTracks)
                    feed(local.messages.joinToString("\n"))
                }
                flush()
            }

            if (!hasRenderableSurface()) {
                val latestConfig = AiConfigManager.instance.currentConfig
                if (latestConfig.offlineSimulation) {
                    statusLine = strings.statusNoSurfaceFallback
                    deleteAllSurfaces()
                    val local = A2uiAgent.localSurface(context, strings)
                    registerVerifiedTracks(local.verifiedTracks)
                    feed(local.messages.joinToString("\n"))
                    flush()
                }
            }

            check(hasRenderableSurface()) { strings.statusNoSurface }
            statusLine = strings.statusReceived(receivedMessages)
        } finally {
            isGenerating = false
        }
    }.onFailure { failure ->
        if (failure is CancellationException) throw failure
        errorText = failure.message ?: strings.statusFailed
        statusLine = strings.statusFailed
        isGenerating = false
    }

    fun submit(json: String) {
        val text = json.trim()
        if (text.isEmpty()) return
        runCatching {
            val parsed = A2uiEnvelopeParser.parseMessages(text)
            parsed.forEach(::applyMessage)
            if (parsed.any { it !is A2uiParsedMessage.DeleteSurface }) {
                receivedMessages += 1
            }
            errorText = null
        }.onFailure { failure ->
            errorText = failure.message ?: strings.statusParseFailed
        }
    }

    fun feed(chunk: String) {
        if (chunk.isEmpty()) return
        pendingJson += chunk
        val batch = A2uiJsonFramer.drain(pendingJson)
        pendingJson = batch.remainder
        batch.objects.forEach(::submit)
    }

    fun flush() {
        if (pendingJson.isBlank()) return
        val batch = A2uiJsonFramer.drain(pendingJson)
        pendingJson = ""
        batch.objects.forEach(::submit)
        val remaining = batch.remainder.trim()
        if (remaining.startsWith("{") && remaining.endsWith("}")) {
            submit(remaining)
        }
    }

    fun updateData(surfaceId: String, path: String, value: Any?) {
        val normalized = normalizePointer(path)
        surfaces = surfaces.map { surface ->
            if (surface.id != surfaceId) surface
            else surface.copy(
                dataModel = surface.dataModel + (normalized to value),
                revision = surface.revision + 1,
            )
        }
    }

    fun deleteAllSurfaces() {
        surfaces = emptyList()
    }

    internal fun reportError(message: String) {
        errorText = message
    }

    private fun hasRenderableSurface(): Boolean =
        surfaces.any { surface -> surface.nodes.containsKey(surface.rootId) || surface.nodes.isNotEmpty() }

    private fun applyMessage(message: A2uiParsedMessage) {
        when (message) {
            is A2uiParsedMessage.CreateSurface -> {
                val existing = surfaces.firstOrNull { it.id == message.surfaceId }
                val next = existing?.copy(
                    catalogId = message.catalogId,
                    scene = message.scene,
                    rootId = message.rootId,
                    revision = existing.revision + 1,
                ) ?: A2uiSurfaceState(
                    id = message.surfaceId,
                    catalogId = message.catalogId,
                    scene = message.scene,
                    rootId = message.rootId,
                    verifiedTracks = verifiedTrackMap.toMap(),
                )
                surfaces = surfaces.filterNot { it.id == message.surfaceId } + next
            }

            is A2uiParsedMessage.UpdateComponents -> {
                val existing = surfaces.firstOrNull { it.id == message.surfaceId }
                if (existing == null && message.nodes.isEmpty()) return
                val base = existing ?: A2uiSurfaceState(
                    id = message.surfaceId,
                    scene = activeScene,
                    verifiedTracks = verifiedTrackMap.toMap(),
                )
                val resolvedRoot = message.rootId ?: if (message.nodes.containsKey(base.rootId)) {
                    base.rootId
                } else {
                    message.nodes.keys.firstOrNull { it == "root" } ?: base.rootId
                }
                val updated = base.copy(
                    rootId = resolvedRoot,
                    nodes = base.nodes + message.nodes,
                    verifiedTracks = verifiedTrackMap.toMap(),
                    revision = base.revision + 1,
                )
                surfaces = surfaces.filterNot { it.id == message.surfaceId } + updated
            }

            is A2uiParsedMessage.UpdateDataModel -> {
                val pointer = normalizePointer(message.path)
                val existing = surfaces.firstOrNull { it.id == message.surfaceId }
                    ?: A2uiSurfaceState(
                        id = message.surfaceId,
                        scene = activeScene,
                        verifiedTracks = verifiedTrackMap.toMap(),
                    )
                val merged = if (pointer == "/" && message.value is Map<*, *>) {
                    val map = LinkedHashMap(existing.dataModel)
                    message.value.forEach { (k, v) ->
                        if (k != null) map[normalizePointer(k.toString())] = v
                    }
                    map
                } else {
                    existing.dataModel + (pointer to message.value)
                }
                val updated = existing.copy(
                    dataModel = merged,
                    revision = existing.revision + 1,
                )
                surfaces = surfaces.filterNot { it.id == message.surfaceId } + updated
            }

            is A2uiParsedMessage.DirectSurface -> {
                val normalizedData = LinkedHashMap<String, Any?>()
                message.dataModel.forEach { (k, v) ->
                    normalizedData[normalizePointer(k)] = v
                }
                val next = A2uiSurfaceState(
                    id = message.surfaceId,
                    catalogId = message.catalogId,
                    scene = message.scene,
                    rootId = message.rootId,
                    nodes = message.nodes,
                    dataModel = normalizedData,
                    verifiedTracks = verifiedTrackMap.toMap(),
                    revision = 1,
                )
                surfaces = surfaces.filterNot { it.id == message.surfaceId } + next
            }

            is A2uiParsedMessage.DeleteSurface -> {
                surfaces = surfaces.filterNot { it.id == message.surfaceId }
            }
        }
    }
}

internal class A2uiActionHandler internal constructor(
    private val navigator: AppNavigator,
    private val runtime: A2uiRuntime,
    private val onPrompt: (String, A2uiScene) -> Unit,
    private val performHaptic: () -> Unit,
) {
    suspend fun handle(action: A2uiClientAction, strings: AiStrings) {
        action.dataUpdates.forEach { (path, value) ->
            runtime.updateData(action.surfaceId, path, value)
        }
        val context = action.context
        when (action.name.trim().lowercase()) {
            "play_track" -> {
                val mediaIds = context.mediaIds("mediaId", "mediaIds", "tracks")
                val resolved = mediaIds.firstOrNull()?.let { resolveVerifiedId(it, context) }
                if (resolved != null) {
                    AppModel.playback.playQueue(listOf(AppModel.toMediaId(resolved)))
                    performHaptic()
                    UiEvents.notify(strings.actionPlayStarted)
                } else {
                    fallbackSearch(context)
                }
            }

            "play_tracks" -> {
                val mediaIds = context.mediaIds("mediaIds", "tracks")
                    .mapNotNull { resolveVerifiedId(it, context) }
                if (mediaIds.isNotEmpty()) {
                    AppModel.playback.playQueue(mediaIds.map(AppModel::toMediaId))
                    performHaptic()
                    UiEvents.notify(strings.actionPlayStartedCount(mediaIds.size))
                } else {
                    fallbackSearch(context)
                }
            }

            "enqueue_track" -> {
                val mediaIds = context.mediaIds("mediaId", "mediaIds")
                val resolved = mediaIds.firstOrNull()?.let { resolveVerifiedId(it, context) }
                if (resolved != null) {
                    AppModel.playback.addToQueue(AppModel.toMediaId(resolved))
                    performHaptic()
                    UiEvents.notify(strings.actionEnqueued)
                } else {
                    fallbackSearch(context)
                }
            }

            "enqueue_all" -> {
                val mediaIds = context.mediaIds("mediaIds", "tracks")
                    .mapNotNull { resolveVerifiedId(it, context) }
                if (mediaIds.isNotEmpty()) {
                    mediaIds.forEach { AppModel.playback.addToQueue(AppModel.toMediaId(it)) }
                    performHaptic()
                    UiEvents.notify(strings.actionEnqueuedCount(mediaIds.size))
                }
            }

            "search_similar" -> {
                val query = context.textValue("query", "q")
                    ?: runCatching { AppModel.playback.state.value.currentTrack }.getOrNull()
                        ?.let { "${it.name} ${it.artist}" }
                    ?: return
                performHaptic()
                navigator.push(AppRoute.Search(query))
            }

            "set_eq_preset" -> {
                val preset = context.textValue("preset", "name") ?: return
                val gains = eqPresetGains(preset) ?: context.floatList("gains") ?: return
                if (applyEqGains(gains)) {
                    runtime.updateData(action.surfaceId, "/eq/preset", preset.trim().lowercase())
                    performHaptic()
                    UiEvents.notify(strings.actionEqApplied(preset))
                }
            }

            "apply_custom_eq" -> {
                val gains = context.floatList("gains", "bands") ?: return
                val label = context.textValue("label", "preset", "name") ?: "AI"
                if (applyEqGains(gains)) {
                    runtime.updateData(action.surfaceId, "/eq/preset", label.trim().lowercase())
                    performHaptic()
                    UiEvents.notify(strings.actionEqApplied(label))
                }
            }

            "send_prompt" -> {
                val prompt = context.textValue("prompt", "query") ?: return
                val scene = context.textValue("scene")?.let(A2uiScene::fromWire) ?: runtime.activeScene
                performHaptic()
                onPrompt(prompt, scene)
            }

            "open_route" -> {
                val target = context.textValue("route", "target", "screen") ?: return
                val query = context.textValue("query", "q").orEmpty()
                val route = resolveRoute(target, query) ?: return
                performHaptic()
                navigator.push(route)
            }

            "update_data" -> {
                val path = context.textValue("path") ?: return
                runtime.updateData(action.surfaceId, path, context["value"])
                performHaptic()
            }
        }
    }

    private fun resolveVerifiedId(rawId: String, context: Map<String, Any?>): String? {
        val verified = runtime.surfaces
            .flatMap { it.verifiedTracks.values }
            .associateBy { it.mediaId }
        if (verified.isEmpty()) return rawId
        if (verified.containsKey(rawId)) return rawId
        val title = context.textValue("title")?.lowercase()
        val artist = context.textValue("artist")?.lowercase()
        if (title != null) {
            verified.values.firstOrNull { candidate ->
                candidate.title.lowercase() == title &&
                    (artist == null || candidate.artist.lowercase().contains(artist))
            }?.let { return it.mediaId }
        }
        return null
    }

    private fun fallbackSearch(context: Map<String, Any?>) {
        val query = context.textValue("query", "q")
            ?: listOfNotNull(context.textValue("title"), context.textValue("artist"))
                .joinToString(" ")
                .trim()
                .ifBlank { null }
            ?: return
        performHaptic()
        navigator.push(AppRoute.Search(query))
    }

    private fun applyEqGains(gains: List<Float>): Boolean {
        val normalized = normalizeEqGains(gains) ?: return false
        val current = AppModel.audioEffect()
        val bands = EqualizerConfig.DEFAULT_FREQUENCIES_HZ
            .zip(normalized) { frequency, gain -> EqBand(gainDb = gain, frequencyHz = frequency) }
        AppModel.setAudioEffect(
            current.copy(
                enabled = true,
                equalizer = current.equalizer.copy(enabled = true, bands = bands),
            ),
        )
        return true
    }

    private fun resolveRoute(target: String, query: String): AppRoute? = when (target.trim().lowercase()) {
        "search" -> AppRoute.Search(query)
        "library_search", "ai_search" -> AppRoute.LibrarySearch(query)
        "audio_effect", "eq", "equalizer" -> AppRoute.AudioEffectSettings
        "insights" -> AppRoute.Insights()
        "recent_plays", "recent" -> AppRoute.RecentPlays()
        "album_wall" -> AppRoute.AlbumWall()
        "personal_fm", "fm" -> AppRoute.PersonalFm
        "ai_settings" -> AppRoute.AiSettings
        else -> null
    }
}

@Composable
internal fun rememberA2uiActionHandler(
    runtime: A2uiRuntime,
    onPrompt: (String, A2uiScene) -> Unit,
): A2uiActionHandler {
    val navigator = LocalAppNavigator.current
    val haptics = LocalCpHaptics.current
    val currentOnPrompt by rememberUpdatedState(onPrompt)
    return remember(navigator, haptics, runtime) {
        A2uiActionHandler(
            navigator = navigator,
            runtime = runtime,
            onPrompt = { prompt, scene -> currentOnPrompt(prompt, scene) },
            performHaptic = {
                if (AiConfigManager.instance.currentConfig.hapticFeedback) {
                    haptics.perform(CpHaptic.Confirm)
                }
            },
        )
    }
}

/**
 * 把 A2UI 声场名映射到 5 段增益。
 *
 * 无法识别时返回 `null`，调用方保持当前声场不动，不静默重置成平直。
 */
internal fun eqPresetGains(rawPreset: String): List<Float>? {
    val preset = rawPreset.trim().lowercase()
    return when {
        preset in setOf("flat", "neutral", "平直", "原声") -> listOf(0f, 0f, 0f, 0f, 0f)
        preset in setOf("vocal", "voice", "人声", "人声清透") -> listOf(-2f, -1f, 3f, 2f, 0f)
        preset in setOf("bass", "低频", "重低音", "低音增强") -> listOf(6f, 4f, 1f, 0f, -1f)
        preset in setOf("night", "lofi", "夜间", "雨夜", "深夜") -> listOf(3f, 2f, 0f, -1f, -2f)
        preset in setOf("bright", "air", "明亮", "通透", "空气感") -> listOf(-1f, 0f, 1f, 3f, 4f)
        else -> null
    }
}

/** 将 AI 给出的任意长度/量程声场数组规整为 5 段 `[-12f, 12f]` 增益。 */
internal fun normalizeEqGains(raw: List<Float>): List<Float>? {
    if (raw.isEmpty()) return null
    val bands = List(5) { idx ->
        val src = if (raw.size == 5) {
            raw[idx]
        } else {
            val mapped = ((idx.toFloat() / 4f) * (raw.size - 1)).roundToInt().coerceIn(0, raw.lastIndex)
            raw[mapped]
        }
        src.coerceIn(-12f, 12f)
    }
    return bands
}

internal fun normalizePointer(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed == "/") return "/"
    return if (trimmed.startsWith("/")) trimmed else "/${trimmed.replace('.', '/')}"
}

internal fun Map<String, Any?>.textValue(vararg keys: String): String? {
    for (key in keys) {
        when (val value = this[key]) {
            is String -> if (value.isNotBlank()) return value.trim()
            is Number, is Boolean -> return value.toString()
        }
    }
    return null
}

internal fun Map<String, Any?>.mediaIds(vararg keys: String): List<String> =
    keys.flatMap { key -> this[key].asStringList() }
        .map(String::trim)
        .filter(String::isNotBlank)
        .distinct()

internal fun Map<String, Any?>.floatList(vararg keys: String): List<Float>? {
    for (key in keys) {
        val raw = this[key] as? List<*> ?: continue
        val floats = raw.mapNotNull { item ->
            when (item) {
                is Number -> item.toFloat()
                is String -> item.trim().toFloatOrNull()
                else -> null
            }
        }
        if (floats.isNotEmpty()) return floats
    }
    return null
}

private fun Any?.asStringList(): List<String> = when (this) {
    null -> emptyList()
    is String -> listOf(this)
    is Number, is Boolean -> listOf(toString())
    is List<*> -> flatMap { it.asStringList() }
    is Map<*, *> -> {
        val nested = listOf("mediaId", "media_id", "id", "trackId")
            .firstNotNullOfOrNull { key ->
                when (val value = this[key]) {
                    is String -> value
                    is Number -> value.toString()
                    else -> null
                }
            }
        nested?.let(::listOf).orEmpty()
    }
    else -> emptyList()
}
