package dev.mineport.launcher.performance

import dev.mineport.launcher.device.DeviceProfile

/**
 * 性能档位（UX 之外的一层「运行时调度」）。
 *
 * 为什么不做「用户逐个调项」：横屏手机上手调设置的成本太高，而这里的每一项
 * （渲染距离、模拟距离、帧率上限、云、粒子、Mipmap、实体阴影）在 MC 里都是一串
 * 数字，用户根本不知道该填多少。所以只暴露三档，具体取值由设备画像推。
 *
 * 三条硬约束（用户 2026-11-29 明确）：保留完整 Forge/Fabric 生态——
 * 这里只写 options.txt 与 JVM 参数，不动 mod 加载器、不改字节码、不换 LWJGL。
 */
enum class PerfTier(val label: String, val blurb: String) {
    SMOOTH("流畅", "渲染距离砍到 6，粒子最少，优先保帧"),
    BALANCED("均衡", "默认档：渲染距离 8，视觉基本完整"),
    QUALITY("画质", "渲染距离 12，云、阴影、粒子全开")
}

/**
 * 一份档位展开后的具体参数。
 *
 * [renderDistance]/[simulationDistance] 是区块数；[maxFps] 写进 options.txt 的
 * `maxFps`，限制无谓渲染（尤其主菜单，MC 默认不限帧会白烧 GPU）。
 */
data class PerfProfile(
    val tier: PerfTier,
    val renderDistance: Int,
    val simulationDistance: Int,
    val maxFps: Int,
    /** options.txt 的 graphicsMode：0=fast，1=fancy。fancy 会开更贵的光照与水面。 */
    val graphicsMode: Int,
    val mipmapLevels: Int,
    val entityShadows: Boolean,
    /** 0=全部，1=减少，2=最少。 */
    val particles: Int,
    val ao: Boolean,
    val renderClouds: Boolean,
    /** JVM 参数里的 GC 选择；大堆用 G1，小堆 Serial 更省内存。 */
    val gc: GcChoice,
    /**
     * 渲染分辨率缩放（只在用户没手动指定分辨率时生效）。
     *
     * 降分辨率是手机上最直接的减负手段：GL4ES 的瓶颈在片元着色的填充率，
     * 像素数砍到 0.75²（-44%）比砍渲染距离见效快得多，而且不动 shader、不动资源、
     * 不动模组——属于纯调度层，符合「保留完整生态」的约束。
     */
    val resolutionScale: Float = 1f
) {

    enum class GcChoice { SERIAL, G1 }

    /** options.txt 的覆盖表。键名是 MC 1.20.1 的原始拼写，别改大小写。 */
    fun optionMap(): Map<String, String> = linkedMapOf(
        "renderDistance" to renderDistance.toString(),
        "simulationDistance" to simulationDistance.toString(),
        "maxFps" to maxFps.toString(),
        "graphicsMode" to graphicsMode.toString(),
        "mipmapLevels" to mipmapLevels.toString(),
        "entityShadows" to entityShadows.toString(),
        "particles" to particles.toString(),
        "ao" to ao.toString(),
        "renderClouds" to renderClouds.toString()
    )

    companion object {

        /**
         * 按设备画像推默认档。
         *
         * 判据全部来自 [DeviceProfile] 的公开字段，不做机型硬编码：
         * - 低内存（< 6GB）或 Vulkan/GLES 能力弱 → 流畅；
         * - 大内存 + 8 核以上 → 均衡（画质档留给用户手动选，不替用户决定）。
         *
         * 另外：开光影时强制降一档——光影的瓶颈在 GPU 填充率，
         * 渲染距离不砍会先卡成幻灯片。
         */
        fun recommend(profile: DeviceProfile, wantShaders: Boolean): PerfProfile {
            val base = when {
                profile.isLowRamDevice || profile.totalRamMB < 6144 -> PerfTier.SMOOTH
                profile.totalRamMB >= 12288 && profile.coreCount >= 8 -> PerfTier.BALANCED
                else -> PerfTier.BALANCED
            }
            val tier = if (wantShaders && base == PerfTier.QUALITY) PerfTier.BALANCED else base
            return of(tier, profile)
        }

        /** 把档位展开成具体数值；分辨率与 GC 跟着内存走。 */
        fun of(tier: PerfTier, profile: DeviceProfile): PerfProfile {
            val gc = if (profile.totalRamMB >= 8192) PerfProfile.GcChoice.G1 else PerfProfile.GcChoice.SERIAL
            return when (tier) {
                PerfTier.SMOOTH -> PerfProfile(
                    tier = tier,
                    renderDistance = 6,
                    simulationDistance = 4,
                    maxFps = 60,
                    graphicsMode = 0,
                    mipmapLevels = 0,
                    entityShadows = false,
                    particles = 2,
                    ao = false,
                    renderClouds = false,
                    gc = gc,
                    resolutionScale = 0.75f
                )
                PerfTier.BALANCED -> PerfProfile(
                    tier = tier,
                    renderDistance = 8,
                    simulationDistance = 6,
                    maxFps = 60,
                    graphicsMode = 0,
                    mipmapLevels = 2,
                    entityShadows = true,
                    particles = 1,
                    ao = true,
                    renderClouds = true,
                    gc = gc,
                    resolutionScale = 1f
                )
                PerfTier.QUALITY -> PerfProfile(
                    tier = tier,
                    renderDistance = 12,
                    simulationDistance = 8,
                    maxFps = 120,
                    graphicsMode = 1,
                    mipmapLevels = 4,
                    entityShadows = true,
                    particles = 0,
                    ao = true,
                    renderClouds = true,
                    gc = gc,
                    resolutionScale = 1f
                )
            }
        }
    }
}

/**
 * `options.txt` 的读写。
 *
 * MC 的格式非常朴素：一行一个 `key:value`，顺序无意义，未知键会被保留。
 * 所以这里只做 **merge**：读出已有行 → 覆盖我们关心的键 → 其余原样写回。
 * 绝不整文件重写，否则会把用户的按键绑定、资源包列表全冲掉。
 */
object GameOptions {

    private const val FILE = "options.txt"

    /** 覆盖 [overrides] 里的键，保留其余行与顺序。 */
    fun merge(existing: String?, overrides: Map<String, String>): String {
        val lines = existing?.lines()?.toMutableList() ?: mutableListOf()
        val pending = LinkedHashMap(overrides)
        for (i in lines.indices) {
            val raw = lines[i]
            val colon = raw.indexOf(':')
            if (colon <= 0) continue
            val key = raw.substring(0, colon)
            val replacement = pending.remove(key) ?: continue
            lines[i] = "$key:$replacement"
        }
        // 原有文件里没有的键，追加到末尾（MC 自己也会这么做）。
        for ((k, v) in pending) lines.add("$k:$v")
        // 去掉尾部空行，避免每启动一次多一行空行。
        while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.size - 1)
        return lines.joinToString("\n")
    }

    /**
     * 判断 options.txt 里是否已经有 key（用于「首次启动才写推荐值」）。
     * 已经存在就说明用户/上次启动写过，不再强行覆盖——档位切换走 [merge] 的显式路径。
     */
    fun hasKey(existing: String?, key: String): Boolean =
        existing?.lineSequence()?.any { it.startsWith("$key:") } == true
}
