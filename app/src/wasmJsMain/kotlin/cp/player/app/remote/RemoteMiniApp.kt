package cp.player.app.remote

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cp.player.core.integration.IntegrationCapabilities
import cp.player.core.integration.MetaDto
import cp.player.core.integration.PlaybackAction
import cp.player.core.integration.PlaybackDto
import cp.player.core.integration.QueueMode
import cp.player.core.integration.TrackDto
import cp.player.core.playback.PlatformPlaybackState
import cp.player.core.playback.createPlatformPlayer
import cp.player.core.util.PlatformContext
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.w3c.dom.events.Event
import kotlin.js.ExperimentalWasmJsInterop

/** 输出位置：谁来出声。 */
private enum class OutputMode(val label: String) {
    /** 浏览器当遥控器，原生端（电脑 / 手机）出声。 */
    REMOTE("遥控原生端"),

    /** 原生端只提供数据与 `/stream` 中转，浏览器本机出声。 */
    LOCAL("本机播放"),
}

private const val POLL_INTERVAL_MS = 1_000L

/**
 * 网页迷你播放器 / 遥控器。
 *
 * 由原生服务在 `/web/` 下同源托管；所有数据来自 `/api/v1`，音频来自 `/stream` 中转，
 * 因此 Provider 运行时、鉴权头、解码都不在浏览器里。
 *
 * ## 两个模式
 * - **遥控原生端**（模式 A）：网页只发播控指令，声音在原生端出。状态靠 1 秒轮询。
 * - **本机播放**（模式 B）：网页把 `TrackDto.streamUrl` 交给 `<audio>`，由浏览器解码出声；
 *   原生端只负责向 `/stream` 转发字节（Range / Content-Length 原样透传，所以能拖动）。
 *
 * ## 已知缺口（刻意没在本页绕过）
 * - 模式 A 的状态靠 1 秒轮询：先保证可用，SSE（`/api/v1/events`）作为后续优化。
 * - 两个模式之间的「接力」（一键切换并带进度）还没做：`seek` 不在对外契约里。
 */
@Composable
fun RemoteMiniApp(
    baseUrl: String,
    initialToken: String?,
    autoConnect: Boolean = true,
) {
    var pairedBaseUrl by remember(baseUrl) { mutableStateOf(if (autoConnect) baseUrl else null) }
    MaterialTheme(colorScheme = darkColorScheme()) {
        val cjk = rememberCjkFontFamily(pairedBaseUrl)
        ProvideTextStyle(TextStyle(fontFamily = cjk)) {
            Surface(Modifier.fillMaxSize()) {
                RemoteMiniAppContent(
                    baseUrl = baseUrl,
                    initialToken = initialToken,
                    autoConnect = autoConnect,
                    onPairedHostChanged = { pairedBaseUrl = it },
                )
            }
        }
    }
}

@Composable
private fun RemoteMiniAppContent(
    baseUrl: String,
    initialToken: String?,
    autoConnect: Boolean,
    onPairedHostChanged: (String) -> Unit,
) {
    // 服务地址可编辑：页面既可能由 CPPlayer 自己托管（同源，地址就是 location.origin），
    // 也可能放在 GitHub Pages 这类静态站上 —— 那时只有用户知道后端在哪。
    var address by remember { mutableStateOf(baseUrl) }
    var token by remember { mutableStateOf(initialToken.orEmpty()) }
    var paired by remember {
        mutableStateOf<Pair<String, String>?>(if (autoConnect) baseUrl to initialToken.orEmpty() else null)
    }
    var connectionExpanded by remember { mutableStateOf(!autoConnect) }
    val client = remember(paired) { paired?.let { (host, tok) -> RemoteClient(host, tok) } }

    var meta by remember { mutableStateOf<MetaDto?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableStateOf(OutputMode.REMOTE) }

    fun connect() {
        val (resolvedBase, resolvedToken) = resolvePairing(address, token)
        address = resolvedBase
        token = resolvedToken
        onPairedHostChanged(resolvedBase)
        paired = resolvedBase to resolvedToken
    }

    // 连接 / 重连：地址或令牌改变后重新握手。
    LaunchedEffect(client) {
        meta = null
        error = null
        val activeClient = client ?: return@LaunchedEffect
        try {
            meta = activeClient.meta()
            connectionExpanded = false
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Throwable) {
            error = describe(e)
            connectionExpanded = true
        }
    }
    DisposableEffect(client) { onDispose { client?.close() } }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("CPPlayer Web", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { connectionExpanded = !connectionExpanded }) {
                Text(if (connectionExpanded) "收起配置" else "连接配置")
            }
        }

        if (connectionExpanded || meta == null) {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text("服务地址（host:port，或粘贴配对链接）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("访问令牌") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { connect() }),
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { connect() }) { Text("连接") }
            }
        }
        val activeTarget = paired?.first ?: address
        if (mixedContentBlocked(window.location.protocol, activeTarget)) {
            Text(
                "当前页面是 HTTPS，浏览器会拦截对 http:// 局域网地址的请求（混合内容）。" +
                    "请直接打开 CPPlayer 自己托管的网页（http://主机:端口/web/），或让服务端走 HTTPS / 隧道。",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        val currentPaired = paired
        if (currentPaired != null &&
            currentPaired.first.trimEnd('/') != window.location.origin &&
            currentPaired.second.isBlank()
        ) {
            Text(
                "跨源访问必须填令牌：服务端只在配置了令牌时才允许跨源请求。",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        val current = meta
        val activeClient = client
        when {
            activeClient == null -> Text(
                "请填写运行在同一台电脑上的服务地址与访问令牌，或直接粘贴桌面端「外部访问」里复制的配对链接后点击「连接」。",
                style = MaterialTheme.typography.bodyMedium,
            )
            error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
            current == null -> Text("连接中…")
            else -> {
                val canControl = IntegrationCapabilities.PLAYBACK_CONTROL in current.capabilities
                val canStream = IntegrationCapabilities.STREAM in current.capabilities
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutputMode.entries.forEach { m ->
                        val enabled = when (m) {
                            OutputMode.REMOTE -> canControl
                            OutputMode.LOCAL -> canStream
                        }
                        FilterChip(
                            selected = mode == m,
                            enabled = enabled,
                            onClick = { mode = m },
                            label = { Text(m.label) },
                        )
                    }
                }
                if (!canControl) Text("服务端未开启远程控制（allowRemoteControl）", style = MaterialTheme.typography.bodySmall)
                if (!canStream) Text("服务端未开放媒体面（exposeStream）", style = MaterialTheme.typography.bodySmall)

                when (mode) {
                    OutputMode.REMOTE -> RemotePane(
                        activeClient,
                        active = canControl,
                        canQueue = IntegrationCapabilities.PLAYBACK_QUEUE in current.capabilities,
                    )
                    OutputMode.LOCAL -> LocalPane(activeClient, baseUrl = currentPaired?.first ?: baseUrl, pauseNative = canControl)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 模式 A：遥控原生端
// ---------------------------------------------------------------------------

@Composable
private fun ColumnScope.RemotePane(client: RemoteClient, active: Boolean, canQueue: Boolean) {
    var state by remember { mutableStateOf<PlaybackDto?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var keywords by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val results = remember { mutableStateListOf<TrackDto>() }
    val scope = rememberCoroutineScope()
    val pageVisible = rememberDocumentVisible()

    LaunchedEffect(client, pageVisible) {
        if (!pageVisible) return@LaunchedEffect
        var backoffMs = POLL_INTERVAL_MS
        while (true) {
            try {
                state = client.playback()
                error = null
                backoffMs = POLL_INTERVAL_MS
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                error = describe(e)
                backoffMs = (backoffMs * 2L).coerceAtMost(5_000L)
            }
            delay(backoffMs)
        }
    }

    fun send(action: String) {
        scope.launch {
            try {
                state = client.action(action)
                error = null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                error = describe(e)
            }
        }
    }

    fun performSearch() {
        val trimmed = keywords.trim()
        if (trimmed.isEmpty() || searching) return
        searching = true
        scope.launch {
            try {
                val found = client.search(trimmed)
                results.clear()
                results.addAll(found.songs)
                error = null
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                error = describe(e)
            } finally {
                searching = false
            }
        }
    }

    val s = state
    NowPlaying(
        track = s?.currentTrack,
        positionMs = s?.positionMs ?: 0L,
        durationMs = s?.currentTrack?.durationMs ?: 0L,
        showSlider = false,
    )
    if (s != null) Text("队列 ${s.queueLength} 首 · 第 ${s.currentIndex + 1} 首", style = MaterialTheme.typography.bodySmall)
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

    TransportRow(
        playing = s?.isPlaying == true,
        enabled = active,
        onPrevious = { send(PlaybackAction.PREVIOUS) },
        onToggle = { send(if (s?.isPlaying == true) PlaybackAction.PAUSE else PlaybackAction.PLAY) },
        onNext = { send(PlaybackAction.NEXT) },
    )

    if (!canQueue) {
        Text("服务端版本较旧，不支持点播（缺少 playbackQueue 能力）", style = MaterialTheme.typography.bodySmall)
        return
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = keywords,
            onValueChange = { keywords = it },
            label = { Text("搜索并在原生端播放") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { performSearch() }),
            modifier = Modifier.weight(1f),
        )
        Button(onClick = { performSearch() }, enabled = !searching) {
            Text(if (searching) "搜索中…" else "搜索")
        }
    }

    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
        itemsIndexed(results, key = { i, track -> "${track.mediaId}#$i" }) { i, track ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    Modifier.weight(1f).clickable {
                        // 点一首：用整个结果列表替换队列，从这一首开始
                        scope.launch {
                            try {
                                state = client.queue(results.map { it.mediaId }, i, QueueMode.REPLACE)
                                error = null
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (e: Throwable) {
                                error = describe(e)
                            }
                        }
                    },
                ) {
                    Text(track.name, style = MaterialTheme.typography.bodyLarge)
                    Text(track.artist, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = {
                    scope.launch {
                        try {
                            state = client.queue(listOf(track.mediaId), mode = QueueMode.NEXT)
                            error = null
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (e: Throwable) {
                            error = describe(e)
                        }
                    }
                }) { Text("下一首") }
            }
            HorizontalDivider()
        }
    }
}

// ---------------------------------------------------------------------------
// 模式 B：浏览器本机播放（原生端供数据 + /stream 中转）
// ---------------------------------------------------------------------------

/**
 * 浏览器本机出声。
 *
 * 音频链路是 `TrackDto.streamUrl` → `HTMLAudioElement`（见 `PlatformPlayer.wasmJs.kt`）：
 * 原生端把上游字节原样中转（含 `Range`），所以浏览器自带的缓冲 / 拖动 / 解码全部可用。
 *
 * ⚠️ 三个约束写在这里，免得后来人「顺手优化」踩回去：
 * 1. `play()` 必须是**用户手势**里发起（`playAt` 只在点击回调里调），否则被自动播放策略拒绝；
 *    自动下一首沿用已解锁的同一个 `<audio>` 元素，不受此限。
 * 2. 离开本模式必须 `release()`，否则切回遥控后浏览器还在出声。
 * 3. 音源鉴权头进不了 `<audio src>` —— 这也是为什么必须走原生端的 `/stream` 中转，
 *    而不是把 Provider 的签名 URL 直接交给浏览器。
 */
@Composable
private fun ColumnScope.LocalPane(client: RemoteClient, baseUrl: String, pauseNative: Boolean) {
    val player = remember { createPlatformPlayer(PlatformContext()) }
    val queue = remember { mutableStateListOf<TrackDto>() }
    var index by remember { mutableIntStateOf(-1) }
    var keywords by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var volume by remember { mutableFloatStateOf(0.85f) }
    var scrubMs by remember { mutableStateOf<Float?>(null) }
    val scope = rememberCoroutineScope()

    val playerState by player.state.collectAsState()
    val positionMs by player.positionMs.collectAsState()
    val reportedDurationMs by player.durationMs.collectAsState()

    val current = queue.getOrNull(index)
    val durationMs = reportedDurationMs.takeIf { it > 0L } ?: current?.durationMs ?: 0L

    fun playAt(i: Int) {
        val track = queue.getOrNull(i) ?: return
        val url = streamUrlFor(track, baseUrl)
        if (url == null) {
            error = "该曲目没有可播放地址（streamUrl 为空），可能是它没有可播的 mediaId"
            return
        }
        index = i
        error = null
        scrubMs = null
        scope.launch {
            player.load(url, 0L, emptyMap(), null)
            player.setVolume(volume)
            player.play()
        }
    }

    fun search() {
        val trimmed = keywords.trim()
        if (trimmed.isEmpty() || searching) return
        searching = true
        scope.launch {
            try {
                val result = client.search(trimmed)
                queue.clear()
                queue.addAll(result.songs)
                index = -1
                error = null
                player.stop()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                error = describe(e)
            } finally {
                searching = false
            }
        }
    }

    // 播完自动下一首；队列末尾就停住（不循环 —— 循环开关属于后续与原生端对齐的范畴）。
    LaunchedEffect(playerState) {
        if (playerState == PlatformPlaybackState.Ended && index >= 0 && index < queue.lastIndex) {
            playAt(index + 1)
        }
    }
    LaunchedEffect(Unit) { player.setVolume(volume) }
    // 进入本机播放时先让原生端停下：否则电脑和手机同时出声，用户听到的是两份错位的同一首歌。
    // 真正的「接力」（把进度带过去）还没做 —— 那需要 `seek` 进对外契约，见文件头的已知缺口。
    LaunchedEffect(Unit) {
        if (!pauseNative) return@LaunchedEffect
        try {
            client.action(PlaybackAction.PAUSE)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            // 暂停失败不阻断浏览器本地试听
        }
    }
    // 离开本机模式时务必释放，否则切回遥控后浏览器还在出声。
    DisposableEffect(player) { onDispose { player.release() } }

    val playing = playerState == PlatformPlaybackState.Playing
    val busy = playerState == PlatformPlaybackState.Buffering
    NowPlaying(
        track = current,
        positionMs = scrubMs?.toLong() ?: positionMs,
        durationMs = durationMs,
        showSlider = current != null && durationMs > 0L,
        onScrub = { fraction -> scrubMs = fraction * durationMs },
        onScrubCommit = { fraction ->
            scrubMs = null
            player.seekTo((fraction * durationMs).toLong())
        },
    )

    when (val st = playerState) {
        is PlatformPlaybackState.Error -> Text(st.message, color = MaterialTheme.colorScheme.error)
        PlatformPlaybackState.Buffering -> Text("缓冲中…", style = MaterialTheme.typography.bodySmall)
        PlatformPlaybackState.Paused -> Text("已暂停", style = MaterialTheme.typography.bodySmall)
        else -> Unit
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

    TransportRow(
        playing = playing,
        enabled = queue.isNotEmpty(),
        onPrevious = { if (index > 0) playAt(index - 1) else if (index == 0) player.seekTo(0L) },
        onToggle = {
            when {
                index < 0 -> playAt(0)
                playing || busy -> player.pause()
                else -> player.play()
            }
        },
        onNext = { if (index in 0 until queue.lastIndex) playAt(index + 1) },
    )

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "音量")
        Slider(
            value = volume,
            onValueChange = {
                volume = it
                player.setVolume(it)
            },
            valueRange = 0f..1f,
            modifier = Modifier.weight(1f),
        )
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = keywords,
            onValueChange = { keywords = it },
            label = { Text("搜索后在本机播放") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            modifier = Modifier.weight(1f),
        )
        Button(onClick = { search() }, enabled = !searching) { Text(if (searching) "搜索中…" else "搜索") }
    }

    if (queue.isEmpty()) {
        Text(
            "搜索结果会填进本机队列，点一首即开始播放。",
            style = MaterialTheme.typography.bodySmall,
        )
        return
    }

    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
        itemsIndexed(queue, key = { i, track -> "${track.mediaId}#$i" }) { i, track ->
            Column(
                Modifier.fillMaxWidth().clickable { playAt(i) }.padding(vertical = 8.dp),
            ) {
                Text(
                    track.name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (i == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                Text(track.artist, style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
        }
    }
}

// ---------------------------------------------------------------------------
// 公共部件
// ---------------------------------------------------------------------------

@Composable
private fun NowPlaying(
    track: TrackDto?,
    positionMs: Long,
    durationMs: Long,
    showSlider: Boolean,
    onScrub: (Float) -> Unit = {},
    onScrubCommit: (Float) -> Unit = {},
) {
    if (track == null) {
        Text("暂无播放", style = MaterialTheme.typography.titleMedium)
        return
    }
    Text(track.name, style = MaterialTheme.typography.titleMedium)
    Text(track.artist, style = MaterialTheme.typography.bodyMedium)
    if (durationMs > 0L) {
        val fraction = (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth(),
        )
        if (showSlider) {
            // Slider 的 `onValueChangeFinished` 不带值，且此时组合里的 `fraction` 可能还是上一帧的，
            // 所以把最后一次拖动值记在本地状态里，提交时用它 —— 否则 seek 目标会差一帧。
            var lastFraction by remember(durationMs) { mutableFloatStateOf(fraction) }
            Slider(
                value = fraction,
                onValueChange = {
                    lastFraction = it
                    onScrub(it)
                },
                onValueChangeFinished = { onScrubCommit(lastFraction) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text("${formatTime(positionMs)} / ${formatTime(durationMs)}", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun TransportRow(
    playing: Boolean,
    enabled: Boolean,
    onPrevious: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconButton(onClick = onPrevious, enabled = enabled) { Icon(Icons.Filled.SkipPrevious, "上一首") }
        IconButton(onClick = onToggle, enabled = enabled) {
            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "暂停" else "播放")
        }
        IconButton(onClick = onNext, enabled = enabled) { Icon(Icons.Filled.SkipNext, "下一首") }
    }
}

private fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

/**
 * 把服务端下发的 `streamUrl` 改写成「相对页面自身」的地址。
 *
 * 服务端用 `resolveAdvertisedHost(bindAddress)` 拼 origin：绑定 `0.0.0.0` 时给出网卡 IP，
 * 绑定回环时给出 `127.0.0.1`。后者一旦通过隧道 / 反向代理访问，浏览器会把 `127.0.0.1`
 * 解析成**手机自己**，于是 `<audio>` 拉到一个根本不存在的服务。
 *
 * 所以这里只保留服务端给的**路径与查询串**（`mediaId`、`token` 都在里面，不能重算），
 * 把 origin 换成页面实际连的那个。
 */
private fun streamUrlFor(track: TrackDto, baseUrl: String): String? {
    val raw = track.streamUrl?.takeIf { it.isNotBlank() } ?: return null
    val schemeEnd = raw.indexOf("://")
    if (schemeEnd < 0) return raw // 相对地址（理论上不会出现）原样交给浏览器
    val pathStart = raw.indexOf('/', schemeEnd + 3)
    val base = baseUrl.trimEnd('/')
    return if (pathStart < 0) "$base/" else base + raw.substring(pathStart)
}

private fun describe(e: Throwable): String = when (e) {
    is RemoteException -> when (e.code) {
        "unauthorized" -> "令牌缺失或不正确"
        "face_disabled" -> "服务端未开放数据面（local_server_expose_data_api）"
        else -> "${e.code}: ${e.message}"
    }
    else -> "无法连接服务端：${e.message ?: e::class.simpleName}"
}

/**
 * 监听标签页可见性：页面切到后台时暂停 1 秒状态轮询，回到前台立即恢复。
 */
@Composable
private fun rememberDocumentVisible(): Boolean {
    var visible by remember { mutableStateOf(!jsIsDocumentHidden()) }
    DisposableEffect(Unit) {
        val listener: (Event) -> Unit = { visible = !jsIsDocumentHidden() }
        document.addEventListener("visibilitychange", listener)
        onDispose { document.removeEventListener("visibilitychange", listener) }
    }
    return visible
}

@OptIn(ExperimentalWasmJsInterop::class)
private fun jsIsDocumentHidden(): Boolean = js("Boolean(document.hidden)")

/**
 * 优先加载部署者自行提供的轻量 `cjk.ttf`，失败时快速回退到 Compose 1.13 按需 Noto woff2（已配置国内镜像）。
 */
@Composable
private fun rememberCjkFontFamily(pairedBaseUrl: String?): FontFamily? {
    var family by remember { mutableStateOf<FontFamily?>(null) }
    LaunchedEffect(pairedBaseUrl) {
        family = loadCjkFont(pairedBaseUrl)
    }
    return family
}
