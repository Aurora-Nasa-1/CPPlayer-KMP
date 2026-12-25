package cp.player.app.ui.a2ui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

internal data class A2uiJsonBatch(
    val objects: List<String>,
    val remainder: String,
)

/**
 * 面向大模型流式输出的容错 JSON 分帧器。
 *
 * 自动剥离 `<think>...</think>` 推理块（含流式未闭合前缀）与 Markdown 代码围栏，
 * 在大括号配平后立刻切出完整 JSON 对象，其余残余留待后续 chunk 拼接。
 */
internal object A2uiJsonFramer {
    fun drain(input: String): A2uiJsonBatch {
        val (completePart, unclosedThinkTail) = splitCompleteAndUnclosedThink(input)
        val sanitized = completePart
            .replace("```json", "\n")
            .replace("```JSON", "\n")
            .replace("```", "\n")
        val objects = mutableListOf<String>()
        var start = -1
        var depth = 0
        var inString = false
        var escaped = false

        for (index in sanitized.indices) {
            val char = sanitized[index]
            if (start < 0) {
                if (char == '{') {
                    start = index
                    depth = 1
                }
                continue
            }

            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                continue
            }

            when (char) {
                '"' -> inString = true
                '{' -> depth += 1
                '}' -> {
                    depth -= 1
                    if (depth == 0) {
                        objects += sanitized.substring(start, index + 1)
                        start = -1
                    }
                }
            }
        }

        val partialJson = if (start >= 0) sanitized.substring(start) else ""
        val partialTagTail = if (start < 0 && unclosedThinkTail.isEmpty()) {
            trailingThinkOpenerPrefix(sanitized)
        } else {
            ""
        }
        return A2uiJsonBatch(
            objects = objects,
            remainder = partialJson + unclosedThinkTail + partialTagTail,
        )
    }

    /** 保留流式分片末尾尚未收齐的 `<think>` 前缀（如 `<`、`<th`、`<thin`），避免逐字符流式时丢失推理块状态。 */
    private fun trailingThinkOpenerPrefix(text: String): String {
        val tag = "<think>"
        val maxLen = minOf(tag.length - 1, text.length)
        for (len in maxLen downTo 1) {
            if (text.endsWith(tag.substring(0, len), ignoreCase = true)) {
                return text.substring(text.length - len)
            }
        }
        return ""
    }

    private fun splitCompleteAndUnclosedThink(raw: String): Pair<String, String> {
        var text = raw
        while (true) {
            val openIdx = text.indexOf("<think>", ignoreCase = true)
            if (openIdx < 0) return text to ""
            val closeIdx = text.indexOf("</think>", startIndex = openIdx + 7, ignoreCase = true)
            if (closeIdx >= 0) {
                text = text.removeRange(openIdx, closeIdx + 8)
            } else {
                // 流式输出尚未闭合 </think> 时保留未闭合前缀供后续 chunk 拼接，防止把推理文本里的 `{` 当成 UI 消息。
                return text.substring(0, openIdx) to text.substring(openIdx)
            }
        }
    }
}

internal sealed interface A2uiParsedMessage {
    data class CreateSurface(
        val surfaceId: String,
        val catalogId: String,
        val scene: A2uiScene,
        val rootId: String,
    ) : A2uiParsedMessage

    data class UpdateComponents(
        val surfaceId: String,
        val rootId: String?,
        val nodes: Map<String, A2uiNode>,
    ) : A2uiParsedMessage

    data class UpdateDataModel(
        val surfaceId: String,
        val path: String,
        val value: Any?,
    ) : A2uiParsedMessage

    data class DeleteSurface(
        val surfaceId: String,
    ) : A2uiParsedMessage

    data class DirectSurface(
        val surfaceId: String,
        val catalogId: String,
        val scene: A2uiScene,
        val rootId: String,
        val nodes: Map<String, A2uiNode>,
        val dataModel: Map<String, Any?>,
    ) : A2uiParsedMessage
}

/**
 * 自研 M3E A2UI 协议解析器。
 *
 * 同时兼容：
 * 1. 标准 A2UI v0.9 信封流（`createSurface` / `updateComponents` / `updateDataModel` / `deleteSurface`）；
 * 2. 紧凑单对象形态（`{"surfaceId":..., "root":{...}}` 或 `{"components":[...]}`）；
 * 3. 扁平邻接表（`children: ["a","b"]`）与嵌套子组件树（`children: [{...}]`）混写，
 *    并对历史 Basic Catalog V1 变体名（`h1`..`h6`、`primary`、`borderless`、`smallFeature`）做无损归一化。
 */
internal object A2uiEnvelopeParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseMessages(rawJson: String): List<A2uiParsedMessage> {
        val rootElement = json.parseToJsonElement(rawJson)
        val obj = rootElement as? JsonObject
            ?: error("A2UI 消息必须是 JSON 对象")

        val out = mutableListOf<A2uiParsedMessage>()

        obj["createSurface"]?.asObjectOrNull()?.let { create ->
            val surfaceId = create.string("surfaceId", "id") ?: "default_surface"
            val catalogId = create.string("catalogId") ?: A2UI_M3E_CATALOG_ID
            val scene = A2uiScene.fromWire(create.string("scene"))
            val rootId = create.string("rootId", "root") ?: "root"
            out += A2uiParsedMessage.CreateSurface(surfaceId, catalogId, scene, rootId)
        }

        obj["updateComponents"]?.asObjectOrNull()?.let { update ->
            val surfaceId = update.string("surfaceId", "id") ?: "default_surface"
            val rootId = update.string("rootId")
            val graph = mutableMapOf<String, A2uiNode>()
            val counter = AutoIdCounter()
            update["components"]?.asArrayOrNull()?.forEach { elem ->
                elem.asObjectOrNull()?.let { comp ->
                    flattenComponent(comp, graph, counter, suggestedId = null)
                }
            }
            update["root"]?.asObjectOrNull()?.let { rootObj ->
                val actualRootId = rootId ?: rootObj.string("id") ?: "root"
                flattenComponent(rootObj, graph, counter, suggestedId = actualRootId)
            }
            out += A2uiParsedMessage.UpdateComponents(surfaceId, rootId, graph)
        }

        obj["updateDataModel"]?.asObjectOrNull()?.let { dataMsg ->
            val surfaceId = dataMsg.string("surfaceId", "id") ?: "default_surface"
            val path = dataMsg.string("path") ?: "/"
            val value = dataMsg["value"]?.toPlainKotlin()
            out += A2uiParsedMessage.UpdateDataModel(surfaceId, path, value)
        }

        obj["deleteSurface"]?.asObjectOrNull()?.let { del ->
            val surfaceId = del.string("surfaceId", "id") ?: return@let
            out += A2uiParsedMessage.DeleteSurface(surfaceId)
        }

        if (out.isNotEmpty()) return out

        // 兜底：模型直接输出单对象 Surface（无 v0.9 信封包裹）
        if (obj.containsKey("components") || obj.containsKey("root") || obj.containsKey("component") || obj.containsKey("type")) {
            val surfaceId = obj.string("surfaceId", "id") ?: "direct_surface"
            val catalogId = obj.string("catalogId") ?: A2UI_M3E_CATALOG_ID
            val scene = A2uiScene.fromWire(obj.string("scene"))
            val graph = mutableMapOf<String, A2uiNode>()
            val counter = AutoIdCounter()
            var rootId = obj.string("rootId") ?: "root"

            obj["components"]?.asArrayOrNull()?.forEach { elem ->
                elem.asObjectOrNull()?.let { comp ->
                    flattenComponent(comp, graph, counter, suggestedId = null)
                }
            }
            obj["root"]?.asObjectOrNull()?.let { rootObj ->
                rootId = rootObj.string("id") ?: rootId
                flattenComponent(rootObj, graph, counter, suggestedId = rootId)
            }
            if (obj.containsKey("component") || obj.containsKey("type")) {
                rootId = obj.string("id") ?: "root"
                flattenComponent(obj, graph, counter, suggestedId = rootId)
            }
            if (graph.isEmpty()) error("未识别的 A2UI 组件结构")
            val dataModel = obj["dataModel"]?.asObjectOrNull()?.toPlainMap().orEmpty()
            out += A2uiParsedMessage.DirectSurface(
                surfaceId = surfaceId,
                catalogId = catalogId,
                scene = scene,
                rootId = rootId,
                nodes = graph,
                dataModel = dataModel,
            )
            return out
        }

        error("未识别的 A2UI 消息结构")
    }

    private class AutoIdCounter {
        private var next = 0
        fun nextId(prefix: String): String {
            next += 1
            return "${prefix}_$next"
        }
    }

    private fun flattenComponent(
        obj: JsonObject,
        out: MutableMap<String, A2uiNode>,
        counter: AutoIdCounter,
        suggestedId: String?,
    ): String {
        val rawType = (obj.string("component", "type", "kind") ?: "Text").trim()
        val id = obj.string("id") ?: suggestedId ?: counter.nextId(rawType.lowercase())
        val weight = obj.float("weight")
        val visibleIf = obj.string("visibleIf", "visible_if")

        fun collectChildIds(fieldNames: List<String>, singleFieldNames: List<String> = listOf("child")): List<String> {
            val ids = mutableListOf<String>()
            for (field in fieldNames) {
                val arr = obj[field] as? JsonArray ?: continue
                arr.forEach { elem ->
                    when (elem) {
                        is JsonPrimitive -> elem.content.takeIf { it.isNotBlank() }?.let(ids::add)
                        is JsonObject -> ids += flattenComponent(elem, out, counter, suggestedId = null)
                        else -> Unit
                    }
                }
                if (ids.isNotEmpty()) return ids
            }
            for (field in singleFieldNames) {
                when (val single = obj[field]) {
                    is JsonPrimitive -> single.content.takeIf { it.isNotBlank() }?.let(ids::add)
                    is JsonObject -> ids += flattenComponent(single, out, counter, suggestedId = null)
                    else -> Unit
                }
                if (ids.isNotEmpty()) return ids
            }
            return ids
        }

        val node: A2uiNode = when (rawType.lowercase()) {
            "column", "vbox", "stack" -> A2uiNode.ColumnNode(
                id = id,
                children = collectChildIds(listOf("children", "items")),
                spacing = parseSpacing(obj.string("spacing", "gap")),
                align = parseAlign(obj.string("align", "horizontalAlignment")),
                justify = parseJustify(obj.string("justify", "arrangement")),
                weight = weight,
                visibleIf = visibleIf,
            )

            "row", "hbox" -> A2uiNode.RowNode(
                id = id,
                children = collectChildIds(listOf("children", "items")),
                spacing = parseSpacing(obj.string("spacing", "gap")),
                align = parseAlign(obj.string("align", "verticalAlignment")),
                justify = parseJustify(obj.string("justify", "arrangement")),
                weight = weight,
                visibleIf = visibleIf,
            )

            "flow", "flowrow", "chips", "tags" -> A2uiNode.FlowNode(
                id = id,
                children = collectChildIds(listOf("children", "items")),
                spacing = parseSpacing(obj.string("spacing", "gap")),
                verticalSpacing = parseSpacing(obj.string("verticalSpacing", "rowGap", "spacing")),
                weight = weight,
                visibleIf = visibleIf,
            )

            "grid", "bento", "bentogrid" -> A2uiNode.GridNode(
                id = id,
                children = collectChildIds(listOf("children", "items")),
                columns = (obj.int("columns", "cols") ?: 2).coerceIn(1, 4),
                spacing = parseSpacing(obj.string("spacing", "gap")),
                weight = weight,
                visibleIf = visibleIf,
            )

            "card", "surface" -> A2uiNode.CardNode(
                id = id,
                childIds = collectChildIds(listOf("children"), listOf("child", "content")),
                variant = parseCardVariant(obj.string("variant", "style")),
                shape = parseShapeToken(obj.string("shape")),
                tone = parseTone(obj.string("tone")),
                paddingDp = (obj.int("padding", "paddingDp") ?: 16).coerceIn(0, 32),
                action = parseAction(obj["action"]),
                weight = weight,
                visibleIf = visibleIf,
            )

            "section", "accordion", "group" -> A2uiNode.SectionNode(
                id = id,
                title = obj.string("title", "label") ?: "",
                subtitle = obj.string("subtitle", "description"),
                badge = obj.string("badge"),
                collapsible = obj.boolean("collapsible") ?: false,
                expandedByDefault = obj.boolean("expanded", "expandedByDefault") ?: true,
                bindExpanded = obj.string("bindExpanded", "bind"),
                children = collectChildIds(listOf("children", "items"), listOf("child")),
                weight = weight,
                visibleIf = visibleIf,
            )

            "divider", "separator" -> A2uiNode.DividerNode(
                id = id,
                inset = obj.boolean("inset") ?: false,
                weight = weight,
                visibleIf = visibleIf,
            )

            "spacer", "gap" -> A2uiNode.SpacerNode(
                id = id,
                sizeDp = (obj.int("size", "sizeDp", "height") ?: 8).coerceIn(2, 64),
                weight = weight,
                visibleIf = visibleIf,
            )

            "text", "label", "markdown" -> A2uiNode.TextNode(
                id = id,
                text = obj.string("text", "value", "label", "content") ?: "",
                variant = parseTextVariant(obj.string("variant", "style")),
                tone = parseTone(obj.string("tone", "color")),
                maxLines = obj.int("maxLines") ?: Int.MAX_VALUE,
                weight = weight,
                visibleIf = visibleIf,
            )

            "herobanner", "hero", "banner" -> A2uiNode.HeroBannerNode(
                id = id,
                eyebrow = obj.string("eyebrow", "kicker"),
                title = obj.string("title", "headline") ?: "",
                subtitle = obj.string("subtitle", "body", "description"),
                imageUrl = obj.string("imageUrl", "coverUrl", "url", "image"),
                shapePreset = parseShapePreset(obj.string("shapePreset", "shape")),
                tone = parseTone(obj.string("tone")),
                badges = obj.stringList("badges", "tags"),
                action = parseAction(obj["action"]),
                weight = weight,
                visibleIf = visibleIf,
            )

            "callout", "quote", "insight", "note" -> A2uiNode.CalloutNode(
                id = id,
                title = obj.string("title", "heading"),
                body = obj.string("body", "text", "content", "quote") ?: "",
                icon = parseIcon(obj.string("icon")) ?: A2uiIconToken.AUTO_AWESOME,
                tone = parseTone(obj.string("tone"), default = A2uiTone.TERTIARY),
                shapePreset = parseShapePreset(obj.string("shapePreset", "shape"), default = A2uiShapePreset.CLOVER),
                action = parseAction(obj["action"]),
                weight = weight,
                visibleIf = visibleIf,
            )

            "badge", "chip", "tag", "pill" -> A2uiNode.BadgeNode(
                id = id,
                label = obj.string("label", "text", "title") ?: "",
                icon = parseIcon(obj.string("icon")),
                tone = parseTone(obj.string("tone"), default = A2uiTone.SECONDARY),
                selected = obj.boolean("selected", "checked") ?: false,
                bindSelected = obj.string("bindSelected", "bind"),
                action = parseAction(obj["action"]),
                weight = weight,
                visibleIf = visibleIf,
            )

            "statmetric", "metric", "stat", "kpi" -> A2uiNode.StatMetricNode(
                id = id,
                value = obj.string("value", "metric") ?: "0",
                label = obj.string("label", "title") ?: "",
                unit = obj.string("unit"),
                trend = obj.string("trend", "delta"),
                progress = obj.float("progress"),
                tone = parseTone(obj.string("tone"), default = A2uiTone.PRIMARY),
                shapePreset = parseShapePreset(obj.string("shapePreset", "shape"), default = A2uiShapePreset.SUNNY),
                weight = weight,
                visibleIf = visibleIf,
            )

            "progressbar", "progress", "meter", "gauge" -> A2uiNode.ProgressBarNode(
                id = id,
                label = obj.string("label", "title"),
                value = (obj.float("value", "progress") ?: 0f).coerceIn(0f, 1f),
                displayValue = obj.string("displayValue", "text"),
                wavy = obj.boolean("wavy") ?: true,
                tone = parseTone(obj.string("tone"), default = A2uiTone.PRIMARY),
                weight = weight,
                visibleIf = visibleIf,
            )

            "image", "artwork", "cover" -> A2uiNode.ImageNode(
                id = id,
                url = obj.string("url", "imageUrl", "coverUrl", "src"),
                description = obj.string("description", "alt"),
                shapePreset = parseShapePreset(
                    obj.string("shapePreset", "shape", "variant"),
                    default = A2uiShapePreset.ROUNDED,
                ),
                sizeDp = (obj.int("size", "sizeDp") ?: when (obj.string("variant")?.lowercase()) {
                    "mediumfeature", "hero", "large" -> 96
                    "smallfeature", "thumb", "small" -> 56
                    else -> 72
                }).coerceIn(32, 240),
                weight = weight,
                visibleIf = visibleIf,
            )

            "button", "actionbutton" -> {
                val childRef = (obj["child"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                val inlineLabel = (obj["child"] as? JsonObject)?.string("text", "label")
                val directLabel = obj.string("label", "text", "title")
                if (obj["child"] is JsonObject) {
                    flattenComponent(obj["child"]!!.jsonObject, out, counter, suggestedId = "${id}_child")
                }
                A2uiNode.ButtonNode(
                    id = id,
                    label = directLabel ?: inlineLabel ?: "",
                    childId = childRef,
                    icon = parseIcon(obj.string("icon")),
                    variant = parseButtonVariant(obj.string("variant", "style")),
                    size = parseButtonSize(obj.string("size")),
                    tone = parseTone(obj.string("tone"), default = A2uiTone.PRIMARY),
                    fullWidth = obj.boolean("fullWidth") ?: false,
                    selected = obj.boolean("selected") ?: false,
                    bindSelected = obj.string("bindSelected", "bind"),
                    action = parseAction(obj["action"] ?: obj["onClick"]),
                    weight = weight,
                    visibleIf = visibleIf,
                )
            }

            "buttongroup", "segmented", "actions" -> {
                val items = obj["items"]?.asArrayOrNull()?.mapIndexedNotNull { index, elem ->
                    val itemObj = elem.asObjectOrNull() ?: return@mapIndexedNotNull null
                    val label = itemObj.string("label", "text", "title") ?: return@mapIndexedNotNull null
                    A2uiButtonGroupItemSpec(
                        key = itemObj.string("key", "id") ?: "item_$index",
                        label = label,
                        icon = parseIcon(itemObj.string("icon")),
                        selected = itemObj.boolean("selected") ?: false,
                        action = parseAction(itemObj["action"] ?: itemObj["onClick"]),
                    )
                }.orEmpty()
                A2uiNode.ButtonGroupNode(
                    id = id,
                    items = items,
                    selectedKey = obj.string("selectedKey", "selected"),
                    bindSelected = obj.string("bindSelected", "bind"),
                    weight = weight,
                    visibleIf = visibleIf,
                )
            }

            "splitbutton", "split" -> A2uiNode.SplitButtonNode(
                id = id,
                primaryLabel = obj.string("primaryLabel", "label", "title") ?: "",
                primaryIcon = parseIcon(obj.string("primaryIcon", "icon")) ?: A2uiIconToken.PLAY,
                primaryAction = parseAction(obj["primaryAction"] ?: obj["action"]),
                secondaryLabel = obj.string("secondaryLabel"),
                secondaryIcon = parseIcon(obj.string("secondaryIcon")) ?: A2uiIconToken.QUEUE,
                secondaryAction = parseAction(obj["secondaryAction"]),
                tone = parseTone(obj.string("tone"), default = A2uiTone.PRIMARY),
                weight = weight,
                visibleIf = visibleIf,
            )

            "slider", "slidercontrol", "range" -> A2uiNode.SliderNode(
                id = id,
                label = obj.string("label", "title") ?: "",
                value = obj.float("value") ?: 0.5f,
                min = obj.float("min") ?: 0f,
                max = obj.float("max") ?: 1f,
                unit = obj.string("unit"),
                bindPath = obj.string("bindPath", "bind"),
                action = parseAction(obj["action"]),
                weight = weight,
                visibleIf = visibleIf,
            )

            "switch", "switchcontrol", "toggle" -> A2uiNode.SwitchNode(
                id = id,
                label = obj.string("label", "title") ?: "",
                subtitle = obj.string("subtitle", "description"),
                checked = obj.boolean("checked", "value") ?: false,
                bindPath = obj.string("bindPath", "bind"),
                action = parseAction(obj["action"]),
                weight = weight,
                visibleIf = visibleIf,
            )

            "trackitem", "trackrow", "track", "song" -> A2uiNode.TrackItemNode(
                id = id,
                track = parseTrackSpec(obj),
                compact = obj.boolean("compact") ?: false,
                showActions = obj.boolean("showActions") ?: true,
                weight = weight,
                visibleIf = visibleIf,
            )

            "tracklist", "tracks", "playlist" -> {
                val items = obj["items"]?.asArrayOrNull()?.mapNotNull { elem ->
                    elem.asObjectOrNull()?.let(::parseTrackSpec)
                } ?: obj["tracks"]?.asArrayOrNull()?.mapNotNull { elem ->
                    elem.asObjectOrNull()?.let(::parseTrackSpec)
                }.orEmpty()
                A2uiNode.TrackListNode(
                    id = id,
                    title = obj.string("title", "label"),
                    items = items,
                    showBatchActions = obj.boolean("showBatchActions") ?: true,
                    playAllLabel = obj.string("playAllLabel"),
                    enqueueAllLabel = obj.string("enqueueAllLabel"),
                    weight = weight,
                    visibleIf = visibleIf,
                )
            }

            "eqpresetcard", "eqcard", "soundfield", "eq" -> A2uiNode.EqPresetCardNode(
                id = id,
                preset = obj.string("preset", "id", "key") ?: "flat",
                title = obj.string("title", "label") ?: obj.string("preset") ?: "EQ",
                subtitle = obj.string("subtitle", "description"),
                gains = obj.floatList("gains", "bands"),
                active = obj.boolean("active", "selected") ?: false,
                bindPreset = obj.string("bindPreset", "bind"),
                weight = weight,
                visibleIf = visibleIf,
            )

            "quickpromptrow", "suggestions", "prompts", "quickprompts" -> {
                val prompts = obj["prompts"]?.asArrayOrNull()?.mapNotNull(::parsePromptSpec)
                    ?: obj["items"]?.asArrayOrNull()?.mapNotNull(::parsePromptSpec)
                    ?: emptyList()
                A2uiNode.QuickPromptRowNode(
                    id = id,
                    prompts = prompts,
                    weight = weight,
                    visibleIf = visibleIf,
                )
            }

            else -> A2uiNode.TextNode(
                id = id,
                text = obj.string("text", "label", "title") ?: "",
                variant = A2uiTextVariant.BODY,
                tone = A2uiTone.MUTED,
                weight = weight,
                visibleIf = visibleIf,
            )
        }

        out[id] = node
        return id
    }

    private fun parsePromptSpec(elem: JsonElement): A2uiQuickPromptSpec? {
        val obj = elem.asObjectOrNull() ?: return null
        val label = obj.string("label", "title", "text") ?: return null
        val prompt = obj.string("prompt", "query") ?: label
        return A2uiQuickPromptSpec(
            label = label,
            prompt = prompt,
            icon = parseIcon(obj.string("icon")),
            scene = obj.string("scene")?.let(A2uiScene::fromWire),
            tone = parseTone(obj.string("tone")),
        )
    }

    private fun parseTrackSpec(obj: JsonObject): A2uiTrackItemSpec = A2uiTrackItemSpec(
        mediaId = obj.string("mediaId", "media_id", "trackId", "id") ?: "",
        title = obj.string("title", "name") ?: "",
        artist = obj.string("artist", "singer") ?: "",
        album = obj.string("album"),
        coverUrl = obj.string("coverUrl", "cover_url", "imageUrl"),
        durationMs = obj.long("durationMs", "duration_ms") ?: 0L,
        reason = obj.string("reason", "note", "subtitle"),
        badge = obj.string("badge", "tag"),
    )

    private fun parseAction(elem: JsonElement?): A2uiActionSpec? {
        val obj = elem?.asObjectOrNull() ?: return null
        val eventObj = obj["event"]?.asObjectOrNull() ?: obj
        val name = eventObj.string("name", "type", "action") ?: return null
        val context = eventObj["context"]?.asObjectOrNull()?.toPlainMap().orEmpty()
        val dataUpdates = obj["dataUpdates"]?.asObjectOrNull()?.toPlainMap()
            ?: eventObj["dataUpdates"]?.asObjectOrNull()?.toPlainMap()
            ?: emptyMap()
        return A2uiActionSpec(
            name = name.trim(),
            context = context,
            dataUpdates = dataUpdates,
        )
    }

    private fun parseTone(raw: String?, default: A2uiTone = A2uiTone.DEFAULT): A2uiTone =
        when (raw?.trim()?.lowercase()) {
            "muted", "subtle", "secondary_text" -> A2uiTone.MUTED
            "primary", "accent" -> A2uiTone.PRIMARY
            "secondary" -> A2uiTone.SECONDARY
            "tertiary", "warm" -> A2uiTone.TERTIARY
            "error", "danger", "warn" -> A2uiTone.ERROR
            "default", "neutral", null -> default
            else -> default
        }

    private fun parseShapeToken(raw: String?): A2uiShapeToken = when (raw?.trim()?.lowercase()) {
        "xs", "extrasmall", "extra_small" -> A2uiShapeToken.EXTRA_SMALL
        "sm", "small" -> A2uiShapeToken.SMALL
        "md", "medium" -> A2uiShapeToken.MEDIUM
        "lg", "large" -> A2uiShapeToken.LARGE
        "lg+", "largeincreased", "large_increased" -> A2uiShapeToken.LARGE_INCREASED
        "xl", "extralarge", "extra_large" -> A2uiShapeToken.EXTRA_LARGE
        "pill", "full", "circle" -> A2uiShapeToken.PILL
        else -> A2uiShapeToken.LARGE_INCREASED
    }

    private fun parseShapePreset(
        raw: String?,
        default: A2uiShapePreset = A2uiShapePreset.COOKIE,
    ): A2uiShapePreset = when (raw?.trim()?.lowercase()) {
        "rounded", "smallfeature", "mediumfeature", "square" -> A2uiShapePreset.ROUNDED
        "circle", "avatar", "pill" -> A2uiShapePreset.CIRCLE
        "cookie", "cookie9sided" -> A2uiShapePreset.COOKIE
        "clover", "clover4leaf" -> A2uiShapePreset.CLOVER
        "sunny", "star" -> A2uiShapePreset.SUNNY
        "arch" -> A2uiShapePreset.ARCH
        "softboom", "soft_boom", "boom" -> A2uiShapePreset.SOFT_BOOM
        else -> default
    }

    private fun parseTextVariant(raw: String?): A2uiTextVariant = when (raw?.trim()?.lowercase()) {
        "hero", "display", "h1" -> A2uiTextVariant.HERO
        "headline", "h2" -> A2uiTextVariant.HEADLINE
        "title", "h3", "h4" -> A2uiTextVariant.TITLE
        "subtitle", "h5", "h6" -> A2uiTextVariant.SUBTITLE
        "bodyemphasized", "body_emphasized", "strong" -> A2uiTextVariant.BODY_EMPHASIZED
        "caption", "small", "meta" -> A2uiTextVariant.CAPTION
        "label", "eyebrow" -> A2uiTextVariant.LABEL
        "timecode", "mono", "number" -> A2uiTextVariant.TIMECODE
        "quote", "blockquote" -> A2uiTextVariant.QUOTE
        else -> A2uiTextVariant.BODY
    }

    private fun parseButtonVariant(raw: String?): A2uiButtonVariant = when (raw?.trim()?.lowercase()) {
        "filled", "primary", "solid" -> A2uiButtonVariant.FILLED
        "tonal", "default", "secondary" -> A2uiButtonVariant.TONAL
        "outlined", "outline" -> A2uiButtonVariant.OUTLINED
        "text", "borderless", "ghost", "link" -> A2uiButtonVariant.TEXT
        "elevated" -> A2uiButtonVariant.ELEVATED
        else -> A2uiButtonVariant.TONAL
    }

    private fun parseButtonSize(raw: String?): A2uiButtonSize = when (raw?.trim()?.lowercase()) {
        "sm", "small", "compact" -> A2uiButtonSize.SMALL
        "lg", "large", "hero" -> A2uiButtonSize.LARGE
        else -> A2uiButtonSize.MEDIUM
    }

    private fun parseCardVariant(raw: String?): A2uiCardVariant = when (raw?.trim()?.lowercase()) {
        "elevated" -> A2uiCardVariant.ELEVATED
        "filled" -> A2uiCardVariant.FILLED
        "outlined", "outline" -> A2uiCardVariant.OUTLINED
        "hero" -> A2uiCardVariant.HERO
        "nested", "inner" -> A2uiCardVariant.NESTED
        else -> A2uiCardVariant.TONAL
    }

    private fun parseSpacing(raw: String?): A2uiSpacingScale = when (raw?.trim()?.lowercase()) {
        "none", "0" -> A2uiSpacingScale.NONE
        "xs", "tight" -> A2uiSpacingScale.XS
        "sm", "small", "compact" -> A2uiSpacingScale.SM
        "lg", "large", "relaxed" -> A2uiSpacingScale.LG
        else -> A2uiSpacingScale.MD
    }

    private fun parseAlign(raw: String?): A2uiAlign = when (raw?.trim()?.lowercase()) {
        "start", "left", "top" -> A2uiAlign.START
        "center", "middle" -> A2uiAlign.CENTER
        "end", "right", "bottom" -> A2uiAlign.END
        else -> A2uiAlign.STRETCH
    }

    private fun parseJustify(raw: String?): A2uiJustify = when (raw?.trim()?.lowercase()) {
        "center", "middle" -> A2uiJustify.CENTER
        "end", "right", "bottom" -> A2uiJustify.END
        "spacebetween", "space_between", "between" -> A2uiJustify.SPACE_BETWEEN
        "spacearound", "space_around", "around" -> A2uiJustify.SPACE_AROUND
        else -> A2uiJustify.START
    }

    private fun parseIcon(raw: String?): A2uiIconToken? = when (raw?.trim()?.lowercase()) {
        "autoawesome", "auto_awesome", "ai", "magic" -> A2uiIconToken.AUTO_AWESOME
        "play", "play_arrow" -> A2uiIconToken.PLAY
        "queue", "enqueue", "playlist_add" -> A2uiIconToken.QUEUE
        "search", "find" -> A2uiIconToken.SEARCH
        "eq", "equalizer", "sound" -> A2uiIconToken.EQUALIZER
        "music", "music_note", "song" -> A2uiIconToken.MUSIC
        "insights", "chart", "stats" -> A2uiIconToken.INSIGHTS
        "spark", "sparkles", "bolt" -> A2uiIconToken.SPARK
        "tune", "sliders" -> A2uiIconToken.TUNE
        "headphones", "headset", "listen" -> A2uiIconToken.HEADPHONES
        "heart", "favorite", "like" -> A2uiIconToken.HEART
        "shuffle" -> A2uiIconToken.SHUFFLE
        "add", "plus" -> A2uiIconToken.ADD
        "check", "done" -> A2uiIconToken.CHECK
        "chevron", "arrow", "next" -> A2uiIconToken.CHEVRON_RIGHT
        "info" -> A2uiIconToken.INFO
        "night", "moon", "lofi" -> A2uiIconToken.NIGHT
        "vocal", "mic", "voice" -> A2uiIconToken.VOCAL
        "bass" -> A2uiIconToken.BASS
        "bright", "sun" -> A2uiIconToken.BRIGHT
        else -> null
    }
}

private fun JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject
private fun JsonElement.asArrayOrNull(): JsonArray? = this as? JsonArray

private fun JsonObject.string(vararg keys: String): String? {
    for (key in keys) {
        val prim = this[key] as? JsonPrimitive ?: continue
        if (prim.isString) {
            val v = prim.content.trim()
            if (v.isNotEmpty()) return v
        } else if (prim !is JsonNull) {
            return prim.content
        }
    }
    return null
}

private fun JsonObject.boolean(vararg keys: String): Boolean? {
    for (key in keys) {
        val prim = this[key] as? JsonPrimitive ?: continue
        prim.booleanOrNull?.let { return it }
    }
    return null
}

private fun JsonObject.int(vararg keys: String): Int? {
    for (key in keys) {
        val prim = this[key] as? JsonPrimitive ?: continue
        prim.intOrNull?.let { return it }
    }
    return null
}

private fun JsonObject.long(vararg keys: String): Long? {
    for (key in keys) {
        val prim = this[key] as? JsonPrimitive ?: continue
        prim.longOrNull?.let { return it }
    }
    return null
}

private fun JsonObject.float(vararg keys: String): Float? {
    for (key in keys) {
        val prim = this[key] as? JsonPrimitive ?: continue
        prim.floatOrNull?.let { return it }
    }
    return null
}

private fun JsonObject.stringList(vararg keys: String): List<String> {
    for (key in keys) {
        val arr = this[key] as? JsonArray ?: continue
        val items = arr.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf(String::isNotEmpty) }
        if (items.isNotEmpty()) return items
    }
    return emptyList()
}

private fun JsonObject.floatList(vararg keys: String): List<Float>? {
    for (key in keys) {
        val arr = this[key] as? JsonArray ?: continue
        val items = arr.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.toFloat() }
        if (items.isNotEmpty()) return items
    }
    return null
}

private fun JsonObject.toPlainMap(): Map<String, Any?> {
    val result = LinkedHashMap<String, Any?>(size)
    forEach { (k, v) -> result[k] = v.toPlainKotlin() }
    return result
}

private fun JsonElement.toPlainKotlin(): Any? = when (this) {
    is JsonNull -> null
    is JsonPrimitive -> when {
        isString -> content
        booleanOrNull != null -> booleanOrNull
        longOrNull != null -> longOrNull
        doubleOrNull != null -> doubleOrNull
        else -> content
    }
    is JsonArray -> map { it.toPlainKotlin() }
    is JsonObject -> toPlainMap()
}
