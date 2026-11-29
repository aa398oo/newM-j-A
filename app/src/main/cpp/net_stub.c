#include <jni.h>

// 这台裁剪 JRE 的 libnio.so 在 DT_NEEDED 里写着 libnet.so，并引用了一批
// bionic 版 libnet.so 才有的符号（2026-11-29 实测 dlopen 报
// "cannot locate symbol ..."，Android 的 linker 默认 RTLD_NOW，缺一个就整个
// 加载失败 → boot layer 起不来）。
//
// AOSP 里这套 shim 在 libcore/luni/src/main/native/libnet/，正常 Android 上
// 由 /system/lib64/libnet.so 提供。但我们不能依赖系统库（app 进程的 linker
// namespace 不开放它），所以在这里顶替。
//
// 实现策略：*_available 返回「可用」，其余 NET_* 一律返回 -1（失败）。
// 离线单人启动不需要真正建 socket；真需要联网（正版登录 / 局域网联机）时
// 再按 AOSP 的实现补 socket/bind/getsockopt。
//
// 注意：ARM64 的 AAPCS 下前 8 个整数参数走 x0-x7，多传的参数被调用方压栈、
// 被调方不读就无害。所以这里统一写成无参函数——只保证「符号能解析、不崩」。

int reuseport_available(void) { return 0; }
int ipv4_available(void) { return 1; }
int ipv6_available(void) { return 1; }

// 失败返回 -1；调用方（libnio）会转成 SocketException。
jint NET_Bind(void) { return -1; }
jint NET_SockaddrToInetAddress(void) { return -1; }
jint NET_InetAddressToSockaddr(void) { return -1; }
jint NET_SocketAvailable(void) { return 0; }
jint NET_GetPortFromSockaddr(void) { return -1; }
jint NET_GetSockOpt(void) { return -1; }
jint NET_SetSockOpt(void) { return -1; }

char *getErrorString(void) { return (char *) "libnet stub"; }

// libnio 的 JNI_OnLoad 会先调它初始化 InetAddress 的字段 ID（AOSP net_util.cpp）。
// 我们的 NET_* 全部是失败桩，不走那条路径，空实现即可。
void initInetAddressIDs(void) {}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void) vm;
    (void) reserved;
    return JNI_VERSION_1_6;
}
