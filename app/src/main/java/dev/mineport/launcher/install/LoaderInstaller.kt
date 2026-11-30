package dev.mineport.launcher.install

import dev.mineport.launcher.data.GameInstance
import dev.mineport.launcher.data.Loader
import java.io.File

/**
 * 模组加载器安装器的统一入口——**重写加载器时从这里开始**。
 *
 * 现在的实现只有 Fabric（[FabricInstaller]）。Forge / NeoForge 曾经有一份完整的
 * 实现（install_profile 解析 + 6 个 processor + 模块系统修补），但它在 Android 的
 * 裁剪 JRE 上没跑通，而且跟这个接口的「下载 + 解压」模型不兼容（Forge 要走官方
 * installer 的 processor 链），所以整份删掉了，只留这个空位。
 *
 * 重写 Forge 时按三步走：
 *
 * 1. 新建 `ForgeInstallerV2 : LoaderInstaller`，`loader = Loader.FORGE`；
 * 2. 在 [LoaderInstallers.all] 里加一行；
 * 3. 安装页（VersionInstallScreen）的加载器行按 [LoaderInstallers.isSupported] 判断，
 *    会自动从「暂未支持」变成「点击选择」——UI 不用改。
 *
 * 另外两条经验也记在这里，免得以后重新踩：
 *
 * - **模块系统**：Forge 的 `BootstrapLauncher` 用 `JarModuleFinder` 从
 *   `java.class.path` 发现模块，而 classpath 里带 `module-info.class` 的 jar
 *   （ASM、LWJGL）它读不出具名模块，会连环 `FindException`。当时是删掉 jar 里的
 *   `module-info.class` 并写 `Automatic-Module-Name` 绕过去的，但那会让 jar 退化成
 *   自动模块、`requires` 全靠包名猜——重写时优先考虑「把 `org.lwjgl` 注册成
 *   roots」这条没试完的路（见台账 D142）。
 * - **early display**：`DisplayWindow` 在 Android 上必炸（module layer 看不见
 *   classpath）。Forge 官方有 `config/fml.toml` 的 `earlyWindowControl = false`
 *   开关，`ImmediateWindowHandler.load` 会直接装 DummyProvider，不进 ServiceLoader。
 *   这条对原版无影响，重写时可以直接复用。
 */
interface LoaderInstaller {

    /** 这个安装器负责哪个加载器。 */
    val loader: Loader

    /** 是否支持这个 Minecraft 版本。 */
    fun supports(minecraftVersion: String): Boolean

    /**
     * 安装加载器，返回写进实例 `loaderVersion` 的版本 id。
     *
     * 约定：原版本体已经装好（`versions/<mc>/<mc>.json` 存在）；这里只负责加载器那一层。
     */
    suspend fun install(
        rootDir: File,
        minecraftVersion: String,
        onStage: (String) -> Unit
    ): Result<String>
}

/** 已注册的加载器安装器。**加新加载器只改这里。** */
object LoaderInstallers {

    /**
     * 所有已注册的安装器。安装页按这个列表**动态生成**加载器行——
     * 加一个实现、在这里加一行，UI 自动多一行，不用改界面代码。
     */
    val all: List<LoaderInstaller> = listOf(FabricInstaller())

    fun forLoader(loader: Loader): LoaderInstaller? = all.firstOrNull { it.loader == loader }

    /** 安装页用它决定加载器行是「点击选择」还是「暂未支持」。 */
    fun isSupported(loader: Loader, minecraftVersion: String): Boolean =
        forLoader(loader)?.supports(minecraftVersion) == true

    private class FabricInstaller : LoaderInstaller {

        override val loader: Loader = Loader.FABRIC

        // Fabric 的 loader 版本列表是运行时从 meta 服务拉的，这里不预先限制。
        override fun supports(minecraftVersion: String): Boolean = true

        override suspend fun install(
            rootDir: File,
            minecraftVersion: String,
            onStage: (String) -> Unit
        ): Result<String> = FabricLoaderInstaller.install(
            rootDir = rootDir,
            minecraftVersion = minecraftVersion,
            loaderVersion = null,
            onStage = onStage
        )
    }
}
