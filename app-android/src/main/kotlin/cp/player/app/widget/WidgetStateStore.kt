package cp.player.app.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import androidx.datastore.dataStore
import androidx.glance.GlanceTheme
import androidx.glance.color.ColorProvider
import androidx.glance.color.ColorProviders
import androidx.glance.color.colorProviders
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.unit.ColorProvider
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.playback.RepeatMode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream

data class WidgetPaletteData(
    val seedArgb: Int = 0,
    val light: WidgetM3eColors,
    val dark: WidgetM3eColors,
)

data class WidgetPersistedState(
    val trackId: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val coverUrl: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val shuffleEnabled: Boolean = false,
    val isFavorite: Boolean = false,
    val currentLyric: String? = null,
    val queuePreview: List<WidgetQueueEntry> = emptyList(),
    val palette: WidgetPaletteData? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val pureBlack: Boolean = false,
) {
    val hasTrack: Boolean get() = !trackId.isNullOrBlank() || title.isNotBlank()

    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    companion object {
        fun fromSnapshot(s: WidgetPlaybackSnapshot): WidgetPersistedState = WidgetPersistedState(
            trackId = s.trackId,
            title = s.title,
            artist = s.artist,
            album = s.album,
            coverUrl = s.coverUrl,
            isPlaying = s.isPlaying,
            isBuffering = s.isBuffering,
            positionMs = s.positionMs,
            durationMs = s.durationMs,
            repeatMode = s.repeatMode,
            shuffleEnabled = s.shuffleEnabled,
            isFavorite = s.isFavorite,
            currentLyric = s.currentLyric,
            queuePreview = s.queuePreview,
            palette = s.themePair?.let {
                WidgetPaletteData(seedArgb = it.seedArgb, light = it.light, dark = it.dark)
            },
            themeMode = s.themeMode,
            pureBlack = s.pureBlack,
        )
    }
}

object CpWidgetStateDefinition : GlanceStateDefinition<WidgetPersistedState> {
    private const val FILE_NAME = "cpplayer_widget_state_v1.json"

    private val Context.widgetDataStore: DataStore<WidgetPersistedState> by dataStore(
        fileName = FILE_NAME,
        serializer = WidgetPersistedStateSerializer,
    )

    override suspend fun getDataStore(context: Context, fileKey: String): DataStore<WidgetPersistedState> =
        context.widgetDataStore

    override fun getLocation(context: Context, fileKey: String): File =
        File(context.filesDir, "datastore/$FILE_NAME")

    suspend fun persist(context: Context, state: WidgetPersistedState) {
        context.widgetDataStore.updateData { state }
    }
}

private object WidgetPersistedStateSerializer : Serializer<WidgetPersistedState> {
    override val defaultValue: WidgetPersistedState = WidgetPersistedState()

    override suspend fun readFrom(input: InputStream): WidgetPersistedState {
        return try {
            val text = input.bufferedReader().use { it.readText() }
            if (text.isBlank()) return defaultValue
            decodeState(JSONObject(text))
        } catch (t: Throwable) {
            throw CorruptionException("Failed to decode widget state", t)
        }
    }

    override suspend fun writeTo(t: WidgetPersistedState, output: OutputStream) {
        output.bufferedWriter().use {
            it.write(encodeState(t).toString())
        }
    }

    private fun encodeState(s: WidgetPersistedState): JSONObject = JSONObject().apply {
        put("trackId", s.trackId ?: JSONObject.NULL)
        put("title", s.title)
        put("artist", s.artist)
        put("album", s.album)
        put("coverUrl", s.coverUrl ?: JSONObject.NULL)
        put("isPlaying", s.isPlaying)
        put("isBuffering", s.isBuffering)
        put("positionMs", s.positionMs)
        put("durationMs", s.durationMs)
        put("repeatMode", s.repeatMode.name)
        put("shuffleEnabled", s.shuffleEnabled)
        put("isFavorite", s.isFavorite)
        put("currentLyric", s.currentLyric ?: JSONObject.NULL)
        put("themeMode", s.themeMode.name)
        put("pureBlack", s.pureBlack)
        put(
            "queuePreview",
            JSONArray().apply {
                s.queuePreview.forEach { entry ->
                    put(
                        JSONObject().apply {
                            put("index", entry.index)
                            put("mediaId", entry.mediaId)
                            put("title", entry.title)
                            put("artist", entry.artist)
                        },
                    )
                }
            },
        )
        s.palette?.let { pal ->
            put(
                "palette",
                JSONObject().apply {
                    put("seedArgb", pal.seedArgb)
                    put("light", encodeColors(pal.light))
                    put("dark", encodeColors(pal.dark))
                },
            )
        }
    }

    private fun decodeState(obj: JSONObject): WidgetPersistedState {
        val queueJson = obj.optJSONArray("queuePreview")
        val queue = buildList {
            if (queueJson != null) {
                for (i in 0 until queueJson.length()) {
                    val item = queueJson.optJSONObject(i) ?: continue
                    add(
                        WidgetQueueEntry(
                            index = item.optInt("index", -1),
                            mediaId = item.optString("mediaId", ""),
                            title = item.optString("title", ""),
                            artist = item.optString("artist", ""),
                        ),
                    )
                }
            }
        }
        val palObj = obj.optJSONObject("palette")
        val palette = if (palObj != null) {
            val lightObj = palObj.optJSONObject("light")
            val darkObj = palObj.optJSONObject("dark")
            if (lightObj != null && darkObj != null) {
                WidgetPaletteData(
                    seedArgb = palObj.optInt("seedArgb", 0),
                    light = decodeColors(lightObj),
                    dark = decodeColors(darkObj),
                )
            } else null
        } else null

        return WidgetPersistedState(
            trackId = obj.optString("trackId").takeIf { it.isNotBlank() && it != "null" },
            title = obj.optString("title", ""),
            artist = obj.optString("artist", ""),
            album = obj.optString("album", ""),
            coverUrl = obj.optString("coverUrl").takeIf { it.isNotBlank() && it != "null" },
            isPlaying = obj.optBoolean("isPlaying", false),
            isBuffering = obj.optBoolean("isBuffering", false),
            positionMs = obj.optLong("positionMs", 0L),
            durationMs = obj.optLong("durationMs", 0L),
            repeatMode = runCatching {
                RepeatMode.valueOf(obj.optString("repeatMode", RepeatMode.OFF.name))
            }.getOrDefault(RepeatMode.OFF),
            shuffleEnabled = obj.optBoolean("shuffleEnabled", false),
            isFavorite = obj.optBoolean("isFavorite", false),
            currentLyric = obj.optString("currentLyric").takeIf { it.isNotBlank() && it != "null" },
            queuePreview = queue,
            palette = palette,
            themeMode = runCatching {
                ThemeMode.valueOf(obj.optString("themeMode", ThemeMode.SYSTEM.name))
            }.getOrDefault(ThemeMode.SYSTEM),
            pureBlack = obj.optBoolean("pureBlack", false),
        )
    }

    private fun encodeColors(c: WidgetM3eColors): JSONObject = JSONObject().apply {
        put("surface", c.surface)
        put("surfaceContainer", c.surfaceContainer)
        put("surfaceContainerHigh", c.surfaceContainerHigh)
        put("onSurface", c.onSurface)
        put("onSurfaceVariant", c.onSurfaceVariant)
        put("primary", c.primary)
        put("onPrimary", c.onPrimary)
        put("primaryContainer", c.primaryContainer)
        put("onPrimaryContainer", c.onPrimaryContainer)
        put("secondaryContainer", c.secondaryContainer)
        put("onSecondaryContainer", c.onSecondaryContainer)
        put("tertiaryContainer", c.tertiaryContainer)
        put("onTertiaryContainer", c.onTertiaryContainer)
        put("tertiaryFixedDim", c.tertiaryFixedDim)
        put("onTertiaryFixed", c.onTertiaryFixed)
        put("outlineVariant", c.outlineVariant)
    }

    private fun decodeColors(o: JSONObject): WidgetM3eColors = WidgetM3eColors(
        surface = o.optInt("surface"),
        surfaceContainer = o.optInt("surfaceContainer"),
        surfaceContainerHigh = o.optInt("surfaceContainerHigh"),
        onSurface = o.optInt("onSurface"),
        onSurfaceVariant = o.optInt("onSurfaceVariant"),
        primary = o.optInt("primary"),
        onPrimary = o.optInt("onPrimary"),
        primaryContainer = o.optInt("primaryContainer"),
        onPrimaryContainer = o.optInt("onPrimaryContainer"),
        secondaryContainer = o.optInt("secondaryContainer"),
        onSecondaryContainer = o.optInt("onSecondaryContainer"),
        tertiaryContainer = o.optInt("tertiaryContainer"),
        onTertiaryContainer = o.optInt("onTertiaryContainer"),
        tertiaryFixedDim = o.optInt("tertiaryFixedDim"),
        onTertiaryFixed = o.optInt("onTertiaryFixed"),
        outlineVariant = o.optInt("outlineVariant"),
    )
}

internal data class CpWidgetColorTokens(
    val cardBackground: ColorProvider,
    val innerSurface: ColorProvider,
    val onSurface: ColorProvider,
    val onSurfaceVariant: ColorProvider,
    val primary: ColorProvider,
    val onPrimary: ColorProvider,
    val playBackground: ColorProvider,
    val playIcon: ColorProvider,
    val controlBackground: ColorProvider,
    val controlIcon: ColorProvider,
    val activePillBackground: ColorProvider,
    val activePillIcon: ColorProvider,
    val favoriteBackground: ColorProvider,
    val favoriteIcon: ColorProvider,
)

internal fun WidgetPaletteData.toGlanceColorProviders(): ColorProviders {
    fun pair(l: Int, d: Int) = ColorProvider(day = Color(l), night = Color(d))
    val bg = pair(light.surfaceContainer, dark.surfaceContainer)
    val onBg = pair(light.onSurface, dark.onSurface)
    val variant = pair(light.surfaceContainerHigh, dark.surfaceContainerHigh)
    val onVariant = pair(light.onSurfaceVariant, dark.onSurfaceVariant)
    val primary = pair(light.primary, dark.primary)
    val onPrimary = pair(light.onPrimary, dark.onPrimary)
    val primaryC = pair(light.primaryContainer, dark.primaryContainer)
    val onPrimaryC = pair(light.onPrimaryContainer, dark.onPrimaryContainer)
    val secondaryC = pair(light.secondaryContainer, dark.secondaryContainer)
    val onSecondaryC = pair(light.onSecondaryContainer, dark.onSecondaryContainer)
    val tertiaryC = pair(light.tertiaryContainer, dark.tertiaryContainer)
    val onTertiaryC = pair(light.onTertiaryContainer, dark.onTertiaryContainer)

    return colorProviders(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryC,
        onPrimaryContainer = onPrimaryC,
        secondary = secondaryC,
        onSecondary = onSecondaryC,
        secondaryContainer = secondaryC,
        onSecondaryContainer = onSecondaryC,
        tertiary = tertiaryC,
        onTertiary = onTertiaryC,
        tertiaryContainer = tertiaryC,
        onTertiaryContainer = onTertiaryC,
        error = ColorProvider(day = Color(0xFFBA1A1A), night = Color(0xFFFFB4AB)),
        errorContainer = ColorProvider(day = Color(0xFFFFDAD6), night = Color(0xFF93000A)),
        onError = ColorProvider(day = Color(0xFFFFFFFF), night = Color(0xFF690005)),
        onErrorContainer = ColorProvider(day = Color(0xFF410002), night = Color(0xFFFFDAD6)),
        background = bg,
        onBackground = onBg,
        surface = bg,
        onSurface = onBg,
        surfaceVariant = variant,
        onSurfaceVariant = onVariant,
        outline = pair(light.outlineVariant, dark.outlineVariant),
        inverseOnSurface = bg,
        inverseSurface = onBg,
        inversePrimary = primaryC,
    )
}

@androidx.compose.runtime.Composable
internal fun WidgetPersistedState.resolveColorTokens(): CpWidgetColorTokens {
    val p = palette
    return if (p != null) {
        fun pick(lightArgb: Int, darkArgb: Int): ColorProvider = when (themeMode) {
            ThemeMode.LIGHT -> ColorProvider(day = Color(lightArgb), night = Color(lightArgb))
            ThemeMode.DARK -> ColorProvider(day = Color(darkArgb), night = Color(darkArgb))
            ThemeMode.SYSTEM -> ColorProvider(day = Color(lightArgb), night = Color(darkArgb))
        }
        CpWidgetColorTokens(
            cardBackground = pick(p.light.surfaceContainer, p.dark.surfaceContainer),
            innerSurface = pick(p.light.surfaceContainerHigh, p.dark.surfaceContainerHigh),
            onSurface = pick(p.light.onSurface, p.dark.onSurface),
            onSurfaceVariant = pick(p.light.onSurfaceVariant, p.dark.onSurfaceVariant),
            primary = pick(p.light.primary, p.dark.primary),
            onPrimary = pick(p.light.onPrimary, p.dark.onPrimary),
            playBackground = pick(p.light.tertiaryFixedDim, p.dark.tertiaryFixedDim),
            playIcon = pick(p.light.onTertiaryFixed, p.dark.onTertiaryFixed),
            controlBackground = pick(p.light.secondaryContainer, p.dark.secondaryContainer),
            controlIcon = pick(p.light.onSecondaryContainer, p.dark.onSecondaryContainer),
            activePillBackground = pick(p.light.primaryContainer, p.dark.primaryContainer),
            activePillIcon = pick(p.light.onPrimaryContainer, p.dark.onPrimaryContainer),
            favoriteBackground = pick(p.light.tertiaryContainer, p.dark.tertiaryContainer),
            favoriteIcon = pick(p.light.onTertiaryContainer, p.dark.onTertiaryContainer),
        )
    } else {
        CpWidgetColorTokens(
            cardBackground = GlanceTheme.colors.surface,
            innerSurface = GlanceTheme.colors.surfaceVariant,
            onSurface = GlanceTheme.colors.onSurface,
            onSurfaceVariant = GlanceTheme.colors.onSurfaceVariant,
            primary = GlanceTheme.colors.primary,
            onPrimary = GlanceTheme.colors.onPrimary,
            playBackground = GlanceTheme.colors.primaryContainer,
            playIcon = GlanceTheme.colors.onPrimaryContainer,
            controlBackground = GlanceTheme.colors.secondaryContainer,
            controlIcon = GlanceTheme.colors.onSecondaryContainer,
            activePillBackground = GlanceTheme.colors.primary,
            activePillIcon = GlanceTheme.colors.onPrimary,
            favoriteBackground = GlanceTheme.colors.tertiaryContainer,
            favoriteIcon = GlanceTheme.colors.onTertiaryContainer,
        )
    }
}
