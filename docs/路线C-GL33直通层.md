# 路线 C：GL 3.3 → GLES 3.2 直通层

> 目标：去掉 GL4ES 的 GL 命令翻译开销，让 Minecraft（含 Iris / Derivative 光影）直接跑在
>  Mali / Adreno 的原生 GLES 3.2 上。
> 状态：**骨架已落地，未完成**。后端开关已接线，只导出约 60 个入口，够跑到第一处缺函数。

## 1. 为什么是这条路

现在唯一的渲染路径是：

```
Minecraft (Java) → LWJGL3 → libpojavexec (GLFW/EGL 桥) → GL4ES → EGL → Mali GLES
```

GL4ES 把每条 GL 命令翻译成 GLES 命令，**逐条**做，还有一批是软件模拟（比如 `glGetTexImage`
用 `glReadPixels` 拼）。MC 每帧几千条 GL 调用，翻译层是纯 CPU 开销。

Mali-G720 的 GLES 3.2 **覆盖了 GL 3.3 核心的约 95%**，绝大多数入口可以直接 `dlsym` 转发，
不需要翻译。省下来的就是纯收益。

不选 Zink 的原因：需要自编 ARM64 的 Turnip + zink 驱动，社区实测 15–30fps，且 Mali 上
Vulkan 驱动的可用性取决于厂商；工作量 1–2 周、成功率约一半。

## 2. 现状

- 代码：`app/src/main/cpp/ng_gl_passthrough.cpp`，`add_library(gl33passthrough SHARED ...)`，
  产物 `lib/arm64-v8a/libgl33passthrough.so`（约 55KB，默认不加载，零风险）。
- 入口：`-Dorg.lwjgl.opengl.libname=libgl33passthrough.so`，由 `JvmLauncher` 按
  `RenderBackend.GL33` 切换（`GameActivity` 把实例设置里的后端映射成 `backend` 字符串）。
- 实现方式：每个入口都是

  ```cpp
  GLAPI void glXxx(...) {
      using Fn = void (*)(...);
      static Fn f = get<Fn>("glXxx");   // dlsym 缓存
      if (f) f(...);
  }
  ```

  外加 `probeOnce()` 第一次 `glGetString` 时打印 `GL_PROBE(gl33) vendor/renderer/version/glsl`，
  以及 `mineport_gl_backend()` 返回 `"gl33-to-gles32-passthrough"` 便于日志区分。

## 3. 能力对照（GL 3.3 核心 → GLES 3.2）

| 能力 | GL 3.3 | GLES 3.2 | 对策 |
|---|---|---|---|
| VBO / VAO / 着色器 / FBO | 有 | 有 | 直接转发 |
| 纹理数组、3D 纹理 | 有 | 有 | 直接转发 |
| UBO | 有 | 有 | 直接转发 |
| MRT（多渲染目标） | 有 | 有 | 直接转发 |
| 实例化绘制 | 有 | 有 | 直接转发 |
| 几何着色器 | 有 | **无** | 不用（Iris 不依赖） |
| `glGetTexImage` | 有 | **无** | `glReadPixels` 模拟（慢，只在截图/回读时用） |
| `glPolygonMode` | 有 | **无** | 忽略（线框调试才用） |
| `GL_QUADS` | 有 | **无** | 展开成三角形（MC 不直接用） |
| `glTexImage1D` | 有 | **无** | 极少用，报错即可 |
| 双精度矩阵（`glUniformMatrix4dv`） | 有 | **无** | MC 用 float 版 |
| `GL_CLAMP` / `GL_ALPHA_TEST` 等固定管线 | 有（兼容） | 无 | 着色器里自己算（MC 已是 core 路径） |

## 4. 差异处理的具体位置

- **internal format 映射**：GL 的 `GL_SRGB8_ALPHA8`、`GL_RGBA8` 在 GLES 3.2 都合法；
  但 `GL_RGB8` 传 `GL_RGBA` 通道数时要按 `glTexImage2D` 的 format/type 组合校正。
- **`glGetTexImage`**：Iris 用它取回阴影贴图做后处理，必须实现：
  `glBindFramebuffer(GL_FRAMEBUFFER, fbo with texture)` → `glReadPixels` → 还原绑定。
- **`glCopyTexSubImage2D`**：GLES 支持，直通。
- **顶点属性 64 位指针**：GLES 的 `glVertexAttribPointer` 指针是 `const void*`，Java 侧传的是
  `long`，直通时按 `reinterpret_cast` 转。

## 5. 分阶段

- **P0 启动到标题界面**：补齐 MC 启动路径用到的函数（约 120 个），目标是不崩、能画标题。
  验收：`GL_PROBE` 打出 Mali 的 renderer，日志无 `nullptr` 跳转。
- **P1 进世界**：补地形渲染用到的函数（VAO/VBO 批量上传、`glMapBufferRange`），
  目标 60fps、区块能加载。
- **P2 光影**：补 `glGetTexImage`、MRT、UBO 的细节，目标 Iris + 一个轻量光影能出画面。
- **P3 性能对照**：同一场景下 GL4ES vs 直通层的帧率（需要帧率测量，见第 6 节）。

## 6. 怎么验证

- 无设备时：`check-sources` / `check-ui` / `check-touch` 保证不改坏主流程；编译通过即可。
- 有设备时：
  1. 实例设置里把渲染后端切到「GL 3.3 直通（实验）」。
  2. `adb logcat -s MineportJVM:V MineportGame:V | grep GL_PROBE` 看探测结果。
  3. 崩在哪个函数：看 `SIGSEGV` 的 `pc=0` 或 `UnsatisfiedLinkError`，按名字补。
  4. 帧率：`libbytehook.so` 已在 APK 里，hook `eglSwapBuffers` 计数是最稳的办法
     （`dumpsys SurfaceFlinger --latency` 对本应用的 SurfaceView 层不返回时间戳，已试过）。

## 7. 风险

- **覆盖不全**：GLES 3.2 没有的能力只能模拟，模拟的代价可能比 GL4ES 翻译还高（尤其
  `glGetTexImage`，分辨率越高越慢）。
- **驱动差异**：同一份代码在 Mali / Adreno / PowerVR 上的行为可能不同，需要按机型回归。
  首发目标机型是天玑 9300（Mali-G720）。
- **与 FCL lwjgl 的耦合**：FCL 打包的 lwjgl 3.4.1 里 `glfw` 的 native 走 `libpojavexec`，
  GL 这边换成直通层后，两条 native 路径要各自独立可用。

## 8. 与「保留完整 Forge/Fabric 生态」的关系

这条路线**不碰 mod 加载器、不改字节码、不换 LWJGL**，只是把 GL 的 native 实现换掉。
Iris / Sodium / Fabric API 都按标准 GL 调用，理论上透明。Forge 侧同理。
