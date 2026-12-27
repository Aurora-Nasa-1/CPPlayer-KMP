package cp.player.app.i18n

/** 搜索页独有的文案。媒体类型、AI 模式、确认和重试沿用各自的既有词条。 */
internal class SearchLabels(private val english: Boolean) {
    val recent = if (english) "Recent searches" else "最近搜索"
    val genres = if (english) "Explore genres" else "按风格浏览"
    val trending = if (english) "Trending" else "热门搜索"
    val identify = if (english) "Identify a song" else "听歌识曲"
    val collapse = if (english) "Show less" else "收起"
    val clearHistory = if (english) "Clear search history" else "清空搜索历史"
    val quick = if (english) "Quick" else "快搜"
    val deep = if (english) "Deep search" else "深度找歌"
    val searching = if (english) "Searching the current source…" else "正在从当前音源查找内容"
    val failed = if (english) "Search failed" else "没有完成搜索"
    val results = if (english) "Search results" else "搜索结果"
    val localResults = if (english) "Local results" else "本地曲库搜索结果"
    val empty = if (english) "No results" else "没有找到结果"
    val retryHint = if (english) "Try a shorter query or another category." else "试试更短的关键词或切换搜索类型"
    val refine = if (english) "Rephrase your search or refine it above." else "换个说法再试，或继续追问调整条件。"
    val semantic = if (english) "Semantic match" else "语义匹配"
    val intent = if (english) "Intent" else "智能意图"
    val cached = if (english) "Cached" else "缓存"
    val tools = if (english) "Tools" else "已调用工具"
    fun count(n: Int) = if (english) "$n ${if (n == 1) "result" else "results"}" else "$n 项"
    fun searchFor(query: String) = if (english) "Search for “$query”" else "搜索「$query」"
    fun confirmClear(n: Int) = when {
        !english -> "确定清空全部 $n 条搜索记录吗？"
        n == 1 -> "Clear this search from your history?"
        else -> "Clear all $n searches from your history?"
    }
}

private val zhSearchLabels = SearchLabels(english = false)
private val enSearchLabels = SearchLabels(english = true)
internal val CpStrings.searchLabels: SearchLabels
    get() = if (this === CpStrings.en) enSearchLabels else zhSearchLabels
