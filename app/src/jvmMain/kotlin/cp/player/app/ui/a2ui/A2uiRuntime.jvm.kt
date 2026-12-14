package cp.player.app.ui.a2ui

import androidx.a2ui.compose.runtime.A2uiMessageParser
import androidx.a2ui.model.processor.processInput
import androidx.a2ui.model.protocol.A2uiClientErrorMessage
import androidx.a2ui.model.protocol.A2uiClientEventMessage
import androidx.a2ui.model.protocol.A2uiProtocolConstants
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.a2ui.A2uiSurface
import androidx.compose.material3.a2ui.A2uiSurfaceDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal actual val A2UI_PROTOCOL_VERSION: String = A2uiProtocolConstants.PROTOCOL_VERSION

@Composable
internal expect fun rememberA2uiMessageProcessor(): androidx.a2ui.model.processor.A2uiMessageProcessor

@Composable
actual fun rememberA2uiRuntime(): A2uiRuntime {
    val processor = rememberA2uiMessageProcessor()
    val strings = cpStrings()
    LaunchedEffect(processor) {
        withContext(Dispatchers.Default) { processor.collectMessages() }
    }
    val runtime = remember(processor) { A2uiRuntime(processor) }
    SideEffect { runtime.strings = strings.ai }
    return runtime
}

actual class A2uiRuntime internal constructor(
    val processor: androidx.a2ui.model.processor.A2uiMessageProcessor,
) {
    private val parser = A2uiMessageParser()
    private var pendingJson = ""

    internal var strings: AiStrings = AiStringsZh

    actual var isGenerating by mutableStateOf(false)
        private set

    actual var statusLine by mutableStateOf("")
        private set

    actual var errorText by mutableStateOf<String?>(null)
        private set

    actual var receivedMessages by mutableIntStateOf(0)
        private set

    actual var rawOutput by mutableStateOf("")
        private set

    actual suspend fun generate(prompt: String): Result<Unit> = runCatching {
        if (isGenerating) return@runCatching
        val query = prompt.trim()
        require(query.isNotEmpty()) { strings.statusPromptRequired }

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
            val context = A2uiAgentContext.fromCurrentPlayer(query)

            if (config.apiKey.isBlank()) {
                require(config.offlineSimulation) { strings.statusNoKeyOfflineDisabled }
                statusLine = strings.statusLocalSearching
                feed(A2uiAgent.localSurface(context, strings).joinToString("\n"))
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
                    debugFeature = "私人 DJ 台 (A2UI)",
                )
                result.exceptionOrNull()?.let { failure ->
                    if (!config.offlineSimulation) throw failure
                    statusLine = strings.statusOnlineFallback
                    deleteAllSurfaces()
                    feed(A2uiAgent.localSurface(context, strings).joinToString("\n"))
                }
                flush()
            }

            val appeared = withTimeoutOrNull(2_000) {
                while (processor.activeSurfaces.value.isEmpty()) delay(20)
                true
            } ?: false

            if (!appeared) {
                val config = AiConfigManager.instance.currentConfig
                if (config.offlineSimulation) {
                    statusLine = strings.statusNoSurfaceFallback
                    feed(A2uiAgent.localSurface(context, strings).joinToString("\n"))
                    withTimeoutOrNull(2_000) {
                        while (processor.activeSurfaces.value.isEmpty()) delay(20)
                        true
                    }
                }
            }
            check(processor.activeSurfaces.value.isNotEmpty()) {
                strings.statusNoSurface
            }
            statusLine = strings.statusReceived(receivedMessages)
        } finally {
            isGenerating = false
        }
    }.onFailure { failure ->
        errorText = failure.message ?: strings.statusFailed
        statusLine = strings.statusFailed
        isGenerating = false
    }

    actual fun submit(json: String) {
        val text = json.trim()
        if (text.isEmpty()) return
        runCatching {
            processor.processInput(parser, text)
            if (isRenderableMessage(text)) receivedMessages += 1
            errorText = null
        }.onFailure { failure ->
            errorText = failure.message ?: strings.statusParseFailed
        }
    }

    private fun isRenderableMessage(json: String): Boolean =
        !json.contains("\"deleteSurface\"")

    actual fun feed(chunk: String) {
        if (chunk.isEmpty()) return
        pendingJson += chunk
        val batch = A2uiJsonFramer.drain(pendingJson)
        pendingJson = batch.remainder
        batch.objects.forEach(::submit)
    }

    actual fun flush() {
        if (pendingJson.isBlank()) return
        val remaining = pendingJson.trim()
        pendingJson = ""
        if (remaining.startsWith("{") && remaining.endsWith("}")) submit(remaining)
    }

    actual fun deleteAllSurfaces() {
        processor.activeSurfaces.value
            .map { it.id }
            .forEach { surfaceId ->
                submit(
                    buildJsonObject {
                        put("version", A2UI_PROTOCOL_VERSION)
                        putJsonObject("deleteSurface") {
                            put("surfaceId", surfaceId)
                        }
                    }.toString(),
                )
            }
    }

    internal fun reportError(message: String) {
        errorText = message
    }
}

@Composable
actual fun A2uiSurfaceHost(
    runtime: A2uiRuntime,
    actionHandler: A2uiActionHandler,
    modifier: Modifier,
    expressiveMotion: Boolean,
    emptyContent: @Composable () -> Unit,
) {
    val surfaces by runtime.processor.activeSurfaces.collectAsState()
    val strings by rememberUpdatedState(cpStrings())

    LaunchedEffect(runtime.processor, actionHandler) {
        runtime.processor.outboundEvents.collect { message ->
            when (message) {
                is A2uiClientEventMessage -> actionHandler.handle(message, strings.ai)
                is A2uiClientErrorMessage -> runtime.reportError(message.message)
            }
        }
    }

    if (surfaces.isEmpty()) {
        emptyContent()
        return
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        surfaces.forEach { surface ->
            key(surface.id) {
                A2uiSurface(
                    surfaceModel = surface,
                    modifier = Modifier.fillMaxWidth(),
                    transitionSpec = if (expressiveMotion) {
                        A2uiSurfaceDefaults.transitionSpec
                    } else {
                        null
                    },
                )
            }
        }
    }
}

actual class A2uiActionHandler internal constructor(
    private val navigator: AppNavigator,
    private val onPrompt: (String) -> Unit,
    private val performHaptic: () -> Unit,
) {
    suspend fun handle(message: A2uiClientEventMessage, strings: AiStrings) {
        val context = message.context
        when (message.type) {
            "play_track" -> {
                val mediaIds = context.mediaIds("mediaId", "mediaIds", "tracks")
                if (mediaIds.isNotEmpty()) {
                    AppModel.playback.playQueue(mediaIds.map(AppModel::toMediaId))
                    performHaptic()
                    UiEvents.notify(strings.actionPlayStarted)
                }
            }

            "play_tracks" -> {
                val mediaIds = context.mediaIds("mediaIds", "tracks")
                if (mediaIds.isNotEmpty()) {
                    AppModel.playback.playQueue(mediaIds.map(AppModel::toMediaId))
                    performHaptic()
                    UiEvents.notify(strings.actionPlayStartedCount(mediaIds.size))
                }
            }

            "enqueue_track" -> {
                val mediaIds = context.mediaIds("mediaId", "mediaIds")
                mediaIds.firstOrNull()?.let {
                    AppModel.playback.addToQueue(AppModel.toMediaId(it))
                    performHaptic()
                    UiEvents.notify(strings.actionEnqueued)
                }
            }

            "enqueue_all" -> {
                val mediaIds = context.mediaIds("mediaIds", "tracks")
                if (mediaIds.isNotEmpty()) {
                    mediaIds.forEach { AppModel.playback.addToQueue(AppModel.toMediaId(it)) }
                    performHaptic()
                    UiEvents.notify(strings.actionEnqueuedCount(mediaIds.size))
                }
            }

            "search_similar" -> {
                val query = context.textValue("query", "q")
                    ?: AppModel.playback.state.value.currentTrack?.let { "${it.name} ${it.artist}" }
                    ?: return
                performHaptic()
                navigator.push(AppRoute.Search(query))
            }

            "set_eq_preset" -> {
                val preset = context.textValue("preset", "name") ?: return
                if (applyEqPreset(preset)) {
                    performHaptic()
                    UiEvents.notify(strings.actionEqApplied(preset))
                }
            }

            "send_prompt" -> {
                val prompt = context.textValue("prompt", "query") ?: return
                performHaptic()
                onPrompt(prompt)
            }
        }
    }

    private fun applyEqPreset(rawPreset: String): Boolean {
        val gains = eqPresetGains(rawPreset) ?: return false
        val current = AppModel.audioEffect()
        val bands = EqualizerConfig.DEFAULT_FREQUENCIES_HZ
            .zip(gains) { frequency, gain -> EqBand(gainDb = gain, frequencyHz = frequency) }
        AppModel.setAudioEffect(
            current.copy(
                enabled = true,
                equalizer = current.equalizer.copy(enabled = true, bands = bands),
            ),
        )
        return true
    }
}

@Composable
actual fun rememberA2uiActionHandler(onPrompt: (String) -> Unit): A2uiActionHandler {
    val navigator = LocalAppNavigator.current
    val haptics = LocalCpHaptics.current
    val currentOnPrompt by rememberUpdatedState(onPrompt)
    return remember(navigator, haptics) {
        A2uiActionHandler(
            navigator = navigator,
            onPrompt = { currentOnPrompt(it) },
            performHaptic = {
                if (AiConfigManager.instance.currentConfig.hapticFeedback) {
                    haptics.perform(CpHaptic.Confirm)
                }
            },
        )
    }
}
