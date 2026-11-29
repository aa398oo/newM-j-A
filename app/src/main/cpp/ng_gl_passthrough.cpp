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
    if (f) f(pname, data);
}

GLAPI const GLubyte* glGetString(GLenum name) {
    probeOnce();
    using Fn = const GLubyte* (*)(GLenum);
    static Fn f = get<Fn>("glGetString");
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
    if (f) f(shader, count, string, length);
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

// ---- 直通层自己的入口 --------------------------------------------------------

// 让 FCL/Pojav 侧可以查询这是直通层而不是 GL4ES（不依赖脆弱的字符串比较）
GLAPI const char* mineport_gl_backend() {
    return "gl33-to-gles32-passthrough";
}
