# Forge 1.20.1 在 Android 自研启动器上：early display 拿不到 org.lwjgl.glfw.GLFWImage

## 环境

- Android 16 / arm64（天玑 9300），自研启动器（Kotlin + Compose + JNI）
- JRE：APK assets 里的 **OpenJDK 17-internal**（Pojav/FCL 同款裁剪版），启动时解包到 `files/runtime`
- JVM 用 **`JNI_CreateJavaVM`** 创建（不是 `java` 启动器），`args.ignoreUnrecognized = JNI_TRUE`
- 渲染栈：`Minecraft → LWJGL3 → libpojavexec.so（FCL 的 GLFW/EGL 桥）→ GL4ES → EGL → Mali GLES`

## 已经跑通的

- **原版 1.20.1 完全正常**：`net.minecraft.client.main.Main` → 标题界面 → Demo 世界，渲染正常。
- **Forge 安装完全正常**：install_profile 的 6 个 client processor 全跑通，patched jar 的 SHA1 与 `PATCHED_SHA` 一致。
- **Forge 启动已经过了 module 解析**（之前连环 `FindException: Module org.objectweb.asm.* not found` 都修完了）。

## 当前卡点

```
java.util.ServiceConfigurationError:
  net.minecraftforge.fml.loading.ImmediateWindowProvider:
  net.minecraftforge.fml.earlydisplay.DisplayWindow Unable to get public no-arg constructor
  <- java.lang.NoClassDefFoundError: org/lwjgl/glfw/GLFWImage
  <- java.lang.ClassNotFoundException: org.lwjgl.glfw.GLFWImage
```

`BootstrapLauncher` 本身执行成功（日志：`JVM 已创建：OpenJDK 17-internal，启动 cpw.mods.bootstraplauncher.BootstrapLauncher`），崩在它建完 layer 之后的 early display 初始化。

## 已确认的事实

1. **类确实在 classpath 的 `lwjgl.jar` 里**：1607 entries，`org/lwjgl/glfw/GLFWImage.class` ✓（用 Python `zipfile` 从设备上拉下来验的）。
2. `lwjgl.jar` 已经写了 `Automatic-Module-Name: org.lwjgl`（**没有** `module-info.class`）。
3. `fmlearlydisplay-1.20.1-47.2.0.jar`：39 entries，**没有 module-info**，MANIFEST 里**也没有** `Automatic-Module-Name`。
4. classpath 一共 81 个 jar；`fmlearlydisplay` 那个 jar **不在 classpath 里**（Forge 的库有些在 version.json 里没有 `downloads.artifact`，拼 classpath 时被跳过了）。
5. 反编译 `cpw.mods.bootstraplauncher.BootstrapLauncher` 看到：
   ```java
   ModuleLayer.boot().configuration()
   Configuration.resolveAndBind(jarFinder, ModuleFinder.ofSystem(), roots)
   new cpw.mods.cl.ModuleClassLoader(name, configuration, List.of(boot))
   ModuleLayer.defineModules(configuration, List.of(boot), clf)
   ```
   其中 `jarFinder = cpw.mods.cl.JarModuleFinder.of(SecureJar...)`，SecureJar 来自 `System.getProperty("legacyClassPath", System.getProperty("java.class.path"))`。
6. **`--module-path=` 在 `JNI_CreateJavaVM` 下不生效**：JVM 把它当未知选项（`ignoreUnrecognized` 静默丢弃）；`-Djdk.module.path` 被 HotSpot 明确无视（日志 `Ignoring system property options whose names match the '-Djdk.module.*'`）。

## 已试过、都失败的方案

| 方案 | 结果 |
|---|---|
| `--module-path=` 塞 lwjgl | `ResolutionException: Module logging reads more than one module named org.lwjgl.tinyfd` |
| 从 classpath 剔除 lwjgl（只留 module path） | `NoClassDefFoundError: org/lwjgl/system/Struct` |
| 把 `merged-modules`（glfw/opengl/sdl）合并进 `lwjgl.jar` | 合并成功（1607 entries），仍 `GLFWImage` 找不到 |
| 关掉 FCL lwjgl，改用 MC 自带的 lwjgl 3.3.1 | `GLFWImage` 好了，但 `UnsatisfiedLinkError: Failed to locate library: libglfw.so`（MC 的 natives 是 Linux 版） |
| `--add-opens` / `--add-modules` / `--add-exports` | 已修好（粘成 `--opt=value`、`--add-opens` 保留原 target + 追加 `ALL-UNNAMED`） |
| 把 lwjgl 类复制进 `fmlearlydisplay` 的 jar | 正在试，尚未验证（见下） |

## 我的猜测（需要你确认或推翻）

- `fmlearlydisplay` 是自动模块（无 module-info）。在 `JarModuleFinder` 下它拿到的模块名可能是文件名 `fmlearlydisplay`，而**自动模块的「读所有模块」语义在 `JarModuleFinder` + `defineModules` 这条路上可能不成立** —— 结果 `DisplayWindow` 的 `ModuleClassLoader` 只查自己 module 的 data，不查 `requires` 的模块，于是 `GLFWImage` 无论怎么放都找不到。
- 或者：`org.lwjgl` 虽然在 configuration 里（`org.lwjgl.freetype` requires 它），但 `ModuleClassLoader` 的 `loadClass` 只在自己的 layer 里找，不跨 module 找 —— 需要 `addReads`/`addExports`。

## 具体问题

1. **`JarModuleFinder`（Forge 的）对没有 module-info、也没有 `Automatic-Module-Name` 的 jar，会给它什么模块名？它的 `requires` 是什么？** 是「读所有已解析模块」还是空？
2. 如果 `org.lwjgl` 已经在 `Configuration` 里（被 `org.lwjgl.freetype` requires），为什么 `DisplayWindow`（在 `fmlearlydisplay` 模块里）加载 `GLFWImage` 还是 `ClassNotFoundException`？
3. 在 **JNI_CreateJavaVM**（没有 java 启动器）的场景下，Forge 官方推荐怎么把 module path 传给 `BootstrapLauncher`？除了 `--module-path=` 和 `-Djdk.module.path`，还有别的系统属性/环境变量吗（比如 `jdk.module.main`、`legacyClassPath` 之外）？
4. `fmlearlydisplay` 是不是应该进 Forge 的 `-DignoreList=`？如果进了（不参与模块化，留在 unnamed module），`DisplayWindow` 能加载到 classpath 里的 `GLFWImage` 吗？
5. `ModuleLayer.defineModules(configuration, List.of(boot), clf)` 建出来的 layer，`ModuleClassLoader` 的父加载器是 boot layer 的 `Loader` 还是 app classloader？如果是前者，classpath 的类对它就是不可见的 —— 这个理解对吗？
6. 有没有更省事的路：**把 `fmlearlydisplay` 的 `DisplayWindow` 整个类替换/补丁**，让它不依赖 `GLFWImage`（比如 early display 在 Android 上本来就没用，能不能直接禁掉）？Forge 有没有配置项可以关掉 early display（`-Dfml.earlyprogresswindow=false` 之类）？

## 附：关键日志

```
plan: mainClass=cpw.mods.bootstraplauncher.BootstrapLauncher jars=81 moduleJars=8 asmJars=5 hasBootstrap=true
      jvmArgs=13 opens=[--add-opens=java.base/java.util.jar=cpw.mods.securejarhandler,
                        --add-opens=java.base/java.util.jar=ALL-UNNAMED,
                        --add-opens=java.base/java.lang.invoke=cpw.mods.securejarhandler,
                        --add-opens=java.base/java.lang.invoke=ALL-UNNAMED]
jar 已转自动模块：lwjgl-openal.jar -> org.lwjgl.openal
jar 已转自动模块：lwjgl-freetype.jar -> org.lwjgl.freetype
lwjgl.jar 合并 merged：1118 个 entry
classpath=80 glfw=1 merged=0 fclLwjgl=6
JVM 已创建：OpenJDK 17-internal，启动 cpw.mods.bootstraplauncher.BootstrapLauncher
游戏启动失败：main 抛出异常：java.util.ServiceConfigurationError:
  net.minecraftforge.fml.loading.ImmediateWindowProvider: net.minecraftforge.fml.earlydisplay.DisplayWindow
  Unable to get public no-arg constructor
  <- java.lang.NoClassDefFoundError: org/lwjgl/glfw/GLFWImage
```

## 设备上相关文件

- `files/libraries/net/minecraftforge/fmlearlydisplay/1.20.1-47.2.0/fmlearlydisplay-1.20.1-47.2.0.jar`（170,333 字节，39 entries）
- `files/runtime/lwjgl/lwjgl.jar`（合并后 1607 entries，含 `org/lwjgl/glfw/GLFWImage.class`、`org/lwjgl/system/Struct.class`）
- `files/runtime/lwjgl/lwjgl-3.4.1-merged-modules.jar`（1136 entries，glfw 116 / opengl 479 / sdl 511）
- `files/runtime/lwjgl/lwjgl-{openal,stb,tinyfd,freetype}.jar`
- `files/versions/1.20.1/1.20.1.json`（MC 1.20.1 的版本定义，lwjgl 3.3.1）
