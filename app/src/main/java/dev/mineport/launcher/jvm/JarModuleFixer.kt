package dev.mineport.launcher.jvm

import android.util.Log
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 把 classpath 上的「具名模块 jar」改写成「自动模块」。
 *
 * 背景（2026-11-29 真机实测，Forge 1.20.1）：
 * JNI 的 JNI_CreateJavaVM 不认 `--module-path`（那是 java 启动器的选项，
 * ignoreUnrecognized 时被静默丢弃），`-Djdk.module.path` 也被 HotSpot 显式无视，
 * 所以 boot layer 里没有任何第三方模块。Forge 的 BootstrapLauncher 退而用
 * `cpw.mods.cl.JarModuleFinder` 从 `java.class.path` 的 jar 里发现模块，
 * 而 ASM 9.x / LWJGL 3.x（以及 FCL 打包的 lwjgl.jar）都在 jar 里带
 * `module-info.class`（有的是 `META-INF/versions/9/module-info.class`），
 * JarModuleFinder 这条路读不出这些具名模块，于是启动时连环报：
 *
 *   FindException: Module org.objectweb.asm.util not found, required by org.spongepowered.mixin
 *   FindException: Module org.lwjgl not found, required by org.lwjgl.freetype
 *
 * 处理：删掉 module-info.class、在 MANIFEST 里写 `Automatic-Module-Name`。
 * 自动模块按 MANIFEST 里的名字注册，模块名与原来一致，依赖方照旧能找到。
 *
 * 幂等：没有 module-info 的 jar 直接跳过，不会反复重写。
 */
object JarModuleFixer {

    private const val TAG = "MineportGame"

    /**
     * 把 [extra] 里 base 没有的 entry 复制进 [base]，返回新增数量。
     *
     * FCL 的 lwjgl 拆成两个互补的 jar：lwjgl.jar 只有 org.lwjgl.system.*（含 Struct），
     * lwjgl-3.4.1-merged-modules.jar 只有 org.lwjgl.glfw/opengl/...（含 GLFWImage），
     * 两者都被 JarModuleFinder 当成模块时只能有一个活下来（同名或包冲突），
     * 于是要么 Struct 不见、要么 GLFWImage 不见。合并成一个 jar 就没有这个问题。
     */
    fun mergeInto(base: File, extra: File): Int {
        if (!base.isFile || !extra.isFile || base.absolutePath == extra.absolutePath) return 0
        val existing = HashSet<String>()
        ZipInputStream(base.inputStream().buffered()).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                existing.add(e.name)
            }
        }
        val missing = ArrayList<Pair<String, ByteArray>>()
        ZipInputStream(extra.inputStream().buffered()).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                if (e.isDirectory || e.name in existing) continue
                missing.add(e.name to zin.readBytes())
            }
        }
        if (missing.isEmpty()) return 0
        val tmp = File(base.parentFile, base.name + ".merge")
        ZipInputStream(base.inputStream().buffered()).use { zin ->
            ZipOutputStream(tmp.outputStream().buffered()).use { out ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    if (e.isDirectory) continue
                    out.putNextEntry(ZipEntry(e.name))
                    zin.copyTo(out)
                    out.closeEntry()
                }
                for ((name, bytes) in missing) {
                    out.putNextEntry(ZipEntry(name))
                    out.write(bytes)
                    out.closeEntry()
                }
            }
        }
        base.delete()
        return if (tmp.renameTo(base)) missing.size else 0
    }

    fun fix(jars: Collection<File>): Int {
        var changed = 0
        for (jar in jars) {
            if (!jar.isFile || jar.extension != "jar") continue
            val moduleName = moduleNameFor(jar.name) ?: continue
            val ok = runCatching { toAutomaticModule(jar, moduleName) }
                .onFailure { Log.w(TAG, "转自动模块失败：" + jar.name, it) }
                .getOrDefault(false)
            if (ok) {
                changed++
                Log.i(TAG, "jar 已转自动模块：" + jar.name + " -> " + moduleName)
            }
        }
        return changed
    }

    /**
     * 从文件名推模块名（去掉版本号 / classifier）。
     *
     * - `asm` / `asm-commons` … → `org.objectweb.asm[.x]`（ASM 官方模块名）
     * - `lwjgl` / `lwjgl-3.4.1` / `lwjgl-3.4.1-merged-modules` → `org.lwjgl`
     * - `lwjgl-openal` / `lwjgl-freetype` … → `org.lwjgl.<x>`
     * - `lwjgl-glfw-3.3.1-natives-linux` → `org.lwjgl.glfw.natives`
     */
    fun moduleNameFor(fileName: String): String? {
        if (!fileName.endsWith(".jar")) return null
        val base = fileName.removeSuffix(".jar")
        // natives jar 里只有 .so/.dll，没有类；而且 linux/windows 两份会被推成同一个模块名
        // （org.lwjgl.xxx.natives），触发 ResolutionException: reads more than one module。
        // 直接跳过，让它们留在 classpath 当普通资源就行。
        if (base.contains("-natives-")) return null
        if (base.startsWith("asm")) {
            val seg = base.split("-").dropLast(1)
            // asm-analysis 的官方模块名是 org.objectweb.asm.tree.analysis（包在 tree 下面），
            // 直接拼成 org.objectweb.asm.analysis 会让 mixin 的
            // requires org.objectweb.asm.tree.analysis 解析失败：Module ... not found。
            if (seg.size > 1 && seg[1] == "analysis") return "org.objectweb.asm.tree.analysis"
            return "org.objectweb.asm" + if (seg.size > 1) "." + seg.drop(1).joinToString(".") else ""
        }
        // merged-modules 里打包了 glfw/opengl/system 等多个包，但模块名不能再叫 org.lwjgl：
        // FCL 同时给了 lwjgl.jar（核心）与 lwjgl-3.4.1-merged-modules.jar，
        // 两者都叫 org.lwjgl 会互相顶掉，先加载的那个决定包里有什么，
        // 结果就是 GLFWImage 这类只在 merged 里的类莫名其妙找不到。
        if (base.contains("-merged-modules")) return "org.lwjgl.merged"
        if (base == "lwjgl" || base.startsWith("lwjgl-")) {
            val isNatives = base.contains("-natives-")
            val head = if (isNatives) base.substringBefore("-natives-") else base
            val rest = head.removePrefix("lwjgl").removePrefix("-")
            // 余下第一段是版本号（lwjgl-3.4.1 / lwjgl-3.4.1-merged-modules）就说明是核心模块，
            // 否则是子模块名（lwjgl-openal / lwjgl-glfw）。
            val first = rest.substringBefore("-")
            val core = first.isEmpty() || first.firstOrNull()?.isDigit() == true
            var mod = if (core) "org.lwjgl" else "org.lwjgl." + first
            if (isNatives) mod += ".natives"
            return mod
        }
        return null
    }

    /** 返回 true 表示真的改写了。 */
    private fun toAutomaticModule(jar: File, moduleName: String): Boolean {
        // 注意：没有 module-info 的 jar 同样要写 Automatic-Module-Name。
        // lwjgl.jar 就是这种情况——它没有 module-info，自动模块名会退化成文件名 "lwjgl"，
        // 而 Forge 的 org.lwjgl.freetype requires org.lwjgl，于是 FindException 或
        // 干脆通过别的方式解析出一个没有 glfw 包的模块，GLFWImage 就找不到了。
        ZipFile(jar).use { zip ->
            val entries = zip.entries().toList()
            if (entries.isEmpty()) return false
            val infoNames = entries.map { it.name }.filter {
                it == "module-info.class" ||
                    it.matches(Regex("META-INF/versions/\\d+/module-info.class"))
            }
            // 没有 module-info 也要写 Automatic-Module-Name：
            // lwjgl.jar 没有 module-info，不写的话自动模块名会退化成文件名 "lwjgl"，
            // 而 Forge 的 org.lwjgl.freetype requires org.lwjgl —— 名字对不上，
            // resolve 出来的模块里没有 glfw 包，GLFWImage 就找不到。
            val manifestEntry = entries.firstOrNull {
                it.name.equals("META-INF/MANIFEST.MF", ignoreCase = true)
            }
            val currentManifest = manifestEntry?.let {
                zip.getInputStream(it).bufferedReader().use { r -> r.readText() }
            } ?: ""
            if (infoNames.isEmpty() &&
                currentManifest.contains("Automatic-Module-Name: " + moduleName, ignoreCase = true)
            ) {
                return false
            }
            val tmp = File(jar.parentFile, jar.name + ".tmp")
            ZipOutputStream(tmp.outputStream()).use { out ->
                for (entry in entries) {
                    if (entry.name in infoNames) continue
                    if (entry.isDirectory) {
                        out.putNextEntry(ZipEntry(entry.name))
                        out.closeEntry()
                        continue
                    }
                    out.putNextEntry(ZipEntry(entry.name))
                    if (entry.name.equals("META-INF/MANIFEST.MF", ignoreCase = true)) {
                        // 先删掉可能已经写过的 Automatic-Module-Name：
                        // 之前的版本把 merged-modules 也写成了 org.lwjgl，需要能改回来。
                        val raw = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                        val kept = raw.split("\r\n").filterNot {
                            it.startsWith("Automatic-Module-Name:", ignoreCase = true)
                        }.joinToString("\r\n").trimEnd()
                        val text = kept + "\r\nAutomatic-Module-Name: " + moduleName + "\r\n\r\n"
                        out.write(text.toByteArray())
                    } else {
                        zip.getInputStream(entry).use { it.copyTo(out) }
                    }
                    out.closeEntry()
                }
                // jar 里连 MANIFEST 都没有时补一个，否则 AMN 无处可写
                if (manifestEntry == null) {
                    out.putNextEntry(ZipEntry("META-INF/MANIFEST.MF"))
                    out.write(
                        ("Manifest-Version: 1.0\r\nAutomatic-Module-Name: " + moduleName + "\r\n\r\n")
                            .toByteArray()
                    )
                    out.closeEntry()
                }
            }
            if (!tmp.renameTo(jar)) {
                tmp.copyTo(jar, overwrite = true)
                tmp.delete()
            }
        }
        return true
    }
}
