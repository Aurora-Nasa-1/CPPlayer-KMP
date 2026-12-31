package cp.player.app.ai.assistant.tools

import cp.player.app.presentation.navigation.AppNavigator
import cp.player.core.ai.AgentToolOutput
import cp.player.core.ai.AiToolSpec
import cp.player.core.ai.RichAgentTool
import cp.player.core.ai.ToolCategory
import cp.player.core.ai.ToolRiskLevel
import cp.player.core.music.TrackSummary
import cp.player.core.util.platformSynchronized
import kotlinx.serialization.json.*

/** 工具包共享上下文与极简 Schema/参数 DSL（大幅降低各工具文件样板代码）。 */
internal class AssistantToolContext(
    val navigatorProvider: () -> AppNavigator?,
    val currentRouteSummaryProvider: () -> String,
    val verifiedTrackIds: MutableSet<String>,
    val verifiedPlaylistIds: MutableSet<String>,
    val loadCapabilities: (packs: List<String>, includeGuide: Boolean) -> List<String>,
    val loadedPacksProvider: () -> Set<String>,
    val allPackIdsProvider: () -> List<String>,
    val availableToolsOfPack: (packId: String) -> List<String>,
    val updateProfile: (action: String, category: String, value: String) -> String = { _, _, _ -> "未绑定" },
    val loadCapabilitiesAsync: (suspend (packs: List<String>, includeGuide: Boolean) -> List<String>)? = null,
) {
    private val lock = Any()
    fun registerTracks(tracks: Collection<TrackSummary>) {
        val ids = tracks.map(::canonicalIdOf).filter(String::isNotBlank)
        platformSynchronized(lock) { verifiedTrackIds.addAll(ids) }
    }
    fun registerTrackIds(ids: Collection<String>) = platformSynchronized(lock) { verifiedTrackIds.addAll(ids.filter(String::isNotBlank)) }
    fun registerPlaylistIds(ids: Collection<String>) = platformSynchronized(lock) { verifiedPlaylistIds.addAll(ids.filter(String::isNotBlank)) }
    fun canonicalIdOf(track: TrackSummary): String = track.originalMediaId?.takeIf(String::isNotBlank) ?: track.id
}

internal fun assistantTool(
    name: String,
    description: String,
    parameters: JsonObject,
    category: ToolCategory,
    riskLevel: ToolRiskLevel,
    displayLabel: String,
    approvalDescriber: ((JsonObject) -> String)? = null,
    executor: suspend (JsonObject) -> AgentToolOutput,
): RichAgentTool = object : RichAgentTool {
    override val spec = AiToolSpec(name, description, parameters)
    override val category = category
    override val riskLevel = riskLevel
    override val displayLabel = displayLabel
    override fun describeApproval(args: JsonObject): String = approvalDescriber?.invoke(args) ?: super.describeApproval(args)
    override suspend fun execute(args: JsonObject): AgentToolOutput = executor(args)
}

internal fun JsonObjectBuilder.strProp(key: String, desc: String? = null) = putJsonObject(key) { put("type", "string"); desc?.let { put("description", it) } }
internal fun JsonObjectBuilder.intProp(key: String, desc: String? = null) = putJsonObject(key) { put("type", "integer"); desc?.let { put("description", it) } }
internal fun JsonObjectBuilder.numProp(key: String, desc: String? = null) = putJsonObject(key) { put("type", "number"); desc?.let { put("description", it) } }
internal fun JsonObjectBuilder.boolProp(key: String, desc: String? = null) = putJsonObject(key) { put("type", "boolean"); desc?.let { put("description", it) } }
internal fun JsonObjectBuilder.enumProp(key: String, vararg values: String, desc: String? = null) = putJsonObject(key) {
    put("type", "string"); putJsonArray("enum") { values.forEach { add(it) } }; desc?.let { put("description", it) }
}
internal fun JsonObjectBuilder.strArrProp(key: String, desc: String? = null) = putJsonObject(key) {
    put("type", "array"); putJsonObject("items") { put("type", "string") }; desc?.let { put("description", it) }
}
internal fun JsonObjectBuilder.numArrProp(key: String, desc: String? = null) = putJsonObject(key) {
    put("type", "array"); putJsonObject("items") { put("type", "number") }; desc?.let { put("description", it) }
}

internal fun JsonObject.str(key: String): String = this[key]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
internal fun JsonObject.strOrNull(key: String): String? = str(key).takeIf(String::isNotEmpty)
internal fun JsonObject.int(key: String, def: Int, min: Int = Int.MIN_VALUE, max: Int = Int.MAX_VALUE): Int =
    (this[key]?.jsonPrimitive?.intOrNull ?: def).coerceIn(min, max)
internal fun JsonObject.long(key: String, def: Long): Long = this[key]?.jsonPrimitive?.longOrNull ?: def
internal fun JsonObject.float(key: String, def: Float, min: Float = -Float.MAX_VALUE, max: Float = Float.MAX_VALUE): Float =
    (this[key]?.jsonPrimitive?.floatOrNull ?: this[key]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: def).coerceIn(min, max)
internal fun JsonObject.bool(key: String, def: Boolean = false): Boolean = this[key]?.jsonPrimitive?.booleanOrNull ?: def
internal fun JsonObject.strList(key: String): List<String> = when (val el = this[key]) {
    is JsonArray -> el.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
    is JsonPrimitive -> el.contentOrNull?.trim()?.takeIf(String::isNotEmpty)?.let(::listOf).orEmpty()
    else -> emptyList()
}
internal fun JsonObject.floatList(key: String): List<Float> =
    (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.let { p -> p.floatOrNull ?: p.doubleOrNull?.toFloat() } }.orEmpty()

internal fun okJson(summary: String, block: JsonObjectBuilder.() -> Unit) = AgentToolOutput(buildJsonObject(block).toString(), summary = summary)
internal fun errJson(message: String) = AgentToolOutput(buildJsonObject { put("error", message) }.toString(), isError = true, summary = message.take(60))

internal fun tracksToJsonArray(ctx: AssistantToolContext, tracks: List<TrackSummary>, limit: Int = 15): JsonArray =
    buildJsonArray {
        tracks.take(limit).forEach { t ->
            add(buildJsonObject {
                put("mediaId", ctx.canonicalIdOf(t)); put("name", t.name); put("artist", t.artist)
                t.album?.takeIf(String::isNotBlank)?.let { put("album", it) }
                if (t.durationMs > 0) put("durationMs", t.durationMs)
            })
        }
    }
