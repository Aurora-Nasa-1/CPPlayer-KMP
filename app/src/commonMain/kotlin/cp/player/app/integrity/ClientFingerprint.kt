package cp.player.app.integrity

/**
 * 计算当前运行客户端自身代码产物的 SHA-256（64 位小写十六进制）。
 *
 * 这是「本地客户端哈希」的平台实现，必须与发布流程在 GitHub Release 资产
 * `app-integrity.json` 里记录的值使用**同一套算法**（桌面端可直接运行构建产物
 * `--print-client-sha256` 生成该值）：
 *
 * - **桌面 JVM 打包产物（jpackage / deb / tar.gz / dmg）**：对应用镜像 `app/` 目录下全部
 *   文件按相对路径排序后做整体摘要（包含 jar、原生库、配置与资源）；任何文件缺失/被替换都会变。
 * - **Windows 原生镜像（Velopack）**：对可执行文件所在目录下全部文件按相对路径排序后做整体摘要。
 * - **Android**：对当前已安装 APK（`applicationInfo.sourceDir`）字节做 SHA-256。
 * - **Wasm / 未知环境**：返回 null（不参与本地完整性强制校验）。
 *
 * 返回 null 表示当前平台无法计算（调用方按「无法校验」处理，不得当作校验通过）。
 */
expect fun computeLocalClientSha256(): String?
