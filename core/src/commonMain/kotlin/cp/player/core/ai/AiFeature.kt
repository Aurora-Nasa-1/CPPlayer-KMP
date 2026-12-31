package cp.player.core.ai

/** AI 功能会发送给第三方服务商的数据类别。 */
enum class AiDataKind(val label: String) {
    /** 曲名 / 歌手 / 专辑 / 歌单名等元数据 */
    METADATA("曲目元数据"),

    /** 搜索词、对话输入 */
    QUERY("搜索词"),

    /** 歌词文本 */
    LYRICS("歌词文本"),

    /** 听歌历史、播放统计 */
    HISTORY("听歌记录"),

    /** 音频文件本体（体积大、涉及版权与隐私） */
    AUDIO("音频文件"),
}

/** 功能的相对成本档位（仅供用户直觉判断，非精确计费）。 */
enum class AiCostTier(val label: String) {
    LOW("低"),
    MEDIUM("中"),
    HIGH("高"),
}

/**
 * 中心化 AI 能力注册表中的功能标识。
 *
 * 所有 AI 子功能共用同一套中心化端点/密钥/模型配置，通过各自的开关与可选独立参数按需启用。
 * [dataSent] / [costTier] / [disclosure] 用于在开启前向用户如实说明外发数据与成本。
 */
enum class AiFeatureId(
    val key: String,
    val requiresMultimodalAudio: Boolean,
    val supportsModelOverride: Boolean,
    val defaultEnabled: Boolean,
    val displayName: String,
    val dataSent: Set<AiDataKind>,
    val costTier: AiCostTier,
    val disclosure: String,
) {
    /** 多模态逐字歌词卡拉 OK 高精度对齐 */
    KARAOKE_ALIGNMENT(
        key = "karaoke_alignment",
        requiresMultimodalAudio = true,
        supportsModelOverride = true,
        defaultEnabled = false,
        displayName = "逐字歌词对齐",
        dataSent = setOf(AiDataKind.AUDIO, AiDataKind.LYRICS, AiDataKind.METADATA),
        costTier = AiCostTier.HIGH,
        disclosure = "会把整首歌的音频上传到所选服务商，单首消耗较多 token 与流量，耗时较长；时间戳精度取决于模型，可能出现漂移。",
    ),

    /** 私人 DJ 台生成式界面（A2UI） */
    A2UI_DJ_DESK(
        key = "a2ui_dj_desk",
        requiresMultimodalAudio = false,
        supportsModelOverride = false,
        defaultEnabled = true,
        displayName = "私人 DJ 台",
        dataSent = setOf(AiDataKind.METADATA, AiDataKind.HISTORY, AiDataKind.QUERY),
        costTier = AiCostTier.MEDIUM,
        disclosure = "会把你的对话输入与部分曲目 / 听歌信息发送给服务商以生成界面与推荐。",
    ),

    /** AI 语义搜索：按歌手 / 风格 / 语义检索歌单、缓存、本地、云盘与在线曲风 */
    AI_SEARCH(
        key = "ai_search",
        requiresMultimodalAudio = false,
        supportsModelOverride = true,
        defaultEnabled = true,
        displayName = "AI 搜索",
        dataSent = setOf(AiDataKind.QUERY, AiDataKind.METADATA),
        costTier = AiCostTier.LOW,
        disclosure = "每次搜索会发送搜索词；配置向量化后，曲库的曲名 / 歌手 / 专辑文本会在后台批量发送以建立索引（一次性，增量更新）。",
    ),

    /** AI 歌词翻译：为外语或无译文歌词生成逐行对齐翻译 */
    LYRICS_TRANSLATION(
        key = "lyrics_translation",
        requiresMultimodalAudio = false,
        supportsModelOverride = true,
        defaultEnabled = true,
        displayName = "歌词翻译",
        dataSent = setOf(AiDataKind.LYRICS, AiDataKind.METADATA),
        costTier = AiCostTier.LOW,
        disclosure = "会把歌词文本与曲名发送给服务商；翻译结果会缓存在本地，同一首歌不会重复消耗。",
    ),

    /** AI 队列「接着听」智能续播：根据当前队列与近期听歌脉络续接同调性曲目 */
    QUEUE_CONTINUE(
        key = "queue_continue",
        requiresMultimodalAudio = false,
        supportsModelOverride = true,
        defaultEnabled = true,
        displayName = "接着听",
        dataSent = setOf(AiDataKind.METADATA, AiDataKind.HISTORY),
        costTier = AiCostTier.LOW,
        disclosure = "会把当前队列与近期播放的曲目信息发送给服务商用于排序；失败时自动回退到本地排序。",
    ),

    /** AI 年度听歌编年史与歌词题记：基于本地聚合的脱敏年度摘要生成章节旁白、真实歌词共鸣与年度短笺 */
    ANNUAL_INSIGHTS(
        key = "annual_insights",
        requiresMultimodalAudio = false,
        supportsModelOverride = true,
        defaultEnabled = true,
        displayName = "年度声音编年史",
        dataSent = setOf(AiDataKind.METADATA, AiDataKind.HISTORY, AiDataKind.LYRICS),
        costTier = AiCostTier.LOW,
        disclosure = "仅发送聚合后的年度听歌摘要（时长、月度分布、Top 曲目/歌手）及至多 2 首代表曲目的本地歌词片段，绝不上传原始播放流水；结果按年度指纹缓存在本地，未配置或失败时自动切换为本地叙事。",
    ),

    /** 独立 AI 助手工作台：支持即时问答与多步 Agent 循环，按需加载工具与领域指南 */
    AI_ASSISTANT(
        key = "ai_assistant",
        requiresMultimodalAudio = false,
        supportsModelOverride = true,
        defaultEnabled = true,
        displayName = "AI 助手",
        dataSent = setOf(AiDataKind.QUERY, AiDataKind.METADATA, AiDataKind.LYRICS, AiDataKind.HISTORY),
        costTier = AiCostTier.MEDIUM,
        disclosure = "会把你的对话输入以及你附着或允许工具读取的曲目、歌单、歌词、听歌统计、设置快照与路由状态发送给所选服务商；修改类操作默认需你内联确认后才执行。",
    ),
    ;

    /** 面向用户的一行摘要：外发数据 + 成本档位。 */
    fun summaryLine(): String =
        "发送：${dataSent.joinToString("、") { it.label }} · 成本：${costTier.label}"
}

/**
 * 单个 AI 子功能在当前中心化配置下的就绪状态。
 */
enum class AiFeatureStatus {
    /** 总开关、功能开关与接口凭证均已就绪 */
    READY,

    /** 被全局 AI 总开关关闭 */
    DISABLED_BY_MASTER,

    /** 功能自身开关未开启 */
    DISABLED_BY_FEATURE,

    /** 缺少必要的接口地址或 API Key */
    NOT_CONFIGURED,
}
