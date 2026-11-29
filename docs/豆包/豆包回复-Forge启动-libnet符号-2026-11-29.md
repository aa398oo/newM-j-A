# Forge 启动卡点：`UnsatisfiedLinkError: 'void java.net.InetAddress.init()'` 取证与解法

答复对象：newM-j-A（HEAD `5fa2692`）Forge 1.20.1 启动链路
取证环境：Xiaomi 2407FRK8EC（Android 16 / API 36 / arm64）、`X:\android` 工作区、NDK 27 `llvm-readelf`
取证时间：2026-11-29

---

## 0 结论（先给判断）

1. **报错性质不是"JRE 少一个符号"，而是"桩顶替了 libnet 的角色"这一架构判断错误。** 真 `libnet.so` 里本来就带 63 个 `Java_java_net_*` 入口（含 `Java_java_net_InetAddress_init`、`Inet4Address_init`、`Inet6Address_init`、`initInetAddressIDs`），把整库换成 12 个符号的桩之后，java.net 的 JNI 面整体消失，`InetAddress.init()` 必然 `UnsatisfiedLinkError`。
2. **设备上跑的还是 14:17 的旧包，桩里没有 `Java_java_net_InetAddress_init`。** 14:31 重新构建的 APK 里桩已是 5,240 B 且带该符号，但 `lastUpdateTime=2026-11-29 14:17:59` —— 新包没装上去，所以 14:30 看到的报错来自旧桩。**先重装复测，有相当概率当场过这一关。**
3. 但**不建议继续"按报错逐个补 JNI 菜谱"**：java.net 的 JNI 面是 63 个入口（`PlainSocketImpl`、`PlainDatagramSocketImpl`、`NetworkInterface`、`SocketInputStream`、`SocketCleanable`、`DatagramPacket`……），补一个过一关，后面还有几十关，且 socket 语义无法用空实现糊过去。
4. **正解（结构性修复，改动很小）**：真 `libnet.so` 归位（同时满足 java.net 的 JNI 面），另编一个 `libnetcompat.so` **只导出 libnio 需要的 11 个内部 helper**（`NET_*`、`ipv4_available`、`ipv6_available`、`reuseport_available`、`getErrorString`），在创建 JVM 前用 `RTLD_GLOBAL` 预载；把 jniLibs 里的 `libnet.so` 换回真库、删掉 `installNetStub` 的覆盖逻辑。这样两个库各司其职，不再互相顶替。

---

## 1 取证：三个库的符号面（readelf 实测，非推断）

工具：`X:\android\.toolchain\sdk\ndk\27.0.12077973\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe`

### 1.1 真 `assets/runtime/lib/libnet.so`（99,256 B）

- 导出 **63 个 `Java_java_net_*`**，覆盖：
  - `Java_java_net_InetAddress_init`（就是当前报错要找的那个，**存在**）
  - `Java_java_net_Inet4Address_init` / `Java_java_net_Inet6Address_init`
  - `Java_java_net_InetAddressImplFactory_isIPv6Supported`
  - `Java_java_net_Inet4AddressImpl_{lookupAllHostAddr,getHostByAddr,getLocalHostName,isReachable0}`（6 同理）
  - `Java_java_net_PlainSocketImpl_*`、`Java_java_net_PlainDatagramSocketImpl_*`、`Java_java_net_NetworkInterface_*`、`Java_java_net_SocketInputStream_*`、`Java_java_net_SocketCleanable_*`、`Java_java_net_DatagramPacket_init`、`Java_java_net_AbstractPlainSocketImpl_isReusePortAvailable0` 等
  - `initInetAddressIDs`（libnio 也引用它，**真库有**）
- `DT_NEEDED`：`libjvm.so`、`libjava.so`、`libdl.so`、`libc.so`
- 未定义符号全部能落地：`JNU_*`/`jio_snprintf` → `libjava.so`（实测导出）、`JVM_FindLibraryEntry`/`JVM_NanoTime` → `libjvm.so`（实测导出）、`__errno`/`__sF`/`__libc_current_sigrtmax`/`getaddrinfo`/`inet_pton`/`gai_strerror`/`pthread_kill` 等 → bionic libc（NDK 35 的 `libc.so` stub 实测全部导出，含 `__sF@@LIBC`、`__libc_current_sigrtmax@@LIBC`、`__errno@@LIBC`）
- **唯一落不了地的是 `getErrorString`**（真库没有它，需要外部提供）
- **完全没有导出 `NET_*`、`ipv4_available`、`ipv6_available`、`reuseport_available`**

对照：本机 OpenJDK 11 的 `lib/libnet.so`（同一份源码体系）**确实导出** `NET_Bind`、`NET_GetSockOpt`、`NET_SetSockOpt`、`ipv6_available`、`reuseport_available`、`initInetAddressIDs`。说明这份 Android JRE 的 libnet 是**导出表被裁过**的版本（只留 JNI 入口），不是"设计上就没有这些 helper"。这解释了 libnio 为什么缺符号。

### 1.2 `assets/runtime/lib/libnio.so`（94,448 B）

`DT_NEEDED`：`libjava.so`、**`libnet.so`**、`libdl.so`、`libc.so`

未定义、且必须由 libnet 侧提供的符号（共 11 个）：

| 符号 | 用途 | 空实现的安全返回值 |
|---|---|---|
| `NET_Bind` | NIO SocketChannel 绑定 | -1 |
| `NET_GetSockOpt` / `NET_SetSockOpt` | NIO socket 选项 | -1 |
| `NET_SockaddrToInetAddress` | sockaddr → InetAddress | NULL（返回 jobject） |
| `NET_InetAddressToSockaddr` | InetAddress → sockaddr | -1 |
| `NET_GetPortFromSockaddr` | 取端口 | -1 |
| `NET_SocketAvailable` | 可读字节数 | 0 |
| `ipv4_available` / `ipv6_available` | 协议栈探测 | 1 / 1 |
| `reuseport_available` | `SO_REUSEPORT` 探测 | 0 |
| `getErrorString` | errno → 文案 | 静态字符串 |

另有 `initInetAddressIDs` —— 这个**必须由真 libnet 提供，compat 库不要重复定义**（重复定义会让 libnio 绑到空实现，InetAddress 的字段 ID 初始化被跳过）。

### 1.3 桩 `app/src/main/cpp/net_stub.c` 的现状

- 设备上 `files/runtime/lib/libnet.so` = **5,128 B**，导出只有 12 个：`reuseport_available`、`ipv4_available`、`ipv6_available`、7 个 `NET_*`、`getErrorString`、`initInetAddressIDs`。**没有一个 `Java_java_net_*`。**
- 14:31 构建的 `app/build/outputs/apk/debug/app-debug.apk` 内 `lib/arm64-v8a/libnet.so` = **5,240 B**，已导出 `Java_java_net_InetAddress_init`（源码里那段新增代码确实编进去了）。
- 但 `dumpsys package dev.mineport.launcher` 显示 `lastUpdateTime=2026-11-29 14:17:59` —— **设备跑的是 14:17 的包，新桩没上机**。`files/crash/startup.txt` 最后一条也是 14:18，全部 `main-exit=-4`。

### 1.4 为什么 `System.loadLibrary("net")` 会命中桩

`JvmLauncher.start()` 里 `installNetStub()` 把 APK 的桩**覆盖**到 `files/runtime/lib/libnet.so`；同时 `java.library.path` 的第一段是 `nativeLibraryDir`（APK 解包目录）。java.base 初始化 java.net 时 `System.loadLibrary("net")` 按 `java.library.path` 顺序找 `libnet.so`，**第一个命中的就是桩**（nativeLibraryDir 里也有同名桩），于是 JNI 绑定在桩上做 `dlsym`，`InetAddress.init` 自然找不到。

也就是说：**libnio 需要的 11 个 helper 与 java.net 需要的 63 个 JNI 入口，被强行塞进同一个文件名的两个角色里**，桩只能满足前者的"能解析"，必然牺牲后者。

---

## 2 立刻做（约 10 分钟，零风险）

先排除"新包没装"这一层，别在旧包上继续推理。

```powershell
# 1) 确认包时间：应晚于 14:31
& 'X:\android\.toolchain\sdk\platform-tools\adb.exe' -s HUPFIZ794HYD4X49 shell `
  "dumpsys package dev.mineport.launcher | grep lastUpdateTime"

# 2) 装 14:31 的包
& 'X:\android\.toolchain\sdk\platform-tools\adb.exe' -s HUPFIZ794HYD4X49 install -r `
  'X:\android\app\build\outputs\apk\debug\app-debug.apk'

# 3) 清掉设备上可能残留的旧桩（staging 会从 assets 还原真库，但先删更稳）
& 'X:\android\.toolchain\sdk\platform-tools\adb.exe' -s HUPFIZ794HYD4X49 shell `
  "run-as dev.mineport.launcher rm -f files/runtime/lib/libnet.so"

# 4) 启动后看 startup.txt 尾部与 logcat
& 'X:\android\.toolchain\sdk\platform-tools\adb.exe' -s HUPFIZ794HYD4X49 shell `
  "run-as dev.mineport.launcher tail -20 files/crash/startup.txt"
& 'X:\android\.toolchain\sdk\platform-tools\adb.exe' -s HUPFIZ794HYD4X49 logcat -d | Select-String 'UnsatisfiedLink|cannot locate|libnet'
```

判据：`main-exit` 不再是 `-4`，或报错符号从 `InetAddress.init` 换成别的（说明这一关已过）。

**注意**：即使这一步过了，也只是把"第一个缺失的 JNI 入口"补上。Forge 后续一旦走到 `NetworkInterface.getAll`（ModList/资源包扫描里出现 URL、`InetAddress.getLocalHost` 做服务器探测）就会撞下一个符号。所以下面第 3 节仍要做。

---

## 3 结构性修复（推荐，改动 3 个文件 + 1 个 jniLibs 副本）

设计原则：**一个文件一个角色**。真 `libnet.so` 只负责 java.net 的 JNI 面；`libnetcompat.so` 只负责 libnio 的 11 个 helper；两者都在进程全局作用域里，谁都不顶替谁。

### 3.1 把 `net_stub.c` 改成 `net_compat.c`（只补 11 个 helper）

```c
// app/src/main/cpp/net_compat.c
// 只做 libnio（sun.nio.ch.Net）的辅助符号，绝不导出 Java_java_net_*，
// 也不定义 initInetAddressIDs（那个必须由真 libnet.so 提供）。
//
// 全部写成 C 的空参数表：ARM64 AAPCS 下多余实参走 x0-x7 后压栈，被调方不读就无害，
// 因此即使真实原型与本声明不一致也不会崩，只保证"能解析、走失败路径"。
// 将来要支持多人联机，再按 OpenJDK 17 的 src/java.base/unix/native/libnet/net_util.h
// 原型把 NET_* 真正实现出来。

#include <jni.h>

int reuseport_available(void) { return 0; }   // 不支持 SO_REUSEPORT
int ipv4_available(void)      { return 1; }
int ipv6_available(void)      { return 1; }

jint    NET_Bind(void)                   { return -1; }
jint    NET_GetSockOpt(void)             { return -1; }
jint    NET_SetSockOpt(void)             { return -1; }
jobject NET_SockaddrToInetAddress(void)  { return NULL; }
jint    NET_InetAddressToSockaddr(void)  { return -1; }
jint    NET_GetPortFromSockaddr(void)    { return -1; }
jint    NET_SocketAvailable(void)         { return 0; }

char *getErrorString(void) { return (char *) "net helper stub"; }
```

### 3.2 CMakeLists：把 `net` 目标换成 `netcompat`

```cmake
# 旧：add_library(net SHARED net_stub.c)      ← 产物 libnet.so 会与真库同名冲突，删掉
add_library(netcompat SHARED net_compat.c)     # 产物 libnetcompat.so，打包进 APK 的 lib/arm64-v8a
```

改名同时解决了另一个隐患：APK 里不再出现 `lib/arm64-v8a/libnet.so`。

### 3.3 真 `libnet.so` 放进 jniLibs（关键一步）

```powershell
New-Item -ItemType Directory -Force -Path 'X:\android\app\src\main\jniLibs\arm64-v8a' | Out-Null
Copy-Item 'X:\android\app\src\main\assets\runtime\lib\libnet.so' `
          'X:\android\app\src\main\jniLibs\arm64-v8a\libnet.so' -Force
```

作用有两个，缺一不可：

- libnio 的 `DT_NEEDED libnet.so` 由 bionic 在 app namespace 里解析 —— namespace 默认目录就是 APK 的 `lib/arm64-v8a`，这里放真库，libnio 才能绑定到真库而不是桩；
- `java.library.path` 的第一段是 `nativeLibraryDir`，`System.loadLibrary("net")` 也命中同一份真库，JNI 面完整。

### 3.4 删掉 `installNetStub()`（不要再用桩覆盖真库）

`JvmLauncher.start()` 里删掉 `installNetStub(context, spec.runtimeRoot)` 这一行调用，函数体可以留着不调用或整体删除。理由：staging 每次已经从 assets 还原真 `libnet.so`（`runtime-staged:134` 即全量复制），`installNetStub` 的重叠写入只会把真库换成桩。

同时把 `installNetStub` 里那段注释作废（"必须用我们自己的桩，不能用 JRE 自带的 libnet.so"——该判断已被符号表推翻）。

### 3.5 预载 `libnetcompat.so`（`RTLD_GLOBAL`，创建 JVM 之前）

libnio 加载时会立即解析这 11 个符号（Android linker 对未定义符号接近 eager），所以 compat 必须在 libnio dlopen 之前进入**全局作用域**。

在 `jni_bridge.cpp` 的 `nativeStartJvm` 里，`g_libjvm = dlopen(...)` 之后、`JNI_CreateJavaVM` 之前插入：

```cpp
// libnio 的 11 个 helper 由 libnetcompat.so 提供；必须 RTLD_GLOBAL 且早于 libnio 加载。
// 裸名交给 bionic 在 app namespace（APK lib/arm64-v8a）里找。
if (dlopen("libnetcompat.so", RTLD_NOW | RTLD_GLOBAL) == nullptr) {
    LOGI("libnetcompat preload failed: %s", dlerror());
} else {
    LOGI("libnetcompat preloaded (global)");
}
```

并把 `preloadAfterCreate()` 的 `kOrder` 从 `{"libjava.so", "libnet.so"}` 改成 `{"libjava.so"}`：真 libnet 由 libnio 的 NEEDED + `System.loadLibrary("net")` 负责加载，额外按 `runtime/lib` 绝对路径再 dlopen 一份会得到**两个同 SONAME 不同文件的 libnet 实例**（符号各自独立，`initInetAddressIDs` 可能初始化到 A 库的 ID 表而 B 库的 native 去读，属于隐性坑）。

---

## 4 风险点（按严重度）

1. **两个 libnet 实例并存**（最高风险）：只要 `runtime/lib/libnet.so` 与 `jniLibs/libnet.so` 都被 dlopen（第三条 `preloadAfterCreate` 会做这件事），就会出现两份 `initInetAddressIDs` 状态。规避：只保留 jniLibs 一份，`preloadAfterCreate` 不碰 libnet。若必须保 `runtime/lib` 那份，则要确保它先被加载且 jniLibs 不放同名文件——二选一，别两份都留。
2. **apt 的 strip 会不会动导出表**：AGP 的 `stripDebugDebugSymbols` 只跑 `llvm-strip --strip-debug`，`--dyn-syms` 保留。构建后用 readelf 复验 APK 内 `libnet.so` 是否仍导出 63 个 `Java_java_net_*`（命令见第 5 节）。
3. **NET_* 全失败 ⇒ NIO socket 不可用**：`sun.nio.ch` 的 `SocketChannel`/`ServerSocketChannel` 一律抛 `SocketException`。单人 + 离线（Forge 启动、标题界面、进存档）不走这条路径（集成服务端用 `LocalChannel`），不受影响；**多人联机、正版登录、Mod 下载、HTTP 资源**会失败。真要联网时按 OpenJDK 17 `net_util_md.c` 补齐（那是标准实现，非自造）。
4. **`getErrorString` 语义**：libnio 用它拼异常文案，返回固定串只影响可读性，不影响控制流。
5. **不要再用 `--add-opens` / `-p` 折腾这一层**：模块层已经通了（`BootstrapLauncher` 已真正执行），当前失败在 java.base 的 native 绑定，与模块无关。
6. **GPL 合规**：`libnet.so` 源自 OpenJDK（GPLv2 + Classpath Exception），项目为 GPL-3.0，随 APK 分发无冲突；但要保留上游版权声明（`META-INF`/`legal/` 已在 `assets/runtime/legal`）。

---

## 5 验证清单（每条都有可执行的判据）

```powershell
$re='X:\android\.toolchain\sdk\ndk\27.0.12077973\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe'

# ① APK 里是否还有 libnet.so（应为「无」），libnetcompat.so 是否存在（应为「有」）
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip=[System.IO.Compression.ZipFile]::OpenRead('X:\android\app\build\outputs\apk\debug\app-debug.apk')
$zip.Entries | Where-Object { $_.FullName -match 'lib/arm64-v8a/libnet' } | Select-Object FullName,Length
$zip.Dispose()

# ② 真 libnet 的 JNI 面是否完整（期望 63 个 Java_java_net_*）
& $re --dyn-syms 'X:\android\app\src\main\jniLibs\arm64-v8a\libnet.so' |
  Select-String 'Java_java_net_' | Measure-Object

# ③ compat 只导出 11 个 helper、且不含 Java_/initInetAddressIDs
& $re --dyn-syms 'X:\android\app\src\main\assets\runtime\lib\libnetcompat.so' |
  Select-String 'GLOBAL DEFAULT' | ForEach-Object { ($_.Line -split '\s+')[-1] }
```

运行期判据（按顺序，任一条失败即回退）：

1. `startup.txt` 出现 `jvm-ready:17-internal` → `main-invoking:cpw.mods.bootstraplauncher.BootstrapLauncher`，且**不再**出现 `UnsatisfiedLinkError: 'void java.net.InetAddress.init()'`；
2. logcat 里 `libnetcompat preloaded (global)` 与 `preload 1 JRE libraries after create`（数字从 2 变 1 属预期）；
3. Forge 能过 `ModDiscoverer`/`ModList` 到主菜单（本轮目标）；若卡在 `SocketException` 而堆栈来自 `sun.nio.ch`，说明 NET_* 需要在第 4 节第 3 条上补实现，而不是启动链路问题。

---

## 6 与既有决策台账的关系（建议追加条目）

- **D140（新增）**：libnet 的角色拆分 —— 真 `libnet.so` 提供 java.net 63 个 JNI 入口；`libnetcompat.so` 只提供 libnio 的 11 个 helper（`RTLD_GLOBAL` 预载）；删除 `installNetStub`；`libnet.so` 改由 jniLibs 提供。
- **D141（新增）**：作废"桩顶替 libnet"的旧判断（原 D139 第③条后半句）。依据：`assets/runtime/lib/libnet.so` 实测导出 63 个 `Java_java_net_*`；桩替换后 java.net 的 JNI 面整体缺失。
- 顺带修正 D139 描述不一致处：`installNetStub` **当前是"总是覆盖"**（`JvmLauncher.kt:132` 起，`src.copyTo(target, overwrite = true)`），并非"优先 assets 真库"。

---

## 7 如果不想改架构（保守选项）

只装 14:31 包并把桩补到"够过 Forge 启动"的最小集：`Java_java_net_InetAddress_init` 已加；按 java.net 类初始化顺序，下一个大概率是 `Java_java_net_Inet4Address_init`/`Inet6Address_init`（静态块 `init()`），再往后是 `InetAddressImplFactory_isIPv6Supported`。这三个都是"缓存字段 ID/返回常量"的空实现即可安全通过。**但这条路在第一次真正建 socket 时必然断**，且每次都要重编重装，不建议当作终态。
