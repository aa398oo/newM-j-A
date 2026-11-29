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

void* sym(const char* name) {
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

GLAPI void glTexImage2D(GLenum target, GLint level, GLint internalFormat, GLsizei width,
                        GLsizei height, GLint border, GLenum format, GLenum type, const void* pixels) {
    using Fn = void (*)(GLenum, GLint, GLint, GLsizei, GLsizei, GLint, GLenum, GLenum, const void*);
    static Fn f = get<Fn>("glTexImage2D");
    if (f) f(target, level, internalFormat, width, height, border, format, type, pixels);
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

    // MC 1.20.1 的 161 个内置 shader 全是 "#version 150"（实测 161/161），
    // GLES 3.2 只认 320 es，直接交给 GLES 会编译失败。这里做两件事：
    //   1) #version 150 -> #version 320 es
    //   2) 紧跟版本号注入 precision（ES 的 fragment 默认 mediump，MC 的 shader 一个 highp 都没写）
    // 不含 "#version 150" 的源（比如 Iris 的光影包是 120/130/400）原样转发，不做任何改写。
    std::string src;
    src.reserve(4096);
    for (GLsizei i = 0; i < count; i++) {
        if (string[i] == nullptr) continue;
        if (length != nullptr && length[i] >= 0) src.append(string[i], static_cast<size_t>(length[i]));
        else src.append(string[i]);
    }
    if (src.find("#version 150") == std::string::npos) {
        f(shader, count, string, length);
        return;
    }

    std::string out;
    out.reserve(src.size() + 96);
    bool injected = false;
    size_t pos = 0;
    while (pos <= src.size()) {
        size_t nl = src.find('\n', pos);
        size_t end = (nl == std::string::npos) ? src.size() : nl;
        std::string line = src.substr(pos, end - pos);
        if (!injected && line.find("#version 150") != std::string::npos) {
            out += "#version 320 es\n";
            out += "precision highp float;\n";
            out += "precision highp int;\n";
            injected = true;
        } else {
            out += line;
            out += '\n';
        }
        if (nl == std::string::npos) break;
        pos = nl + 1;
    }
    LOGI("shader 已改写：version 150 -> 320 es（%zu 字节）", out.size());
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
PASS_V(glTexParameterf, (GLenum t, GLenum p, GLfloat v), (t, p, v))
PASS_V(glTexParameterfv, (GLenum t, GLenum p, const GLfloat* v), (t, p, v))
PASS_V(glTexParameteriv, (GLenum t, GLenum p, const GLint* v), (t, p, v))
PASS_V(glGetTexParameteriv, (GLenum t, GLenum p, GLint* v), (t, p, v))
PASS_V(glTexStorage2D, (GLenum t, GLsizei lv, GLenum fmt, GLsizei w, GLsizei h), (t, lv, fmt, w, h))
PASS_V(glCopyTexSubImage2D, (GLenum t, GLint lv, GLint xo, GLint yo, GLint x, GLint y, GLsizei w, GLsizei h), (t, lv, xo, yo, x, y, w, h))
PASS_V(glTexImage3D, (GLenum t, GLint lv, GLint ifmt, GLsizei w, GLsizei h, GLsizei d, GLint b, GLenum fmt, GLenum type, const void* px), (t, lv, ifmt, w, h, d, b, fmt, type, px))
PASS_V(glTexSubImage3D, (GLenum t, GLint lv, GLint xo, GLint yo, GLint zo, GLsizei w, GLsizei h, GLsizei d, GLenum fmt, GLenum type, const void* px), (t, lv, xo, yo, zo, w, h, d, fmt, type, px))
PASS_V(glGetTexLevelParameteriv, (GLenum t, GLint lv, GLenum p, GLint* v), (t, lv, p, v))

// GLES 没有 glGetTexImage（只能靠 glReadPixels 模拟，属 P2）。这里先给空实现并打一次日志。
GLAPI void glGetTexImage(GLenum target, GLint level, GLenum format, GLenum type, void* pixels) {
    static bool warned = false;
    if (!warned) { warned = true; LOGE("glGetTexImage 在 GLES 上没有对应实现（P2 用 glReadPixels 模拟）"); }
    (void) target; (void) level; (void) format; (void) type; (void) pixels;
}

// ---- 缓冲区 ----
PASS_R(void*, nullptr, glMapBufferRange, (GLenum t, GLintptr off, GLsizeiptr len, GLbitfield acc), (t, off, len, acc))
PASS_R(void*, nullptr, glMapBuffer, (GLenum t, GLenum acc), (t, acc))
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

// GLES 没有 MultiDraw（GL 3.3 才有）。真用到时要在循环里展开，属 P2。
GLAPI void glMultiDrawElements(GLenum mode, const GLsizei* counts, GLenum type, const void* const* indices, GLsizei n) {
    static bool warned = false;
    if (!warned) { warned = true; LOGE("glMultiDrawElements 未实现（P2）"); }
    (void) mode; (void) counts; (void) type; (void) indices; (void) n;
}
GLAPI void glMultiDrawArrays(GLenum mode, const GLint* first, const GLsizei* count, GLsizei n) {
    static bool warned = false;
    if (!warned) { warned = true; LOGE("glMultiDrawArrays 未实现（P2）"); }
    (void) mode; (void) first; (void) count; (void) n;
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
PASS_V(glFramebufferTexture2D, (GLenum t, GLenum a, GLenum tt, GLuint tex, GLint lv), (t, a, tt, tex, lv))
PASS_R(GLenum, 0, glCheckFramebufferStatus, (GLenum t), (t))
PASS_V(glDeleteFramebuffers, (GLsizei n, const GLuint* ids), (n, ids))
PASS_V(glBlitFramebuffer, (GLint x0, GLint y0, GLint x1, GLint y1, GLint x2, GLint y2, GLint x3, GLint y3, GLbitfield mask, GLenum filter), (x0, y0, x1, y1, x2, y2, x3, y3, mask, filter))
PASS_V(glGenRenderbuffers, (GLsizei n, GLuint* ids), (n, ids))
PASS_V(glBindRenderbuffer, (GLenum t, GLuint rb), (t, rb))
PASS_V(glRenderbufferStorage, (GLenum t, GLenum fmt, GLsizei w, GLsizei h), (t, fmt, w, h))
PASS_V(glRenderbufferStorageMultisample, (GLenum t, GLsizei samples, GLenum fmt, GLsizei w, GLsizei h), (t, samples, fmt, w, h))
PASS_V(glFramebufferRenderbuffer, (GLenum t, GLenum a, GLenum rt, GLuint rb), (t, a, rt, rb))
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

// ---- 直通层自己的入口 --------------------------------------------------------

// 让 FCL/Pojav 侧可以查询这是直通层而不是 GL4ES（不依赖脆弱的字符串比较）
GLAPI const char* mineport_gl_backend() {
    return "gl33-to-gles32-passthrough";
}
