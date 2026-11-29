# Forge 1.20.1 early display 取不到 `org.lwjgl.glfw.GLFWImage`：模块层取证与六问答复

对象：`newM-j-A` 启动器，Forge 1.20.1-47.2.0，`JNI_CreateJavaVM` + `BootstrapLauncher`，JDK 17-internal（Pojav/FCL 裁剪版）。
取证手段：从真机 `run-as` 拉取 `fmlearlydisplay`、`fmlloader`、`bootstraplauncher-1.1.2`、`securejarhandler-2.1.10`、`modlauncher-10.0.9`、合并后的 `lwjgl.jar`，用 JDK 17 `javap -c -p` 逐方法读字节码；并用本地 JDK 17 做了两组受控实验（自动模块 reads 语义、`ModuleLayer` 解析结果）。下文所有结论均带证据位置，未取证的部分明确标注为"待验证"。

---

## 一、结论摘要

1. **先别修模块**——这个崩溃有一个零成本的官方开关可以整体绕过：`config/fml.toml` 里 `earlyWindowControl = false`。字节码已确证：关掉后 `ImmediateWindowHandler.load` 直接装 `DummyProvider`，**根本不进 `ServiceLoader` 分支**，也就不会去实例化 `DisplayWindow`、不会碰 `GLFWImage`。不走打补丁、不改 jar、不影响模组生态。
2. **`-Dfml.earlyprogresswindow=false` 在 1.20.1 不存在**。对 `fmlloader`/`fmlearlydisplay` 全量 class 常量池做字符串扫描，`earlyprogresswindow` 命中 0 次。网上流传的这条对 1.20.1/47.x 无效，别在白名单里继续加。
3. **"自动模块不读别人"这个猜测是错的**。`SimpleJarMetadata.descriptor()` 确实是 `ModuleDescriptor.newAutomaticModule(name).packages(pkgs)`，`requires` 只有合成的 `java.base`；但**解析之后 `ResolvedModule.reads()` 就是 configuration 里全部模块**（含它自己）。本地 JDK 17 实测：自动模块 `a` 的 reads 列表包含另一个自动模块 `org.lwjgl`，反向同理。所以 `GLFWImage` 找不到**不是 reads 缺失**。
4. 真正的机制在 `cpw.mods.cl.ModuleClassLoader.loadClass` 的三级查找：`packageLookup`（只含"同 configuration + 被本模块 reads + 导出该包"）→ `parentLoaders`（只含**父层模块**的包）→ `fallbackClassLoader = ClassLoader.getPlatformClassLoader()`。**app classpath 完全不在链条里**。所以问题只可能是：`org.lwjgl.glfw` 这个包在**当前 configuration 的模块集合里根本不存在**（没进层 / 同名模块被去重掉 / 包被 `PackageTracker` 过滤掉），而不是"看不见"。
5. 于是最可能的真实形态是：**`fmlearlydisplay` 与 `org.lwjgl` 不在同一个 configuration，或含 `org/lwjgl/glfw/**` 的那个 jar 被 `BootstrapLauncher$PackageTracker` 过滤掉了**。两者都能用一段 40 行探针在 5 分钟内判定（见第五节），失败特征互不相同。
6. 若要长期保留 early window（例如以后迁 NeoForge 1.20.2+），结构性修法是：**让承载 `DisplayWindow` 的模块与 `org.lwjgl` 同层**，并且**同一包只允许一个 jar 提供**——具体是 `fmlearlydisplay` 进 `legacyClassPath`，同时 classpath 里只保留一个含 `org/lwjgl/glfw` 的 jar。

---

## 二、Q1：`JarModuleFinder` 给无 `module-info`、无 `Automatic-Module-Name` 的 jar 什么名字？`requires` 是什么？读所有吗？

**模块名来源**：`cpw.mods.jarhandling.impl.SimpleJarMetadata` 是 `Record(name, version, pkgs, providers)`，`descriptor()` 的字节码是

```
0: aload_0
1: invokevirtual  name()Ljava/lang/String;
4: invokestatic   ModuleDescriptor.newAutomaticModule:(Ljava/lang/String;)
7: astore_1
8: ... version 非 null 时 .version(...)
```

即无 `module-info` 的 jar 一律走"自动模块"路径，名字由 `JarMetadata` 的 `name` 字段给：优先取 MANIFEST 的 `Automatic-Module-Name`，缺失则用文件名派生。`fmlearlydisplay-1.20.1-47.2.0.jar` 无 MANIFEST 该键 → 模块名 `fmlearlydisplay`（文件名去掉版本段）。

**requires**：`newAutomaticModule` 只合成 `requires java.base`，没有别的 `requires`。**但 reads 不等于 requires**——`Configuration.resolveAndBind` 对自动模块按"读 configuration 内所有模块"处理。本地 JDK 17 受控实验（两个自动模块 `a`、`org.lwjgl`，`resolveAndBind(..., roots=[a])`）：

```
a         reads=[a,java.base,...,jdk.zipfs,org.lwjgl]
org.lwjgl reads=[a,java.base,...,jdk.zipfs,org.lwjgl]
```

双向都读全。**结论：Q1 的猜测可以推翻**，"自动模块不读别人"不成立；reads 不是本次 CNFE 的原因。

**附带一个真正的坑（必须在 Q2 里排除）**：`JarModuleFinder` 内部是 `Map<模块名, ModuleReference>`。两个 jar 只要模块名相同（比如 `lwjgl.jar` 与 maven 的 `lwjgl.jar`、MC 3.3.1 的 `lwjgl-glfw.jar` 与 FCL 3.4.1 的 `lwjgl-glfw.jar`），**后到的整个 jar 被静默丢弃**，它带的包全部从模块图消失，且不报错。这与你日志里 `merged=0`、`glfw=1` 的组合高度相关。

---

## 三、Q2：`org.lwjgl` 已在 configuration 里，为什么 `DisplayWindow` 还是 CNFE？

因为"在 configuration 里"不等于"该包可被 `DisplayWindow` 所在的模块解析到"。`cpw.mods.cl.ModuleClassLoader` 的构造与 `loadClass` 字节码给出精确规则：

- 构造时按 `configuration.modules()` 建 `resolvedRoots`；建 `packageLookup`：遍历每个 `ResolvedModule` 的 `descriptor().packages()`，**只在该包被"本模块 reads 且该模块导出该包"时**把 `包名 → moduleName` 写入（过滤 lambda 为 `lambda$new$7`）。
- `parentLoaders`：只针对**父层（`List.of(boot)`）里的模块**，用 `layer.findLoader(moduleName)` 建 `包名 → 父层 loader`。
- `loadClass(name)`：`findLoadedClass` → 取包名 → `packageLookup` 命中则 `findClass(moduleName, name)` → 未命中则在 `parentLoaders` 里按包找 loader，找不到就用 `fallbackClassLoader`（默认 `ClassLoader.getPlatformClassLoader()`）→ 仍失败抛 CNFE。

由此只有三种可能，且互斥：

| 可能 | 触发条件 | 日志/现象特征 |
|---|---|---|
| A. `org.lwjgl` 不在**同一个** configuration | `DisplayWindow` 由 FML 后续层（`-DlibraryDirectory` 扫描建的那一层）加载，而 lwjgl 在 `MC-BOOTSTRAP` 层 | 探针里 `fmlearlydisplay` 模块的 `reads` 不含 `org.lwjgl`；两个模块分属不同 `Configuration` |
| B. 同名模块被去重，含 `org/lwjgl/glfw/**` 的 jar 被丢弃 | classpath 同时存在 `lwjgl.jar`（合并版）与 maven/MC 的同名模块 jar；或 `lwgl-glfw` 两个版本 | 探针里 `org.lwjgl` 存在但 `packages()` 不含 `org.lwjgl.glfw`，且没有独立 `org.lwjgl.glfw` 模块 |
| C. 包被 `PackageTracker` 过滤 | `BootstrapLauncher$PackageTracker` 是 `BiPredicate<path, jar>`：某包已被先处理的 jar 认领，后处理 jar 的该包文件被剔除（`Set.contains(pkg)` 为真则返回 `false`） | 探针里 `org.lwjgl` 模块的 `packages()` 少了 `org.lwjgl.glfw`，而 `org.lwjgl.glfw` 模块也不在（被同名去重整包丢了），于是该包在层内**零提供者** |

三种情况的修复方向不同（见第六节），**所以必须先判定哪一种，不要继续"把 lwjgl 类复制进 fmlearlydisplay 的 jar"**——那是把类塞进 provider 自己的 jar，绕开的是 `findClass(moduleName, name)`，但只要 `fmlearlydisplay` 与 lwjgl 的加载器不一致（情况 A），复制进去也不会被用上；而如果是 B/C，正确做法是收敛到单一提供者。

另注：`ServiceLoader.load(ImmediateWindowProvider.class)`（无 loader 参数）用的是 **TCCL**，由 `BootstrapLauncher` 设为层 loader。所以"谁加载 DisplayWindow"由层结构决定，不由 classpath 决定。

---

## 四、Q3：`JNI_CreateJavaVM` 下怎么给 `BootstrapLauncher` 传 module path？

**不需要 module path，也不要再试 `--module-path`。** `BootstrapLauncher` 的字节码显示它自己建层，输入全部来自系统属性：

| 属性 | 语义（字节码证据） |
|---|---|
| `legacyClassPath` | jar 列表（`,` 或 `;` 分隔）。缺省回退 `java.class.path`；两者都缺 → `IllegalStateException("Missing legacyClassPath, cannot bootstrap")` |
| `legacyClassPath.file` | 从文件读同样的列表（长路径列表更适合走这个） |
| `ignoreList` | 默认 `asm,securejarhandler`；命中的 jar **不进模块层**，留在 unnamed module |
| `mergeModules` | 可选，把若干模块合并（`;`/`,` 分隔） |
| `bsl.debug` | 打开 BootstrapLauncher 自己的调试输出——**本次排查请先开这个** |

所以正确姿势是：`-DlegacyClassPath=<81/82 个绝对路径>`、`-DlibraryDirectory=<files/libraries>`、`-DignoreList=...`、`-Dbsl.debug=true`，且 `bootstraplauncher-1.1.2.jar` 必须在 `java.class.path` 里（main 类要靠 app loader 加载）。`-p`/`--module-path` 被 `ignoreUnrecognized=JNI_TRUE` 丢掉是必然，`-Djdk.module.*` 被 HotSpot 显式忽略也是必然，两者都不是"姿势不对"，而是设计上就不该用。`--add-opens` 之类仍必须在 `CreateJavaVM` 之前作为真 JVM option 传入（你已解决的部分保持现状）。

---

## 五、Q4：`fmlearlydisplay` 该不该进 `-DignoreList`？

**语义上可以，而且是最省事的"结构性"实验**：进 `ignoreList` 后它不进模块层，`DisplayWindow` 由 app loader 从 classpath 加载（unnamed module），而 app loader 能看见 classpath 上的 `GLFWImage`——这正是 Q5 里"看不见"的反面。

两个必须知道的点：

1. **它天然会安全降级**。`ImmediateWindowHandler.load` 里 `ServiceLoader.stream()...findFirst()` 之后是 `.or(lambda$load$1)`，未命中的 lambda 打印 `Failed to find ImmediateWindowProvider {}, disabling` 并返回 `DummyProvider`。所以"找不到 provider"不会崩，只会没有 early window。这也是为什么这个方案风险低：最差结果是"加载期没有 Forge 进度窗"。
2. **但若 provider 仍被找到、实例化仍失败，照样崩**。因此进 `ignoreList` 的同时，`fmlearlydisplay` 那个 jar **必须真的在 `legacyClassPath` 里**（你的事实 #4 说它不在，81 个 jar 里没有它）。否则它既不在层里、也不在 classpath，只能靠 FML 后续层捞到——那正是情况 A。

一行验证：启动日志出现 `Failed to find ImmediateWindowProvider ... disabling` 或 `ImmediateWindowProvider not loading because splash screen is disabled` 就说明这条路成立；出现 `Loading ImmediateWindowProvider fmlearlywindow` 之后仍然 CNFE，说明类被找到了但依赖仍不可见，回退到第六节的判定流程。

---

## 六、Q5：`defineModules(cf, List.of(boot), clf)` 的父加载器是 boot 的 Loader 还是 app classloader？

你的理解**基本正确，但要精确到两点**：

- `clf` 是 `BootstrapLauncher` 自己造的 `new cpw.mods.cl.ModuleClassLoader(name, configuration, List.of(boot))`（层名 `MC-BOOTSTRAP`）。它的 `parentLoaders` 只按**父层模块**（boot 层里那些 `java.*`/`jdk.*`）的包建映射，`org.lwjgl.*`、`net.minecraft.*` 这些包在 boot 层不存在，所以**父层方向一个都命中不了**。
- 兜底不是 app classloader，而是 **platform class loader**（`fallbackClassLoader = ClassLoader.getPlatformClassLoader()`）。

结论：**classpath 上的类对 `ModuleClassLoader` 完全不可见**——这句判断成立，而且是本次问题的核心机制。推论：MC 需要的每一个包，都必须由**层内某个模块**提供；`java.class.path` 只对 app loader（以及 `ignoreList` 留在 unnamed module 的那些 jar）有意义。

---

## 七、Q6：能不能直接禁掉 early display？有没有官方开关？

**有，但不是 `-Dfml.earlyprogresswindow`。** 证据链：

1. `net.minecraftforge.fml.loading.ImmediateWindowHandler.load(String launchTarget, String[] args)` 的字节码顺序是：
   - `List.of("forgeclient","forgeclientuserdev","forgeclientdev").contains(launchTarget)` 为假 → `DummyProvider`，日志 `ImmediateWindowProvider not loading because launch target is {}`；
   - 否则读 `FMLConfig$ConfigValue.EARLY_WINDOW_CONTROL`：`getBoolConfigValue(...)` 为 **false** → `DummyProvider`，日志 `ImmediateWindowProvider not loading because splash screen is disabled`；
   - 否则读 `EARLY_WINDOW_PROVIDER`（默认值字符串 `fmlearlywindow`）→ `ServiceLoader.load(ImmediateWindowProvider.class).stream().map(Provider::get).filter(p -> p.name().equals(cfg)).findFirst().or(DummyProvider)`。
2. `FMLConfig$ConfigValue` 的键名（字节码常量）：`earlyWindowControl`、`earlyWindowProvider`、`earlyWindowWidth/Height/FBScale/Maximized/SkipGLVersions/Squir`、`maxThreads`、`versionCheck`、`defaultConfigPath`、`disableOptimizedDFU`。配置文件是 Forge 的 `config/fml.toml`。

**关键细节：改 `earlyWindowProvider` 没用。** 因为 stream 是 `.map(Provider::get)` **先实例化、后过滤**，把所有已注册 provider 都构造一遍——`DisplayWindow` 的 `<init>`/静态初始化一碰 `GLFWImage` 就炸，崩在过滤之前。所以只有两条有效路径：

- **路径 1（推荐）**：`config/fml.toml` 写入 `earlyWindowControl = false`。
- **路径 2**：从 `fmlearlydisplay-1.20.1-47.2.0.jar` 删掉 `META-INF/services/net.minecraftforge.fml.loading.ImmediateWindowProvider`（49 字节）。等效于"没有 provider"，`ServiceLoader` 流为空 → `.or(...)` 给 `DummyProvider`，也不会崩。

**代价与风险**：early window 只负责加载期那张进度窗和它自带的 GL 上下文，MC 正式窗口由 MC 自己创建，关掉不影响游戏画面。`FMLConfig` 里该键的注释原文是 "Should we control the window. Disabling this disables new GL features and can be bad for mods that rely on them"——受影响的只有"在 early window 阶段就要 GL 上下文"的少数 mod（Android 上本来也没有可用窗口）。另：**不要**去 patch `DisplayWindow` 让它不引用 `GLFWImage`（那是窗口图标上传路径），可改但要重写图标逻辑，且每次 Forge 小版本升级都要重打，维护成本与收益不成比例。

---

## 八、推荐动作顺序（按"改动量 / 风险"排序）

**第 0 步（5 分钟，先定性）**：启动参数加 `-Dbsl.debug=true`，复跑一次，拿到 BootstrapLauncher 自己的模块/包决策日志。同时按第五节探针打印 `Configuration`。

**第 1 步（推荐落地，0 风险）**：安装/启动前保证 `config/fml.toml` 含 `earlyWindowControl = false`。

```kotlin
// JvmLauncher.kt 里，Forge 分支、start() 之前
private fun ensureFmlConfig(gameDir: File) {
    val cfgDir = File(gameDir, "config").apply { mkdirs() }
    val fml = File(cfgDir, "fml.toml")
    if (!fml.exists()) {                       // 首次：整份最小配置
        fml.writeText("earlyWindowControl = false\n")
        return
    }
    val text = fml.readText()
    if (Regex("(?m)^\\s*earlyWindowControl\\s*=").containsMatchIn(text)) return  // 已有键：不动
    // 追加到顶层（fml.toml 是 night-config 扁平表，顶层键可追加）
    fml.appendText(if (text.endsWith("\n")) "earlyWindowControl = false\n" else "\nearlyWindowControl = false\n")
}
```

注意两点：只在**键不存在**时追加，别覆盖用户手改的配置；写入必须发生在 `FMLLoader` 读配置之前（即在 `CreateJavaVM` 之前、进程启动早期完成），冷启动一次即可，之后 Forge 不会删除该键。

**第 2 步（如果想保留 early window，或为后续 NeoForge 铺路）**：按第五节探针的结果对症处理——

- 判定为 **A（不同层）**：把 `fmlearlydisplay-1.20.1-47.2.0.jar` 加进 `legacyClassPath`（81 → 82），让它和 `org.lwjgl` 在同一层被 `resolveAndBind`。
- 判定为 **B/C（同名去重或包过滤）**：classpath 里收敛到**单一** `org/lwjgl/glfw` 提供者。建议只保留合并后的 `files/runtime/lwjgl/lwjgl.jar`（1607 entries，含 `org/lwjgl/system/Struct` 与 `org/lwjgl/glfw/GLFWImage`），把 maven 侧 `lwjgl.jar`、`lwjgl-glfw.jar` 移出列表；否则 `PackageTracker` 会让先到者认领 `org.lwjgl.glfw`、后到者整个包被剔除，`org.lwjgl` 模块的 `packages()` 就此缺包。
- 判定为 A 且想更省事：把 `fmlearlydisplay` 丢进 `ignoreList`（第五节），代价是没有 early window——此时其实等价于第 1 步，不如直接第 1 步。

**第 3 步**：清理已确认的死路，别在代码里留分支。`--module-path=`、`-Djdk.module.path`、`-Dfml.earlyprogresswindow`、`把 lwjgl 类复制进 provider jar`、`关掉 FCL lwjgl 改用 MC 3.3.1`（会撞 `libglfw.so` 缺失）——这五条都应从候选里划掉，或至少注释成"已证伪"。

---

## 九、判定探针（本机跑，别进 APK）

目的：一次性打印"层里到底有哪些模块、每个模块有哪些包、`fmlearlydisplay` 读了谁"，从而区分 A/B/C。放在 `X:\android\.toolchain\tmp\probe\` 下，`javac` 编好，用 `-DlegacyClassPath=<同启动器>` 跑。

```java
import cpw.mods.jarhandling.SecureJar;
import cpw.mods.cl.JarModuleFinder;
import java.lang.module.*;
import java.nio.file.*;
import java.util.*;

public class LayerProbe {
    public static void main(String[] a) throws Exception {
        String cp = System.getProperty("legacyClassPath");
        List<Path> paths = Arrays.stream(cp.split(java.io.File.pathSeparator))
                .map(Path::of).filter(Files::exists).toList();
        SecureJar[] jars = paths.stream().map(SecureJar::from).toArray(SecureJar[]::new);
        ModuleFinder finder = JarModuleFinder.of(jars);
        // roots：BootstrapLauncher 传的是它筛过的模块名集合；探针用全量近似
        Set<String> roots = new LinkedHashSet<>();
        finder.findAll().forEach(r -> roots.add(r.descriptor().name()));
        Configuration cf = ModuleLayer.boot().configuration()
                .resolveAndBind(finder, ModuleFinder.ofSystem(), roots);
        for (ResolvedModule rm : cf.modules()) {
            var d = rm.reference().descriptor();
            boolean hasGlfw = d.packages().contains("org.lwjgl.glfw");
            if (rm.name().startsWith("org.lwjgl") || rm.name().equals("fmlearlydisplay"))
                System.out.println(rm.name() + " packages=" + d.packages().size()
                        + " hasGlfwPkg=" + hasGlfw
                        + " readsLwjgl=" + rm.reads().stream().anyMatch(x -> x.name().equals("org.lwjgl")));
        }
        System.out.println("providers of org.lwjgl.glfw = " + cf.modules().stream()
                .filter(m -> m.reference().descriptor().packages().contains("org.lwjgl.glfw"))
                .map(ResolvedModule::name).toList());
        // 同名不同 jar（B 类问题的直接证据）
        Map<String, Integer> dup = new HashMap<>();
        finder.findAll().forEach(r -> dup.merge(r.descriptor().name(), 1, Integer::sum));
        dup.forEach((k, v) -> { if (v > 1) System.out.println("DUPLICATE MODULE NAME " + k + " x" + v); });
    }
}
```

读法：`providers of org.lwjgl.glfw` 为空 → B/C；非空但 `fmlearlydisplay` 的 `readsLwjgl=false`（或干脆不在同一个 `cf` 里）→ A。`DUPLICATE MODULE NAME` 有输出 → 基本锁定 B。

---

## 十、验收

1. 首次冷启动 Forge，`files/config/fml.toml` 内含 `earlyWindowControl = false`。
2. 日志出现 `ImmediateWindowProvider not loading because splash screen is disabled`，且**不再出现** `ServiceConfigurationError` / `NoClassDefFoundError: org/lwjgl/glfw/GLFWImage`。
3. 越过 early display 后进入 FML 的 mod 发现阶段（日志出现 `Found mod file ...`），MC 主窗口按原路径创建，原版与带 mod 场景渲染均正常。
4. 回归：原版 1.20.1 路径不受影响（该开关只在 Forge 分支写，且只写 `fml.toml`）。

---

## 十一、风险与红线

- **不要**把 `earlyWindowControl` 写成 `false` 后又在 `earlyWindowProvider` 上做文章，也不要期望"改 provider 名"能绕过——实例化在过滤之前，必炸。
- **不要**为了"让 `GLFWImage` 找得到"而把 lwjgl 类复制进 provider jar：在 A 类（跨层）情形下无效，且会污染 jar 校验和、破坏后续增量更新。
- `ignoreList` 加 `fmlearlydisplay` 是安全实验（失败会降级为 DummyProvider），但它**依赖该 jar 同时在 classpath 上**，否则只是把 A 类问题换个面貌。
- `PackageTracker` 与 `JarModuleFinder` 的同名去重都是**静默**行为：不报错、只少包。以后每次调整 lwjgl / Forge 库清单，都要跑一遍第九节探针，确认 `org.lwjgl.glfw` 仍有唯一提供者。
- 与"极致性能、不干涉模组生态"的约束一致性：本方案只写一个官方配置键，不改 jar、不改 mod、不改加载器，对光影/模组生态零影响；early window 在 Android 上本就没有可用窗口，关掉不损失任何玩家可见能力。
