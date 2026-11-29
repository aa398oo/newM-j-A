package dev.mineport.launcher.data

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
            )
        )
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
