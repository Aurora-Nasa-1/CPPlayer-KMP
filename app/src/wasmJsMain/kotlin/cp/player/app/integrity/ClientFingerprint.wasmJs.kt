package cp.player.app.integrity

/** Wasm 网页客户端没有本地安装产物，不参与本地客户端完整性强制校验。 */
actual fun computeLocalClientSha256(): String? = null
