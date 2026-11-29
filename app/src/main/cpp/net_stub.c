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

// ===== 自动生成：JDK 17 libnet.so 需要的 JNI 入口 =====
// 来源：llvm-readelf --dyn-syms assets/runtime/lib/libnet.so 的导出表。
// 全部返回 0（NULL/false），因为离线单人启动不走网络；
// 其中 isIPv6Supported 返回 false 正好让 JDK 只走 IPv4，少一条路径。
// 用 ... 收尾避免逐个核对签名：JNI 是 ABI 调用，C 不做名字修饰，
// 返回 jlong 对 jboolean/jint/jobject 都是「低位为 0」，语义上安全。

JNIEXPORT jlong JNICALL Java_java_net_AbstractPlainDatagramSocketImpl_isReusePortAvailable0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_AbstractPlainSocketImpl_isReusePortAvailable0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_DatagramPacket_init(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_Inet4AddressImpl_getHostByAddr(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_Inet4AddressImpl_getLocalHostName(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_Inet4AddressImpl_isReachable0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_Inet4AddressImpl_lookupAllHostAddr(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_Inet4Address_init(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_Inet6AddressImpl_getHostByAddr(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_Inet6AddressImpl_getLocalHostName(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_Inet6AddressImpl_isReachable0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_Inet6AddressImpl_lookupAllHostAddr(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_Inet6Address_init(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_InetAddressImplFactory_isIPv6Supported(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_NetworkInterface_boundInetAddress0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_NetworkInterface_getAll(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_NetworkInterface_getByIndex0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_NetworkInterface_getByInetAddress0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_NetworkInterface_getByName0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_NetworkInterface_getMTU0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_NetworkInterface_getMacAddr0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_NetworkInterface_init(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_NetworkInterface_isLoopback0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_NetworkInterface_isP2P0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_NetworkInterface_isUp0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_NetworkInterface_supportsMulticast0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_bind0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_connect0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_dataAvailable(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_datagramSocketClose(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_datagramSocketCreate(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_disconnect0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_getTTL(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_getTimeToLive(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_init(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_join(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_leave(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_peek(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_peekData(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_receive0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_send0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_setTTL(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_setTimeToLive(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_socketGetOption(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainDatagramSocketImpl_socketSetOption0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainSocketImpl_initProto(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainSocketImpl_socketAccept(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainSocketImpl_socketAvailable(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainSocketImpl_socketBind(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainSocketImpl_socketClose0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainSocketImpl_socketConnect(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainSocketImpl_socketCreate(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainSocketImpl_socketGetOption(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainSocketImpl_socketListen(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainSocketImpl_socketSendUrgentData(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainSocketImpl_socketSetOption0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_PlainSocketImpl_socketShutdown(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_SocketCleanable_cleanupClose0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_SocketInputStream_init(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_SocketInputStream_socketRead0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_SocketOutputStream_init(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_java_net_SocketOutputStream_socketWrite0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_jdk_net_Sockets_isReusePortAvailable0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_sun_net_PortConfig_getLower0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_sun_net_PortConfig_getUpper0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_sun_net_dns_ResolverConfigurationImpl_fallbackDomain0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_sun_net_sdp_SdpSupport_convert0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_sun_net_sdp_SdpSupport_create0(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_sun_net_spi_DefaultProxySelector_getSystemProxies(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
JNIEXPORT jlong JNICALL Java_sun_net_spi_DefaultProxySelector_init(JNIEnv *env, jclass cls, ...) { (void) env; (void) cls; return 0; }
