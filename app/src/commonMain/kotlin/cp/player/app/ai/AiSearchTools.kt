package cp.player.app.ai

import cp.player.app.AppModel
import cp.player.app.ai.AiSearchEngine.Candidate
import cp.player.app.repository.MusicRepository
import cp.player.app.repository.SearchType
import cp.player.core.BackendResult
import cp.player.core.ai.AiConfig
import cp.player.core.ai.AiToolSpec
import cp.player.core.ai.McpHttpClient
import cp.player.core.ai.McpToolDefinition
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.StyleTag
import cp.player.core.music.TrackSummary
import cp.player.core.util.platformSynchronized
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** 单个可由微型 Agent 调用的工具接口（进程内内置工具与远端 MCP 工具共用）。 */
internal interface AgentTool {
    val spec: AiToolSpec
    suspend fun execute(args: JsonObject): String
}

/** 统一工具注册表。 */
internal class ToolRegistry {
    private val toolsByName = LinkedHashMap<String, AgentTool>()

    fun register(tool: AgentTool) {
        toolsByName[tool.spec.name] = tool
    }

    fun get(name: String): AgentTool? = toolsByName[name]

    fun specs(): List<AiToolSpec> = toolsByName.values.map { it.spec }

    fun names(): List<String> = toolsByName.keys.toList()
}

/** 单次 Agent 搜索会话的共享候选池与排除状态（并发安全）。 */
internal class AiSearchAgentWorkspace(
    val query: String,
    val playlists: List<PlaylistSummary>,
    val config: AiConfig,
    val includeOnline: Boolean,
    val initialExcludedTrackIds: Set<String> = emptySet(),
) {
    private val lock = Any()
    private val candidatesById = LinkedHashMap<String, Candidate>()
    val excludedTerms = LinkedHashSet<String>()
    val excludedArtists = LinkedHashSet<String>()
    val excludedTrackIds = LinkedHashSet<String>().apply { addAll(initialExcludedTrackIds) }
    val toolsUsed = LinkedHashSet<String>()
    val matchedStyles = LinkedHashSet<String>()
    val matchedArtists = LinkedHashSet<String>()
    val matchedKeywords = LinkedHashSet<String>()
    var finishedSelection: List<Pair<String, String>>? = null
    var finalSummary: String? = null
    var usedEmbedding: Boolean = false

    fun recordToolUsed(name: String) {
        platformSynchronized(lock) { toolsUsed += name }
    }

    fun canonicalIdOf(track: TrackSummary): String =
        track.originalMediaId?.takeIf { it.isNotBlank() } ?: track.id

    fun addTracks(
        tracks: List<TrackSummary>,
        source: AiSearchSource,
        detail: String? = null,
        extraTag: String? = null,
    ): Int {
        var added = 0
        platformSynchronized(lock) {
            for (track in tracks) {
                val id = canonicalIdOf(track)
                val existing = candidatesById[id]
                if (existing == null) {
                    val candidate = Candidate(
                        track = track,
                        source = source,
                        detail = detail,
                        extraTags = extraTag?.takeIf { it.isNotBlank() }?.let { linkedSetOf(it) } ?: LinkedHashSet(),
                    )
                    if (isExcludedLocked(candidate)) {
                        candidate.excluded = true
                    }
                    candidatesById[id] = candidate
                    added++
                } else {
                    if (extraTag != null && extraTag.isNotBlank()) existing.extraTags += extraTag
                    if (existing.detail == null && detail != null) existing.detail = detail
                    if (isExcludedLocked(existing)) existing.excluded = true
                }
            }
        }
        return added
    }

    fun addHits(hits: List<AiSearchHit>): Int {
        var added = 0
        platformSynchronized(lock) {
            for (hit in hits) {
                val id = canonicalIdOf(hit.track)
                val existing = candidatesById[id]
                if (existing == null) {
                    val candidate = Candidate(
                        track = hit.track,
                        source = hit.source,
                        detail = hit.sourceDetail,
                        extraTags = hit.matchedTags.toMutableSet(),
                        semanticSim = hit.semanticSimilarity ?: 0.0,
                        lexicalScore = hit.score,
                    )
                    candidate.matchedArtists += hit.matchedArtists
                    candidate.matchedStyles += hit.matchedStyles
                    candidate.matchedMoods += hit.matchedMoods
                    candidate.matchedKeywords += hit.matchedKeywords
                    if (isExcludedLocked(candidate)) {
                        candidate.excluded = true
                    }
                    candidatesById[id] = candidate
                    added++
                } else {
                    if (hit.score > existing.lexicalScore) existing.lexicalScore = hit.score
                    val sim = hit.semanticSimilarity ?: 0.0
                    if (sim > existing.semanticSim) existing.semanticSim = sim
                    existing.matchedTags += hit.matchedTags
                    existing.matchedArtists += hit.matchedArtists
                    existing.matchedStyles += hit.matchedStyles
                    existing.matchedMoods += hit.matchedMoods
                    existing.matchedKeywords += hit.matchedKeywords
                    if (isExcludedLocked(existing)) existing.excluded = true
                }
            }
        }
        return added
    }

    fun applyExclusions(
        artists: List<String>,
        terms: List<String>,
        trackIds: List<String>,
    ): Pair<Int, Int> {
        var newlyExcluded = 0
        var remaining = 0
        platformSynchronized(lock) {
            artists.map { it.trim() }.filter { it.isNotEmpty() }.forEach { excludedArtists += it }
            terms.map { it.trim() }.filter { it.isNotEmpty() }.forEach { excludedTerms += it }
            trackIds.map { it.trim() }.filter { it.isNotEmpty() }.forEach { excludedTrackIds += it }
            for (candidate in candidatesById.values) {
                val shouldExclude = isExcludedLocked(candidate)
                if (shouldExclude && !candidate.excluded) {
                    candidate.excluded = true
                    newlyExcluded++
                }
                if (!candidate.excluded) remaining++
            }
        }
        return newlyExcluded to remaining
    }

    fun snapshotCandidates(): List<Candidate> = platformSynchronized(lock) {
        candidatesById.values.toList()
    }

    fun candidateById(id: String): Candidate? = platformSynchronized(lock) {
        candidatesById[id]
    }

    fun candidateCount(): Int = platformSynchronized(lock) { candidatesById.size }

    fun activeCandidateCount(): Int = platformSynchronized(lock) {
        candidatesById.values.count { !it.excluded }
    }

    fun toolsUsedSnapshot(): List<String> = platformSynchronized(lock) {
        toolsUsed.toList()
    }

    fun buildIntentSnapshot(): AiSearchIntent = platformSynchronized(lock) {
        AiSearchIntent(
            artists = matchedArtists.toList(),
            styles = matchedStyles.toList(),
            keywords = matchedKeywords.toList(),
            excludeTerms = (excludedTerms + excludedArtists).toList(),
            searchKeyword = query,
            refinedQuery = query,
            fromLlm = true,
        )
    }

    private fun isExcludedLocked(candidate: Candidate): Boolean {
        val id = canonicalIdOf(candidate.track)
        if (id in excludedTrackIds) return true
        val artistLower = candidate.track.artist.lowercase()
        if (excludedArtists.any { artistLower.contains(it.lowercase()) }) return true
        if (excludedTerms.isNotEmpty()) {
            val haystack = buildString {
                append(candidate.track.name).append(' ')
                append(candidate.track.artist).append(' ')
                append(candidate.track.album.orEmpty()).append(' ')
                append(candidate.detail.orEmpty()).append(' ')
                append(candidate.extraTags.joinToString(" "))
            }.lowercase()
            if (excludedTerms.any { term -> haystack.contains(term.lowercase()) }) return true
        }
        return false
    }
}

/** 构造所有内置曲库搜索工具（进程内直接调用现有仓库与引擎）。 */
internal fun buildBuiltInSearchTools(
    workspace: AiSearchAgentWorkspace,
    musicRepo: MusicRepository = AppModel.musicRepository,
    searchEngine: AiSearchEngine = AiSearchEngine.shared,
): List<AgentTool> {
    var cachedStyleTags: List<StyleTag>? = null

    fun strArg(args: JsonObject, key: String): String =
        args[key]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

    fun intArg(args: JsonObject, key: String, default: Int, min: Int, max: Int): Int =
        (args[key]?.jsonPrimitive?.intOrNull ?: default).coerceIn(min, max)

    fun strListArg(args: JsonObject, key: String): List<String> = when (val el = args[key]) {
        is JsonArray -> el.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
        is JsonPrimitive -> el.contentOrNull?.trim()?.takeIf(String::isNotEmpty)?.let(::listOf).orEmpty()
        else -> emptyList()
    }

    fun compactTracksJson(tracks: List<TrackSummary>, sourceLabel: String, limit: Int = 12): JsonArray =
        buildJsonArray {
            tracks.take(limit).forEach { t ->
                val id = workspace.canonicalIdOf(t)
                add(buildJsonObject {
                    put("mediaId", id)
                    put("name", t.name)
                    put("artist", t.artist)
                    t.album?.takeIf { it.isNotBlank() }?.let { put("album", it) }
                    put("source", sourceLabel)
                })
            }
        }

    val searchLibraryTool = object : AgentTool {
        override val spec = AiToolSpec(
            name = "search_library",
            description = "检索用户的个人曲库（歌单、本地音频、缓存、云盘）及向量语义索引。适合先查用户自己拥有的歌。",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("query", buildJsonObject {
                        put("type", "string")
                        put("description", "找歌关键词或描述（如“深夜安静华语民谣”）")
                    })
                    put("limit", buildJsonObject {
                        put("type", "integer")
                        put("description", "返回条数上限（1..20，默认 12）")
                    })
                })
                put("required", buildJsonArray { add(JsonPrimitive("query")) })
            },
        )

        override suspend fun execute(args: JsonObject): String {
            val q = strArg(args, "query").ifEmpty { workspace.query }
            val limit = intArg(args, "limit", default = 12, min = 1, max = 20)
            val result = searchEngine.search(
                query = q,
                playlists = workspace.playlists,
                config = workspace.config,
                includeOnline = false,
            )
            if (result.usedEmbedding) workspace.usedEmbedding = true
            workspace.addHits(result.hits.take(limit))
            val out = buildJsonObject {
                put("query", q)
                put("usedEmbedding", result.usedEmbedding)
                put("count", result.hits.take(limit).size)
                put("tracks", buildJsonArray {
                    result.hits.take(limit).forEach { hit ->
                        add(buildJsonObject {
                            put("mediaId", workspace.canonicalIdOf(hit.track))
                            put("name", hit.track.name)
                            put("artist", hit.track.artist)
                            hit.track.album?.takeIf { it.isNotBlank() }?.let { put("album", it) }
                            put("source", hit.source.name)
                        })
                    }
                })
            }
            return out.toString()
        }
    }

    val searchOnlineTool = object : AgentTool {
        override val spec = AiToolSpec(
            name = "search_online",
            description = "在当前在线音源中搜索单曲/歌手/专辑/歌单。适合多组关键词并发召回或把外部线索回填为可播放曲目。",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("keyword", buildJsonObject {
                        put("type", "string")
                        put("description", "简洁搜索词（不要含“不要/排除”等否定词）")
                    })
                    put("type", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray {
                            add(JsonPrimitive("SONG"))
                            add(JsonPrimitive("ARTIST"))
                            add(JsonPrimitive("ALBUM"))
                            add(JsonPrimitive("PLAYLIST"))
                        })
                        put("description", "搜索类型，默认 SONG")
                    })
                    put("limit", buildJsonObject {
                        put("type", "integer")
                        put("description", "返回数量上限（1..20，默认 12）")
                    })
                })
                put("required", buildJsonArray { add(JsonPrimitive("keyword")) })
            },
        )

        override suspend fun execute(args: JsonObject): String {
            if (!workspace.includeOnline) {
                return buildJsonObject { put("error", "用户已关闭在线曲库检索，请改用 search_library") }.toString()
            }
            val keyword = strArg(args, "keyword")
            if (keyword.isEmpty()) return buildJsonObject { put("error", "keyword 不能为空") }.toString()
            val limit = intArg(args, "limit", default = 12, min = 1, max = 20)
            val typeStr = strArg(args, "type").uppercase().ifEmpty { "SONG" }
            val searchType = when (typeStr) {
                "ARTIST" -> SearchType.ARTIST
                "ALBUM" -> SearchType.ALBUM
                "PLAYLIST" -> SearchType.PLAYLIST
                else -> SearchType.SONG
            }
            val res = runCatching {
                (musicRepo.search(keyword, searchType, limit, 0) as? BackendResult.Success)?.data
            }.getOrNull() ?: return buildJsonObject {
                put("keyword", keyword)
                put("error", "在线搜索失败或无结果")
            }.toString()

            return when (searchType) {
                SearchType.ARTIST -> buildJsonObject {
                    put("type", "ARTIST")
                    put("artists", buildJsonArray {
                        res.artists.take(limit).forEach { a ->
                            workspace.matchedArtists += a.name
                            add(buildJsonObject {
                                put("artistId", a.id)
                                put("name", a.name)
                            })
                        }
                    })
                }.toString()
                SearchType.ALBUM -> buildJsonObject {
                    put("type", "ALBUM")
                    put("albums", buildJsonArray {
                        res.albums.take(limit).forEach { alb ->
                            add(buildJsonObject {
                                put("albumId", alb.id)
                                put("name", alb.name)
                                put("artist", alb.artistName.orEmpty())
                            })
                        }
                    })
                }.toString()
                SearchType.PLAYLIST -> buildJsonObject {
                    put("type", "PLAYLIST")
                    put("playlists", buildJsonArray {
                        res.playlists.take(limit).forEach { pl ->
                            add(buildJsonObject {
                                put("playlistId", pl.resourceId)
                                put("name", pl.name)
                                put("trackCount", pl.trackCount)
                            })
                        }
                    })
                }.toString()
                else -> {
                    val songs = res.songs.take(limit)
                    workspace.matchedKeywords += keyword
                    workspace.addTracks(songs, AiSearchSource.ONLINE, detail = "关键词:$keyword")
                    buildJsonObject {
                        put("type", "SONG")
                        put("keyword", keyword)
                        put("count", songs.size)
                        put("tracks", compactTracksJson(songs, "ONLINE", limit))
                    }.toString()
                }
            }
        }
    }

    val getArtistTopSongsTool = object : AgentTool {
        override val spec = AiToolSpec(
            name = "get_artist_top_songs",
            description = "根据 artistId 获取该歌手的热门代表作（需先从 search_online(type=ARTIST) 拿到 artistId）。",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("artistId", buildJsonObject { put("type", "string") })
                    put("limit", buildJsonObject { put("type", "integer") })
                })
                put("required", buildJsonArray { add(JsonPrimitive("artistId")) })
            },
        )

        override suspend fun execute(args: JsonObject): String {
            if (!workspace.includeOnline) {
                return buildJsonObject { put("error", "在线检索已关闭") }.toString()
            }
            val artistId = strArg(args, "artistId")
            val limit = intArg(args, "limit", default = 12, min = 1, max = 20)
            val tracks = runCatching {
                (musicRepo.getArtistTopSongs(artistId) as? BackendResult.Success)?.data
            }.getOrNull().orEmpty().take(limit)
            workspace.addTracks(tracks, AiSearchSource.ONLINE, detail = "歌手热门")
            return buildJsonObject {
                put("artistId", artistId)
                put("count", tracks.size)
                put("tracks", compactTracksJson(tracks, "ONLINE", limit))
            }.toString()
        }
    }

    val getAlbumDetailTool = object : AgentTool {
        override val spec = AiToolSpec(
            name = "get_album_detail",
            description = "根据 albumId 获取专辑/OST 内的曲目列表（需先从 search_online(type=ALBUM) 获取 albumId）。",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("albumId", buildJsonObject { put("type", "string") })
                    put("limit", buildJsonObject { put("type", "integer") })
                })
                put("required", buildJsonArray { add(JsonPrimitive("albumId")) })
            },
        )

        override suspend fun execute(args: JsonObject): String {
            if (!workspace.includeOnline) {
                return buildJsonObject { put("error", "在线检索已关闭") }.toString()
            }
            val albumId = strArg(args, "albumId")
            val limit = intArg(args, "limit", default = 15, min = 1, max = 25)
            val detail = runCatching {
                (musicRepo.getAlbumDetail(albumId) as? BackendResult.Success)?.data
            }.getOrNull() ?: return buildJsonObject { put("error", "专辑详情获取失败") }.toString()
            val tracks = detail.tracks.take(limit)
            workspace.addTracks(tracks, AiSearchSource.ONLINE, detail = detail.name)
            return buildJsonObject {
                put("album", detail.name)
                put("artist", detail.artistName.orEmpty())
                put("count", tracks.size)
                put("tracks", compactTracksJson(tracks, "ONLINE", limit))
            }.toString()
        }
    }

    val getSimilarSongsTool = object : AgentTool {
        override val spec = AiToolSpec(
            name = "get_similar_songs",
            description = "根据已知曲目的 mediaId 获取在线相似歌曲推荐，适合“类似某首歌”的延展检索。",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("mediaId", buildJsonObject { put("type", "string") })
                })
                put("required", buildJsonArray { add(JsonPrimitive("mediaId")) })
            },
        )

        override suspend fun execute(args: JsonObject): String {
            if (!workspace.includeOnline) {
                return buildJsonObject { put("error", "在线检索已关闭") }.toString()
            }
            val seedId = strArg(args, "mediaId")
            val tracks = runCatching {
                (musicRepo.getSimilarSongs(seedId) as? BackendResult.Success)?.data
            }.getOrNull().orEmpty().take(15)
            workspace.addTracks(tracks, AiSearchSource.ONLINE, detail = "相似曲目")
            return buildJsonObject {
                put("seedMediaId", seedId)
                put("count", tracks.size)
                put("tracks", compactTracksJson(tracks, "ONLINE", 15))
            }.toString()
        }
    }

    val getStyleTracksTool = object : AgentTool {
        override val spec = AiToolSpec(
            name = "get_style_tracks",
            description = "按曲风/流派名称（如 民谣、City Pop、爵士、摇滚、轻音乐）拉取在线曲风标签下的曲目。",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("style", buildJsonObject { put("type", "string") })
                    put("limit", buildJsonObject { put("type", "integer") })
                })
                put("required", buildJsonArray { add(JsonPrimitive("style")) })
            },
        )

        override suspend fun execute(args: JsonObject): String {
            if (!workspace.includeOnline) {
                return buildJsonObject { put("error", "在线检索已关闭") }.toString()
            }
            val styleName = strArg(args, "style")
            val limit = intArg(args, "limit", default = 12, min = 1, max = 20)
            val tags = cachedStyleTags ?: runCatching {
                (musicRepo.getStyleTags() as? BackendResult.Success)?.data
            }.getOrNull().orEmpty().also { cachedStyleTags = it }
            val matched = tags.firstOrNull {
                it.name.equals(styleName, ignoreCase = true) ||
                    it.englishName?.equals(styleName, ignoreCase = true) == true
            } ?: tags.firstOrNull {
                it.name.contains(styleName, ignoreCase = true) ||
                    it.englishName?.contains(styleName, ignoreCase = true) == true
            }
            if (matched == null) {
                return buildJsonObject {
                    put("style", styleName)
                    put("error", "未匹配到曲风标签")
                    put("availableSamples", buildJsonArray { tags.take(15).forEach { add(JsonPrimitive(it.name)) } })
                }.toString()
            }
            val page = runCatching {
                (musicRepo.getStyleTracks(matched.id, limit, null) as? BackendResult.Success)?.data
            }.getOrNull()
            val tracks = page?.tracks.orEmpty().take(limit)
            workspace.matchedStyles += matched.name
            workspace.addTracks(tracks, AiSearchSource.STYLE, detail = matched.name, extraTag = matched.name)
            return buildJsonObject {
                put("style", matched.name)
                put("count", tracks.size)
                put("tracks", compactTracksJson(tracks, "STYLE", limit))
            }.toString()
        }
    }

    val excludeCandidatesTool = object : AgentTool {
        override val spec = AiToolSpec(
            name = "exclude_candidates",
            description = "从当前候选池中硬性排除指定歌手、关键词（如 live、翻唱、纯音乐、说唱）或特定 mediaId。建议在第 1~2 步与检索并行或紧随检索后调用，不要留到最后一步单独调用。",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("artists", buildJsonObject {
                        put("type", "array")
                        put("items", buildJsonObject { put("type", "string") })
                    })
                    put("terms", buildJsonObject {
                        put("type", "array")
                        put("items", buildJsonObject { put("type", "string") })
                    })
                    put("trackIds", buildJsonObject {
                        put("type", "array")
                        put("items", buildJsonObject { put("type", "string") })
                    })
                })
            },
        )

        override suspend fun execute(args: JsonObject): String {
            val artists = strListArg(args, "artists")
            val terms = strListArg(args, "terms")
            val trackIds = strListArg(args, "trackIds")
            val (excludedCount, remaining) = workspace.applyExclusions(artists, terms, trackIds)
            return buildJsonObject {
                put("newlyExcluded", excludedCount)
                put("remainingCandidates", remaining)
            }.toString()
        }
    }

    val finishSearchTool = object : AgentTool {
        override val spec = AiToolSpec(
            name = "finish_search",
            description = "结束检索并提交最终推荐结果（通常 8~24 首）与面向用户的简短中文说明。收集够高质量候选或到达最后一步时必须调用；mediaId 必须严格来自之前工具返回过的候选池，禁止编造。",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("summary", buildJsonObject {
                        put("type", "string")
                        put("description", "一句简短说明：做了哪些筛选、排除了什么，或外部线索未收录提示")
                    })
                    put("picks", buildJsonObject {
                        put("type", "array")
                        put("items", buildJsonObject {
                            put("type", "object")
                            put("properties", buildJsonObject {
                                put("mediaId", buildJsonObject { put("type", "string") })
                                put("reason", buildJsonObject { put("type", "string") })
                            })
                            put("required", buildJsonArray { add(JsonPrimitive("mediaId")) })
                        })
                    })
                })
                put("required", buildJsonArray {
                    add(JsonPrimitive("summary"))
                    add(JsonPrimitive("picks"))
                })
            },
        )

        override suspend fun execute(args: JsonObject): String {
            val summary = strArg(args, "summary")
            val rawPicks = args["picks"]?.jsonArray.orEmpty()
            val valid = ArrayList<Pair<String, String>>()
            val seen = HashSet<String>()
            for (el in rawPicks) {
                val obj = el as? JsonObject ?: continue
                val id = obj["mediaId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (id.isEmpty() || id in seen) continue
                val candidate = workspace.candidateById(id)
                if (candidate == null || candidate.excluded) continue
                val reason = obj["reason"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                seen += id
                valid += id to reason
            }
            workspace.finalSummary = summary.ifBlank { null }
            workspace.finishedSelection = valid
            return buildJsonObject {
                put("accepted", valid.size)
                put("summary", summary)
            }.toString()
        }
    }

    return listOf(
        searchLibraryTool,
        searchOnlineTool,
        getArtistTopSongsTool,
        getAlbumDetailTool,
        getSimilarSongsTool,
        getStyleTracksTool,
        excludeCandidatesTool,
        finishSearchTool,
    )
}

/** 将远端 MCP 工具适配为统一的 [AgentTool]。 */
internal class McpRemoteTool(
    private val client: McpHttpClient,
    private val def: McpToolDefinition,
    prefix: String = "mcp_",
) : AgentTool {
    override val spec: AiToolSpec = def.toAiToolSpec(prefix)

    override suspend fun execute(args: JsonObject): String {
        val result = client.callTool(def.name, args).getOrElse { err ->
            return buildJsonObject {
                put("error", err.message ?: "MCP 工具调用失败")
            }.toString()
        }
        val text = result.content.take(3_500)
        return if (result.isError) {
            buildJsonObject { put("error", text) }.toString()
        } else {
            text
        }
    }
}
