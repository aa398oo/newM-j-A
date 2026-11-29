package dev.mineport.launcher.data

import dev.mineport.launcher.mod.ModCompat
import java.io.File

/**
 * 实例完整性自检。
 *
 * 为什么需要：用户点「启动」之后才发现缺文件，表现是黑屏或一句
 * `ClassNotFoundException`，完全无法自救。这里在启动前把「能不能启动」需要的
 * 东西逐项查一遍，缺什么直接说清楚——这是 M2「Fabric 能跑」的前置保障。
 *
 * 只查必要项，不做全量校验（几万个资源文件逐个 stat 太慢）：
 * 版本 json、客户端 jar、assets index 文件、libraries 目录、游戏目录。
 */
object InstanceHealth {

    /** 这些由加载器/游戏本身提供，不需要用户装。 */
    private val BUILTIN_DEPENDS = setOf(
        "minecraft", "fabricloader", "fabric", "java", "forge", "neoforge", "quilt_loader"
    )

    /** 单项检查结果。[detail] 在失败时给出可执行的提示（路径或建议）。 */
    data class Item(val label: String, val ok: Boolean, val detail: String)

    /** 版本 id 的解析与 [dev.mineport.launcher.game.MinecraftLauncher] 保持一致。 */
    fun versionIdOf(instance: GameInstance): String = instance.loaderVersion ?: instance.minecraftVersion

    fun check(filesDir: File, instance: GameInstance): List<Item> {
        val versionId = versionIdOf(instance)
        val versionDir = File(filesDir, "versions/$versionId")
        val json = File(versionDir, "$versionId.json")
        val clientJar = File(versionDir, "$versionId.jar")

        return listOf(
            Item(
                label = "版本配置",
                ok = json.isFile,
                detail = if (json.isFile) versionId else "缺少 ${json.absolutePath}，重装一次这个版本"
            ),
            Item(
                label = "客户端 jar",
                ok = clientJar.isFile,
                detail = if (clientJar.isFile) versionId else "缺少 ${clientJar.absolutePath}"
            ),
            Item(
                label = "资源索引",
                ok = assetIndexOk(filesDir, json),
                detail = "assets/indexes 下要有 index 文件，否则进游戏是紫黑方块"
            ),
            Item(
                label = "依赖库",
                ok = File(filesDir, "libraries").isDirectory,
                detail = "libraries/ 目录缺失，需要重新安装"
            ),
            Item(
                label = "游戏目录",
                ok = File(filesDir, "instances/${instance.gameDirName}").isDirectory,
                detail = instance.gameDirName
            ),
            loaderItem(filesDir, instance),
            glItem(filesDir, instance),
            depsItem(filesDir, instance),
            // 模组目录不算失败项：没装过模组的实例本来就没有 mods/，
            // 装上第一个模组时 ContentInstaller 会自动 mkdirs。
            Item(
                label = "模组目录",
                ok = true,
                detail = if (File(filesDir, "instances/${instance.gameDirName}/mods").isDirectory) {
                    "已就绪"
                } else {
                    "还没有 mods/，装第一个模组时会自动创建"
                }
            )
        )
    }


    /**
     * 加载器库检查。
     *
     * 原版不需要；Fabric/Quilt 看 `libraries/net/fabricmc/fabric-loader`，
     * Forge/NeoForge 看 `libraries/net/minecraftforge` / `net/neoforged`。
     * 目录存在就算过——具体版本对不上的情况交给启动时的缺库拦截（D130）去报。
     */
    private fun loaderItem(filesDir: File, instance: GameInstance): Item {
        val dir = when (instance.loader) {
            Loader.VANILLA -> return Item("加载器库", true, "原版，不需要")
            Loader.FABRIC, Loader.QUILT -> File(filesDir, "libraries/net/fabricmc")
            Loader.FORGE -> File(filesDir, "libraries/net/minecraftforge")
            Loader.NEOFORGE -> File(filesDir, "libraries/net/neoforged")
        }
        return if (dir.isDirectory) {
            Item("加载器库", true, instance.loader.displayName)
        } else {
            Item(
                "加载器库",
                false,
                "缺少 ${dir.absolutePath}，" + instance.loader.displayName + " 的启动库没装好"
            )
        }
    }

    /**
     * GL 兼容体检：扫 mods/ 里的 jar，按 `fabric.mod.json` 的 id 判断有没有
     * 需要 GL 3.3 的模组。
     *
     * 这是「装完 Sodium 黑屏才发现」的兜底——安装前的提示（ModCompat.warningText）
     * 只覆盖从下载页装的情况，用户自己拖 jar 进 mods/ 是绕过去的。
     */
    private fun glItem(filesDir: File, instance: GameInstance): Item {
        val modsDir = File(filesDir, "instances/${instance.gameDirName}/mods")
        // 被禁用的（.jar.disabled）不参与体检：它本来就不该被游戏加载。
        val jars = modsDir.listFiles { f ->
            f.isFile && f.name.endsWith(".jar", ignoreCase = true)
        }
            ?: return Item("GL 兼容", true, "还没有模组")
        if (jars.isEmpty()) return Item("GL 兼容", true, "还没有模组")
        val bad = jars.mapNotNull { jar ->
            ModCompat.readFabricModId(jar)?.takeIf { ModCompat.isGl33Mod(it) }?.let { jar.name }
        }
        return if (bad.isEmpty()) {
            Item("GL 兼容", true, "${jars.size} 个模组，没有需要 GL 3.3 的")
        } else {
            Item(
                "GL 兼容",
                false,
                "装了需要 GL 3.3 的模组（${bad.joinToString("、")}），" +
                    "当前渲染栈只有 GL 2.1，可能黑屏或进世界崩溃"
            )
        }
    }

    /**
     * 前置依赖体检：Fabric mod 的 `fabric.mod.json` 里 `depends` 声明的 mod 有没有装。
     *
     * 缺前置的表现是进世界时 `NoSuchMethodError` / 某个 mixin 注入失败，
     * 报错完全指不到「你少装了一个前置」，所以值得在启动前先说。
     */
    private fun depsItem(filesDir: File, instance: GameInstance): Item {
        val modsDir = File(filesDir, "instances/${instance.gameDirName}/mods")
        val jars = modsDir.listFiles { f ->
            f.isFile && f.name.endsWith(".jar", ignoreCase = true)
        } ?: return Item("模组依赖", true, "还没有模组")
        if (jars.isEmpty()) return Item("模组依赖", true, "还没有模组")

        val present = jars.mapNotNullTo(HashSet()) { ModCompat.readFabricModId(it) }
        val missing = LinkedHashMap<String, MutableList<String>>()
        for (jar in jars) {
            val deps = ModCompat.readFabricDepends(jar) ?: continue
            for (dep in deps) {
                // 加载器自己提供的东西不算缺失。
                if (dep in BUILTIN_DEPENDS || dep in present) continue
                missing.getOrPut(dep) { mutableListOf() }.add(jar.name)
            }
        }
        if (missing.isEmpty()) return Item("模组依赖", true, "${jars.size} 个模组的前置都齐")

        val text = missing.entries.take(3).joinToString("；") { (dep, by) ->
            dep + "（" + by.first() + " 需要）"
        }
        val more = if (missing.size > 3) " 等 " + missing.size + " 个" else ""
        return Item("模组依赖", false, "缺少前置：$text$more")
    }

    /** 全部通过才算健康。 */
    fun isHealthy(items: List<Item>): Boolean = items.all { it.ok }

    /** 第一条失败项，用于卡片上的短提示。 */
    fun firstProblem(items: List<Item>): Item? = items.firstOrNull { !it.ok }

    /**
     * 资源索引检查：先读版本 json 里的 `assetIndex.id`，再确认
     * `assets/indexes/<id>.json` 存在。
     *
     * 读不出 json 时不在这里报错（版本配置那一项会报），返回 true 避免重复报警。
     */
    private fun assetIndexOk(filesDir: File, versionJson: File): Boolean {
        if (!versionJson.isFile) return true
        val indexId = runCatching {
            val text = versionJson.readText()
            // 只为取一个字段，不值得引入解析器：用正则取 "assetIndex" 块里的 "id"。
            val block = Regex("\"assetIndex\"\\s*:\\s*\\{[^}]*\\}").find(text)?.value ?: return true
            Regex("\"id\"\\s*:\\s*\"([^\"]+)\"").find(block)?.groupValues?.getOrNull(1)
        }.getOrNull() ?: return true

        val indexFile = File(filesDir, "assets/indexes/$indexId.json")
        return indexFile.isFile
    }
}
