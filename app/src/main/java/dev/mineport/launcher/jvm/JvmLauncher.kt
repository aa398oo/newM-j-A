package dev.mineport.launcher.jvm

import android.content.Context
import dev.mineport.launcher.performance.PerfProfile
import android.util.Log
import java.io.File

/** 一次 JVM 启动的完整参数。由 [dev.mineport.launcher.game.GameActivity] 组装。 */
data class JvmLaunchSpec(
    val instanceId: String,
    val gameDir: File,
    val assetsDir: File,
    val version: String,
    val width: Int,
    val height: Int,
    val username: String,
    val backend: String,
    /** 是否开启光影（Zink 试跑）；只影响 GL 层与诊断参数，不改 classpath。 */
    val shaders: Boolean,
    val memoryMB: Int,
    val codeCacheMB: Int,
    val runtimeRoot: File,
    val classPath: List<File>,
    /**
     * 是否启用 caciocavallo（AWT 的 Android 端口）。
     *
     * 原版 mainClass 的 GLFW 在 Android 上没有桌面窗口，必须由 cacio 提供 AWT 窗口层；
     * 不开时保持「headless + 由 GLSurfaceView 出画面」的现有路径，避免影响已验证的启动链路。
     */
    val useCacio: Boolean = false,
    /**
     * 是否用 FCL 的 LWJGL 3.4.1（merged-modules + core jar + CallbackBridge 补丁 jar）。
     *
     * 原版 3.3.1 的 GLFW 会 loadLibrary("libglfw.so")，Android 上没有这个库；
     * FCL 的 3.4.1 GLFW 改为 loadLibrary("pojavexec")，由 libpojavexec 提供
     * glfwInit/窗口桥。关掉时回到 MC 自带的 3.3.1（会在 GLFW 初始化处
     * UnsatisfiedLinkError: libglfw.so）。
     */
    val useFclLwjgl: Boolean = true,
    /**
     * 版本 JSON 里 `arguments.jvm` 展开后的参数（Forge 的 module path 就在这里）。
     *
     * 这条链路的顺序要求很硬：`-p` / `--add-modules` / `--add-opens` 只能在
     * JNI_CreateJavaVM 时给，JVM 起来之后改不了。又因为一个进程只能建一次 JVM，
     * 所以「装 Forge 时要不要带这些参数」必须一次决定对。
     */
    val extraJvmArgs: List<String> = emptyList(),
    /** GC 档位，由 PerfProfile 决定；null 时退回 Serial（旧调用点）。 */
    val gc: PerfProfile.GcChoice? = null
)

sealed interface JvmStartResult {
    /** JVM 已创建，java.version 就是验收要显示的那一行。 */
    data class Ready(val javaVersion: String) : JvmStartResult
    data class Failed(val message: String) : JvmStartResult
}

/**
 * JVM 生命周期。真正的 JNI_CreateJavaVM 在 jni_bridge.cpp 里，
 * 这里只负责参数校验、libjvm 定位与错误翻译。
 *
 * 二进制目录约定（都由用户/CI 提供，仓库不携带）：
 *   filesDir/runtime/lib/server/libjvm.so   OpenJDK 的 JRE 副本（由 assets/runtime 解出）
 *   filesDir/runtime/lib/modules            没有它，JVM 起来也会立刻报找不到模块
 *   jniLibs/arm64-v8a 下的 .so                  同批 .so 的再放一份，供加载器按 soname 解析依赖
 *   filesDir/runtime/natives 下的 .so           LWJGL / GL4ES / Turnip
 *
 * 平台事实：JVM 创建后运行的是 HotSpot，它的类加载器只读 classpath 上的 jar，
 * 读不到 APK 里的 dex。所以「JVM 内入口」不能是 Kotlin 对象，必须是 jar 里的类；
 * 第 4 步接入的 FCLCore.jar 就是那个 jar。
 */
object JvmLauncher {

    init {
        // .so 名沿用 fclandroid：它是内部构建名，用户不可见；改名会牵动 CMake 与打包，收益为零。
        System.loadLibrary("fclandroid")
    }

    const val RESULT_OK = 0
    const val RESULT_LIBJVM_MISSING = -1
    const val RESULT_DLOPEN_FAILED = -2
    const val RESULT_CREATE_FAILED = -3
    const val RESULT_BRIDGE_MISSING = -4
    const val RESULT_BRIDGE_FAILED = -5
    const val RESULT_ALREADY_RUNNING = -6

    @JvmStatic
    external fun nativeStartJvm(libjvmPath: String, options: Array<String>, codeCacheMB: Int): Int

    @JvmStatic
    external fun nativeStopJvm()

    @JvmStatic
    external fun nativeRuntimeVersion(): String

    /** 在已创建的 JVM 里调用 mainClass.main(args)；会阻塞到游戏退出，必须后台线程调用。 */
    @JvmStatic
    external fun nativeRunMainClass(className: String, args: Array<String>, outputPath: String?): Int

    /**
     * 调 FCLBridge.initializeHooks()：libpojavexec 需要它填充 JVM 方法 hook 表，
     * 否则 hookExec 会跳到空指针。必须在 JVM 就绪后、跑 MC main 之前调用。
     *
     * nativeLibraryDir 用于 dlopen libfcl/libpojavexec；runtimeLibDir 指向解包后的
     * JRE lib 目录，先 RTLD_GLOBAL 打开 libjava.so，否则 initializeHooks 内部
     * 的 dlsym(RTLD_DEFAULT, "Java_java_lang_ProcessImpl_forkAndExec") 查不到符号。
     */
    @JvmStatic
    external fun nativeInitializeHooks(nativeLibraryDir: String, runtimeLibDir: String): Boolean

    @JvmStatic
    external fun nativeLastError(): String

    @JvmStatic
    external fun nativeAbiInfo(): String

    /** 按优先级找 libjvm.so：解包后的 JRE 优先，其次 jniLibs 里的那份。 */
    fun findLibjvm(runtimeRoot: File, nativeLibDir: File?): File? = buildList {
        add(File(runtimeRoot, "lib/server/libjvm.so"))
        add(File(runtimeRoot, "libjvm.so"))
        if (nativeLibDir != null) add(File(nativeLibDir, "libjvm.so"))
    }.firstOrNull { it.isFile }

    /** 供界面提前给出「缺 JVM」提示，避免走到创建 JVM 才失败。 */
    fun resolveLibjvm(context: Context, runtimeRoot: File): File? =
        findLibjvm(runtimeRoot, context.applicationInfo.nativeLibraryDir?.let(::File))

    /**
     * libnet.so 替身。只在缺失时复制，已有的（将来换成完整 JRE）不动。
     * 返回 true 表示补上了或本来就有。
     */
    private fun installNetStub(context: Context, runtimeRoot: File): Boolean {
        val target = File(runtimeRoot, "lib/libnet.so")
        // 2026-11-29 改：必须用我们自己的桩，不能用 JRE 自带的 libnet.so。
        // JRE 那份是 Linux 版，没有 bionic 的 reuseport_available()，
        // 而 libnio.so 引用了它 → UnsatisfiedLinkError，boot layer 直接起不来。
        // 桩（app/src/main/cpp/net_stub.c）导出了 reuseport_available() 返回 0。
        val src = File(context.applicationInfo.nativeLibraryDir ?: return false, "libnet.so")
        if (!src.isFile) {
            Log.w("MineportJVM", "libnet.so 桩没打进 APK：" + src.absolutePath)
            return false
        }
        if (target.isFile && target.length() == src.length()) return true
        target.parentFile?.mkdirs()
        return runCatching {
            src.copyTo(target, overwrite = true)
            Log.i("MineportJVM", "libnet.so 桩已覆盖：" + target.absolutePath + " (" + target.length() + " 字节)")
            true
        }.getOrElse {
            Log.w("MineportJVM", "补 libnet.so 失败", it)
            false
        }
    }

    fun start(context: Context, spec: JvmLaunchSpec): JvmStartResult {
        // 进程内 JVM 只创建一次：返回桌面后再次进游戏时，直接复用并回报同一个版本。
        val existing = nativeRuntimeVersion()
        if (existing.isNotBlank()) {
            Log.i("MineportJVM", "复用已存在的 JVM, java.version=" + existing)
            return JvmStartResult.Ready(existing)
        }

        // JDK 的 libnio.so 在 DT_NEEDED 里写着 libnet.so，这台裁剪 JRE 没带。
        // boot layer 一解析 java.naming 就会 dlopen 它，失败即进程 abort。
        // 这里把 APK 里的最小替身（app/src/main/cpp/net_stub.c）补进 runtime/lib。
        // libnet 不再用桩顶替：真库由 jniLibs 提供（java.net 的 63 个 JNI 入口），
        // libnio 缺的 11 个 helper 由 libnetcompat.so 提供（见 jni_bridge 的预载）。

        val libjvm = resolveLibjvm(context, spec.runtimeRoot)
            ?: return JvmStartResult.Failed(
                "缺少 JVM：在 ${spec.runtimeRoot.absolutePath} 与 nativeLibraryDir 下都没找到 libjvm.so。\n" +
                    "把 OpenJDK for Android 的 arm64 JRE 放到 app/src/main/assets/runtime/ 后再构建（见 docs/binaries.md）。"
            )

        val modules = File(spec.runtimeRoot, "lib/modules")
        if (!modules.isFile) {
            Log.w("MineportJVM", "缺少 ${modules.absolutePath}：JVM 可能创建失败或找不到 java.base")
        }

        val nativeLibDir = context.applicationInfo.nativeLibraryDir
        // APK 里的 arm64 .so（LWJGL / GL4ES / JRE 伴生库）由 extractNativeLibs 解到
        // nativeLibraryDir，必须排在解包目录前面，否则会先命中旧版/异架构的库。
        val libraryPath = buildList {
            if (!nativeLibDir.isNullOrBlank()) add(nativeLibDir)
            add(File(spec.runtimeRoot, "natives").absolutePath)
            // B12：HotSpot 自己也要按 java.library.path 找 libjvm 依赖（libjava/libnio/
            // libnet 等），解包目录的 lib/server 与 lib 都必须在搜索路径里，
            // 否则 System.loadLibrary 会落到 APK 的 nativeLibraryDir 找不到同名库。
            add(File(spec.runtimeRoot, "lib").absolutePath)
            add(File(spec.runtimeRoot, "lib/server").absolutePath)
        }.joinToString(":")

        // HotSpot 默认从 libjvm 所在位置推 java.home；这里显式指到解包目录，
        // 避免「libjvm 来自 jniLibs、模块来自 filesDir」时对不上。
        // 开了 cacio 时把 cacio 的两个 jar 放到 classpath 最前面：CTCToolkit 与
        // CTCSurfaceManager 必须在 AWT 初始化前可见，否则 agent 反射设置 toolkit 会失败。
        // Forge 的 BootstrapLauncher 会把 classpath 里的 jar 当模块扫描，
        // FCL 那套 lwjgl（lwjgl.jar + merged-modules）与 MC 自带的 lwjgl 包重名，
        // 模块层里会出现 org.lwjgl.glfw 找不到 GLFWImage 的怪问题。
        // Forge 实例直接用 MC 自带的 lwjgl 3.3.1 即可（原版跑得通的就是这一套）。
        val useFclLwjgl = spec.useFclLwjgl
        val classPath = buildList {
            if (spec.useCacio) {
                val cacioDir = File(spec.runtimeRoot, "cacio")
                listOf("cacio-shared-1.19.1-SNAPSHOT.jar", "cacio-tta-1.19.1-SNAPSHOT.jar")
                    .map { File(cacioDir, it) }
                    .filter { it.isFile }
                    .forEach { add(it) }
            }
            if (useFclLwjgl) {
                // 顺序有意义：patch jar 里的 CallbackBridge 要覆盖 merged jar 的同名类，
                // core 必须在 merged 前面（merged 缺 org.lwjgl.system.* 会 NoClassDefFoundError）。
                val lwjglDir = File(spec.runtimeRoot, "lwjgl")
                listOf(
                    "callbackbridge-patch.jar",
                    "lwjgl.jar",
                    // merged-modules 不单独进 classpath：它和 lwjgl.jar 的包互补但模块名冲突，
                    // 先合并成完整的 lwjgl.jar（见下面 mergeInto），否则不是 Struct 不见
                    // 就是 GLFWImage 不见。
                    // MC 1.20.1 还要用 openal（音频）、stb（纹理）、tinyfd（文件框）、
                    // freetype（字体）这些 LWJGL 模块，缺一个初始化就 NoClassDefFoundError。
                    "lwjgl-openal.jar",
                    "lwjgl-stb.jar",
                    "lwjgl-tinyfd.jar",
                    "lwjgl-freetype.jar"
                ).map { File(lwjglDir, it) }.filter { it.isFile }.forEach { add(it) }
            }
            // 例外：lwjgl-glfw 的 Java 类必须留着。
            // FCL 的运行时只提供 lwjgl.jar / merged-modules / openal / stb / tinyfd / freetype，
            // 没有 glfw 模块；而 Forge 的 early display（DisplayWindow）一上来就要
            // org.lwjgl.glfw.GLFWImage，缺了就 ServiceConfigurationError -> NoClassDefFoundError。
            // glfw 的 native 层本来就走 libpojavexec 的 CallbackBridge 补丁，3.3.1 的 Java 类足够用。
            addAll(spec.classPath.filterNot {
                useFclLwjgl && isMinecraftLwjglJar(it)
            })
        }
        // Forge 的 BootstrapLauncher 用 JarModuleFinder 从 classpath 里发现模块，
        // 而 ASM / LWJGL（含 FCL 打包的 lwjgl.jar）在 jar 内带 module-info.class，
        // 这条路读不出具名模块，会在启动时连环 FindException。先统一转成自动模块。
        // 把 merged-modules 里的 glfw/opengl 类并进 lwjgl.jar，凑出一个完整的 org.lwjgl 模块。
        if (useFclLwjgl) {
            val fclLwjglDir = File(spec.runtimeRoot, "lwjgl")
            val coreJar = File(fclLwjglDir, "lwjgl.jar")
            val mergedJar = File(fclLwjglDir, "lwjgl-3.4.1-merged-modules.jar")
            if (coreJar.isFile && mergedJar.isFile) {
                val moved = JarModuleFixer.mergeInto(coreJar, mergedJar)
                if (moved > 0) Log.i("MineportJVM", "lwjgl.jar 合并 merged：$moved 个 entry")
            }
        }
        JarModuleFixer.fix(classPath)
        // Forge 的 early display（DisplayWindow）在 Android 上必炸：它由 BootstrapLauncher 的
        // module layer 加载，而 ModuleClassLoader 只认同 configuration 里的模块 +
        // 父层模块 + platform loader —— classpath 对它完全不可见，org.lwjgl.glfw 包自然找不到。
        // Forge 官方给了开关：earlyWindowControl=false 时 ImmediateWindowHandler.load 直接装
        // DummyProvider，根本不进 ServiceLoader 分支（豆包的字节码取证）。
        if (spec.classPath.any { it.name.startsWith("bootstraplauncher") }) {
            ensureFmlConfig(spec.gameDir)
        }
        // Forge 的 early display 在独立的 module layer 里、看不到 classpath，
        // 把 lwjgl 类直接复制进它的 jar（详见 JarModuleFixer.injectClasses）。
        // fmlearlydisplay 不一定在 classPath 里（Forge 的库有些没有 downloads.artifact），
        // 所以额外把 files/libraries 传进去兜底扫描。
        // 第一个 classPath 元素是 versions/<id>/<id>.jar，路径里没有 libraries；
        // 挨个往上找，取第一个命中 libraries 的。
        val librariesDir = spec.classPath.firstNotNullOfOrNull { jar ->
            generateSequence(jar) { it.parentFile }.firstOrNull { it.name == "libraries" }
        }
        JarModuleFixer.injectLwjglIntoEarlyDisplay(librariesDir, classPath)
        // Forge 的 StartupNotification / 早期加载器会通过 ModuleClassLoader 问
        // org.lwjgl.glfw.GLFWErrorCallbackI，而 org.lwjgl 模块没有被任何 roots
        // requires，根本进不了 layer。把 glfw 与 system 两个包直接注入 fmlloader
        // （layer 里一定存在的模块），让它的 packageLookup 就地命中，不再穿透到
        // 平台 classloader。重复执行无害：injectClasses 内部按 entry 是否已存在跳过。
        if (librariesDir != null) {
            val fmlLoader = librariesDir.walkTopDown().firstOrNull {
                it.isFile && it.name.startsWith("fmlloader") && it.extension == "jar"
            }
            if (fmlLoader != null) {
                val n1 = JarModuleFixer.injectClasses(fmlLoader, classPath, "org/lwjgl/glfw/")
                val n2 = JarModuleFixer.injectClasses(fmlLoader, classPath, "org/lwjgl/system/")
                if (n1 + n2 > 0) {
                    Log.i("MineportJVM", "fmlloader 注入 lwjgl 类：glfw=$n1 system=$n2")
                }
            }
        }
        Log.i("MineportJVM", "classpath=" + classPath.size +
                " glfw=" + classPath.count { it.name.startsWith("lwjgl-glfw") } +
                " merged=" + classPath.count { it.name.contains("merged-modules") } +
                " fclLwjgl=" + classPath.count { it.parentFile?.name == "lwjgl" })

        val options = buildList {
            // Android 上起 HotSpot 的三件必做项，缺任何一个 JNI_CreateJavaVM 都返回 -1：
            // 1) -Xshare:off：Android 的 /system 下没有 classes.jsa，CDS 映射失败会直接让创建失败；
            // 2) -Dos.arch：Android 报的是 arm64，HotSpot 的 os::arch 只认 aarch64；
            // 3) -Duser.home / -Duser.dir：HotSpot 初始化要读/写当前目录，默认的 "/" 不可写。
            add("-Xshare:off")
            add("-Dos.name=Linux")
            add("-Dos.arch=" + if (System.getProperty("os.arch") == "arm64") "aarch64" else System.getProperty("os.arch"))
            add("-Dos.version=" + System.getProperty("os.version"))
            add("-Duser.home=" + spec.runtimeRoot.parentFile.absolutePath)
            add("-Duser.dir=" + spec.gameDir.absolutePath)
            add("-Djna.tmpdir=" + File(spec.gameDir, "tmp").apply { mkdirs() }.absolutePath)
            add("-Djava.home=" + spec.runtimeRoot.absolutePath)
            add("-Djava.class.path=" + classPath.joinToString(":") { it.absolutePath })
            add("-Djava.library.path=" + libraryPath)
            // LWJGL fork 用这个属性决定 GL 实现库；PojavRendererInit 靠库名识别 GL4ES，
            // 识别到才会调 nativeInitGl4esInternals 初始化 GL4ES 内部状态。不设它时
            // LWJGL 默认按 liblwjgl_opengl.so 处理，GL4ES 的 FBO 路径没初始化，
            // MC 建 Framebuffer 后会报 GL_FRAMEBUFFER_INCOMPLETE_ATTACHMENT。
            // 路线 C：GL 3.3 → GLES 3.2 直通层。libgl33passthrough 把 GL 3.3 入口
            // 直接转给系统 GLES（Mali 的 GLES 3.2 覆盖了 GL 3.3 的绝大部分），
            // 覆盖不足时会在启动早期就报缺函数——这正是我们要拿到的第一手数据。
            add(
                "-Dorg.lwjgl.opengl.libname=" +
                    if (spec.backend.equals("gl33", ignoreCase = true)) "libgl33passthrough.so"
                    else "libng_gl4es.so"
            )
            add("-Dfcl.instance.id=" + spec.instanceId)
            add("-Dfcl.game.dir=" + spec.gameDir.absolutePath)
            add("-Dfcl.assets.dir=" + spec.assetsDir.absolutePath)
            add("-Dfcl.version=" + spec.version)
            add("-Dfcl.username=" + spec.username)
            add("-Dfcl.width=" + spec.width)
            add("-Dfcl.height=" + spec.height)
            add("-Dfcl.render.backend=" + spec.backend)
            add("-Dfcl.shaders=" + if (spec.shaders) "on" else "off")
            add("-Djava.io.tmpdir=" + File(spec.gameDir, "tmp").apply { mkdirs() }.absolutePath)
            // Android/arm64 上改回 HotSpot 默认（压缩指针开启）：关掉时会用 64 位
            // 指针，在 Android 16 的 tagged-pointer 进程里更容易踩到 bionic 的
            // "Pointer tag truncated"（free 校验 tag）。
            // GC 按档位选：大堆用 G1（MaxGCPauseMillis 压到 20ms，避免世界加载时整秒卡顿），
            // 小内存机仍用 Serial（G1 的 remembered set 在 1GB 堆上反而更亏）。
            when (spec.gc) {
                PerfProfile.GcChoice.G1 -> {
                    add("-XX:+UseG1GC")
                    add("-XX:MaxGCPauseMillis=20")
                }
                PerfProfile.GcChoice.SERIAL, null -> add("-XX:+UseSerialGC")
            }
            // heap tagging 已由 AndroidManifest 的 allowNativeHeapPointerTagging=false
            // 在进程启动时关掉，C2 不再踩 free 的 tag 校验；恢复分层编译（默认），
            // 否则渲染线程跑在 C1 代码上会明显掉帧。此前的 C1-only 只是绕崩溃的临时手段。
            // 桌面 JVM 的 perf data 会往 /tmp 写 mmap 文件，Android 上默认目录不可写；
            // 关掉后少一条初始化路径，也避免启动时多一次文件系统探测。
            add("-XX:-UsePerfData")
            if (spec.useCacio && File(spec.runtimeRoot, "cacio/cacio-agent.jar").isFile) {
                // cacio 用 java agent 在 AWT 初始化前反射替换 Toolkit 与 GraphicsEnvironment，
                // 并把 headless 置为 false——没有这一步，Android 上的 AWT 会直接进 headless。
                add("-javaagent:" + File(spec.runtimeRoot, "cacio/cacio-agent.jar").absolutePath)
                add("-Djava.awt.headless=false")
            } else {
                // 明确无 AWT 窗口：桌面 mainClass 会探测 AWT，没有 headless 时可能去初始化
                // AWT 的 native 库（Android 上没有），提前说明由游戏自己接管画面。
                add("-Djava.awt.headless=true")
            }
            add("-Xmx" + spec.memoryMB + "m")
            // 初始堆压在物理内存的 1/8 内，启动更快，也避免低内存机一开始就换页。
            add("-Xms" + minOf(512, spec.memoryMB / 2).coerceAtLeast(128) + "m")
            // 版本自带 JVM 参数（Forge 的 module path / add-opens）放在最后：
            // 它们只影响模块与反射开放，与上面的堆设置互不干扰。
            addAll(spec.extraJvmArgs)
        }
        Log.i("MineportJVM", "libjvm=" + libjvm.absolutePath)
        Log.i("MineportJVM", "options=" + options.joinToString(" "))

        val code = nativeStartJvm(libjvm.absolutePath, options.toTypedArray(), spec.codeCacheMB)
        if (code == RESULT_OK) {
            val version = nativeRuntimeVersion().ifBlank { "unknown" }
            Log.i("MineportJVM", "JVM ready, java.version=" + version)
            // 窗口桥：libpojavexec.so（FCL/Pojav 的 GLFW/EGL 桥）导出
            // Java_org_lwjgl_glfw_CallbackBridge_* / FCLBridge_* / Surface_nativeGetBridgeSurfaceAWT。
            // 现在只加载进进程，等 Java 侧移植 CallbackBridge 后原生方法才能解析到它；
            // 加载失败不影响现有启动链路（GL 层仍会走 GLSurfaceView 路径）。
            runCatching { System.loadLibrary("pojavexec") }
                .onSuccess { Log.i("MineportJVM", "libpojavexec loaded (window bridge)") }
                .onFailure { Log.w("MineportJVM", "libpojavexec not loadable: " + it.message) }
            return JvmStartResult.Ready(version)
        }

        val detail = nativeLastError().ifBlank { "未知错误（code=" + code + "）" }
        return JvmStartResult.Failed(
            when (code) {
                RESULT_LIBJVM_MISSING -> "libjvm.so 不可读：" + detail
                RESULT_DLOPEN_FAILED ->
                    "dlopen libjvm.so 失败：" + detail +
                        "\n常见原因：缺依赖 .so（jniLibs 里要放同一批 JRE 库）、ABI 不是 arm64、16 KB 页未重打包。"
                RESULT_CREATE_FAILED ->
                    "JNI_CreateJavaVM 失败：" + detail +
                        "\n常见原因：java.home 指向的目录缺 lib/modules、-Xmx 超过进程可用内存。"
                RESULT_ALREADY_RUNNING -> "JVM 已在本进程创建过，不能重复创建。"
                else -> detail
            }
        )
    }

    fun abiInfo(): String = nativeAbiInfo()

    fun lastError(): String = nativeLastError()

    fun runMainClass(className: String, args: Array<String>, outputPath: String? = null): Int =
        nativeRunMainClass(className, args, outputPath)

    /** MC 自带的 lwjgl 3.3.1 类 jar（natives 除外）；用 FCL 3.4.1 时要从 classpath 里剔掉。 */
    private fun isMinecraftLwjglJar(file: File): Boolean =
        file.name.startsWith("lwjgl") &&
            file.name.contains("3.3.1") &&
            !file.name.contains("natives")

    /** 进程内 JVM 保留到进程结束（见 jni_bridge.cpp 里 nativeStopJvm 的注释）。 */
    fun stop() = nativeStopJvm()

    /**
     * 保证 `config/fml.toml` 里有 `earlyWindowControl = false`。
     *
     * 只在该键不存在时追加，不覆盖用户手改的配置。写入必须发生在 FMLLoader 读配置之前，
     * 所以在创建 JVM 之前调用；冷启动一次即可，之后 Forge 不会删掉这个键。
     */
    private fun ensureFmlConfig(gameDir: File) {
        runCatching {
            val cfgDir = File(gameDir, "config").apply { mkdirs() }
            val fml = File(cfgDir, "fml.toml")
            if (!fml.exists()) {
                fml.writeText("# Android：early display 拿不到 classpath 里的 org.lwjgl，关掉它用 DummyProvider。\nearlyWindowControl = false\n")
                Log.i("MineportJVM", "fml.toml 已创建：earlyWindowControl = false")
                return@runCatching
            }
            val text = fml.readText()
            // Forge 首次启动时已经生成过 fml.toml（earlyWindowControl = true），
            // 所以不能只在「键不存在」时追加，还要把已有的 true 纠正成 false。
            val re = Regex("(?m)^\\s*earlyWindowControl\\s*=.*$")
            if (re.containsMatchIn(text)) {
                val fixed = re.replace(text, "earlyWindowControl = false")
                if (fixed != text) {
                    fml.writeText(fixed)
                    Log.i("MineportJVM", "fml.toml 已纠正：earlyWindowControl = false")
                }
                return@runCatching
            }
            fml.appendText(if (text.endsWith("\n")) "earlyWindowControl = false\n" else "\nearlyWindowControl = false\n")
            Log.i("MineportJVM", "fml.toml 已追加：earlyWindowControl = false")
        }.onFailure { Log.w("MineportJVM", "写 fml.toml 失败", it) }
    }
}
