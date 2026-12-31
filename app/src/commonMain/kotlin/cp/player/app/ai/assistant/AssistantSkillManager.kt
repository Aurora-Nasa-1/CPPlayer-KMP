package cp.player.app.ai.assistant

import cp.player.core.MusicBackend
import cp.player.core.ai.AiUsageTracker
import cp.player.core.ai.AssistantFileBackend
import cp.player.core.util.PlatformSupport

/** 单个 `SKILL.md` 技能清单元数据（首屏只进 1 行轻索引，正文按需懒加载）。 */
data class AssistantSkillManifest(
    val id: String,
    val name: String,
    val description: String,
    val dirPath: String,
    val skillFilePath: String,
    val requiredPacks: List<String> = emptyList(),
    val estimatedIndexTokens: Long = 0L,
    val estimatedBodyTokens: Long = 0L,
)

/**
 * AI 助手本地 SKILL 管理器（兼容标准 `SKILL.md` YAML frontmatter 格式）。
 *
 * 目录约定：`${PlatformSupport.dataDir}/ai-assistant/skills/<skill-id>/SKILL.md`
 * 附带资源：`references/`、`scripts/`（按需通过 `read_skill_resource` 读取，防止路径穿越）。
 */
internal class AssistantSkillManager(
    private val skillsRootProvider: () -> String? = {
        runCatching { "${PlatformSupport.dataDir(MusicBackend.instance.platformContext)}/ai-assistant/skills" }.getOrNull()
    },
) {
    fun skillsRootDir(): String? = skillsRootProvider()

    /** 扫描所有可用技能的轻清单（只解析 frontmatter，不常驻正文）。 */
    fun listSkills(): List<AssistantSkillManifest> {
        val root = skillsRootProvider() ?: return emptyList()
        if (!PlatformSupport.exists(root)) return emptyList()
        return PlatformSupport.listChildDirectories(root)
            .sorted()
            .mapNotNull { dir ->
                val skillFile = "$dir/SKILL.md"
                if (!PlatformSupport.exists(skillFile)) return@mapNotNull null
                val raw = runCatching { PlatformSupport.readTextFile(skillFile) }.getOrNull() ?: return@mapNotNull null
                val id = dir.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
                    .ifBlank { return@mapNotNull null }
                val (meta, body) = parseFrontmatter(raw)
                val name = meta["name"]?.ifBlank { null } ?: id
                val desc = meta["description"]?.ifBlank { null } ?: body.lineSequence().firstOrNull { it.isNotBlank() }?.take(80).orEmpty()
                val reqPacks = meta["requiredPacks"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                AssistantSkillManifest(
                    id = id,
                    name = name,
                    description = desc.take(120),
                    dirPath = dir,
                    skillFilePath = skillFile,
                    requiredPacks = reqPacks,
                    estimatedIndexTokens = AiUsageTracker.estimateTokens(id, desc),
                    estimatedBodyTokens = AiUsageTracker.estimateTokens(body),
                )
            }
    }

    /** 读取指定技能的完整正文（去掉 frontmatter，限长保护）。 */
    fun loadSkillBody(idOrName: String): Pair<AssistantSkillManifest, String>? {
        val q = idOrName.trim().lowercase()
        val manifest = listSkills().firstOrNull {
            it.id.lowercase() == q || it.name.lowercase() == q
        } ?: return null
        val raw = runCatching { PlatformSupport.readTextFile(manifest.skillFilePath) }.getOrNull() ?: return null
        val (_, body) = parseFrontmatter(raw)
        val extraFiles = AssistantFileBackend.walkFiles(manifest.dirPath, maxDepth = 3, maxFiles = 24)
            .filter { !it.isDirectory && it.relativePath != "SKILL.md" }
            .map { it.relativePath }
        val full = buildString {
            appendLine("# Skill: ${manifest.name} (${manifest.id})")
            appendLine(body.trim().take(12_000))
            if (extraFiles.isNotEmpty()) {
                appendLine()
                appendLine("附带文件（可用 read_skill_resource 按需读取）：${extraFiles.joinToString(", ")}")
            }
        }.trimEnd()
        return manifest to full
    }

    /** 安全读取技能目录下的附带资源（防 `../` 越界）。 */
    fun readSkillResource(idOrName: String, relPath: String): Result<String> = runCatching {
        val q = idOrName.trim().lowercase()
        val manifest = listSkills().firstOrNull {
            it.id.lowercase() == q || it.name.lowercase() == q
        } ?: error("未找到技能：$idOrName")
        val target = "${manifest.dirPath}/${relPath.trim().trimStart('/', '\\')}"
        require(AssistantFileBackend.isPathWithin(target, manifest.dirPath)) {
            "禁止读取技能目录之外的路径：$relPath"
        }
        AssistantFileBackend.readText(target, maxBytes = 64 * 1024).getOrThrow()
    }

    /** 导入一个外部 SKILL 目录（必须包含 `SKILL.md`）。 */
    fun importSkillDirectory(sourceDir: String): Result<AssistantSkillManifest> = runCatching {
        val root = skillsRootProvider() ?: error("当前平台无法访问应用数据目录")
        val srcFile = "$sourceDir/SKILL.md"
        require(AssistantFileBackend.exists(srcFile)) { "所选目录下未找到 SKILL.md" }
        val content = AssistantFileBackend.readText(srcFile, maxBytes = 128 * 1024).getOrThrow()
        val (meta, _) = parseFrontmatter(content)
        val folderName = sourceDir.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
        val safeId = (meta["name"]?.takeIf { it.isNotBlank() } ?: folderName)
            .lowercase()
            .replace(Regex("[^a-z0-9_-]"), "-")
            .trim('-')
            .ifBlank { "custom-skill" }
            .take(40)
        val destDir = "$root/$safeId"
        PlatformSupport.ensureDir(destDir)
        PlatformSupport.writeTextFile("$destDir/SKILL.md", content)
        // 复制轻量文本附带文件
        AssistantFileBackend.walkFiles(sourceDir, maxDepth = 3, maxFiles = 30)
            .filter { !it.isDirectory && it.relativePath != "SKILL.md" && it.sizeBytes <= 128 * 1024 }
            .forEach { entry ->
                AssistantFileBackend.readText(entry.path, maxBytes = 128 * 1024).getOrNull()?.let { text ->
                    AssistantFileBackend.writeText("$destDir/${entry.relativePath}", text)
                }
            }
        listSkills().firstOrNull { it.id == safeId } ?: error("技能导入后校验失败")
    }

    fun deleteSkill(id: String): Boolean {
        val root = skillsRootProvider() ?: return false
        val target = "$root/${id.replace(Regex("[^a-zA-Z0-9_-]"), "")}"
        if (!AssistantFileBackend.isPathWithin(target, root)) return false
        return PlatformSupport.deleteRecursively(target)
    }

    private fun parseFrontmatter(raw: String): Pair<Map<String, String>, String> {
        val normalized = raw.replace("\r\n", "\n")
        if (!normalized.startsWith("---\n")) return emptyMap<String, String>() to normalized
        val endIdx = normalized.indexOf("\n---", startIndex = 4)
        if (endIdx < 0) return emptyMap<String, String>() to normalized
        val header = normalized.substring(4, endIdx)
        val body = normalized.substring(endIdx + 4).trimStart('\n')
        val map = LinkedHashMap<String, String>()
        header.lineSequence().forEach { line ->
            val idx = line.indexOf(':')
            if (idx <= 0) return@forEach
            val key = line.substring(0, idx).trim()
            val value = line.substring(idx + 1).trim().trim('"', '\'')
            if (key.isNotEmpty()) map[key] = value
        }
        return map to body
    }
}
