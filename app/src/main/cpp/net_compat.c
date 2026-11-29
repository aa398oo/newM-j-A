// libnetcompat.so：只提供 libnio（sun.nio.ch.Net）需要的 11 个内部 helper。
//
// 架构（2026-11-29 按豆包取证修正，替代早期的「桩顶替 libnet」方案）：
//   - 真 libnet.so（assets/runtime/lib/ 那份）本来就导出 63 个 Java_java_net_* JNI 入口，
//     java.base 初始化 java.net 时 System.loadLibrary("net") 要找的就是它；
//     早期我们用同名桩覆盖它，导致 java.net 的 JNI 面整体消失，
//     于是 InetAddress.init() 必然 UnsatisfiedLinkError。
//   - 真正缺的是 libnio 要找的这 11 个 helper（这份 JRE 的 libnet.so 导出表被裁过）。
//     所以单独编一个 libnetcompat.so 补齐，RTLD_GLOBAL 预载，
//     两个库各司其职、谁都不顶替谁。
//   - 不定义 initInetAddressIDs：那个必须由真 libnet.so 提供，
//     重复定义会让 libnio 绑到空实现，InetAddress 的字段 ID 初始化被跳过。
//
// 全部写成 C 的空参数表：ARM64 AAPCS 下多余实参走 x0-x7 后压栈，被调方不读就无害，
// 即使真实原型与本声明不一致也不会崩，只保证「能解析、走失败路径」。
// 将来要支持联机，再按 OpenJDK 17 的 src/java.base/unix/native/libnet/net_util.h
// 原型把 NET_* 真正实现出来。

#include <jni.h>

int reuseport_available(void) { return 0; }   // 不支持 SO_REUSEPORT
int ipv4_available(void)      { return 1; }
int ipv6_available(void)      { return 1; }

jint    NET_Bind(void)                  { return -1; }
jint    NET_GetSockOpt(void)            { return -1; }
jint    NET_SetSockOpt(void)            { return -1; }
jobject NET_SockaddrToInetAddress(void) { return NULL; }
jint    NET_InetAddressToSockaddr(void) { return -1; }
jint    NET_GetPortFromSockaddr(void)   { return -1; }
jint    NET_SocketAvailable(void)       { return 0; }

char *getErrorString(void) { return (char *) "net helper stub"; }
