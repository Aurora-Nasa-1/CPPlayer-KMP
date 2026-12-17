package cp.player.core.util


/** 跨平台毫秒时间戳（避免 kotlinx-datetime 运行时缺失问题）。 */
expect fun currentTimeMillis(): Long

/**
 * 本地时区下的日期时间分量。
 *
 * 刻意**不用 kotlinx-datetime 的 `LocalDateTime`** —— 那个库在本工程的运行时类路径上
 * 会解析成与编译期不匹配的版本（`kotlinx.datetime.Instant` 是 0.6.x 的类，
 * 而 0.7.x 起它被改成指向 `kotlin.time.Instant` 的 typealias，类文件根本不存在），
 * 一旦碰到就抛 `NoClassDefFoundError`。同一个坑已经让 [currentTimeMillis] 改成
 * expect/actual 了，这里沿用同一套做法。
 */
data class LocalDateTimeParts(
    val year: Int,
    val month: Int,
    val day: Int,
    val hour: Int,
    val minute: Int,
    val second: Int,
)

/**
 * 把 epoch 毫秒换算成**本地时区**的日期时间分量。
 *
 * 需要 UTC 语义时请自行换算，不要指望这个函数 —— 它跟随系统时区，
 * 而「发行年份」这类信息用本地时区与 UTC 会差一天，但不会差一年。
 */
expect fun localDateTimeOf(epochMillis: Long): LocalDateTimeParts

/**
 * 平台支持抽象（端口探测 / 文件系统 / ELF 校验 / 入口解析）。
 *
 * commonMain 声明 expect；jvmMain 提供 JVM 共享 actual（Android + Desktop 共用）。
 */
expect object PlatformSupport {
    /** 检查端口是否可用 */
    fun isPortAvailable(port: Int): Boolean

    /** 从 [startPort] 开始搜索可用端口，最多尝试 [maxAttempts] 个，找不到返回 null */
    fun findAvailablePort(startPort: Int = 3000, maxAttempts: Int = 20): Int?

    /** 模块根目录（每个平台的具体路径） */
    fun modulesDir(context: PlatformContext): String

    /** 平台默认下载目录（不存在时创建） */
    fun defaultDownloadsDir(context: PlatformContext): String

    /** 应用数据目录（存放 downloads.json 等元数据，与 [modulesDir] 同级风格） */
    fun dataDir(context: PlatformContext): String

    /**
     * 解压 zip 到目标目录（带路径穿越保护）。
     * @return true 成功
     */
    fun unzipTo(zipPath: String, destDir: String): Boolean

    /**
     * 把目录递归打包为 zip 文件（保留相对路径，空目录也进包）。
     * 目标文件已存在时覆盖；父目录不存在时自动创建。
     * @return true 成功；失败时不留半个坏包（已尽力删除半成品）
     */
    fun zipDirTo(dirPath: String, zipPath: String): Boolean

    /** 递归删除目录 */
    fun deleteRecursively(path: String): Boolean

    /** 读取文本文件 */
    fun readTextFile(path: String): String?

    /**
     * 计算文件的 SHA-256（十六进制小写）。
     * @return 哈希串；文件不存在 / 读取失败时返回 null（调用方按「校验不过」处理）
     */
    fun sha256Hex(path: String): String?

    /** 判断文件/目录是否存在 */
    fun exists(path: String): Boolean

    /** 文件大小（字节）；不存在返回 0 */
    fun fileSize(path: String): Long

    /** 文件最后修改时间戳（毫秒）；不存在返回 0 */
    fun fileLastModified(path: String): Long

    /** 确保目录存在（不存在则递归创建）；返回是否为目录 */
    fun ensureDir(path: String): Boolean

    /** 移动/重命名单个文件（优先原子 rename，失败降级普通替换） */
    fun moveFile(src: String, dest: String): Boolean

    /**
     * 复制单个文件（覆盖目标；父目录不存在时自动创建）。
     *
     * 为什么需要它而不是「[moveFile] 过去」：`stream-cache` 与下载目录**可能不在同一卷**
     * （缓存默认在 `~/.cpplayer`，下载目录在用户自定义的 D 盘），跨卷 rename 会直接失败；
     * 而缓存转下载要求「搬走」而不是「删掉」，复制 + 校验字节数才是安全顺序。
     *
     * @return true 表示复制完成**且目标字节数与源一致**（不一致按失败处理，
     *   调用方会清理半成品，绝不把一个截断文件当成下载成品）
     */
    fun copyFile(src: String, dest: String): Boolean

    /** 写文本文件（自动创建父目录）；返回是否成功 */
    fun writeTextFile(path: String, content: String): Boolean

    /** 读取二进制文件；文件不存在或读取失败返回 null */
    fun readBinaryFile(path: String): ByteArray?

    /** 写二进制文件（自动创建父目录）；返回是否成功 */
    fun writeBinaryFile(path: String, bytes: ByteArray): Boolean

    /**
     * 向文本文件**追加**一行（自动创建父目录与文件）；返回是否成功。
     *
     * ⚠️ 必须与 [writeTextFile] 分开：追加写用「读全文 + 拼接 + 全量回写」模拟时，
     * 每追加一条都要重写整个文件 ⇒ 追加 N 条是 O(N²) 的写入量。
     * 听歌记录是典型的追加型日志（一首歌一条、长期累积），那个写法会把闪存打爆。
     * 实现应当用真正的 append 模式（`File.appendText` / `FileOutputStream(append=true)`）。
     *
     * @param line 一行内容；实现负责补换行（调用方不要自己带 `\n`）。
     */
    fun appendTextFile(path: String, line: String): Boolean

    /**
     * 按平台 ABI 顺序解析模块入口文件路径。
     *
     * @param moduleDir 模块根目录
     * @param entryPoint manifest 中的 entryPoint（如 "libfoo.so"）
     * @param supportedAbis manifest 声明的 ABI 列表（可选）
     * @return 实际入口文件绝对路径（可能不存在）
     */
    fun resolveEntryPoint(moduleDir: String, entryPoint: String, supportedAbis: List<String>?): String

    /**
     * 校验 ELF 文件头魔数与架构是否匹配 [PlatformInfo.supportedAbis]。
     * @return null 表示通过；非空为错误描述（用于阻止加载/启动）
     */
    fun validateElfHeader(path: String): String?

    /** 列出目录下的子目录绝对路径（不含文件）。目录不存在时返回空列表。 */
    fun listChildDirectories(dir: String): List<String>

    /**
     * 列出目录下的**文件**绝对路径（不含子目录）。目录不存在时返回空列表。
     *
     * 与 [listChildDirectories] 成对存在：追加型日志按月分片（`plays-2026-10.jsonl`），
     * 读取时必须能枚举出到底有哪几个分片 —— 靠一个「月份索引文件」记录会与真实文件脱节
     * （用户手工删了文件、或写入失败留下半行），直接列目录才是唯一与事实一致的做法。
     */
    fun listChildFiles(dir: String): List<String>

    /** 重命名/移动目录（src → dest）。dest 必须不存在或可覆盖。 */
    fun moveDir(src: String, dest: String): Boolean

    /** 读取音频文件内嵌歌词（支持 ID3v2 USLT/SYLT, Vorbis LYRICS, MP4 ©lyr）。无内嵌或失败返回 null */
    fun readEmbeddedLyrics(path: String): String?
}