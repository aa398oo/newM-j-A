# newM-j-A（纵向切片阶段）

目标：在安卓上做一个**性能可调、启动稳定、交互现代**的 Minecraft 启动器。
与上游 FCL 的关系是「复用 JVM 层、重写壳与渲染」。

## 战略与「暂时不做」

主线战略见 [`docs/战略-研发路线图.md`](docs/战略-研发路线图.md)，技术细节见
[`docs/路线C-GL33直通层.md`](docs/路线C-GL33直通层.md)。三条硬决策（2026-11-29 定）：

1. **短期不修 Forge**。Forge 1.20.1 已能装、能启动到 `BootstrapLauncher`，但卡在 module layer
   看不到 `org.lwjgl`（`GLFWErrorCallbackI` 找不到）；这一关要改 Forge 的引导器，成本高、收益窄，
   **后置到第三阶段（Beta 之后）**。现在集中火力：原版 + Fabric + Sodium/Iris。
2. **做直通层（GL 3.3 → GLES 3.2），这是渲染主线**（2026-11-29 21:55 拍板）。GL4ES 上限 GL 2.1，
   满足不了 Sodium；直通层把 GL 3.3 调用直接转发给 Mali 的 GLES 3.2，绕开翻译层。
   代价与边界：**Minecraft 引擎自带的几十个 GLSL 150 shader 要转成 320 es**（内置、可控、必须做）；
   **光影包的 GLSL 不转**（那是另一件事，会破坏 Iris/Sodium 生态，已否决）。
3. **不做 Zink**。需要自编 ARM64 Turnip，社区实测 15–30fps，性价比不如直通层。
4. **不深挖 GL4ES**。它上限 GL 2.1，只作为保底后端保留（直通层出问题时可回退）。


## 现在能做什么

- 编译出 APK（需要 Android SDK + NDK 27；本机没有 SDK 时走 `.github/workflows/android-debug.yml` 云构建）
- 首页显示真实设备画像：SoC 厂商/型号、内存、GLES 版本、Vulkan 支持、ABI、核数
- 按机型给出渲染后端推荐（骁龙 → Zink 可尝试；天玑/Exynos/麒麟 → GL4ES）
- 新建/删除实例，数据落在 `filesDir/instances.json`
- 界面动效统一走 `ui/motion/Motion.kt`：页面淡入上移 220ms、按钮按下 0.97 回弹、卡片/列表错峰入场、
  三个方块呼吸式加载（不用转圈）
- 设置页有「运行时」自检卡片，直接显示 `libjvm.so` / `lib/modules` 是否就位
- **下载页已接真实版本清单**：BMCLAPI → Mojang → 本地缓存三级降级，失败可重试
- **版本安装第一段**：客户端 jar + libraries + asset index 落盘（并发 8、断点续传、SHA-1、失败文件单列）
- **短码逻辑层**：6 位 Crockford Base32 + 校验位，可生成/登记/读取整机配置（跨设备要接短码服务）
- **模组**：Modrinth 搜索、按版本/加载器筛选、required 依赖递归解析、下载到 mods 目录
- **动作轮盘**：游戏画面左下角拖动选择动作（前进/跳跃/攻击…），意图先打 log，输入桥下一步接
- **光影策略**：按 SoC/Vulkan/内存给出 Zink 或 GL4ES 判定与回退理由
- 点「启动」进入横屏游戏窗口，用 GLES 画一个渐变画面（验证 EGL/GL/帧循环链路）
- **JNI → JVM 已打通到第 2 步验收**：启动时把 `assets/runtime` 解到 `filesDir/runtime`，
  `dlopen` `libjvm.so` 创建 JavaVM，屏幕上显示 `OpenJDK <java.version>`、ABI 与页大小

## 现在**不能**做什么（诚实清单）

- **还不能真正启动游戏**：FCLCore.jar 由 CI 尽力构建（可能失败），且 JVM 内还没有调用它的入口；
- **还不能操作游戏**：动作轮盘只输出意图日志，JNI 输入桥未接；
- 短码跨设备分享需要服务端；模组尚未接到实例与启动流程；
- 没有触控/手柄映射层：下一步做；
- JRE/LWJGL/GL4ES 二进制不在仓库里，见 [docs/binaries.md](docs/binaries.md)。

## 构建

本地：

```bash
cd android
./gradlew :app:assembleDebug        # 需要 ANDROID_HOME 与 NDK 27.0.12077973
```

Windows 上没有 gradlew 时用 `gradle :app:assembleDebug`（需本机 Gradle 8.9+）。

云端（本机无 SDK 时的唯一路径）：
把 `android/` 推到 GitHub，`Android Debug APK` 会在每次 push 时构建并上传 `app-debug` 产物。
不带运行时也能构建，但装到手机上会在第 2 步之前停下并显示「缺少 JVM」。
要产出能验证第 1/2 步的 APK，走 manual dispatch 并填 `runtime_url`（JRE 压缩包直链，
包根目录直接含 `lib/server/libjvm.so` 与 `lib/modules`）。

构建前会跑三个静态检查：

```bash
node scripts/check-sources.mjs .      # 括号/引号配平
node scripts/check-jni.mjs .          # Kotlin external 与 C++ 导出符号一一对应
node scripts/check-runtime.mjs        # 运行时 .so 必须是 ELF64/AArch64，并提示 16 KB 页风险
```

## 运行时怎么进 APK

见 [docs/binaries.md](docs/binaries.md)。一句话：
`app/src/main/assets/runtime/` 放 JRE（`lib/server/libjvm.so` + `lib/modules`），
首次启动由 `RuntimeStager` 解到 `filesDir/runtime` 后再 `dlopen`；
`jniLibs/arm64-v8a/` 放同一批 `.so` 供加载器解析依赖（`libEGL.so`/`libGLESv2.so` 不要放）。

从上游 apk 一次性提取（本机脚本，带清单与校验）：

```powershell
pwsh -File scripts/import-runtime.ps1 -Apk .runtime-cache/Amethyst-1.1.7.apk -ListOnly  # 先看清单
pwsh -File scripts/import-runtime.ps1 -Apk .runtime-cache/Amethyst-1.1.7.apk            # 再落盘
```

## 目录

```
app/src/main/java/dev/mineport/launcher/
  MineportApplication.kt    进程级单例（实例库、设备画像）
  MainActivity.kt      Compose 入口
  data/                GameInstance、InstanceStore（JSON 持久化）
  device/              DeviceProfile：SoC/GLES/Vulkan 检测与后端推荐
  ui/                  首页、实例、下载、设置
  game/                GameActivity、GLSurfaceView、NativeRenderer
  jvm/                 JvmLauncher（JNI 声明与启动）、RuntimeStager（assets → filesDir）
app/src/main/cpp/
  jni_bridge.cpp       dlopen libjvm.so + JNI_CreateJavaVM + 回传 java.version
  render_bridge.cpp    GLES2 着色器与帧绘制
```

> JVM 创建后是 HotSpot：它只读 classpath 上的 jar，读不到 APK 的 dex。
> 所以不要指望在 JVM 内调用 Kotlin 对象；游戏与 FCLCore 都必须是 jar 里的类。

## 路线

**总周期 3 个月**（2026-11-28 → 2027-02-28），详细排期、验收标准与「不做什么」见 [docs/项目纲领.md](docs/项目纲领.md)。

| 周 | 内容 |
|---|---|
| W1（已过） | 地基收口：全站横屏 + 左侧 rail、首页三栏、下载页五分类 + 安装预览、局内输入（摇杆/轮盘/自由布局/改键）、测试后台 |
| W2–W4 | **M2**：Fabric 启动 → 模组安装 → Sodium |
| W5–W9 | **M3**：基线 → 剖析 → 调度/缓存 → 直通层 P1，目标屏幕 FPS ≥55 |
| W10–W11 | **M5**：Forge 专项 |
| W12 | 打磨 + beta |

本文件只留定位与快速上手；进度、决策依据、死路记录都在 `docs/` 下。
