package dev.mineport.launcher.mod

import dev.mineport.launcher.download.FileDownloader
import dev.mineport.launcher.download.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URLEncoder

@Serializable
data class ModrinthHit(
    val project_id: String,
    val slug: String = "",
    val title: String = "",
    val description: String = "",
    val downloads: Long = 0,
    val icon_url: String? = null,
    // 下面是列表卡片要用的信息：作者、标签、更新日期、截图。Modrinth 的 search 一次就全给了，
    // 不用为每张卡再请求一次详情，否则一屏 20 张就是 20 个请求。
    val author: String = "",
    val organization: String? = null,
    val categories: List<String> = emptyList(),
    val display_categories: List<String> = emptyList(),
    val versions: List<String> = emptyList(),
    val follows: Long = 0,
    val date_modified: String = "",
    val latest_version: String = "",
    val gallery: List<String> = emptyList(),
    val color: Long? = null,
    val client_side: String = "",
    val server_side: String = ""
)

@Serializable
data class ModrinthSearch(
    val hits: List<ModrinthHit> = emptyList(),
    val total_hits: Int = 0
)

@Serializable
data class ModrinthVersion(
    val id: String = "",
    val project_id: String = "",
    val version_number: String = "",
    val name: String = "",
    val game_versions: List<String> = emptyList(),
    val loaders: List<String> = emptyList(),
    val files: List<ModrinthFile> = emptyList(),
    val dependencies: List<ModrinthDependency> = emptyList(),
    val date_published: String = "",
    val downloads: Long = 0
)

@Serializable
data class ModrinthFile(
    val url: String = "",
    val filename: String = "",
    val primary: Boolean = false,
    val hashes: ModrinthHashes = ModrinthHashes()
)

@Serializable
data class ModrinthHashes(
    val sha1: String = ""
)

@Serializable
data class ModrinthDependency(
    val version_id: String? = null,
    val project_id: String? = null,
    val dependency_type: String = ""
)

/**
 * 项目详情（`GET /v2/project/{id|slug}`）。
 *
 * `body` 是 Markdown 正文，下载页只做「去标记后的纯文本」展示，
 * 不引 Markdown 渲染器（又是一套依赖）。
 */
@Serializable
data class ModrinthProject(
    val id: String = "",
    val slug: String = "",
    val title: String = "",
    val description: String = "",
    val body: String = "",
    val icon_url: String? = null,
    val gallery: List<ModrinthGalleryImage> = emptyList(),
    val categories: List<String> = emptyList(),
    val downloads: Long = 0,
    val followers: Long = 0,
    val published: String = "",
    val updated: String = "",
    val license: ModrinthLicense? = null,
    val team: String = "",
    val color: Long? = null,
    val client_side: String = "",
    val server_side: String = "",
    val issues_url: String? = null,
    val source_url: String? = null,
    val wiki_url: String? = null
)

@Serializable
data class ModrinthGalleryImage(
    val url: String = "",
    val raw_url: String = "",
    val featured: Boolean = false,
    val title: String? = null,
    val description: String? = null
)

@Serializable
data class ModrinthLicense(
    val id: String = "",
    val name: String = "",
    val url: String? = null
)

@Serializable
data class ModrinthTeamMember(
    val role: String = "",
    val user: ModrinthTeamUser = ModrinthTeamUser()
)

@Serializable
data class ModrinthTeamUser(
    val username: String = "",
    val name: String? = null
)

/**
 * 下载页的「附属内容」类目。
 *
 * Modrinth 没有「地图」这个 project_type（facets 查 project_type:world 恒为 0），
 * 最接近的是 mod + categories:worldgen（地形/世界生成），所以地图单列一类但走 mod 的装载路径。
 */
enum class ProjectType(val facet: String, val extraCategory: String? = null) {
    MOD("mod"),
    SHADER("shader"),
    RESOURCE_PACK("resourcepack"),
    MAP("mod", "worldgen");

    val displayName: String
        get() = when (this) {
            MOD -> "模组"
            SHADER -> "光影"
            RESOURCE_PACK -> "材质"
            MAP -> "地图"
        }

    /** 只有模组需要加载器过滤：光影/材质是 zip，地图是地形生成模组。 */
    val needsLoader: Boolean get() = this == MOD || this == MAP
}

/**
 * Modrinth API v2 的最小客户端（免 key、公开接口）。
 *
 * 只做三件事：搜索、按版本/加载器取可用版本、解析 required 依赖。
 * 依赖解析是「模组全自动」的第一步；崩溃归因与冲突检测在安装器之后。
 */
object ModrinthClient {

    private val json = Json { ignoreUnknownKeys = true }
    private const val BASE = "https://api.modrinth.com/v2"

    suspend fun search(
        query: String,
        gameVersion: String,
        loader: String,
        limit: Int = 20
    ): Result<List<ModrinthHit>> = withContext(Dispatchers.IO) {
        try {
            val facets = """[["categories:$loader"],["versions:$gameVersion"]]"""
            val url = "$BASE/search?query=" + URLEncoder.encode(query, "UTF-8") +
                "&limit=$limit&facets=" + URLEncoder.encode(facets, "UTF-8")
            val body = Http.get(url)
            Result.success(json.decodeFromString<ModrinthSearch>(body).hits)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 按类目搜索：模组看加载器，光影/材质只看游戏版本，地图=mod+worldgen。
     *
     * query 为空时 Modrinth 按下载量返回热门，所以首屏不必再写一套「推荐」接口。
     */
    suspend fun searchProjects(
        query: String,
        type: ProjectType,
        gameVersion: String?,
        loader: String?,
        limit: Int = 20,
        offset: Int = 0
    ): Result<List<ModrinthHit>> = withContext(Dispatchers.IO) {
        try {
            val groups = ArrayList<List<String>>(4)
            groups.add(listOf("project_type:" + type.facet))
            type.extraCategory?.let { groups.add(listOf("categories:$it")) }
            if (type.needsLoader && !loader.isNullOrBlank()) {
                groups.add(listOf("categories:" + loader.lowercase()))
            }
            if (!gameVersion.isNullOrBlank()) {
                groups.add(listOf("versions:" + gameVersion))
            }
            val facets = groups.joinToString(",", "[", "]") { group ->
                group.joinToString(",", "[", "]") { "\"$it\"" }
            }
            // offset 用于「加载更多」：Modrinth 的 search 支持 0..1000 的偏移。
            val url = "$BASE/search?query=" + URLEncoder.encode(query, "UTF-8") +
                "&limit=$limit&offset=$offset&facets=" + URLEncoder.encode(facets, "UTF-8")
            val body = Http.get(url)
            Result.success(json.decodeFromString<ModrinthSearch>(body).hits)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun versions(
        projectId: String,
        gameVersion: String,
        loader: String
    ): List<ModrinthVersion> = withContext(Dispatchers.IO) {
        try {
            val url = "$BASE/project/$projectId/version?game_versions=" +
                URLEncoder.encode("[\"$gameVersion\"]", "UTF-8") +
                "&loaders=" + URLEncoder.encode("[\"$loader\"]", "UTF-8")
            json.decodeFromString<List<ModrinthVersion>>(Http.get(url))
        } catch (e: Exception) {
            emptyList()
        }
    }

    private suspend fun versionById(versionId: String): ModrinthVersion? = withContext(Dispatchers.IO) {
        try {
            json.decodeFromString<ModrinthVersion>(Http.get("$BASE/version/$versionId"))
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 取项目的全部版本（不按游戏版本/加载器过滤）。
     *
     * 光影包（shaderpack）不是模组：它不绑定 loader，也不进 mods 目录，
     * 只是 `shaderpacks/` 里的一个 zip，所以按「最新版本」取即可。
     */
    suspend fun allVersions(slugOrId: String): List<ModrinthVersion> = withContext(Dispatchers.IO) {
        try {
            json.decodeFromString<List<ModrinthVersion>>(Http.get("$BASE/project/$slugOrId/version"))
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * 项目详情：图标、截图、正文、许可、团队。详情页一进来只请求这一个接口。
     */
    suspend fun project(idOrSlug: String): Result<ModrinthProject> = withContext(Dispatchers.IO) {
        try {
            Result.success(json.decodeFromString<ModrinthProject>(Http.get("$BASE/project/$idOrSlug")))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 团队用户名（详情页「作者」位）。免费接口，取 owner 角色优先。
     * 失败返回空列表——调用方用搜索结果的 author 兜底。
     */
    suspend fun teamMembers(teamId: String): List<String> = withContext(Dispatchers.IO) {
        try {
            val members = json.decodeFromString<List<ModrinthTeamMember>>(Http.get("$BASE/team/$teamId/members"))
            val owners = members.filter { it.role.equals("owner", ignoreCase = true) }
            (owners.ifEmpty { members }).mapNotNull { it.user.name ?: it.user.username }.filter { it.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    data class ResolvedMod(val version: ModrinthVersion, val requiredBy: String)

    /**
     * 递归解析 required 依赖（DOWNLOAD/模组策略：自动装前置、不装 optional）。
     * 用 BFS，按 project_id 去重，避免循环依赖。
     */
    suspend fun resolveDependencies(
        rootProjectId: String,
        gameVersion: String,
        loader: String
    ): List<ResolvedMod> = withContext(Dispatchers.IO) {
        val result = mutableListOf<ResolvedMod>()
        val seenProjects = mutableSetOf<String>()
        val queue = ArrayDeque<Pair<String, String>>() // projectId to "requiredBy"
        queue.add(rootProjectId to "")

        while (queue.isNotEmpty()) {
            val (projectId, requiredBy) = queue.removeFirst()
            if (!seenProjects.add(projectId)) continue

            val version = versions(projectId, gameVersion, loader).firstOrNull() ?: continue
            result += ResolvedMod(version, requiredBy)

            for (dependency in version.dependencies) {
                if (dependency.dependency_type != "required") continue
                val depProject = dependency.project_id
                when {
                    depProject != null -> queue.add(depProject to version.version_number)
                    dependency.version_id != null -> {
                        val dep = versionById(dependency.version_id) ?: continue
                        if (seenProjects.add(dep.project_id)) {
                            result += ResolvedMod(dep, version.version_number)
                        }
                    }
                }
            }
        }
        result
    }
}

/**
 * 模组安装器：把解析出的版本逐个下载到 mods 目录。
 * 返回实际写入的文件数；失败文件单独回报（不中断其他 mod）。
 */
object ModInstaller {

    suspend fun install(
        projectId: String,
        gameVersion: String,
        loader: String,
        modsDir: File,
        onFile: (label: String, done: Int, total: Int) -> Unit = { _, _, _ -> }
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val resolved = ModrinthClient.resolveDependencies(projectId, gameVersion, loader)
            if (resolved.isEmpty()) return@withContext Result.failure(IllegalStateException("没有找到匹配版本/加载器的模组"))

            modsDir.mkdirs()
            var written = 0
            val total = resolved.size
            for ((index, mod) in resolved.withIndex()) {
                val file = mod.version.files.firstOrNull { it.primary } ?: mod.version.files.firstOrNull()
                if (file == null || file.url.isBlank()) {
                    onFile(mod.version.project_id, index + 1, total)
                    continue
                }
                val target = File(modsDir, file.filename)
                val outcome = FileDownloader.download(
                    urls = listOf(file.url),
                    target = target,
                    sha1 = file.hashes.sha1.ifBlank { null }
                )
                if (outcome.isSuccess) written++
                onFile(file.filename, index + 1, total)
            }
            Result.success(written)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
/**
 * 下载页的展示格式化。
 *
 * 集中放这里而不是散在 Compose 里：列表、卡片、详情页三处的「1980 万」「5 天前」
 * 必须同一套格式，否则同一条数据在两个地方显示不同。
 */
object ModrinthFormat {

    /** 下载量：1.2 亿 / 1980 万 / 12.3 万 / 4567。 */
    fun downloads(count: Long): String = when {
        count >= 100_000_000 -> trim(count / 100_000_000.0) + " 亿"
        count >= 10_000 -> trim(count / 10_000.0) + " 万"
        else -> count.toString()
    }

    private fun trim(value: Double): String {
        val rounded = kotlin.math.round(value * 10) / 10
        return if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
    }

    /** 「2026-11-28T21:19:28+00:00」→「5 天前」。解析失败就退回日期部分。 */
    fun relative(iso: String): String {
        if (iso.isBlank()) return ""
        val instant = runCatching {
            java.time.Instant.parse(iso.replace("+00:00", "Z"))
        }.getOrNull() ?: return iso.take(10)
        val days = java.time.Duration.between(instant, java.time.Instant.now()).toDays()
        return when {
            days <= 0L -> "今天"
            days == 1L -> "昨天"
            days < 30L -> "$days 天前"
            days < 365L -> "${days / 30} 个月前"
            else -> "${days / 365} 年前"
        }
    }

    /** 「2026-11-28T21:19:28+00:00」→「2026/11/28」。 */
    fun date(iso: String): String {
        if (iso.length < 10) return iso
        return iso.take(10).replace('-', '/')
    }

    /** 「2026-11-28T21:19:28+00:00」→「2026/11/28 21:19」。 */
    fun dateTime(iso: String): String {
        if (iso.length < 16) return date(iso)
        return date(iso) + " " + iso.substring(11, 16)
    }

    private val CATEGORY_LABELS = mapOf(
        "fabric" to "Fabric", "forge" to "Forge", "neoforge" to "NeoForge", "quilt" to "Quilt",
        "optimization" to "性能优化", "adventure" to "冒险", "decoration" to "装饰",
        "technology" to "科技", "magic" to "魔法", "worldgen" to "世界生成",
        "mobs" to "生物", "utility" to "实用", "library" to "前置库", "storage" to "存储",
        "equipment" to "装备", "food" to "食物", "game-mechanics" to "机制",
        "transportation" to "交通", "client" to "客户端", "server" to "服务端",
        "multiplayer" to "多人", "lightweight" to "轻量", "realistic" to "写实",
        "simplistic" to "极简", "combat" to "战斗", "structures" to "结构",
        "biomes" to "群系", "dimensions" to "维度", "challenge" to "挑战",
        "hardcore" to "硬核", "vanilla-like" to "原版风", "management" to "管理",
        "economy" to "经济", "minigame" to "小游戏", "parkour" to "跑酷",
        "puzzle" to "解谜", "quests" to "任务", "social" to "社交"
    )

    /** 英文分类 id → 中文标签；未知的转成首字母大写。 */
    fun category(id: String): String = CATEGORY_LABELS[id]
        ?: id.replace('-', ' ').replaceFirstChar { it.uppercase() }

    /**
     * 从 Markdown 正文提取纯文本段落。
     *
     * 只做下载页要用的最小处理：去掉图片、标题井号、强调符号、链接目标，
     * 保留段落换行。真正的 Markdown 渲染要引入解析器，不值得为一段简介加依赖。
     */
    fun plainBody(markdown: String, limit: Int = 4000): String {
        if (markdown.isBlank()) return ""
        var text = markdown
        text = text.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "")
        text = text.replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        text = text.replace(Regex("(?m)^#{1,6}\\s*"), "")
        text = text.replace(Regex("\\*\\*|__|~~|`"), "")
        text = text.replace(Regex("(?m)^\\s*[-*+]\\s+"), "· ")
        text = text.replace(Regex("\\n{3,}"), "\n\n")
        text = text.trim()
        return if (text.length > limit) text.take(limit).trimEnd() + "…" else text
    }
}
