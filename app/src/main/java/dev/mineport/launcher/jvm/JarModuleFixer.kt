package dev.mineport.launcher.jvm

import android.util.Log
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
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
        if (base.startsWith("asm")) {
            val seg = base.split("-").dropLast(1)
            return "org.objectweb.asm" + if (seg.size > 1) "." + seg.drop(1).joinToString(".") else ""
        }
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
        ZipFile(jar).use { zip ->
            val entries = zip.entries().toList()
            if (entries.isEmpty()) return false
            val infoNames = entries.map { it.name }.filter {
                it == "module-info.class" ||
                    it.matches(Regex("META-INF/versions/\\d+/module-info.class"))
            }
            if (infoNames.isEmpty()) return false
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
                        val text = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                            .trimEnd() + "\r\nAutomatic-Module-Name: " + moduleName + "\r\n\r\n"
                        out.write(text.toByteArray())
                    } else {
                        zip.getInputStream(entry).use { it.copyTo(out) }
                    }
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
