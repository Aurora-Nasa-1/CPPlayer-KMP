package cp.player.app.ui.a2ui

import cp.player.app.AppModel
import cp.player.core.music.TrackSummary
import cp.player.core.playback.QueueItem
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val A2UI_M3E_PROTOCOL_VERSION = "cp-m3e-a2ui/1.0"
internal const val A2UI_PROTOCOL_VERSION = "v0.9"
internal const val A2UI_M3E_CATALOG_ID = "cpplayer://a2ui/m3e/v1"
internal const val A2UI_CATALOG_ID = "https://a2ui.org/specification/v0_9/catalogs/basic/catalog.json"

/**
 * A2UI 生成式界面的业务场景标识。
 *
 * 同一套 M3E A2UI 渲染内核可服务于播放器内的不同场景，
 * 提示词与离线真实数据编排器会根据场景选择不同的组件组合。
 */
enum class A2uiScene(val wireValue: String) {
    DJ_DESK("dj_desk"),
    CURATE_PLAYLIST("curate_playlist"),
    AUDIO_TUNING("audio_tuning"),
    LISTENING_INSIGHTS("listening_insights"),
    SEARCH_COPILOT("search_copilot");

    companion object {
        fun fromWire(raw: String?): A2uiScene = when (raw?.trim()?.lowercase()) {
            "curate_playlist", "playlist", "curate" -> CURATE_PLAYLIST
            "audio_tuning", "eq", "sound_field" -> AUDIO_TUNING
            "listening_insights", "insights", "report" -> LISTENING_INSIGHTS
            "search_copilot", "search" -> SEARCH_COPILOT
            else -> DJ_DESK
        }
    }
}

/** 参与 A2UI 上下文的真实曲目引用（强制绑定真实 `mediaId`）。 */
internal data class A2uiTrackRef(
    val mediaId: String,
    val title: String,
    val artist: String,
    val album: String?,
    val coverUrl: String?,
    val durationMs: Long,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("mediaId", mediaId)
        put("title", title)
        put("artist", artist)
        album?.let { put("album", it) }
        coverUrl?.let { put("coverUrl", it) }
        put("durationMs", durationMs)
    }

    companion object {
        fun from(track: TrackSummary): A2uiTrackRef = A2uiTrackRef(
            mediaId = AppModel.toMediaId(track.id),
            title = track.name,
            artist = track.artist,
            album = track.album,
            coverUrl = track.coverUrl,
            durationMs = track.durationMs,
        )

        fun from(item: QueueItem): A2uiTrackRef = A2uiTrackRef(
            mediaId = item.mediaId,
            title = item.title,
            artist = item.artist,
            album = item.album,
            coverUrl = item.coverUrl,
            durationMs = item.durationMs,
        )
    }
}

internal enum class A2uiTone {
    DEFAULT,
    MUTED,
    PRIMARY,
    SECONDARY,
    TERTIARY,
    ERROR,
}

internal enum class A2uiShapeToken {
    EXTRA_SMALL,
    SMALL,
    MEDIUM,
    LARGE,
    LARGE_INCREASED,
    EXTRA_LARGE,
    PILL,
}

internal enum class A2uiShapePreset {
    ROUNDED,
    CIRCLE,
    COOKIE,
    CLOVER,
    SUNNY,
    ARCH,
    SOFT_BOOM,
}

internal enum class A2uiTextVariant {
    HERO,
    HEADLINE,
    TITLE,
    SUBTITLE,
    BODY,
    BODY_EMPHASIZED,
    CAPTION,
    LABEL,
    TIMECODE,
    QUOTE,
}

internal enum class A2uiButtonVariant {
    FILLED,
    TONAL,
    OUTLINED,
    TEXT,
    ELEVATED,
}

internal enum class A2uiButtonSize {
    SMALL,
    MEDIUM,
    LARGE,
}

internal enum class A2uiCardVariant {
    ELEVATED,
    FILLED,
    TONAL,
    OUTLINED,
    HERO,
    NESTED,
}

internal enum class A2uiSpacingScale {
    NONE,
    XS,
    SM,
    MD,
    LG,
}

internal enum class A2uiAlign {
    START,
    CENTER,
    END,
    STRETCH,
}

internal enum class A2uiJustify {
    START,
    CENTER,
    END,
    SPACE_BETWEEN,
    SPACE_AROUND,
}

internal enum class A2uiIconToken {
    AUTO_AWESOME,
    PLAY,
    QUEUE,
    SEARCH,
    EQUALIZER,
    MUSIC,
    INSIGHTS,
    SPARK,
    TUNE,
    HEADPHONES,
    HEART,
    SHUFFLE,
    ADD,
    CHECK,
    CHEVRON_RIGHT,
    INFO,
    NIGHT,
    VOCAL,
    BASS,
    BRIGHT,
}

internal data class A2uiActionSpec(
    val name: String,
    val context: Map<String, Any?> = emptyMap(),
    val dataUpdates: Map<String, Any?> = emptyMap(),
)

internal data class A2uiClientAction(
    val surfaceId: String,
    val sourceComponentId: String,
    val name: String,
    val context: Map<String, Any?>,
    val dataUpdates: Map<String, Any?> = emptyMap(),
)

internal data class A2uiButtonGroupItemSpec(
    val key: String,
    val label: String,
    val icon: A2uiIconToken? = null,
    val selected: Boolean = false,
    val action: A2uiActionSpec? = null,
)

internal data class A2uiTrackItemSpec(
    val mediaId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val coverUrl: String? = null,
    val durationMs: Long = 0L,
    val reason: String? = null,
    val badge: String? = null,
)

internal data class A2uiQuickPromptSpec(
    val label: String,
    val prompt: String,
    val icon: A2uiIconToken? = null,
    val scene: A2uiScene? = null,
    val tone: A2uiTone = A2uiTone.DEFAULT,
)

internal sealed interface A2uiNode {
    val id: String
    val weight: Float?
    val visibleIf: String?

    data class ColumnNode(
        override val id: String,
        val children: List<String>,
        val spacing: A2uiSpacingScale = A2uiSpacingScale.MD,
        val align: A2uiAlign = A2uiAlign.STRETCH,
        val justify: A2uiJustify = A2uiJustify.START,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class RowNode(
        override val id: String,
        val children: List<String>,
        val spacing: A2uiSpacingScale = A2uiSpacingScale.SM,
        val align: A2uiAlign = A2uiAlign.CENTER,
        val justify: A2uiJustify = A2uiJustify.START,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class FlowNode(
        override val id: String,
        val children: List<String>,
        val spacing: A2uiSpacingScale = A2uiSpacingScale.SM,
        val verticalSpacing: A2uiSpacingScale = A2uiSpacingScale.SM,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class GridNode(
        override val id: String,
        val children: List<String>,
        val columns: Int = 2,
        val spacing: A2uiSpacingScale = A2uiSpacingScale.SM,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class CardNode(
        override val id: String,
        val childIds: List<String>,
        val variant: A2uiCardVariant = A2uiCardVariant.TONAL,
        val shape: A2uiShapeToken = A2uiShapeToken.LARGE_INCREASED,
        val tone: A2uiTone = A2uiTone.DEFAULT,
        val paddingDp: Int = 16,
        val action: A2uiActionSpec? = null,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class SectionNode(
        override val id: String,
        val title: String,
        val subtitle: String? = null,
        val badge: String? = null,
        val collapsible: Boolean = false,
        val expandedByDefault: Boolean = true,
        val bindExpanded: String? = null,
        val children: List<String>,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class DividerNode(
        override val id: String,
        val inset: Boolean = false,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class SpacerNode(
        override val id: String,
        val sizeDp: Int = 8,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class TextNode(
        override val id: String,
        val text: String,
        val variant: A2uiTextVariant = A2uiTextVariant.BODY,
        val tone: A2uiTone = A2uiTone.DEFAULT,
        val maxLines: Int = Int.MAX_VALUE,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class HeroBannerNode(
        override val id: String,
        val eyebrow: String? = null,
        val title: String,
        val subtitle: String? = null,
        val imageUrl: String? = null,
        val shapePreset: A2uiShapePreset = A2uiShapePreset.COOKIE,
        val tone: A2uiTone = A2uiTone.PRIMARY,
        val badges: List<String> = emptyList(),
        val action: A2uiActionSpec? = null,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class CalloutNode(
        override val id: String,
        val title: String? = null,
        val body: String,
        val icon: A2uiIconToken = A2uiIconToken.AUTO_AWESOME,
        val tone: A2uiTone = A2uiTone.TERTIARY,
        val shapePreset: A2uiShapePreset = A2uiShapePreset.CLOVER,
        val action: A2uiActionSpec? = null,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class BadgeNode(
        override val id: String,
        val label: String,
        val icon: A2uiIconToken? = null,
        val tone: A2uiTone = A2uiTone.SECONDARY,
        val selected: Boolean = false,
        val bindSelected: String? = null,
        val action: A2uiActionSpec? = null,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class StatMetricNode(
        override val id: String,
        val value: String,
        val label: String,
        val unit: String? = null,
        val trend: String? = null,
        val progress: Float? = null,
        val tone: A2uiTone = A2uiTone.PRIMARY,
        val shapePreset: A2uiShapePreset = A2uiShapePreset.SUNNY,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class ProgressBarNode(
        override val id: String,
        val label: String? = null,
        val value: Float,
        val displayValue: String? = null,
        val wavy: Boolean = true,
        val tone: A2uiTone = A2uiTone.PRIMARY,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class ImageNode(
        override val id: String,
        val url: String?,
        val description: String? = null,
        val shapePreset: A2uiShapePreset = A2uiShapePreset.ROUNDED,
        val sizeDp: Int = 72,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class ButtonNode(
        override val id: String,
        val label: String,
        val childId: String? = null,
        val icon: A2uiIconToken? = null,
        val variant: A2uiButtonVariant = A2uiButtonVariant.TONAL,
        val size: A2uiButtonSize = A2uiButtonSize.MEDIUM,
        val tone: A2uiTone = A2uiTone.PRIMARY,
        val fullWidth: Boolean = false,
        val selected: Boolean = false,
        val bindSelected: String? = null,
        val action: A2uiActionSpec? = null,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class ButtonGroupNode(
        override val id: String,
        val items: List<A2uiButtonGroupItemSpec>,
        val selectedKey: String? = null,
        val bindSelected: String? = null,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class SplitButtonNode(
        override val id: String,
        val primaryLabel: String,
        val primaryIcon: A2uiIconToken? = A2uiIconToken.PLAY,
        val primaryAction: A2uiActionSpec? = null,
        val secondaryLabel: String? = null,
        val secondaryIcon: A2uiIconToken? = A2uiIconToken.QUEUE,
        val secondaryAction: A2uiActionSpec? = null,
        val tone: A2uiTone = A2uiTone.PRIMARY,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class SliderNode(
        override val id: String,
        val label: String,
        val value: Float,
        val min: Float = 0f,
        val max: Float = 1f,
        val unit: String? = null,
        val bindPath: String? = null,
        val action: A2uiActionSpec? = null,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class SwitchNode(
        override val id: String,
        val label: String,
        val subtitle: String? = null,
        val checked: Boolean = false,
        val bindPath: String? = null,
        val action: A2uiActionSpec? = null,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class TrackItemNode(
        override val id: String,
        val track: A2uiTrackItemSpec,
        val compact: Boolean = false,
        val showActions: Boolean = true,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class TrackListNode(
        override val id: String,
        val title: String? = null,
        val items: List<A2uiTrackItemSpec>,
        val showBatchActions: Boolean = true,
        val playAllLabel: String? = null,
        val enqueueAllLabel: String? = null,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class EqPresetCardNode(
        override val id: String,
        val preset: String,
        val title: String,
        val subtitle: String? = null,
        val gains: List<Float>? = null,
        val active: Boolean = false,
        val bindPreset: String? = null,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode

    data class QuickPromptRowNode(
        override val id: String,
        val prompts: List<A2uiQuickPromptSpec>,
        override val weight: Float? = null,
        override val visibleIf: String? = null,
    ) : A2uiNode
}

internal data class A2uiSurfaceState(
    val id: String,
    val catalogId: String = A2UI_M3E_CATALOG_ID,
    val scene: A2uiScene = A2uiScene.DJ_DESK,
    val rootId: String = "root",
    val nodes: Map<String, A2uiNode> = emptyMap(),
    val dataModel: Map<String, Any?> = emptyMap(),
    val verifiedTracks: Map<String, A2uiTrackRef> = emptyMap(),
    val revision: Int = 0,
)
