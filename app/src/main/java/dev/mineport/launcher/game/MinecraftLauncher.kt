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
                // Fabric/Quilt 的 profile 只给 maven 坐标 + 仓库 url，没有 downloads.artifact。
                // 这里以前是 `artifact ?: continue`，于是 fabric-loader.jar 从来没进过 classpath，
                // 启动报「找不到主类 net.fabricmc.loader.impl.launch.knot.KnotClient」。
                // 没有 artifact 时按坐标推路径；带 classifier 的坐标（lwjgl natives 等）
                // 不是 classpath 条目，跳过。
                val artifact = library.downloads.artifact
                if (artifact == null && library.name.split(':').size > 3) continue
                val path = artifact?.path?.takeIf { it.isNotBlank() }
                    ?: mavenPath(library.name)?.takeIf { it.isNotBlank() }
                    ?: continue
                val libJar = File(librariesDir, path)
                if (libJar.isFile) classPath += libJar else missing += path
            }

            // Android/arm64 上不能解压 version JSON 里的 natives-linux：
            // 那是 x86_64 构建，解进 java.library.path 会让 LWJGL 加载到错误架构的 .so。
            // arm64 的 LWJGL / GL4ES 由 APK 的 jniLibs/arm64-v8a 提供，JvmLauncher 已把
            // nativeLibraryDir 放进 java.library.path 的首位，所以这里不再解压。
            @Suppress("UNUSED_PARAMETER")
            val ignoredNativesDir = nativesDir

            // 缺库不在这里拦：Android 上用不上的平台库很常见，硬拦会把能启动的判死。

            // log4j 的 RollingRandomAccessFile 把日志写成相对路径 logs/latest.log，
            // 而 Android 进程的工作目录是 "/"（不可写），-Duser.dir 只影响 Java 层拼路径，
            // 对 native open(2) 无效 —— 于是 "Cannot access RandomAccessFile ...
            // logs/latest.log (No such file or directory)"，File appender 建不起来，
            // 整局日志只剩 stdout。建好目录，并把改了绝对路径的配置传给 log4j 覆盖它。
            val logsDir = File(gameDir, "logs").apply { mkdirs() }
            val logConfig = writeLog4jConfig(gameDir, logsDir)

            // MC 用 --assetsDir + --assetIndex 去读 assets/indexes/<id>.json。旧的安装流程
            // 只下了 versions/<id>/asset_index.json，没写 indexes/，游戏就会报
            // "Can't open the resource index file: .../assets/indexes/5.json"。
            // 这里缺就补一份，老实例不用重装也能自愈。
            // assetIndex 的 id 在链上任何一层都可能有，但 asset_index.json 这个**文件**只下在
            // 真正装了原版的那一层目录里。Fabric 的 profile 是合并版（自己带全部 libraries，
            // 没有 inheritsFrom），只用一个 "jar" 字段指回原版——真机上 chain 就只有一层，
            // 直接按 layer.id 找文件会落空（这也是第一版自愈没生效的原因）。
            // 所以先要 id，再按「链上各层 id + 各层 jar 指向」的目录顺序找文件。
            val indexId = chain.firstNotNullOfOrNull { it.assetIndex?.id?.takeIf { id -> id.isNotBlank() } }
            if (indexId != null) {
                val indexTarget = File(assetsDir, "indexes/$indexId.json")
                if (!indexTarget.isFile) {
                    val owners = (chain.map { it.id } + chain.mapNotNull { it.jar }).distinct()
                    val indexSource = owners
                        .map { File(rootDir, "versions/$it/asset_index.json") }
                        .firstOrNull { it.isFile }
                    if (indexSource != null) {
                        runCatching {
                            indexTarget.parentFile?.mkdirs()
                            indexSource.copyTo(indexTarget, overwrite = true)
                        }.onFailure {
                            android.util.Log.w("MineportGame", "补 assets/indexes 失败: " + it.message)
                        }
                    } else {
                        android.util.Log.w("MineportGame", "找不到 versions/*/asset_index.json，跳过 indexes 自愈")
                    }
                }
            }

            val args = buildArgs(chain, versionId, playerName, gameDir, assetsDir, account)
            val baseJvmArgs = buildJvmArgs(chain, versionId, librariesDir)
            // 两个属性名都传：log4j2 先认 log4j2.configurationFile，老名字 log4j.configurationFile
            // 也仍然有效，某些版本/包装器只读其中一个。
            val jvmArgs = if (logConfig != null) {
                val abs = logConfig.absolutePath
                baseJvmArgs + listOf("-Dlog4j.configurationFile=$abs", "-Dlog4j2.configurationFile=$abs")
            } else {
                baseJvmArgs
            }
            // classpath = 版本库的 jar + 每层 version.json 的 libraries。
            val seenPaths = HashSet<String>()
            val fullClassPath = classPath.filter { seenPaths.add(it.absolutePath) }

            android.util.Log.i(
                "MineportGame",
                "plan: lwjgl=" + fullClassPath.filter { it.path.contains("lwjgl") }.joinToString(",") { it.name } +
                    " | asm=" + fullClassPath.filter { it.path.contains("ow2/asm") }.joinToString(",") { it.name } +
                    " | mainClass=" + mainClass + " jars=" + fullClassPath.size +
                    " fabric=" + fullClassPath.count { it.path.contains("net/fabricmc") || it.name.contains("fabric-loader") } +
                    " missing=" + missing.size + (if (missing.isEmpty()) "" else ":" + missing.take(6).joinToString(",")) +
                    " jvmArgs=" + jvmArgs.size +
                    " opens=" + jvmArgs.filter { it.startsWith("--add-opens") }
            )
            // 诊断包要能脱离 logcat 看到启动现场：把计划摘要落到 filesDir/last-plan.txt。
            // 主类错误由 GameActivity 另存 last-main-error.txt，两份一起打进诊断包。
            runCatching {
                writePlanSnapshot(rootDir, versionId, mainClass, fullClassPath, missing, jvmArgs, args)
            }.onFailure {
                android.util.Log.w("MineportGame", "写 last-plan.txt 失败: " + it.message)
            }
            Result.success(LaunchPlan(mainClass, fullClassPath, args, nativesDir, jvmArgs))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 把这次启动的计划摘要写到 `filesDir/last-plan.txt`。
     *
     * 手机不在开发者手里时，用户点「导出并分享诊断包」就能带出这份现场——
     * logcat 里的 plan 日志用户拿不到。文件小、每次覆盖写，失败也不影响启动。
     */
    private fun writePlanSnapshot(
        rootDir: File,
        versionId: String,
        mainClass: String,
        classPath: List<File>,
        missing: List<String>,
        jvmArgs: List<String>,
        gameArgs: List<String>
    ) {
        val keyJars = classPath.mapNotNull { jar ->
            val path = jar.absolutePath
            when {
                path.contains("intermediary") -> "intermediary " + jar.name
                path.contains("sponge-mixin") -> "mixin " + jar.name
                path.contains("ow2/asm") -> "asm " + jar.name
                path.contains("net/fabricmc") || jar.name.startsWith("fabric-loader") -> "fabric " + jar.name
                else -> null
            }
        }
        val text = buildString {
            appendLine("newM-j-A 启动计划（每次启动覆盖）")
            appendLine("version: " + versionId)
            appendLine("mainClass: " + mainClass)
            appendLine("classpath 条目: " + classPath.size)
            appendLine("关键 jar(" + keyJars.size + "):")
            keyJars.forEach { appendLine("  - " + it) }
            appendLine("未找到的库(" + missing.size + "):")
            missing.take(30).forEach { appendLine("  - " + it) }
            if (missing.size > 30) appendLine("  … 其余 " + (missing.size - 30) + " 条省略")
            appendLine("jvmArgs: " + jvmArgs.size + " 项")
            jvmArgs.filter { it.startsWith("--add-opens") || it == "-p" || it.startsWith("--module-path") }
                .forEach { appendLine("  " + it) }
            appendLine("gameArgs: " + gameArgs.size + " 项")
        }
        File(rootDir, "last-plan.txt").writeText(text)
    }

    /**
     * 写一份 [fileName] 用绝对路径的 log4j2 配置到游戏目录，返回该文件；失败返回 null。
     *
     * 覆盖的是 MC 官方 client-1.12.xml 的结构（Console + RollingRandomAccessFile）：
     * 原配置里 fileName="logs/latest.log" 是相对路径，Android 上进程 cwd 不可写，
     * 换成绝对路径后才能落盘。文件路径来自应用私有目录，但仍做 XML 转义以防万一。
     */
    private fun writeLog4jConfig(gameDir: File, logsDir: File): File? = runCatching {
        fun xmlEsc(s: String): String = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
        val latest = xmlEsc(File(logsDir, "latest.log").absolutePath)
        val rotated = xmlEsc(File(logsDir, "%d{yyyy-MM-dd}-%i.log.gz").absolutePath)
        val pattern = xmlEsc("[%d{HH:mm:ss}] [%t/%level]: %msg%n")
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Configuration status="WARN">
                <Appenders>
                    <Console name="SysOut" target="SYSTEM_OUT">
                        <PatternLayout pattern="$pattern"/>
                    </Console>
                    <RollingRandomAccessFile name="File" fileName="$latest" filePattern="$rotated">
                        <PatternLayout pattern="$pattern"/>
                        <Policies>
                            <TimeBasedTriggeringPolicy/>
                            <OnStartupTriggeringPolicy/>
                        </Policies>
                    </RollingRandomAccessFile>
                </Appenders>
                <Loggers>
                    <Root level="info">
                        <AppenderRef ref="SysOut"/>
                        <AppenderRef ref="File"/>
                    </Root>
                </Loggers>
            </Configuration>
        """.trimIndent()
        File(gameDir, "log4j2-launcher.xml").apply { writeText(xml) }
    }.onFailure {
        android.util.Log.w("MineportGame", "写 log4j2-launcher.xml 失败: " + it.message)
    }.getOrNull()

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
            // Fabric 的 profile 里这条属性值带前后空格（"-DFabricMcEmu= net.minecraft.client.main.Main "），
            // 原样传给 JVM 会让 loader 拿到带空格的类名。值 trim 掉空格，别的参数不动。
            .map { arg ->
                if (arg.startsWith("-DFabricMcEmu=")) {
                    "-DFabricMcEmu=" + arg.substringAfter('=').trim()
                } else arg
            }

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

    /**
     * Fabric 启动前的 classpath 体检。
     *
     * 2026-12-05 真机事故：合并 profile 的库条目没有 downloads.artifact，旧代码
     * `artifact ?: continue` 把 fabric-loader.jar 整个跳过，JVM 报「找不到主类
     * KnotClient」后黑屏。这里在起 JVM 之前检查四个关键 entry，缺哪个直接说。
     *
     * Fabric 的库分布在 classpath 的不同 jar 里：KnotClient 在 fabric-loader，
     * MixinBootstrap 在 sponge-mixin，mappings.tiny 在 intermediary，ASM 在 asm。
     * 少任何一个，Knot 都起不来——与其让 JVM 报「找不到主类」，不如提前说清楚。
     *
     * 除了「有没有」，这里还查 loader 的 **class 版本**：内置运行时是 Java 17
     * （class 61），而 0.20.x 之后的 Fabric loader 有可能按 Java 21（class 65）编译。
     * 那种情况下 JVM 会抛 UnsupportedClassVersionError，错误页只会显示一行英文，
     * 用户不知道是「loader 太新」还是「启动器坏了」。提前读字节码版本号，直接说该换哪个。
     *
     * @return null 表示通过；否则是给用户看的缺失说明。
     */
    fun checkFabricClasspath(classPath: List<File>): String? {
        val required = listOf(
            Triple("net/fabricmc/loader/impl/launch/knot/KnotClient.class", "fabric-loader", "KnotClient"),
            Triple("mappings/mappings.tiny", "intermediary", "intermediary 映射表"),
            Triple("org/spongepowered/asm/launch/MixinBootstrap.class", "sponge-mixin", "MixinBootstrap"),
            Triple("org/objectweb/asm/ClassReader.class", "asm", "ASM")
        )
        val missing = required.filter { (entry, _, _) ->
            classPath.none { jar -> jar.isFile && jarHasEntry(jar, entry) }
        }
        if (missing.isEmpty()) {
            val loaderJar = classPath.firstOrNull { jar ->
                jar.isFile && jarHasEntry(jar, "net/fabricmc/loader/impl/launch/knot/KnotClient.class")
            }
            val major = loaderJar?.let {
                jarClassMajor(it, "net/fabricmc/loader/impl/launch/knot/KnotClient.class")
            }
            if (major != null && major > RUNTIME_CLASS_MAJOR) {
                return "这个 Fabric 加载器需要 Java " + (major - 44) + "（class 版本 " + major +
                    "），而启动器内置运行时是 Java 17（class " + RUNTIME_CLASS_MAJOR + "）。\n" +
                    "到下载页重装这个版本，把 Fabric 换成 0.16.x 这类适配 Java 17 的版本；" +
                    "或者等我们补 Java 21 运行时。"
            }
            return null
        }
        val fabricJars = classPath.filter { jar ->
            jar.isFile && (jar.name.contains("fabric") || jar.path.contains("net/fabricmc") ||
                jar.name.contains("mixin") || jar.name.contains("asm"))
        }.joinToString(", ") { it.name }
        // 快照版（如 26.4-pre-2）的 Fabric 官方 profile 里根本没有 intermediary，
        // 让用户「重新安装」是死路；只有正式版才有映射表。
        val snapshotHint = if (missing.any { it.second == "intermediary" }) {
            "\n如果这个版本是 Minecraft 快照（如 26.4-pre-2），Fabric 官方没给它做 " +
                "intermediary 映射表；换正式版（如 1.20.1）再装 Fabric 即可。"
        } else {
            ""
        }
        return "Fabric classpath 缺 " + missing.joinToString("、") { it.third } +
            "（" + missing.joinToString("、") { it.second } + " 没进 classpath）。\n" +
            "classpath 里的 Fabric 相关 jar：" + fabricJars.ifBlank { "一个都没有" } +
            "。\n先到下载页重装一次「原版 + Fabric」（可能是下载中断）；" +
            "仍不行就检查 files/libraries/net/fabricmc 下的 jar。" + snapshotHint
    }

    private fun jarHasEntry(jar: File, entry: String): Boolean =
        runCatching { java.util.zip.ZipFile(jar).use { it.getEntry(entry) != null } }.getOrDefault(false)

    /**
     * 读 jar 里某个 .class 的 major version（Java 8=52、17=61、21=65）。
     *
     * class 文件头 8 字节：CAFEBABE + minor(2) + major(2)。只读 8 字节，不解压整个类。
     */
    private fun jarClassMajor(jar: File, entry: String): Int? = runCatching {
        java.util.zip.ZipFile(jar).use { zip ->
            val item = zip.getEntry(entry) ?: return null
            zip.getInputStream(item).use { input ->
                val head = ByteArray(8)
                var read = 0
                while (read < head.size) {
                    val n = input.read(head, read, head.size - read)
                    if (n <= 0) return null
                    read += n
                }
                ((head[6].toInt() and 0xFF) shl 8) or (head[7].toInt() and 0xFF)
            }
        }
    }.getOrNull()

    /** 内置运行时（assets/runtime/release: JAVA_VERSION="17.0.10"）的 class 版本。 */
    private const val RUNTIME_CLASS_MAJOR = 61
}
