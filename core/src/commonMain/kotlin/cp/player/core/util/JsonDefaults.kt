package cp.player.core.util

import kotlinx.serialization.json.Json

/**
 * 通用 JSON 编解码配置：忽略未知字段。
 *
 * 解析来自外部（服务端 / 模块 / 磁盘旧版本文件）的 JSON 时，多出来的字段不应让整次解析失败，
 * 也不该逼着每个模型加 `@JsonIgnoreUnknownKeys`。需要更严格或更宽松（`isLenient`、`prettyPrint`、
 * `encodeDefaults`）的场合在调用点自己 `Json { ... }`，不要往这里堆开关。
 */
val defaultJson: Json = Json { ignoreUnknownKeys = true }
