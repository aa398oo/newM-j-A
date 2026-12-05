// GL 3.3 → GLES 3.2 直通层（骨架）
//
// 目标（路线 C）：把 Minecraft 需要的 GL 3.3 核心函数直接映射到 Mali 的 GLES 3.2，
// 绕开 GL4ES 的「GL 2.1 立即模式」翻译层。GL4ES 的上限是 GL 2.1，Iris/Derivative
// 这类光影要的是 GL 3.3 核心特性（UBO、纹理数组、MRT、instancing），在 GL4ES 上
// 连着色器都编译不过 —— 不是慢，是画不出来。
//
// 这一版只是骨架：
//   1. 建立 GLES 符号表（dlopen libGLESv3.so + dlsym）
//   2. 导出 MC 启动路径上最先用到的一批 GL 3.3 入口，先直接转发
//   3. 还没处理「GL 3.3 有、GLES 3.2 没有」的那些（glGetTexImage、几何着色器、GL_QUADS…）
//
// 接入方式（下一轮）：把 `-Dorg.lwjgl.opengl.libname=libgl33_passthrough.so` 传进 JVM，
// LWJGL 就会加载这个库而不是 libng_gl4es.so。默认不加载，零风险。

#include <dlfcn.h>
#include <android/log.h>
#include <GLES3/gl3.h>
#include <cstring>
#include <string>

#define TAG "MineportGL33"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)
#define GLAPI extern "C" __attribute__((visibility("default")))

namespace {

void* g_gl = nullptr;

// 惰性打开 GLES 库。单独抽出来，是因为 KHR_debug 那组要走「裸名 → KHR 名」两次查找、
// 又不想在 debugSym() 里再写一遍 dlopen 逻辑（那边如果 g_gl 还是 null，dlsym(nullptr, …)
// 会在全局符号表里乱撞）。
void* ensureGl() {
    if (g_gl == nullptr) {
        g_gl = dlopen("libGLESv3.so", RTLD_NOW | RTLD_GLOBAL);
        if (g_gl == nullptr) {
            // 有些设备只有 GLESv2 的名字，但导出的是 GLES 3.2 入口。
            g_gl = dlopen("libGLESv2.so", RTLD_NOW | RTLD_GLOBAL);
        }
        if (g_gl == nullptr) {
            LOGE("dlopen libGLESv3/libGLESv2 failed: %s", dlerror());
            return nullptr;
        }
        LOGI("GLES library loaded: %p", g_gl);
    }
    return g_gl;
}

void* sym(const char* name) {
    if (ensureGl() == nullptr) return nullptr;
    void* p = dlsym(g_gl, name);
    if (p == nullptr) LOGE("missing GLES symbol: %s", name);
    return p;
}

template <typename T>
T get(const char* name) {
    return reinterpret_cast<T>(sym(name));
}

// 记录一次探测（第一次 glGetString 时把厂商/版本打出来，方便确认真的是直通层）
void probeOnce() {
    static bool done = false;
    if (done) return;
    done = true;
    auto getString = get<const GLubyte* (*)(GLenum)>("glGetString");
    if (getString == nullptr) return;
    const char* vendor = reinterpret_cast<const char*>(getString(GL_VENDOR));
    const char* renderer = reinterpret_cast<const char*>(getString(GL_RENDERER));
    const char* version = reinterpret_cast<const char*>(getString(GL_VERSION));
    const char* sl = reinterpret_cast<const char*>(getString(GL_SHADING_LANGUAGE_VERSION));
    LOGI("GL_PROBE(gl33) vendor=%s renderer=%s version=%s glsl=%s",
         vendor ? vendor : "?", renderer ? renderer : "?",
         version ? version : "?", sl ? sl : "?");
}

}  // namespace

// ---- 导出：先覆盖最小可用集 -------------------------------------------------
// 每个函数都是「惰性取符号 + 转发」，第一次调用时才 dlsym。

GLAPI void glGetIntegerv(GLenum pname, GLint* data) {
    using Fn = void (*)(GLenum, GLint*);
    static Fn f = get<Fn>("glGetIntegerv");
    if (f == nullptr) return;
    f(pname, data);
    // 版本号要对 LWJGL 撒谎：GL.createCapabilities 按 GL_VERSION 决定加载哪些版本的函数指针，
    // GLES 3.2 报 3.2 的话 GL33C 的指针全空。能力上 GLES 3.2 是 GL 3.3 的子集，
    // 缺的那几个（glGetTexImage 等）在下面给了空实现，所以谎报是安全的。
    if (data != nullptr) {
        if (pname == GL_MAJOR_VERSION) *data = 3;
        else if (pname == GL_MINOR_VERSION) *data = 3;
    }
}

GLAPI const GLubyte* glGetString(GLenum name) {
    probeOnce();
    using Fn = const GLubyte* (*)(GLenum);
    static Fn f = get<Fn>("glGetString");
    // 同上：对 LWJGL 谎报 3.3 / 3.30，否则它不会加载 GL33C。
    // vendor/renderer 保持真实，MC 要靠它们判断 GPU 与走哪条优化分支。
    if (name == GL_VERSION) return (const GLubyte*) "3.3.0 Mineport-Passthrough";
    if (name == GL_SHADING_LANGUAGE_VERSION) return (const GLubyte*) "3.30";
    return f ? f(name) : nullptr;
}

GLAPI GLenum glGetError() {
    using Fn = GLenum (*)();
    static Fn f = get<Fn>("glGetError");
    return f ? f() : GL_NO_ERROR;
}

GLAPI void glViewport(GLint x, GLint y, GLsizei w, GLsizei h) {
    using Fn = void (*)(GLint, GLint, GLsizei, GLsizei);
    static Fn f = get<Fn>("glViewport");
    if (f) f(x, y, w, h);
}

GLAPI void glClearColor(GLfloat r, GLfloat g, GLfloat b, GLfloat a) {
    using Fn = void (*)(GLfloat, GLfloat, GLfloat, GLfloat);
    static Fn f = get<Fn>("glClearColor");
    if (f) f(r, g, b, a);
}

GLAPI void glClear(GLbitfield mask) {
    using Fn = void (*)(GLbitfield);
    static Fn f = get<Fn>("glClear");
    if (f) f(mask);
}

GLAPI void glEnable(GLenum cap) {
    using Fn = void (*)(GLenum);
    static Fn f = get<Fn>("glEnable");
    if (f) f(cap);
}

GLAPI void glDisable(GLenum cap) {
    using Fn = void (*)(GLenum);
    static Fn f = get<Fn>("glDisable");
    if (f) f(cap);
}

GLAPI void glBlendFunc(GLenum src, GLenum dst) {
    using Fn = void (*)(GLenum, GLenum);
    static Fn f = get<Fn>("glBlendFunc");
    if (f) f(src, dst);
}

GLAPI void glBlendFuncSeparate(GLenum srcRgb, GLenum dstRgb, GLenum srcA, GLenum dstA) {
    using Fn = void (*)(GLenum, GLenum, GLenum, GLenum);
    static Fn f = get<Fn>("glBlendFuncSeparate");
    if (f) f(srcRgb, dstRgb, srcA, dstA);
}

GLAPI void glDepthFunc(GLenum func) {
    using Fn = void (*)(GLenum);
    static Fn f = get<Fn>("glDepthFunc");
    if (f) f(func);
}

GLAPI void glDepthMask(GLboolean flag) {
    using Fn = void (*)(GLboolean);
    static Fn f = get<Fn>("glDepthMask");
    if (f) f(flag);
}

GLAPI void glCullFace(GLenum mode) {
    using Fn = void (*)(GLenum);
    static Fn f = get<Fn>("glCullFace");
    if (f) f(mode);
}

GLAPI void glFrontFace(GLenum mode) {
    using Fn = void (*)(GLenum);
    static Fn f = get<Fn>("glFrontFace");
    if (f) f(mode);
}

GLAPI void glPixelStorei(GLenum pname, GLint param) {
    using Fn = void (*)(GLenum, GLint);
    static Fn f = get<Fn>("glPixelStorei");
    if (f) f(pname, param);
}

GLAPI void glScissor(GLint x, GLint y, GLsizei w, GLsizei h) {
    using Fn = void (*)(GLint, GLint, GLsizei, GLsizei);
    static Fn f = get<Fn>("glScissor");
    if (f) f(x, y, w, h);
}

// ---- 缓冲 / 顶点 ------------------------------------------------------------

GLAPI void glGenBuffers(GLsizei n, GLuint* buffers) {
    using Fn = void (*)(GLsizei, GLuint*);
    static Fn f = get<Fn>("glGenBuffers");
    if (f) f(n, buffers);
}

GLAPI void glDeleteBuffers(GLsizei n, const GLuint* buffers) {
    using Fn = void (*)(GLsizei, const GLuint*);
    static Fn f = get<Fn>("glDeleteBuffers");
    if (f) f(n, buffers);
}

GLAPI void glBindBuffer(GLenum target, GLuint buffer) {
    using Fn = void (*)(GLenum, GLuint);
    static Fn f = get<Fn>("glBindBuffer");
    if (f) f(target, buffer);
}

GLAPI void glBufferData(GLenum target, GLsizeiptr size, const void* data, GLenum usage) {
    using Fn = void (*)(GLenum, GLsizeiptr, const void*, GLenum);
    static Fn f = get<Fn>("glBufferData");
    if (f) f(target, size, data, usage);
}

GLAPI void glBufferSubData(GLenum target, GLintptr offset, GLsizeiptr size, const void* data) {
    using Fn = void (*)(GLenum, GLintptr, GLsizeiptr, const void*);
    static Fn f = get<Fn>("glBufferSubData");
    if (f) f(target, offset, size, data);
}

GLAPI void glGenVertexArrays(GLsizei n, GLuint* arrays) {
    using Fn = void (*)(GLsizei, GLuint*);
    static Fn f = get<Fn>("glGenVertexArrays");
    if (f) f(n, arrays);
}

GLAPI void glDeleteVertexArrays(GLsizei n, const GLuint* arrays) {
    using Fn = void (*)(GLsizei, const GLuint*);
    static Fn f = get<Fn>("glDeleteVertexArrays");
    if (f) f(n, arrays);
}

GLAPI void glBindVertexArray(GLuint array) {
    using Fn = void (*)(GLuint);
    static Fn f = get<Fn>("glBindVertexArray");
    if (f) f(array);
}

GLAPI void glEnableVertexAttribArray(GLuint index) {
    using Fn = void (*)(GLuint);
    static Fn f = get<Fn>("glEnableVertexAttribArray");
    if (f) f(index);
}

GLAPI void glDisableVertexAttribArray(GLuint index) {
    using Fn = void (*)(GLuint);
    static Fn f = get<Fn>("glDisableVertexAttribArray");
    if (f) f(index);
}

GLAPI void glVertexAttribPointer(GLuint index, GLint size, GLenum type, GLboolean normalized,
                                 GLsizei stride, const void* pointer) {
    using Fn = void (*)(GLuint, GLint, GLenum, GLboolean, GLsizei, const void*);
    static Fn f = get<Fn>("glVertexAttribPointer");
    if (f) f(index, size, type, normalized, stride, pointer);
}

// ---- 绘制 ------------------------------------------------------------------

GLAPI void glDrawArrays(GLenum mode, GLint first, GLsizei count) {
    using Fn = void (*)(GLenum, GLint, GLsizei);
    static Fn f = get<Fn>("glDrawArrays");
    if (f) f(mode, first, count);
}

GLAPI void glDrawElements(GLenum mode, GLsizei count, GLenum type, const void* indices) {
    using Fn = void (*)(GLenum, GLsizei, GLenum, const void*);
    static Fn f = get<Fn>("glDrawElements");
    if (f) f(mode, count, type, indices);
}

// ---- 纹理 ------------------------------------------------------------------

GLAPI void glGenTextures(GLsizei n, GLuint* textures) {
    using Fn = void (*)(GLsizei, GLuint*);
    static Fn f = get<Fn>("glGenTextures");
    if (f) f(n, textures);
}

GLAPI void glDeleteTextures(GLsizei n, const GLuint* textures) {
    using Fn = void (*)(GLsizei, const GLuint*);
    static Fn f = get<Fn>("glDeleteTextures");
    if (f) f(n, textures);
}

GLAPI void glBindTexture(GLenum target, GLuint texture) {
    using Fn = void (*)(GLenum, GLuint);
    static Fn f = get<Fn>("glBindTexture");
    if (f) f(target, texture);
}

// GLES 3.x 不认「未定尺寸」的深度格式：桌面 GL 传 GL_DEPTH_COMPONENT(0x1902)，
// GLES 只接受 DEPTH_COMPONENT16/24/32F。直接转发会让 texImage2D 报 INVALID_ENUM、
// 纹理保持未定义 → 挂到 FBO 上就是 INCOMPLETE_ATTACHMENT（2026-12-05 直通层真机第二次崩）。
// 统一补成 24 位：GLES 3.0 起必选支持，深度精度也够 MC 用。
GLint gl33FixInternalFormat(GLint internalFormat) {
    if (internalFormat == 0x1902 /* GL_DEPTH_COMPONENT */) return 0x81A6 /* GL_DEPTH_COMPONENT24 */;
    if (internalFormat == 0x1901 /* GL_STENCIL_INDEX */) return 0x8D48 /* GL_STENCIL_INDEX8 */;
    return internalFormat;
}

// 深度纹理光换 internalFormat 不够：GLES 对 (internalFormat, type) 的组合有硬约束，
// DEPTH_COMPONENT24 只接受 GL_UNSIGNED_INT，DEPTH_COMPONENT32F 只接受 GL_FLOAT。
// MC 1.20.1 用 GL_DEPTH_COMPONENT + GL_FLOAT 建主渲染目标的深度纹理（真机日志：
// "FBO texAttach attach=0x8d00 textarget=0xde1 tex=2"），直接映射成 24 位会
// INVALID_OPERATION → 纹理未定义 → FBO INCOMPLETE_ATTACHMENT。
GLint gl33DepthFormatFor(GLenum type) {
    if (type == GL_FLOAT) return 0x8CAC;            // GL_DEPTH_COMPONENT32F
    if (type == GL_UNSIGNED_SHORT) return 0x81A5;   // GL_DEPTH_COMPONENT16
    return 0x81A6;                                  // GL_DEPTH_COMPONENT24（UNSIGNED_INT 等）
}

// GL_PROXY_TEXTURE_2D（0x8064）是桌面 GL 独有的「不下发显存、只回查合法性」target：
// MC 1.20.1 启动时用 32768/16384/8192/4096/2048/1024 依次 texImage2D 到 proxy，
// 再 glGetTexLevelParameteriv 读回宽高来推算驱动最大纹理尺寸。GLES 没有这个 target，
// 直接转发会被驱动判 INVALID_ENUM（日志里 "glTexImage2D::<target> is not an accepted value"）。
// 这里自己记下 proxy 请求的尺寸（超出 GL_MAX_TEXTURE_SIZE 视为失败，与桌面语义一致），
// 由 glGetTexLevelParameteriv 读回，不真的分配纹理。
static GLsizei g_proxyW = 0;
static GLsizei g_proxyH = 0;

GLAPI void glTexImage2D(GLenum target, GLint level, GLint internalFormat, GLsizei width,
                        GLsizei height, GLint border, GLenum format, GLenum type, const void* pixels) {
    using Fn = void (*)(GLenum, GLint, GLint, GLsizei, GLsizei, GLint, GLenum, GLenum, const void*);
    static Fn f = get<Fn>("glTexImage2D");
    if (target == 0x8064 /* GL_PROXY_TEXTURE_2D */) {
        // 只记录合法性，见 g_proxyW / g_proxyH 的注释
        auto getInt = get<void (*)(GLenum, GLint*)>("glGetIntegerv");
        GLint maxSize = 0;
        if (getInt) getInt(0x0D33 /* GL_MAX_TEXTURE_SIZE */, &maxSize);
        const bool ok = level == 0 && maxSize > 0 && width <= maxSize && height <= maxSize;
        g_proxyW = ok ? width : 0;
        g_proxyH = ok ? height : 0;
        return;
    }
    GLint fmt = internalFormat == 0x1902 /* GL_DEPTH_COMPONENT */ ? gl33DepthFormatFor(type)
                                                                : gl33FixInternalFormat(internalFormat);
    static int n = 0;
    if (n++ < 8) LOGI("texImage2D target=0x%x internal=0x%x -> 0x%x format=0x%x type=0x%x %dx%d",
                      target, internalFormat, fmt, format, type, width, height);
    if (f) f(target, level, fmt, width, height, border, format, type, pixels);
}

GLAPI void glTexSubImage2D(GLenum target, GLint level, GLint xoffset, GLint yoffset, GLsizei width,
                           GLsizei height, GLenum format, GLenum type, const void* pixels) {
    using Fn = void (*)(GLenum, GLint, GLint, GLint, GLsizei, GLsizei, GLenum, GLenum, const void*);
    static Fn f = get<Fn>("glTexSubImage2D");
    if (f) f(target, level, xoffset, yoffset, width, height, format, type, pixels);
}

GLAPI void glTexParameteri(GLenum target, GLenum pname, GLint param) {
    using Fn = void (*)(GLenum, GLenum, GLint);
    static Fn f = get<Fn>("glTexParameteri");
    if (f) f(target, pname, param);
}

GLAPI void glActiveTexture(GLenum texture) {
    using Fn = void (*)(GLenum);
    static Fn f = get<Fn>("glActiveTexture");
    if (f) f(texture);
}

GLAPI void glGenerateMipmap(GLenum target) {
    using Fn = void (*)(GLenum);
    static Fn f = get<Fn>("glGenerateMipmap");
    if (f) f(target);
}

// ---- 着色器 / 程序 ----------------------------------------------------------

GLAPI GLuint glCreateShader(GLenum type) {
    using Fn = GLuint (*)(GLenum);
    static Fn f = get<Fn>("glCreateShader");
    return f ? f(type) : 0;
}

GLAPI void glShaderSource(GLuint shader, GLsizei count, const GLchar* const* string, const GLint* length) {
    using Fn = void (*)(GLuint, GLsizei, const GLchar* const*, const GLint*);
    static Fn f = get<Fn>("glShaderSource");
    if (f == nullptr) return;

    // 版本行改写：MC 1.20.1 的 161 个内置 shader 是 "#version 150"，
    // Sodium 0.5.x 的 chunk shader 是 "#version 330 core"。GLES 3.2 只认 "320 es"，
    // 桌面版本号直接交给 GLES 会报
    //     "0:1: P0007: Language version '330' unknown, this compiler only supports
    //      up to version '320 es'"
    // 于是这里做两件事：
    //   1) 任意桌面版本行（150/330/400…）统一改成 "#version 320 es"
    //   2) 紧跟版本号注入 precision（ES 的 fragment 默认 mediump，MC / Sodium 的
    //      shader 一个 highp 都没写）
    // 已经带 " es" 的源（ES 版本号 GLES 自己认）原样转发。
    std::string src;
    src.reserve(4096);
    for (GLsizei i = 0; i < count; i++) {
        if (string[i] == nullptr) continue;
        if (length != nullptr && length[i] >= 0) src.append(string[i], static_cast<size_t>(length[i]));
        else src.append(string[i]);
    }

    std::string out;
    out.reserve(src.size() + 96);
    bool injected = false;
    size_t pos = 0;
    while (pos <= src.size()) {
        size_t nl = src.find('\n', pos);
        size_t end = (nl == std::string::npos) ? src.size() : nl;
        std::string line = src.substr(pos, end - pos);
        bool replaced = false;
        if (!injected) {
            size_t vp = line.find("#version");
            if (vp != std::string::npos) {
                size_t i = vp + 8;
                while (i < line.size() && (line[i] == ' ' || line[i] == '\t')) i++;
                int ver = 0;
                bool hasDigits = false;
                while (i < line.size() && line[i] >= '0' && line[i] <= '9') {
                    ver = ver * 10 + (line[i] - '0');
                    i++;
                    hasDigits = true;
                }
                const bool es = line.find(" es") != std::string::npos;
                if (hasDigits && ver > 100 && !es) {
                    out += "#version 320 es\n";
                    out += "precision highp float;\n";
                    out += "precision highp int;\n";
                    injected = true;
                    replaced = true;
                }
            }
        }
        if (!replaced) {
            out += line;
            out += '\n';
        }
        if (nl == std::string::npos) break;
        pos = nl + 1;
    }
    if (!injected) {
        // 没有版本行（或已是 ES 版本）：原样转发，不做任何改写。
        f(shader, count, string, length);
        return;
    }
    // MC 的 shaders/include/light.glsl 里是
    //     clamp(uv / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))
    // uv 是 ivec2：桌面 GLSL 1.50 其实也不允许 ivec2 与 float 直接运算，只是桌面驱动
    // 普遍容忍隐式转换；Mali 严格拒绝，真机报
    //     "1:15: S0001: Type mismatch in arithmetic operation between 'ivec2' and 'float'"
    // 导致整个 vanilla shader 重载失败、进世界就 NPE。这里显式补 vec2()。
    for (size_t at = out.find("clamp(uv / 256.0"); at != std::string::npos;
         at = out.find("clamp(uv / 256.0", at + 1)) {
        out.replace(at, 16, "clamp(vec2(uv) / 256.0");
    }
    // 同类的隐式转换还有 `out vec2 texCoord2; texCoord2 = UV2;`（UV2 是 ivec2）：
    // rendertype_item_entity_translucent_cull / rendertype_entity_translucent_cull 的
    // 第 37 行，Mali 报 "0:36: S0001: Type mismatch, cannot convert from 'ivec2' to 'vec2'"。
    // 另有 4 个 shader 里 UV2 本来就是 vec2，套一层 vec2() 同样合法。
    for (size_t at = out.find("texCoord2 = UV2;"); at != std::string::npos;
         at = out.find("texCoord2 = UV2;", at + 1)) {
        out.replace(at, 17, "texCoord2 = vec2(UV2);");
    }
    // Sodium 的 include/chunk_vertex.glsl 里有
    //     #error "VERT_POS_SCALE not defined"
    // 这几个宏 Sodium 编译前都会定义，#error 分支正常不生效；但 Mali 的预处理器
    // 连未生效分支里的引号也当非法字符扫，真机报
    //     "0:61: L0001: Unknown character '"'(34)"
    // 导致 Sodium 的 chunk shader 整体编译失败。GLSL 允许 #error 后跟任意文本，
    // 这里把配对引号删掉。
    for (size_t at = out.find("#error \""); at != std::string::npos;
         at = out.find("#error \"", at + 1)) {
        const size_t open = at + 7;
        const size_t close = out.find('"', open + 1);
        if (close == std::string::npos) break;
        out.erase(close, 1);
        out.erase(open, 1);
    }
    // Sodium 的 include/chunk_vertex.glsl 里
    //     return _get_relative_chunk_coord(pos) * vec3(16.0);
    // 左边是 uvec3；桌面 GLSL 330 里 uint 与 float 相乘同样要显式转换，多数桌面
    // 驱动容忍，Mali 报
    //     "0:129: S0001: Type mismatch in arithmetic operation between 'uvec3' and 'vec3'"
    for (size_t at = out.find("_get_relative_chunk_coord(pos) * vec3(16.0)"); at != std::string::npos;
         at = out.find("_get_relative_chunk_coord(pos) * vec3(16.0)", at + 1)) {
        out.replace(at, 43, "vec3(_get_relative_chunk_coord(pos)) * vec3(16.0)");
    }
    if (out.find('"') != std::string::npos) {
        const size_t q = out.find('"');
        const size_t from = q > 60 ? q - 60 : 0;
        LOGI("shader 源里仍有引号（at %zu）：%.120s", q, out.c_str() + from);
    }
    LOGI("shader 已改写：桌面 GLSL -> 320 es（%zu 字节）", out.size());
    const GLchar* p = out.c_str();
    f(shader, 1, &p, nullptr);
}

GLAPI void glCompileShader(GLuint shader) {
    using Fn = void (*)(GLuint);
    static Fn f = get<Fn>("glCompileShader");
    if (f) f(shader);
}

GLAPI void glGetShaderiv(GLuint shader, GLenum pname, GLint* params) {
    using Fn = void (*)(GLuint, GLenum, GLint*);
    static Fn f = get<Fn>("glGetShaderiv");
    if (f) f(shader, pname, params);
}

GLAPI void glGetShaderInfoLog(GLuint shader, GLsizei bufSize, GLsizei* length, GLchar* infoLog) {
    using Fn = void (*)(GLuint, GLsizei, GLsizei*, GLchar*);
    static Fn f = get<Fn>("glGetShaderInfoLog");
    if (f) f(shader, bufSize, length, infoLog);
}

GLAPI GLuint glCreateProgram() {
    using Fn = GLuint (*)();
    static Fn f = get<Fn>("glCreateProgram");
    return f ? f() : 0;
}

GLAPI void glAttachShader(GLuint program, GLuint shader) {
    using Fn = void (*)(GLuint, GLuint);
    static Fn f = get<Fn>("glAttachShader");
    if (f) f(program, shader);
}

GLAPI void glLinkProgram(GLuint program) {
    using Fn = void (*)(GLuint);
    static Fn f = get<Fn>("glLinkProgram");
    if (f) f(program);
}

GLAPI void glGetProgramiv(GLuint program, GLenum pname, GLint* params) {
    using Fn = void (*)(GLuint, GLenum, GLint*);
    static Fn f = get<Fn>("glGetProgramiv");
    if (f) f(program, pname, params);
}

GLAPI void glGetProgramInfoLog(GLuint program, GLsizei bufSize, GLsizei* length, GLchar* infoLog) {
    using Fn = void (*)(GLuint, GLsizei, GLsizei*, GLchar*);
    static Fn f = get<Fn>("glGetProgramInfoLog");
    if (f) f(program, bufSize, length, infoLog);
}

GLAPI void glUseProgram(GLuint program) {
    using Fn = void (*)(GLuint);
    static Fn f = get<Fn>("glUseProgram");
    if (f) f(program);
}

GLAPI void glDeleteShader(GLuint shader) {
    using Fn = void (*)(GLuint);
    static Fn f = get<Fn>("glDeleteShader");
    if (f) f(shader);
}

GLAPI void glDeleteProgram(GLuint program) {
    using Fn = void (*)(GLuint);
    static Fn f = get<Fn>("glDeleteProgram");
    if (f) f(program);
}

GLAPI GLint glGetUniformLocation(GLuint program, const GLchar* name) {
    using Fn = GLint (*)(GLuint, const GLchar*);
    static Fn f = get<Fn>("glGetUniformLocation");
    return f ? f(program, name) : -1;
}

GLAPI GLint glGetAttribLocation(GLuint program, const GLchar* name) {
    using Fn = GLint (*)(GLuint, const GLchar*);
    static Fn f = get<Fn>("glGetAttribLocation");
    return f ? f(program, name) : -1;
}

GLAPI void glBindAttribLocation(GLuint program, GLuint index, const GLchar* name) {
    using Fn = void (*)(GLuint, GLuint, const GLchar*);
    static Fn f = get<Fn>("glBindAttribLocation");
    if (f) f(program, index, name);
}

// ---- 状态 / 查询 ------------------------------------------------------------

GLAPI void glGetFloatv(GLenum pname, GLfloat* data) {
    using Fn = void (*)(GLenum, GLfloat*);
    static Fn f = get<Fn>("glGetFloatv");
    if (f) f(pname, data);
}

GLAPI void glGetBooleanv(GLenum pname, GLboolean* data) {
    using Fn = void (*)(GLenum, GLboolean*);
    static Fn f = get<Fn>("glGetBooleanv");
    if (f) f(pname, data);
}

GLAPI GLboolean glIsEnabled(GLenum cap) {
    using Fn = GLboolean (*)(GLenum);
    static Fn f = get<Fn>("glIsEnabled");
    return f ? f(cap) : GL_FALSE;
}

GLAPI void glFinish() {
    using Fn = void (*)();
    static Fn f = get<Fn>("glFinish");
    if (f) f();
}

GLAPI void glFlush() {
    using Fn = void (*)();
    static Fn f = get<Fn>("glFlush");
    if (f) f();
}


// ============================================================
// P0 补充入口（MC 1.20.1 启动与渲染路径必需）
//
// 统一用两个宏，一行一个纯转发：
//   PASS_V   void 函数
//   PASS_R   有返回值的函数（f 为空时给默认值）
// 缺函数时 sym() 会打 "missing GLES symbol: xxx"，不在这里重复打日志。
// ============================================================

#define PASS_V(name, params, args)                                            \
    GLAPI void name params {                                                  \
        using Fn = void (*) params;                                           \
        static Fn f = get<Fn>(#name);                                         \
        if (f) f args;                                                        \
    }

#define PASS_R(ret, def, name, params, args)                                  \
    GLAPI ret name params {                                                   \
        using Fn = ret (*) params;                                            \
        static Fn f = get<Fn>(#name);                                         \
        return f ? f args : (def);                                            \
    }

// ---- 状态 ----
PASS_V(glClearStencil, (GLint s), (s))
PASS_V(glColorMask, (GLboolean r, GLboolean g, GLboolean b, GLboolean a), (r, g, b, a))
PASS_V(glStencilFunc, (GLenum func, GLint ref, GLuint mask), (func, ref, mask))
PASS_V(glStencilOp, (GLenum sfail, GLenum dpfail, GLenum dppass), (sfail, dpfail, dppass))
PASS_V(glStencilMask, (GLuint mask), (mask))
PASS_V(glLineWidth, (GLfloat w), (w))
PASS_V(glPointSize, (GLfloat s), (s))
PASS_V(glPolygonOffset, (GLfloat factor, GLfloat units), (factor, units))
PASS_V(glBlendEquation, (GLenum mode), (mode))
PASS_V(glBlendEquationSeparate, (GLenum rgb, GLenum alpha), (rgb, alpha))

// 桌面 GL 用 double，GLES 只有 f 版本，降精度转发（MC 的深度范围只有 0/1 与 1/1 两种）
GLAPI void glClearDepth(double depth) {
    using Fn = void (*)(GLfloat);
    static Fn f = get<Fn>("glClearDepthf");
    if (f) f(static_cast<GLfloat>(depth));
}
GLAPI void glDepthRange(double nearVal, double farVal) {
    using Fn = void (*)(GLfloat, GLfloat);
    static Fn f = get<Fn>("glDepthRangef");
    if (f) f(static_cast<GLfloat>(nearVal), static_cast<GLfloat>(farVal));
}

// ---- 纹理 ----
// g_proxyW / g_proxyH 定义在 glTexImage2D 之前（见文件上方）

// GL_TEXTURE_LOD_BIAS（0x8501）在 GLES 3.0 不是合法 pname（桌面 GL 才有，GLES 要
// EXT_texture_lod_bias），直接吞掉，否则每次启动都往 GL debug 里刷一条 HIGH 错误。
GLAPI void glTexParameterf(GLenum target, GLenum pname, GLfloat param) {
    if (pname == 0x8501 /* GL_TEXTURE_LOD_BIAS */) {
        static bool once = false;
        if (!once) {
            once = true;
            LOGI("texParameterf: 忽略 GL_TEXTURE_LOD_BIAS（GLES 不支持）");
        }
        return;
    }
    using Fn = void (*)(GLenum, GLenum, GLfloat);
    static Fn f = get<Fn>("glTexParameterf");
    static int n = 0;
    if (n++ < 12) LOGI("texParameterf target=0x%x pname=0x%x v=%f", target, pname, param);
    if (f) f(target, pname, param);
}
PASS_V(glTexParameterfv, (GLenum t, GLenum p, const GLfloat* v), (t, p, v))
PASS_V(glTexParameteriv, (GLenum t, GLenum p, const GLint* v), (t, p, v))
PASS_V(glGetTexParameteriv, (GLenum t, GLenum p, GLint* v), (t, p, v))
PASS_V(glTexStorage2D, (GLenum t, GLsizei lv, GLenum fmt, GLsizei w, GLsizei h), (t, lv, fmt, w, h))
PASS_V(glCopyTexSubImage2D, (GLenum t, GLint lv, GLint xo, GLint yo, GLint x, GLint y, GLsizei w, GLsizei h), (t, lv, xo, yo, x, y, w, h))
PASS_V(glTexImage3D, (GLenum t, GLint lv, GLint ifmt, GLsizei w, GLsizei h, GLsizei d, GLint b, GLenum fmt, GLenum type, const void* px), (t, lv, ifmt, w, h, d, b, fmt, type, px))
PASS_V(glTexSubImage3D, (GLenum t, GLint lv, GLint xo, GLint yo, GLint zo, GLsizei w, GLsizei h, GLsizei d, GLenum fmt, GLenum type, const void* px), (t, lv, xo, yo, zo, w, h, d, fmt, type, px))
GLAPI void glGetTexLevelParameteriv(GLenum target, GLint level, GLenum pname, GLint* params) {
    if (target == 0x8064 /* GL_PROXY_TEXTURE_2D */) {
        if (!params) return;
        if (pname == 0x1000 /* GL_TEXTURE_WIDTH */) {
            *params = g_proxyW;
        } else if (pname == 0x1001 /* GL_TEXTURE_HEIGHT */) {
            *params = g_proxyH;
        } else {
            *params = 0;
        }
        return;
    }
    using Fn = void (*)(GLenum, GLint, GLenum, GLint*);
    static Fn f = get<Fn>("glGetTexLevelParameteriv");
    if (f) f(target, level, pname, params);
}

// GLES 没有 glGetTexImage（只能靠 glReadPixels 模拟，属 P2）。这里先给空实现并打一次日志。
GLAPI void glGetTexImage(GLenum target, GLint level, GLenum format, GLenum type, void* pixels) {
    static bool warned = false;
    if (!warned) { warned = true; LOGE("glGetTexImage 在 GLES 上没有对应实现（P2 用 glReadPixels 模拟）"); }
    (void) target; (void) level; (void) format; (void) type; (void) pixels;
}

// ---- 缓冲区 ----
PASS_R(void*, nullptr, glMapBufferRange, (GLenum t, GLintptr off, GLsizeiptr len, GLbitfield acc), (t, off, len, acc))
// GLES 只有 glMapBufferRange，没有 glMapBuffer。MC 1.20.1 在 RenderSystem
// （"Failed to map GL buffer" 那处）用 glMapBuffer 拿整个 buffer，这里换成
// glMapBufferRange(target, 0, size, mask)：size 从 GL_BUFFER_SIZE 查，access 位直接对应。
GLAPI void* glMapBuffer(GLenum target, GLenum access) {
    using RangeFn = void* (*)(GLenum, GLintptr, GLsizeiptr, GLbitfield);
    static RangeFn range = get<RangeFn>("glMapBufferRange");
    if (range) {
        GLint size = 0;
        auto getBufParam = get<void (*)(GLenum, GLenum, GLint*)>("glGetBufferParameteriv");
        if (getBufParam) getBufParam(target, 0x8764 /* GL_BUFFER_SIZE */, &size);
        if (size > 0) {
            GLbitfield mask = 0;
            if (access & 0x0001 /* GL_MAP_READ_BIT */) mask |= 0x0001;
            if (access & 0x0002 /* GL_MAP_WRITE_BIT */) mask |= 0x0002;
            if (mask == 0) mask = 0x0002;
            return range(target, 0, size, mask);
        }
    }
    using Fn = void* (*)(GLenum, GLenum);
    static Fn legacy = get<Fn>("glMapBuffer");
    return legacy ? legacy(target, access) : nullptr;
}
PASS_R(GLboolean, GL_FALSE, glUnmapBuffer, (GLenum t), (t))
PASS_V(glFlushMappedBufferRange, (GLenum t, GLintptr off, GLsizeiptr len), (t, off, len))
PASS_V(glCopyBufferSubData, (GLenum r, GLenum w, GLintptr ro, GLintptr wo, GLsizeiptr n), (r, w, ro, wo, n))
PASS_V(glGetBufferParameteriv, (GLenum t, GLenum p, GLint* v), (t, p, v))
PASS_V(glBindBufferBase, (GLenum t, GLuint idx, GLuint buf), (t, idx, buf))

// ---- 顶点 / 绘制 ----
PASS_V(glVertexAttribDivisor, (GLuint i, GLuint d), (i, d))
PASS_V(glVertexAttribIPointer, (GLuint i, GLint size, GLenum type, GLsizei stride, const void* ptr), (i, size, type, stride, ptr))
PASS_V(glVertexAttrib4f, (GLuint i, GLfloat x, GLfloat y, GLfloat z, GLfloat w), (i, x, y, z, w))
PASS_V(glDrawArraysInstanced, (GLenum m, GLint first, GLsizei count, GLsizei n), (m, first, count, n))
PASS_V(glDrawElementsInstanced, (GLenum m, GLsizei count, GLenum type, const void* idx, GLsizei n), (m, count, type, idx, n))
PASS_V(glDrawRangeElements, (GLenum m, GLuint s, GLuint e, GLsizei count, GLenum type, const void* idx), (m, s, e, count, type, idx))
PASS_V(glDrawElementsBaseVertex, (GLenum m, GLsizei count, GLenum type, const void* idx, GLint base), (m, count, type, idx, base))
PASS_V(glPrimitiveRestartIndex, (GLuint idx), (idx))
PASS_V(glGetVertexAttribiv, (GLuint i, GLenum p, GLint* v), (i, p, v))

// GLES 没有 MultiDraw（GL 3.3 才有）。这里按循环展开，每个子 draw 都落到 GLES 的
// glDrawElements / glDrawArrays / glDrawElementsBaseVertex 上。
// 为什么不能空实现：Sodium 的 chunk 渲染走 multi-draw，空实现会把整片地形吞掉
// （真机现象：世界里只有零星方块和实体被画出来，大片地形消失且没有报错）。
GLAPI void glMultiDrawElements(GLenum mode, const GLsizei* counts, GLenum type, const void* const* indices, GLsizei n) {
    using Fn = void (*)(GLenum, GLsizei, GLenum, const void*);
    static Fn draw = get<Fn>("glDrawElements");
    static bool warned = false;
    if (draw == nullptr || counts == nullptr || indices == nullptr) {
        if (!warned) { warned = true; LOGE("glMultiDrawElements: glDrawElements 不可用，整批跳过"); }
        return;
    }
    static int calls = 0;
    if (calls++ == 0) LOGI("glMultiDrawElements 展开为多次 glDrawElements（n=%d）", n);
    for (GLsizei i = 0; i < n; i++) {
        if (counts[i] > 0 && indices[i] != nullptr) draw(mode, counts[i], type, indices[i]);
    }
}
GLAPI void glMultiDrawArrays(GLenum mode, const GLint* first, const GLsizei* count, GLsizei n) {
    using Fn = void (*)(GLenum, GLint, GLsizei);
    static Fn draw = get<Fn>("glDrawArrays");
    static bool warned = false;
    if (draw == nullptr || first == nullptr || count == nullptr) {
        if (!warned) { warned = true; LOGE("glMultiDrawArrays: glDrawArrays 不可用，整批跳过"); }
        return;
    }
    static int calls = 0;
    if (calls++ == 0) LOGI("glMultiDrawArrays 展开为多次 glDrawArrays（n=%d）", n);
    for (GLsizei i = 0; i < n; i++) {
        if (count[i] > 0) draw(mode, first[i], count[i]);
    }
}
// GLES 3.2 有 glDrawElementsBaseVertex，但没有对应的 multi-draw 版本（GL 3.3 独有）。
// Sodium 的 chunk 渲染器会直接调它，所以这里同样按循环展开。
GLAPI void glMultiDrawElementsBaseVertex(GLenum mode, const GLsizei* counts, GLenum type,
                                         const void* const* indices, GLsizei n, const GLint* baseVertex) {
    using Fn = void (*)(GLenum, GLsizei, GLenum, const void*, GLint);
    static Fn draw = get<Fn>("glDrawElementsBaseVertex");
    static bool warned = false;
    if (draw == nullptr || counts == nullptr || indices == nullptr) {
        if (!warned) { warned = true; LOGE("glMultiDrawElementsBaseVertex: glDrawElementsBaseVertex 不可用，整批跳过"); }
        return;
    }
    static int calls = 0;
    static long long totalIdx = 0;
    int emitted = 0;
    long long idx = 0;
    if (calls == 0 && n > 0) {
        // 首次调用把前几项原样打出来：分不清「counts 全 0」还是「indices 全空」时，
        // 这行能直接给出答案（indices 的 0 是合法的 buffer 偏移，不是空指针）。
        LOGI("multiDrawBaseVertex 首调：n=%d counts=%d,%d,%d,%d indices=%p,%p,%p,%p base=%d,%d",
             n, counts[0], n > 1 ? counts[1] : -1, n > 2 ? counts[2] : -1, n > 3 ? counts[3] : -1,
             (void*) (n > 0 ? indices[0] : nullptr), (void*) (n > 1 ? indices[1] : nullptr),
             (void*) (n > 2 ? indices[2] : nullptr), (void*) (n > 3 ? indices[3] : nullptr),
             baseVertex ? baseVertex[0] : -1, (baseVertex && n > 1) ? baseVertex[1] : -1);
    }
    for (GLsizei i = 0; i < n; i++) {
        // indices[i] == 0 是合法的（ELEMENT_ARRAY_BUFFER 偏移 0），不能当空指针跳过。
        if (counts[i] > 0) {
            draw(mode, counts[i], type, indices[i], baseVertex != nullptr ? baseVertex[i] : 0);
            emitted++;
            idx += counts[i];
        }
    }
    calls++;
    totalIdx += idx;
    if (calls == 1 || calls % 300 == 0) {
        LOGI("multiDrawBaseVertex #%d：n=%d 实际 draw=%d 本次索引=%lld 累计索引=%lld",
             calls, n, emitted, idx, totalIdx);
    }
}

// ---- Shader / uniform ----
PASS_V(glUniform1i, (GLint l, GLint v0), (l, v0))
PASS_V(glUniform2i, (GLint l, GLint v0, GLint v1), (l, v0, v1))
PASS_V(glUniform1f, (GLint l, GLfloat v0), (l, v0))
PASS_V(glUniform2f, (GLint l, GLfloat v0, GLfloat v1), (l, v0, v1))
PASS_V(glUniform3f, (GLint l, GLfloat v0, GLfloat v1, GLfloat v2), (l, v0, v1, v2))
PASS_V(glUniform4f, (GLint l, GLfloat v0, GLfloat v1, GLfloat v2, GLfloat v3), (l, v0, v1, v2, v3))
PASS_V(glUniform1iv, (GLint l, GLsizei n, const GLint* v), (l, n, v))
PASS_V(glUniform2iv, (GLint l, GLsizei n, const GLint* v), (l, n, v))
PASS_V(glUniform3iv, (GLint l, GLsizei n, const GLint* v), (l, n, v))
PASS_V(glUniform4iv, (GLint l, GLsizei n, const GLint* v), (l, n, v))
PASS_V(glUniform1fv, (GLint l, GLsizei n, const GLfloat* v), (l, n, v))
PASS_V(glUniform2fv, (GLint l, GLsizei n, const GLfloat* v), (l, n, v))
PASS_V(glUniform3fv, (GLint l, GLsizei n, const GLfloat* v), (l, n, v))
PASS_V(glUniform4fv, (GLint l, GLsizei n, const GLfloat* v), (l, n, v))
PASS_V(glUniformMatrix2fv, (GLint l, GLsizei n, GLboolean t, const GLfloat* v), (l, n, t, v))
PASS_V(glUniformMatrix3fv, (GLint l, GLsizei n, GLboolean t, const GLfloat* v), (l, n, t, v))
PASS_V(glUniformMatrix4fv, (GLint l, GLsizei n, GLboolean t, const GLfloat* v), (l, n, t, v))
PASS_V(glValidateProgram, (GLuint p), (p))
PASS_R(GLuint, 0, glGetUniformBlockIndex, (GLuint p, const char* name), (p, name))
PASS_V(glUniformBlockBinding, (GLuint p, GLuint idx, GLuint binding), (p, idx, binding))

// 桌面 GL 的 glBindFragDataLocation 在 GLES 上没有（GLES 用 layout(location=N)）。
// MC 走 GL 3.3 时用的是 layout 版本，这里给空实现避免崩溃。
GLAPI void glBindFragDataLocation(GLuint program, GLuint color, const char* name) {
    (void) program; (void) color; (void) name;
}

// ---- FBO / RBO ----
PASS_V(glGenFramebuffers, (GLsizei n, GLuint* ids), (n, ids))
PASS_V(glBindFramebuffer, (GLenum t, GLuint fb), (t, fb))
GLAPI void glFramebufferTexture2D(GLenum target, GLenum attachment, GLenum textarget,
                                  GLuint texture, GLint level) {
    using Fn = void (*)(GLenum, GLenum, GLenum, GLuint, GLint);
    static Fn f = get<Fn>("glFramebufferTexture2D");
    static int n = 0;
    if (n++ < 6) LOGI("FBO texAttach attach=0x%x textarget=0x%x tex=%u level=%d", attachment, textarget, texture, level);
    if (f) f(target, attachment, textarget, texture, level);
}
GLAPI GLenum glCheckFramebufferStatus(GLenum target) {
    using Fn = GLenum (*)(GLenum);
    static Fn f = get<Fn>("glCheckFramebufferStatus");
    GLenum s = f ? f(target) : 0;
    if (s != 0x8CD5 /* GL_FRAMEBUFFER_COMPLETE */) {
        auto getErr = get<GLenum (*)()>("glGetError");
        LOGE("glCheckFramebufferStatus=0x%x (target=0x%x, glError=0x%x)",
             s, target, getErr ? getErr() : 0);
        // 0x8CD6 = INCOMPLETE_ATTACHMENT：把两个附件的「对象类型/名字」打出来，
        // 就能判断是颜色纹理没定义、还是深度 RBO 没分配。
        auto attachParam = get<void (*)(GLenum, GLenum, GLenum, GLint*)>("glGetFramebufferAttachmentParameteriv");
        if (attachParam) {
            GLint ct = 0, cn = 0, dt = 0, dn = 0;
            attachParam(target, 0x8CE0 /* COLOR_ATTACHMENT0 */, 0x8CD0 /* OBJECT_TYPE */, &ct);
            attachParam(target, 0x8CE0, 0x8CD1 /* OBJECT_NAME */, &cn);
            attachParam(target, 0x8D00 /* DEPTH_ATTACHMENT */, 0x8CD0, &dt);
            attachParam(target, 0x8D00, 0x8CD1, &dn);
            LOGE("  color: type=0x%x name=%d | depth: type=0x%x name=%d", ct, cn, dt, dn);
        }
    }
    return s;
}
PASS_V(glDeleteFramebuffers, (GLsizei n, const GLuint* ids), (n, ids))
PASS_V(glBlitFramebuffer, (GLint x0, GLint y0, GLint x1, GLint y1, GLint x2, GLint y2, GLint x3, GLint y3, GLbitfield mask, GLenum filter), (x0, y0, x1, y1, x2, y2, x3, y3, mask, filter))
PASS_V(glGenRenderbuffers, (GLsizei n, GLuint* ids), (n, ids))
PASS_V(glBindRenderbuffer, (GLenum t, GLuint rb), (t, rb))
// 同上：MC 1.20.1 的 Framebuffer 用 GL_DEPTH_COMPONENT 建 depth 的 RBO，
// GLES 必须给尺寸完整格式，否则 RBO 未分配、FBO 不完整。
GLAPI void glRenderbufferStorage(GLenum target, GLenum format, GLsizei w, GLsizei h) {
    using Fn = void (*)(GLenum, GLenum, GLsizei, GLsizei);
    static Fn f = get<Fn>("glRenderbufferStorage");
    static int n = 0;
    if (n++ < 6) LOGI("RBO storage fmt=0x%x -> 0x%x %dx%d", format,
                      static_cast<GLenum>(gl33FixInternalFormat(static_cast<GLint>(format))), w, h);
    if (f) f(target, static_cast<GLenum>(gl33FixInternalFormat(static_cast<GLint>(format))), w, h);
}
GLAPI void glRenderbufferStorageMultisample(GLenum target, GLsizei samples, GLenum format, GLsizei w, GLsizei h) {
    using Fn = void (*)(GLenum, GLsizei, GLenum, GLsizei, GLsizei);
    static Fn f = get<Fn>("glRenderbufferStorageMultisample");
    if (f) f(target, samples, static_cast<GLenum>(gl33FixInternalFormat(static_cast<GLint>(format))), w, h);
}
GLAPI void glFramebufferRenderbuffer(GLenum target, GLenum attachment, GLenum renderbuffertarget,
                                     GLuint renderbuffer) {
    using Fn = void (*)(GLenum, GLenum, GLenum, GLuint);
    static Fn f = get<Fn>("glFramebufferRenderbuffer");
    static int n = 0;
    if (n++ < 6) LOGI("FBO rbAttach attach=0x%x rbTarget=0x%x rb=%u", attachment, renderbuffertarget, renderbuffer);
    if (f) f(target, attachment, renderbuffertarget, renderbuffer);
}
PASS_V(glDeleteRenderbuffers, (GLsizei n, const GLuint* ids), (n, ids))
PASS_V(glDrawBuffers, (GLsizei n, const GLenum* bufs), (n, bufs))
PASS_V(glReadBuffer, (GLenum m), (m))

// ---- Sampler（GL 3.3 引入，GLES 3.0 有对应）----
PASS_V(glGenSamplers, (GLsizei n, GLuint* s), (n, s))
PASS_V(glDeleteSamplers, (GLsizei n, const GLuint* s), (n, s))
PASS_V(glBindSampler, (GLuint unit, GLuint s), (unit, s))
PASS_V(glSamplerParameteri, (GLuint s, GLenum p, GLint v), (s, p, v))
PASS_V(glSamplerParameterf, (GLuint s, GLenum p, GLfloat v), (s, p, v))
PASS_R(GLboolean, GL_FALSE, glIsSampler, (GLuint s), (s))

// ---- 查询 / 同步 ----
PASS_V(glGenQueries, (GLsizei n, GLuint* ids), (n, ids))
PASS_V(glDeleteQueries, (GLsizei n, const GLuint* ids), (n, ids))
PASS_V(glBeginQuery, (GLenum t, GLuint id), (t, id))
PASS_V(glEndQuery, (GLenum t), (t))
PASS_V(glGetQueryObjectuiv, (GLuint id, GLenum p, GLuint* v), (id, p, v))
PASS_V(glGetQueryiv, (GLenum t, GLenum p, GLint* v), (t, p, v))
// glFenceSync / glClientWaitSync / glDeleteSync 由系统 GLES 库提供（GLES 3.0 起），
// 这里不再转发：GLES 头已经声明它们，重复定义会签名冲突。

// glGetQueryObjecti64v / glQueryCounter 是 GL 3.3 的 64 位查询，GLES 3.2 没有。
GLAPI void glGetQueryObjecti64v(GLuint id, GLenum p, GLint64* v) {
    static bool warned = false;
    if (!warned) { warned = true; LOGE("glGetQueryObjecti64v 未实现（GLES 无 64 位查询）"); }
    (void) id; (void) p; (void) v;
}
GLAPI void glQueryCounter(GLuint id, GLenum target) {
    static bool warned = false;
    if (!warned) { warned = true; LOGE("glQueryCounter 未实现（GLES 无 64 位查询）"); }
    (void) id; (void) target;
}

// ---- 杂项查询 ----
PASS_R(const GLubyte*, nullptr, glGetStringi, (GLenum n, GLuint i), (n, i))
PASS_V(glGetIntegeri_v, (GLenum t, GLuint i, GLint* v), (t, i, v))
PASS_R(GLboolean, GL_FALSE, glIsTexture, (GLuint t), (t))
PASS_R(GLboolean, GL_FALSE, glIsBuffer, (GLuint b), (b))
PASS_R(GLboolean, GL_FALSE, glIsFramebuffer, (GLuint fb), (fb))
PASS_R(GLboolean, GL_FALSE, glIsProgram, (GLuint p), (p))

#undef PASS_V
#undef PASS_R

// ---- KHR_debug ---------------------------------------------------------------
// GLES 3.2 把 KHR_debug 并进了核心，Mali 的扩展串里也带着 GL_KHR_debug，于是 LWJGL 的
// capability 里 GL_KHR_debug=true，MC 1.20.1 的 GLX._init → GlDebug.enableDebug 就会去调
// glDebugMessageControl。但驱动那边导出的是 **KHR 后缀**的入口，裸名 dlsym 拿不到，
// 直通层又没自己导出 → LWJGL 的函数指针是 null → Checks.check 抛 NPE：
//   java.lang.NullPointerException: Initializing game
//     at org.lwjgl.opengl.GL43C.glDebugMessageControl(GL43C.java:1073)
//     at org.lwjgl.opengl.KHRDebug.glDebugMessageControl(KHRDebug.java:244)
//     at net.minecraft.class_1008.method_4227(class_1008.java:140)
//     at com.mojang.blaze3d.platform.GLX._init(GLX.java:106)
// 2026-12-05 真机第一次跑直通层就崩在这里，所以这一组必须导出：裸名找不到就找 KHR 名，
// 两个都没有就静默返回（宁可没有调试消息，也不能让游戏在建渲染器时就 NPE）。

void* debugSym(const char* bare, const char* khr) {
    if (ensureGl() == nullptr) return nullptr;
    void* p = dlsym(g_gl, bare);  // 不经过 sym()：避免缺符号时打一屏 miss 日志
    if (p == nullptr) p = dlsym(g_gl, khr);
    return p;
}

GLAPI void glDebugMessageControl(GLenum source, GLenum type, GLenum severity,
                                 GLsizei count, const GLuint* ids, GLboolean enabled) {
    using Fn = void (*)(GLenum, GLenum, GLenum, GLsizei, const GLuint*, GLboolean);
    static Fn f = reinterpret_cast<Fn>(debugSym("glDebugMessageControl", "glDebugMessageControlKHR"));
    if (f) f(source, type, severity, count, ids, enabled);
}

GLAPI void glDebugMessageInsert(GLenum source, GLenum type, GLuint id, GLenum severity,
                               GLsizei length, const GLchar* message) {
    using Fn = void (*)(GLenum, GLenum, GLuint, GLenum, GLsizei, const GLchar*);
    static Fn f = reinterpret_cast<Fn>(debugSym("glDebugMessageInsert", "glDebugMessageInsertKHR"));
    if (f) f(source, type, id, severity, length, message);
}

// 回调类型用 void*：GLES3/gl3.h 里没有 GLDEBUGPROC（那是 GL_KHR_debug / GL 4.3 的名字，
// GLES 侧叫 GLDEBUGPROCKHR），ABI 上都是函数指针，转发时按同一寄存器传即可。
GLAPI void glDebugMessageCallback(void* callback, const void* userParam) {
    using Fn = void (*)(void*, const void*);
    static Fn f = reinterpret_cast<Fn>(debugSym("glDebugMessageCallback", "glDebugMessageCallbackKHR"));
    if (f) f(callback, userParam);
}

GLAPI void glPushDebugGroup(GLenum source, GLuint id, GLsizei length, const GLchar* message) {
    using Fn = void (*)(GLenum, GLuint, GLsizei, const GLchar*);
    static Fn f = reinterpret_cast<Fn>(debugSym("glPushDebugGroup", "glPushDebugGroupKHR"));
    if (f) f(source, id, length, message);
}

GLAPI void glPopDebugGroup() {
    using Fn = void (*)();
    static Fn f = reinterpret_cast<Fn>(debugSym("glPopDebugGroup", "glPopDebugGroupKHR"));
    if (f) f();
}

GLAPI void glObjectLabel(GLenum identifier, GLuint name, GLsizei length, const GLchar* label) {
    using Fn = void (*)(GLenum, GLuint, GLsizei, const GLchar*);
    static Fn f = reinterpret_cast<Fn>(debugSym("glObjectLabel", "glObjectLabelKHR"));
    if (f) f(identifier, name, length, label);
}

// ---- 直通层自己的入口 --------------------------------------------------------

// 让 FCL/Pojav 侧可以查询这是直通层而不是 GL4ES（不依赖脆弱的字符串比较）
GLAPI const char* mineport_gl_backend() {
    return "gl33-to-gles32-passthrough";
}
