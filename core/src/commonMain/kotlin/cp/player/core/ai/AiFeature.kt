package cp.player.core.ai

/**
 * 中心化 AI 能力注册表中的功能标识。
 *
 * 所有 AI 子功能共用同一套中心化端点/密钥/模型配置，通过各自的开关与可选独立参数按需启用。
 */
enum class AiFeatureId(
    val key: String,
    val requiresMultimodalAudio: Boolean,
    val supportsModelOverride: Boolean,
    val defaultEnabled: Boolean,
) {
    /** 多模态逐字歌词卡拉 OK 高精度对齐 */
    KARAOKE_ALIGNMENT(
        key = "karaoke_alignment",
        requiresMultimodalAudio = true,
        supportsModelOverride = true,
        defaultEnabled = false,
    ),

    /** 私人 DJ 台生成式界面（A2UI） */
    A2UI_DJ_DESK(
        key = "a2ui_dj_desk",
        requiresMultimodalAudio = false,
        supportsModelOverride = false,
        defaultEnabled = true,
    ),

    /** AI 语义搜索：按歌手 / 风格 / 语义检索歌单、缓存、本地、云盘与在线曲风 */
    AI_SEARCH(
        key = "ai_search",
        requiresMultimodalAudio = false,
        supportsModelOverride = true,
        defaultEnabled = true,
    ),

    /** AI 歌词翻译：为外语或无译文歌词生成逐行对齐翻译 */
    LYRICS_TRANSLATION(
        key = "lyrics_translation",
        requiresMultimodalAudio = false,
        supportsModelOverride = true,
        defaultEnabled = true,
    ),

    /** AI 队列「接着听」智能续播：根据当前队列与近期听歌脉络续接同调性曲目 */
    QUEUE_CONTINUE(
        key = "queue_continue",
        requiresMultimodalAudio = false,
        supportsModelOverride = true,
        defaultEnabled = true,
    ),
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
