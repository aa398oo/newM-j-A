# Forge 后置备忘（M5 用，现在不要动手）

> 状态：**后置**。按 D142 与 `项目纲领.md` M5，Forge 排到 beta 版本前专项，当前主线是 M2（Fabric + 模组）与 M3（性能达标）。
> 本文只记「到时候怎么做」，避免 M5 时重新调研一遍。

## 一、安装：不要自己写，调官方 installer

**结论**：`forge-<mcver>-<forgever>-installer.jar` 自带 headless 安装，我们的代码只需要起一个 JVM 调它。

**PC 实测（2026-11-29 通过）**：

```bash
java -jar forge-1.20.1-47.2.0-installer.jar --installClient <gameDir>
```

它会自己完成：下载 client.jar → 下载 profile 的 46 个 libraries（含 `fmlcore` / `javafmllanguage` / `lowcodelanguage` / `mclanguage` / `forge-universal`，这些 `version.json` 里没有）→ 跑 6 个 client processor（installertools ×3 / jarsplitter / FART / binarypatcher）→ 写 `versions/<forge-id>/<forge-id>.json` → 注入 `launcher_profiles.json`。

**我们需要的代码（约 40 行）**：
1. 下载 installer jar（缓存，已有则复用）
2. `JvmLauncher.start` + `runMainClass("net.minecraftforge.installer.SimpleInstaller", ["--installClient", gameDir])`
3. 校验 `versions/<forge-id>/<forge-id>.json` 生成
4. 建 `GameInstance(loader = Loader.FORGE, loaderVersion = <forge-id>)`

**换 MC / Forge 版本只改 URL 里的版本号**，别的不用动。

## 二、启动：模块层是唯一的硬骨头

装好之后启动会卡在 `BootstrapLauncher` 建模块层时看不见 classpath 的 `org.lwjgl`（`NoClassDefFoundError: GLFWErrorCallbackI`）。

**根因**（D141/D142 已查清）：`Expression`/`ModuleClassLoader` 的三级查找 = packageLookup（同 configuration + 被 reads + 导出该包）→ parentLoaders（父层模块）→ platform loader；**app classpath 的 unnamed 模块完全不在链条里**，而 `JNI_CreateJavaVM` 不支持 `--module-path`（`ignoreUnrecognized` 会静默丢掉），`-Djdk.module.path` 被 HotSpot 显式无视。

**已试过且无效**（别再试）：
- `--module-path=` 各种写法（JNI 下被忽略）
- `-Djdk.module.path`（HotSpot 打印 `Ignoring system property options`）
- `-Dfml.earlyprogresswindow=false`（1.20.1 没这个常量）
- 把 lwjgl 类注入 `fmlloader` / `fmlearlydisplay` jar（不是那个模块在加载）
- `-DignoreList=` 追加 lwjgl（没解决包可见性）
- 整批 `--add-opens`/`--add-exports` 的 target 改写（已能生效，但不解决模块缺类）

**还没试的两条**：
1. **`-DlegacyClassPath=<全部 jar 用 : 拼>`** —— `BootstrapLauncher` 用 `System.getProperty("legacyClassPath", System.getProperty("java.class.path"))`，显式喂它可能让它把 lwjgl 也纳入。
2. **把 `org.lwjgl` 注册成 root modules** —— `Configuration.resolveAndBind(finder, ModuleFinder.ofSystem(), roots)` 的 roots 来自 profile，需要改 `BootstrapLauncher` 或造一个 `module-info` 让它被 requires。

**已经解决、别再踩的**：
- `--add-opens` 的 target **不能**一律换成 `ALL-UNNAMED`（调用方是具名模块 `cpw.mods.securejarhandler`），要原 target + 追加 ALL-UNNAMED 两条
- `--add-modules` / `--add-exports` 必须粘成 `--opt=value`（JNI 只认等号形式）
- `libnet.so`：真库放 `jniLibs/arm64-v8a/`（63 个 `Java_java_net_*`），`libnetcompat.so` 补 11 个 `NET_*`/`*_available` helper 并 `RTLD_GLOBAL` 预载；**不要用桩顶替真库**
- `config/fml.toml` 的 `earlyWindowControl = false` 可绕过 early display（但绕过之后会撞上 `GLFWErrorCallbackI`）
- classpath 必须按绝对路径去重（asm 同时出现在 classPath 与 moduleJars 会被建出两个同名模块）
- `JarModuleFinder` 读不出带 `module-info.class` 的 jar（含 MRJAR 的 `META-INF/versions/N/module-info.class`）

## 三、旧实现不要复活

`ForgeInstaller.kt` / `ForgeJvmRunner.kt` / `JarModuleFixer.kt` 已在 `ba2e879` 删除，别从 git 历史里捞回来——那 861 行里的 profile 解析、processor 调度、模块注入都是**官方 installer 已经做好、而且会随版本变**的东西。

重写入口在 `ui/../install/LoaderInstaller.kt`（见 D148），实现 `ForgeInstallerV2 : LoaderInstaller` 再在 `LoaderInstallers.all` 里加一行即可，UI 会自动从「暂未支持（重写中）」变成「点击选择」。

## 四、什么时候做

M5 的验收标准（`项目纲领.md`）：**点 Forge 版本能进标题界面**。到那时才动，现在不碰。
