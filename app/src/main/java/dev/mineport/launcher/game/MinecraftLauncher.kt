package dev.mineport.launcher.game

import dev.mineport.launcher.install.Rules
import dev.mineport.launcher.install.VersionJson
import dev.mineport.launcher.install.mavenPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.util.zip.ZipInputStream

/** 启动游戏所需的三样东西：主类、classpath、参数。 */
data class LaunchPlan(
    val mainClass: String,
    val classPath: List<File>,
    val gameArgs: List<String>,
    val nativesDir: File,
    /**
     * 版本 JSON 的 `arguments.jvm`（Forge 的 `-p` / `--add-modules` 在这里）。
     *
     * 必须在创建 JVM 时给，JVM 起来后改不了——所以由 [JvmLaunchSpec.extraJvmArgs] 带下去。
     */
    val jvmArgs: List<String> = emptyList()
)

/**
 * 原版启动路径：不依赖 FCLCore，直接按 version JSON 组装 classpath 与 main 参数，
 * 调 JvmLauncher.nativeRunMainClass 启动 `net.minecraft.client.main.Main`。
 *
 * 这样即使 FCLCore 构建失败，只要版本装好了也能进游戏——P1 生死线的兜底。
 * 加载器（Fabric/Forge）的启动参数与 FCLCore 接管在后续迭代。
 */
object MinecraftLauncher {

    private val json = Json { ignoreUnknownKeys = true }

    /** 供安装器复用同一套解析：把 Forge 的 version.json 文本读成 [VersionJson]。 */
    fun parseVersionJson(text: String): VersionJson = json.decodeFromString(text)

    suspend fun prepare(
        rootDir: File,
        versionId: String,
        playerName: String,
        gameDir: File,
        assetsDir: File,
        nativesDir: File,
        /** 登录账号；null 时按离线账号处理（playerName + accessToken=0）。 */
        account: dev.mineport.launcher.data.Account? = null
    ): Result<LaunchPlan> = withContext(Dispatchers.IO) {
        try {
            val versionDir = File(rootDir, "versions/$versionId")
            val versionFile = File(versionDir, "$versionId.json")
            if (!versionFile.isFile) {
                return@withContext Result.failure(
                    IllegalStateException("未安装 $versionId：缺少 " + versionFile.absolutePath)
                )
            }
            // Fabric/Forge 的 profile 用 inheritsFrom 链到原版；从子往父逐层读，
            // 主类取子层，库与参数从父到子合并（子层同名库覆盖父层）。
            val chain = loadChain(rootDir, versionId)
            val mainClass = chain.firstOrNull { it.mainClass.isNotBlank() }?.mainClass.orEmpty()
            if (mainClass.isBlank()) {
                return@withContext Result.failure(IllegalStateException("版本 JSON 没有 mainClass"))
            }
            val librariesDir = File(rootDir, "libraries")
            val libraries = chain.reversed().flatMap { it.libraries }.distinctBy { it.name }

            val classPath = mutableListOf<File>()
            // 缺库不能静默跳过：classpath 少一个 jar，进游戏就是 NoClassDefFoundError 黑屏。
            val missing = mutableListOf<String>()
            // 版本 jar：优先自身目录，其次沿链找（Fabric 版本目录里没有原版 jar），
            // 最后用合并 profile 的 jar 字段指回原版版本 id。
            val jarIds = (listOf(versionId) + chain.map { it.id } + chain.mapNotNull { it.jar }).distinct()
            val jar = jarIds
                .mapNotNull { id -> File(rootDir, "versions/$id/$id.jar").takeIf { it.isFile } }
                .firstOrNull()
            jar?.let { classPath += it }
            for (library in libraries) {
                if (!Rules.allows(library.rules)) continue
                val artifact = library.downloads.artifact ?: continue
                val path = artifact.path.takeIf { it.isNotBlank() } ?: mavenPath(library.name) ?: continue
                val libJar = File(librariesDir, path)
                if (libJar.isFile) classPath += libJar else missing += path
            }

            // Android/arm64 上不能解压 version JSON 里的 natives-linux：
            // 那是 x86_64 构建，解进 java.library.path 会让 LWJGL 加载到错误架构的 .so。
            // arm64 的 LWJGL / GL4ES 由 APK 的 jniLibs/arm64-v8a 提供，JvmLauncher 已把
            // nativeLibraryDir 放进 java.library.path 的首位，所以这里不再解压。
            @Suppress("UNUSED_PARAMETER")
            val ignoredNativesDir = nativesDir

            // Forge 的主类是一串启动器，classpath 不完整会直接抛错；原版缺库可能是
            // Android 上用不上的平台库，交给运行时自己决定，这里只对 Forge 硬拦。
            if (missing.isNotEmpty() && mainClass.contains("bootstraplauncher", ignoreCase = true)) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "Forge 启动缺少 " + missing.size + " 个库（安装可能没跑完，重装一次试试）：" +
                            missing.take(3).joinToString("，")
                    )
                )
            }

            val args = buildArgs(chain, versionId, playerName, gameDir, assetsDir, account)
            val jvmArgs = buildJvmArgs(chain, versionId, librariesDir)
            // 2026-11-29 关键：JNI 的 JNI_CreateJavaVM 不认 --module-path（那是 java 启动器的
            // 选项，ignoreUnrecognized=TRUE 时会被静默丢掉），所以 boot layer 里没有
            // org.objectweb.asm.* 这些模块，BootstrapLauncher 解析 nashorn 时就 FindException。
            // 解法：BootstrapLauncher 建 layer 时用的是 JarModuleFinder.of(legacyClassPath 的
            // SecureJar)，也就是 java.class.path —— 把这些 module-path jar 也塞进 classpath，
            // 它就能把它们当成模块发现。--module-path= 仍留着（对 JVM 无害，也可能未来生效）。
            val moduleJars = jvmArgs
                .filter { it.startsWith("--module-path=") }
                .flatMap { it.removePrefix("--module-path=").split(File.pathSeparator) }
                .map { File(it) }
                .filter { it.isFile }
            // 不去重：JarModuleFinder 按 SecureJar 列表建模块表，重复项无害，
            // 但如果这里把 module jar 去重掉（它已经在 classPath 里），
            // BootstrapLauncher 反而可能拿不到它——保持顺序稳定地全部塞进去。
            //
            // 2026-11-29：nashorn-core 曾经从 classpath 摘掉过一阵子。
            // 当时它 requires org.objectweb.asm.util，而 ASM 那几个 jar 里带具名
            // module-info.class，JarModuleFinder 读不出来 → 整个 layer 解析失败：
            //   FindException: Module org.objectweb.asm.util not found,
            //   required by org.openjdk.nashorn
            // 现在 ASM 已经被 JarModuleFixer 统一转成自动模块（org.objectweb.asm.*），
            // 这个 requires 能满足了；反过来 Forge 的启动脚本用
            // NashornScriptEngineFactory，摘掉它就 NoClassDefFoundError。
            // 所以这里不再过滤 nashorn —— 让它作为真模块（jar 里有 module-info）参与解析。
            // 2026-11-29：必须按绝对路径去重。asm 那 5 个 jar 既在 classPath（版本库）
            // 又在 moduleJars（Forge 的 -p 参数）里，重复出现会让 JarModuleFinder 建出
            // 两个同名模块，Configuration.resolveAndBind 直接找不到模块。
            val seenPaths = HashSet<String>()
            val fullClassPath = (classPath + moduleJars)
                .filter { seenPaths.add(it.absolutePath) }
            android.util.Log.i(
                "MineportGame",
                "plan: lwjgl=" + fullClassPath.filter { it.path.contains("lwjgl") }.joinToString(",") { it.name } +
                    " | asm=" + fullClassPath.filter { it.path.contains("ow2/asm") }.joinToString(",") { it.name } +
                    " | mainClass=" + mainClass + " jars=" + fullClassPath.size +
                    " moduleJars=" + moduleJars.size +
                    " asmJars=" + moduleJars.count { it.name.contains("asm") } +
                    " hasBootstrap=" + fullClassPath.any { it.name.contains("bootstraplauncher") } +
                    " jvmArgs=" + jvmArgs.size +
                    " opens=" + jvmArgs.filter { it.startsWith("--add-opens") }
            )
            Result.success(LaunchPlan(mainClass, fullClassPath, args, nativesDir, jvmArgs))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** 从 [versionId] 沿 inheritsFrom 往上读，最多 8 层，防止环。 */
    private fun loadChain(rootDir: File, versionId: String): List<VersionJson> {
        val chain = mutableListOf<VersionJson>()
        var current: String? = versionId
        val seen = mutableSetOf<String>()
        while (current != null && seen.size < 8 && seen.add(current)) {
            val file = File(rootDir, "versions/$current/$current.json")
            if (!file.isFile) break
            val jsonText = file.readText()
            val parsed = json.decodeFromString<VersionJson>(jsonText)
            chain += parsed
            current = parsed.inheritsFrom
        }
        return chain
    }

    private fun buildArgs(
        chain: List<VersionJson>,
        versionId: String,
        playerName: String,
        gameDir: File,
        assetsDir: File,
        account: dev.mineport.launcher.data.Account? = null
    ): List<String> {
        val raw = mutableListOf<String>()

        // 父（原版）参数先、子（Fabric/Forge）参数后；子层可以追加自己的参数。
        for (version in chain.reversed()) {
            val arguments = version.arguments
            if (arguments != null) {
                val game = (arguments as? JsonObject)?.get("game")
                if (game is JsonArray) {
                    for (item in game) {
                        when (item) {
                            is JsonPrimitive -> if (item.isString) raw += item.content
                            is JsonObject -> {
                                if (!rulesAllow(item["rules"])) continue
                                when (val value = item["value"]) {
                                    is JsonPrimitive -> if (value.isString) raw += value.content
                                    is JsonArray -> value.forEach { part ->
                                        if (part is JsonPrimitive && part.isString) raw += part.content
                                    }
                                    else -> {}
                                }
                            }
                            else -> {}
                        }
                    }
                }
            }
            if (raw.isEmpty() && version.minecraftArguments.isNotBlank()) {
                raw += version.minecraftArguments.split(" ").filter { it.isNotBlank() }
            }
        }

        val assetIndexName = chain.firstNotNullOfOrNull { it.assetIndex?.id } ?: "legacy"
        // 账号优先：有登录账号就用它的名字/uuid/令牌，否则退回版本里的 playerName。
        val effectiveName = account?.name?.takeIf { it.isNotBlank() } ?: playerName
        val authUuid = account?.uuid?.replace("-", "")?.takeIf { it.isNotBlank() } ?: "0"
        val authToken = account?.accessToken?.takeIf { it.isNotBlank() } ?: "0"
        val userType = if (account?.isMs == true) "msa" else "legacy"
        val replacements = mapOf(
            "\${auth_player_name}" to effectiveName,
            "\${version_name}" to versionId,
            "\${game_directory}" to gameDir.absolutePath,
            "\${assets_root}" to assetsDir.absolutePath,
            "\${assets_index_name}" to assetIndexName,
            "\${auth_uuid}" to authUuid,
            "\${auth_access_token}" to authToken,
            "\${auth_session}" to authToken,
            "\${user_type}" to userType,
            "\${version_type}" to "release",
            "\${user_properties}" to "{}",
            "\${clientid}" to "0",
            "\${auth_xuid}" to "0"
        )

        // 逐个参数替换占位符；替换后仍含 "\${" 的说明是启动器没提供的值
        // （如 1.20.1 的 "--quickPlayPath \${quickPlayPath}"），要把占位符连同
        // 它前面的开关参数一起丢掉，否则 MC 会把下一个参数当成路径/地址。
        // 注意不能反过来「下一个参数含占位符就跳过上一对」——那会把
        // "--username \${auth_player_name}" 这类正常参数也误删。
        val out = mutableListOf<String>()
        for (original in raw) {
            var result = original
            for ((key, value) in replacements) result = result.replace(key, value)
            if (result.contains("\${")) {
                if (out.isNotEmpty() && out.last().startsWith("--")) out.removeAt(out.lastIndex)
                continue
            }
            out += result
        }
        return out
    }

    /**
     * 展开 `arguments.jvm`。
     *
     * 原版 1.20.1 没有这一段（JVM 参数由启动器给），Forge 47.2.0 有 16 条：`-p` 的
     * module path、`--add-modules ALL-MODULE-PATH`、几条 `--add-opens`/`--add-exports`，
     * 以及 `-DlibraryDirectory` / `-DignoreList`。少一条 BootstrapLauncher 就起不来。
     *
     * 三个占位符是启动器契约：`${library_directory}`、`${classpath_separator}`、
     * `${version_name}`。替换后仍含 `${` 的参数整条丢掉——宁可少一条，也不要把
     * 字面量占位符当路径传给 JVM（这种错误在 logcat 里几乎看不出来）。
     */
    fun buildJvmArgs(chain: List<VersionJson>, versionId: String, librariesDir: File): List<String> {
        val raw = mutableListOf<String>()
        for (version in chain.reversed()) {
            val jvm = (version.arguments as? JsonObject)?.get("jvm") ?: continue
            if (jvm !is JsonArray) continue
            for (item in jvm) {
                when (item) {
                    is JsonPrimitive -> if (item.isString) raw += item.content
                    is JsonObject -> {
                        if (!rulesAllow(item["rules"])) continue
                        when (val value = item["value"]) {
                            is JsonPrimitive -> if (value.isString) raw += value.content
                            is JsonArray -> value.forEach { part ->
                                if (part is JsonPrimitive && part.isString) raw += part.content
                            }
                            else -> {}
                        }
                    }
                    else -> {}
                }
            }
        }
        if (raw.isEmpty()) return emptyList()
        val replacements = listOf(
            "\${library_directory}" to librariesDir.absolutePath,
            "\${classpath_separator}" to File.pathSeparator,
            "\${version_name}" to versionId
        )
        // 不要按前缀白名单筛：Forge 靠 --add-opens / --add-exports / --add-modules
        // 打开 java.lang.invoke 这类包，少了它们 BootstrapLauncher 会直接
        // InaccessibleObjectException。-cp 及其值传进去只会被 ignoreUnrecognized 忽略。
        val substituted = raw
            .map { line -> replacements.fold(line) { acc, (key, value) -> acc.replace(key, value) } }
            .filterNot { it.contains("\${") }

        // 关键：JNI 里的 HotSpot 只认等号形式（--add-opens=java.base/java.lang.invoke=目标），
        // 而版本 json 用的是 launcher 的空格分隔写法。粘成单个 token，否则
        // ignoreUnrecognized 会把 --add-opens 连同它的值一起丢掉。
        val glued = ArrayList<String>(substituted.size)
        var i = 0
        while (i < substituted.size) {
            val arg = substituted[i]
            if ((arg == "-p" || arg == "--module-path") && i + 1 < substituted.size) {
                // BootstrapLauncher 用 module path 建它自己的 layer（org.openjdk.nashorn
                // 依赖 org.objectweb.asm.commons）。丢掉 -p 会直接 FindException。
                // 但 --add-modules 不能传：那会让 boot layer 提前解析全部模块。
                // 2026-11-29 修：必须用真正的 --module-path= 而不是 -Djdk.module.path=。
                // 后者会被 HotSpot 直接无视（日志 "Ignoring system property options whose
                // names match the '-Djdk.module.*'"），BootstrapLauncher 读不到 module path，
                // 建 layer 时就 FindException: Module org.objectweb.asm.util not found。
                // 之前不敢用 --module-path 是因为 boot layer 解析 java.naming 时缺 libnet.so
                // 会 abort；那条已经由 JvmLauncher.installNetStub() 解出 assets 里的真库修掉。
                glued += "--module-path=" + substituted[i + 1]
                i += 2
            } else if (arg in DROP_WITH_VALUE) {
                // -p / --add-modules / --add-exports 在这台裁剪 JRE 上有害：
                //   * module path 一进 JVM，boot layer 会去解析 java.naming 等模块，
                //     而 runtime/lib 里没有 libnet.so → UnsatisfiedLinkError，进程直接 abort；
                //   * --add-modules ALL-MODULE-PATH 同理。
                // BootstrapLauncher 自己用 -DlibraryDirectory 建 layer，不需要 JVM 的 module path。
                i += 2
            } else if (arg == "--add-opens" && i + 1 < substituted.size) {
                // 必须改成 HotSpot 认的等号形式（--add-opens=A/B=T）。
                // 2026-11-29 修：target 不能一律换成 ALL-UNNAMED。Forge 的调用方是
                // 具名模块 cpw.mods.securejarhandler，报错原文是
                //   does not "opens java.lang.invoke" to module cpw.mods.securejarhandler
                // 只给 ALL-UNNAMED 覆盖不到它。两条都发：原 target + ALL-UNNAMED。
                val value = substituted[i + 1]
                val head = value.substringBeforeLast('=', value)
                glued += "--add-opens=" + value
                if (!value.endsWith("=ALL-UNNAMED")) glued += "--add-opens=" + head + "=ALL-UNNAMED"
                i += 2
            } else if ((arg == "--add-modules" || arg == "--add-exports") && i + 1 < substituted.size) {
                // 2026-11-29 改：以前丢弃这两条，因为 --add-modules=ALL-MODULE-PATH 会让
                // boot layer 解析 java.naming，而这台裁剪 JRE 缺可用的 libnet.so 会 abort。
                // libnet 桩补全后这条路通了，而且 Forge 的 --add-opens=…=cpw.mods.securejarhandler
                // 只有在该模块进了 boot layer（靠 ALL-MODULE-PATH）时才生效。
                glued += arg + "=" + substituted[i + 1]
                i += 2
            } else {
                glued += arg
                i += 1
            }
        }
        return glued
    }

    /** 这些选项要连同它的值一起丢掉（见上面 buildJvmArgs 里的注释）。 */
    private val DROP_WITH_VALUE = setOf("--add-modules", "--add-exports")

    private fun rulesAllow(rules: JsonElement?): Boolean {
        if (rules !is JsonArray || rules.isEmpty()) return true
        var allowed = false
        for (rule in rules) {
            if (rule !is JsonObject) continue
            val action = (rule["action"] as? JsonPrimitive)?.content ?: continue
            val os = rule["os"] as? JsonObject
            val osName = (os?.get("name") as? JsonPrimitive)?.content
            if (osName != null && osName != "linux") continue
            allowed = action == "allow"
        }
        return allowed
    }

    private fun extractNatives(version: VersionJson, librariesDir: File, nativesDir: File) {
        nativesDir.mkdirs()
        for (library in version.libraries) {
            if (!Rules.allows(library.rules)) continue
            val key = library.natives["linux"] ?: continue
            val artifact = library.downloads.classifiers[key] ?: continue
            val path = artifact.path.takeIf { it.isNotBlank() } ?: mavenPath(library.name, key) ?: continue
            unzip(File(librariesDir, path), nativesDir)
        }
    }

    private fun unzip(jar: File, targetDir: File) {
        if (!jar.isFile) return
        ZipInputStream(jar.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory || entry.name.startsWith("META-INF/")) {
                    zip.closeEntry()
                    continue
                }
                val target = File(targetDir, File(entry.name).name)
                target.outputStream().use { output -> zip.copyTo(output) }
                zip.closeEntry()
            }
        }
    }
}
